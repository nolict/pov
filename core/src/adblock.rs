//! Adblock engine integration backed by Brave's `adblock` crate.
//!
//! The engine is stored as an `Arc` snapshot behind an `RwLock`. The request
//! path only clones the `Arc` and reads from it; compiling a new engine and
//! swapping the snapshot happens on a background thread.

use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::resources::{
    InMemoryResourceStorage, PermissionMask, Resource, ResourceImpl, ResourceStorageBackend,
};
use adblock::Engine;
use serde_json::{json, Value};
use std::collections::HashSet;
use std::sync::{Arc, OnceLock, RwLock};

/// Permission bit Brave grants to its vetted lists (`permission_mask: 1`).
const TRUSTED: PermissionMask = PermissionMask::from_bits(1);

/// Globals that Brave defines around uBlock Origin scriptlets. Without
/// `scriptletGlobals` every scriptlet depending on `safeSelf()` throws.
const SCRIPTLET_PRELUDE: &str = r#"(function(){
const povMark=Symbol.for("__POV_MARK__");
if(window[povMark])return;
Object.defineProperty(window,povMark,{value:true});
const deAmpEnabled=false;
const scriptletGlobals=new Proxy(new Map(),{
get(target,prop){return prop==="has"||prop==="get"||prop==="set"?Map.prototype[prop].bind(target):target.get(prop);},
set(target,prop,value){target.set(prop,value);return true;}
});
"#;

/// Filter list text plus whether it may use `trusted-*` scriptlets.
pub struct ListSource {
    pub text: String,
    pub trusted: bool,
}

/// Outcome of a network check.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Decision {
    Allow,
    Block,
    /// Serve this `data:` URL instead of the original response.
    Redirect(String),
}

/// The bundled resources; engines share them instead of holding a copy each.
#[derive(Clone, Default)]
pub struct SharedResources(Arc<InMemoryResourceStorage>);

impl ResourceStorageBackend for SharedResources {
    fn get_resource(&self, resource_ident: &str) -> Option<ResourceImpl> {
        self.0.get_resource(resource_ident)
    }
}

pub fn parse_resources(json_text: &str) -> Result<SharedResources, String> {
    let mut resources: Vec<Resource> =
        serde_json::from_str(json_text).map_err(|err| format!("invalid resources: {err}"))?;
    for resource in &mut resources {
        if resource.name.starts_with("trusted-") {
            resource.permission = TRUSTED;
        }
    }
    Ok(SharedResources(Arc::new(
        InMemoryResourceStorage::from_resources(resources),
    )))
}

/// Evaluates a uBlock Origin `!#if` expression for Chromium on Android.
fn eval_directive(expression: &str) -> bool {
    expression.split("||").any(|any| {
        any.split("&&").all(|term| {
            let term = term.trim();
            let (negated, name) = match term.strip_prefix('!') {
                Some(rest) => (true, rest.trim()),
                None => (false, term),
            };
            let value = matches!(
                name,
                "true" | "env_chromium" | "env_mobile" | "ext_ublock" | "cap_user_stylesheet"
            );
            value != negated
        })
    })
}

/// Drops lines disabled by `!#if` / `!#else` / `!#endif`; the engine itself
/// treats these directives as comments and would load every branch.
pub fn preprocess_list(text: &str) -> String {
    let mut output = String::with_capacity(text.len());
    let mut stack: Vec<bool> = Vec::new();
    for line in text.lines() {
        let trimmed = line.trim();
        if let Some(expression) = trimmed.strip_prefix("!#if") {
            stack.push(eval_directive(expression));
        } else if trimmed.starts_with("!#else") {
            if let Some(top) = stack.last_mut() {
                *top = !*top;
            }
        } else if trimmed.starts_with("!#endif") {
            stack.pop();
        } else if stack.iter().all(|enabled| *enabled) {
            output.push_str(line);
            output.push('\n');
        }
    }
    output
}

fn compile_engine_with_resources(
    lists: impl IntoIterator<Item = ListSource>,
    resources: &SharedResources,
) -> Engine {
    let mut filter_set = FilterSet::new(false);
    for list in lists {
        let options = ParseOptions {
            permissions: if list.trusted {
                TRUSTED
            } else {
                PermissionMask::default()
            },
            ..ParseOptions::default()
        };
        filter_set.add_filter_list(preprocess_list(&list.text), options);
    }
    let mut engine = Engine::new_with_filter_set(filter_set);
    engine.use_resource_storage(resources.clone());
    engine
}

fn load_engine_with_resources(cache: &[u8], resources: &SharedResources) -> Result<Engine, String> {
    let mut engine = Engine::default();
    engine
        .deserialize(cache)
        .map_err(|err| format!("invalid cache: {err}"))?;
    engine.use_resource_storage(resources.clone());
    Ok(engine)
}

fn wrap_scriptlets(injected: &str) -> String {
    if injected.trim().is_empty() {
        return String::new();
    }
    format!("{SCRIPTLET_PRELUDE}{injected}\n}})();\n")
}

/// Splits procedural filters into plain CSS rules and those that need JS.
fn split_procedural(actions: impl IntoIterator<Item = String>) -> (Vec<String>, Vec<Value>) {
    let mut rules = Vec::new();
    let mut procedural = Vec::new();
    for action in actions {
        let Ok(filter) = serde_json::from_str::<Value>(&action) else {
            continue;
        };
        let operators = filter["selector"].as_array().map_or(0, Vec::len);
        let plain = if operators == 1 && filter["selector"][0]["type"] == "css-selector" {
            filter["selector"][0]["arg"].as_str()
        } else {
            None
        };
        let style = if filter["action"].is_null() {
            Some("display:none!important")
        } else if filter["action"]["type"] == "style" {
            filter["action"]["arg"].as_str()
        } else {
            None
        };
        match (plain, style) {
            (Some(selector), Some(style)) => rules.push(format!("{selector}{{{style}}}")),
            _ => procedural.push(filter),
        }
    }
    (rules, procedural)
}

fn string_items<'a>(query: &'a Value, key: &str) -> impl Iterator<Item = &'a str> {
    query[key]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(Value::as_str)
}

#[derive(Default)]
pub struct EngineSlot {
    inner: RwLock<Option<Arc<Engine>>>,
}

impl EngineSlot {
    pub fn new() -> Self {
        Self::default()
    }

    fn read_snapshot(&self) -> Option<Arc<Engine>> {
        self.inner
            .read()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .clone()
    }

    fn replace(&self, engine: Engine) -> Arc<Engine> {
        let snapshot = Arc::new(engine);
        *self
            .inner
            .write()
            .unwrap_or_else(|poisoned| poisoned.into_inner()) = Some(Arc::clone(&snapshot));
        snapshot
    }

    pub fn is_ready(&self) -> bool {
        self.read_snapshot().is_some()
    }

    /// Compiles the given list texts, swaps the active snapshot only if the
    /// compile succeeds, and returns the serialized engine cache.
    pub fn compile_and_install(
        &self,
        lists: impl IntoIterator<Item = ListSource>,
        resources: &SharedResources,
    ) -> Result<Vec<u8>, String> {
        let engine = compile_engine_with_resources(lists, resources);
        let serialized = engine.serialize();
        self.replace(engine);
        Ok(serialized)
    }

    /// Deserializes an engine cache and swaps it in only when deserialization
    /// succeeds. On failure the previous snapshot stays active.
    pub fn load_and_install(
        &self,
        cache: &[u8],
        resources: &SharedResources,
    ) -> Result<(), String> {
        let engine = load_engine_with_resources(cache, resources)?;
        self.replace(engine);
        Ok(())
    }

    /// Checks a request. `request_types` is a comma-separated list of candidate
    /// types, because WebView does not always reveal the real one; an exception
    /// matching any candidate wins over a non-important block.
    pub fn check_request(
        &self,
        url: &str,
        source_url: &str,
        request_types: &str,
        method: &str,
    ) -> Decision {
        let Some(engine) = self.read_snapshot() else {
            return Decision::Allow;
        };
        let mut blocked = false;
        let mut excepted = false;
        let mut redirect = None;
        for request_type in request_types.split(',') {
            let Ok(request) = Request::new(url, source_url, request_type, method) else {
                return Decision::Allow;
            };
            let result = engine.check_network_request(&request);
            if result.should_block() {
                blocked = true;
                redirect = redirect.or(result.redirect);
                if result.important {
                    excepted = false;
                    break;
                }
            } else if result.exception.is_some() {
                excepted = true;
            }
        }
        match (blocked && !excepted, redirect) {
            (false, _) => Decision::Allow,
            (true, Some(data_url)) => Decision::Redirect(data_url),
            (true, None) => Decision::Block,
        }
    }

    /// Applies `$removeparam` rules to a top-level navigation.
    pub fn rewrite_navigation(&self, url: &str, source_url: &str) -> Option<String> {
        let engine = self.read_snapshot()?;
        let source = if source_url.is_empty() {
            url
        } else {
            source_url
        };
        let request = Request::new(url, source, "document", "GET").ok()?;
        engine.check_network_request(&request).rewritten_url
    }

    /// Scriptlets for a document, ready to run at document start.
    pub fn scriptlets(&self, url: &str) -> String {
        let Some(engine) = self.read_snapshot() else {
            return String::new();
        };
        wrap_scriptlets(&engine.url_cosmetic_resources(url).injected_script)
    }

    /// Everything the content script needs for one document, as JSON.
    /// `top_url` is empty for the top-level document itself.
    pub fn document_resources(&self, url: &str, top_url: &str) -> String {
        let Some(engine) = self.read_snapshot() else {
            return "{}".to_string();
        };
        let resources = engine.url_cosmetic_resources(url);
        let (mut rules, procedural) = split_procedural(resources.procedural_actions);
        rules.extend(
            resources
                .hide_selectors
                .iter()
                .map(|selector| format!("{selector}{{display:none!important}}")),
        );
        rules.sort_unstable();
        let (source, request_type) = if top_url.is_empty() {
            (url, "document")
        } else {
            (top_url, "subdocument")
        };
        let csp = Request::new(url, source, request_type, "GET")
            .ok()
            .and_then(|request| engine.get_csp_directives(&request));
        json!({
            "css": rules.join("\n"),
            "procedural": procedural,
            "exceptions": resources.exceptions,
            "generichide": resources.generichide,
            "csp": csp,
            "script": wrap_scriptlets(&resources.injected_script),
        })
        .to_string()
    }

    /// Returns a JSON array of generic selectors to hide for new classes/ids.
    pub fn hidden_selectors(&self, query_json: &str) -> String {
        let (Some(engine), Ok(query)) = (
            self.read_snapshot(),
            serde_json::from_str::<Value>(query_json),
        ) else {
            return "[]".to_string();
        };
        let exceptions: HashSet<String> = string_items(&query, "exceptions")
            .map(str::to_string)
            .collect();
        let selectors = engine.hidden_class_id_selectors(
            string_items(&query, "classes"),
            string_items(&query, "ids"),
            &exceptions,
        );
        json!(selectors).to_string()
    }

    pub fn stats_json(&self) -> String {
        let Some(engine) = self.read_snapshot() else {
            return json!({"ready": false}).to_string();
        };
        let serialized = engine.serialize();
        json!({"ready": true, "cacheBytes": serialized.len()}).to_string()
    }
}

pub fn global_slot() -> &'static EngineSlot {
    static SLOT: OnceLock<EngineSlot> = OnceLock::new();
    SLOT.get_or_init(EngineSlot::new)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::thread;
    use std::time::Instant;

    fn asset_path(relative: &str) -> PathBuf {
        PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .join("../app/src/main/assets/adblock")
            .join(relative)
    }

    fn list(text: &str) -> ListSource {
        ListSource {
            text: text.to_string(),
            trusted: true,
        }
    }

    fn document(slot: &EngineSlot, url: &str) -> Value {
        serde_json::from_str(&slot.document_resources(url, "")).unwrap()
    }

    impl EngineSlot {
        fn blocks(&self, url: &str, source: &str, request_type: &str) -> bool {
            self.check_request(url, source, request_type, "GET") != Decision::Allow
        }
    }

    fn assert_send_sync<T: Send + Sync>() {}

    #[test]
    fn engine_is_send_and_sync() {
        assert_send_sync::<Engine>();
        assert_send_sync::<EngineSlot>();
    }

    #[test]
    fn network_filtering_respects_rules_types_and_exceptions() {
        let slot = EngineSlot::new();
        let rules = "\
||ads.example^
||tracker.example^$third-party
||cdn.example/ads/*$script
@@||ads.example/allowed.js$script
";
        slot.compile_and_install([list(rules)], &SharedResources::default())
            .unwrap();

        assert!(slot.blocks(
            "https://ads.example/banner.js",
            "https://news.test/",
            "script"
        ));
        assert!(!slot.blocks(
            "https://ads.example/allowed.js",
            "https://news.test/",
            "script"
        ));
        assert!(slot.blocks(
            "https://tracker.example/pixel.gif",
            "https://news.test/",
            "image"
        ));
        assert!(!slot.blocks(
            "https://tracker.example/pixel.gif",
            "https://tracker.example/",
            "image"
        ));
        assert!(slot.blocks(
            "https://cdn.example/ads/loader.js",
            "https://news.test/",
            "script"
        ));
        assert!(!slot.blocks(
            "https://cdn.example/ads/loader.css",
            "https://news.test/",
            "stylesheet"
        ));
        assert!(!slot.blocks(
            "https://clean.example/hello.js",
            "https://news.test/",
            "script"
        ));
    }

    #[test]
    fn cosmetic_hide_and_scriptlet_resources() {
        let scriptlet_js = "function setConstant(name, value) { window[name] = value; }";
        // base64 of scriptlet_js
        let content =
            "ZnVuY3Rpb24gc2V0Q29uc3RhbnQobmFtZSwgdmFsdWUpIHsgd2luZG93W25hbWVdID0gdmFsdWU7IH0=";
        let resources_json = format!(
            r#"[{{"name":"set-constant.js","aliases":["set.js"],"kind":{{"mime":"application/javascript"}},"content":"{content}"}}]"#
        );
        let resources = parse_resources(&resources_json).unwrap();
        let slot = EngineSlot::new();
        let rules = "\
example.com##.ad-slot
example.com##.sponsored-box
example.com##+js(set-constant, adsEnabled, false)
other.test##.other-ad
";
        slot.compile_and_install([list(rules)], &resources).unwrap();

        let page = document(&slot, "https://example.com/article");
        let css = page["css"].as_str().unwrap();
        assert!(css.contains(".ad-slot{display:none!important}"));
        assert!(css.contains(".sponsored-box{display:none!important}"));
        assert!(!css.contains(".other-ad"));
        let script = slot.scriptlets("https://example.com/article");
        assert_eq!(page["script"], script.as_str());
        assert!(script.contains("const scriptletGlobals="));
        assert!(script.contains(scriptlet_js));
        assert!(script.contains("setConstant(\"adsEnabled\", \"false\")"));

        let other = document(&slot, "https://other.test/page");
        assert_eq!(other["css"], ".other-ad{display:none!important}");
        assert_eq!(other["script"], "");
        assert!(slot.scriptlets("https://clean.test/page").is_empty());
    }

    #[test]
    fn generic_class_and_id_rules_respect_exceptions() {
        let slot = EngineSlot::new();
        slot.compile_and_install(
            [list("##.ad-banner\n###sponsor\nexample.com#@#.ad-banner\n")],
            &SharedResources::default(),
        )
        .unwrap();
        let query = r#"{"classes":["ad-banner","content"],"ids":["sponsor"]}"#;
        assert_eq!(
            slot.hidden_selectors(query),
            r##"[".ad-banner","#sponsor"]"##
        );
        let page = document(&slot, "https://example.com/");
        let query = json!({
            "classes": ["ad-banner"],
            "ids": ["sponsor"],
            "exceptions": page["exceptions"],
        });
        assert_eq!(
            slot.hidden_selectors(&query.to_string()),
            r##"["#sponsor"]"##
        );
    }

    #[test]
    fn procedural_and_style_rules_are_split() {
        let slot = EngineSlot::new();
        slot.compile_and_install(
            [list(
                "example.com##.post:has-text(Sponsored)\nexample.com##body:style(overflow: auto !important)\n",
            )],
            &SharedResources::default(),
        )
        .unwrap();
        let page = document(&slot, "https://example.com/");
        assert_eq!(page["css"], "body{overflow: auto !important}");
        let selector = &page["procedural"][0]["selector"];
        assert_eq!(selector[0]["type"], "css-selector");
        assert_eq!(selector[1], json!({"type": "has-text", "arg": "Sponsored"}));
    }

    #[test]
    fn redirect_rules_return_the_resource() {
        let resources = parse_resources(
            r#"[{"name":"noop.js","aliases":["noopjs"],"kind":{"mime":"application/javascript"},"content":"Ozs="}]"#,
        )
        .unwrap();
        let slot = EngineSlot::new();
        slot.compile_and_install(
            [list("||ads.example^$script,redirect=noopjs\n")],
            &resources,
        )
        .unwrap();
        assert_eq!(
            slot.check_request(
                "https://ads.example/a.js",
                "https://site.test/",
                "script",
                "GET"
            ),
            Decision::Redirect("data:application/javascript;base64,Ozs=".to_string())
        );
    }

    #[test]
    fn ambiguous_types_block_unless_one_is_excepted() {
        let slot = EngineSlot::new();
        slot.compile_and_install(
            [list(
                "||a.example^$script\n||b.example^$script\n||b.example^$xhr\n@@||b.example^$xhr\n",
            )],
            &SharedResources::default(),
        )
        .unwrap();
        let types = "script,xmlhttprequest";
        assert!(slot.blocks("https://a.example/x", "https://site.test/", types));
        assert!(!slot.blocks("https://b.example/x", "https://site.test/", types));
    }

    #[test]
    fn removeparam_rewrites_navigation() {
        let slot = EngineSlot::new();
        slot.compile_and_install(
            [list("*$removeparam=utm_source\n")],
            &SharedResources::default(),
        )
        .unwrap();
        assert_eq!(
            slot.rewrite_navigation("https://site.test/a?utm_source=x&id=1", ""),
            Some("https://site.test/a?id=1".to_string())
        );
        assert_eq!(
            slot.rewrite_navigation("https://site.test/a?id=1", ""),
            None
        );
    }

    #[test]
    fn trusted_scriptlets_need_a_trusted_list() {
        let resources = parse_resources(
            r#"[{"name":"trusted-x.js","aliases":[],"kind":{"mime":"application/javascript"},"content":"ZnVuY3Rpb24gdHgoKSB7fQ=="}]"#,
        )
        .unwrap();
        let rules = "example.com##+js(trusted-x)\n";
        let slot = EngineSlot::new();
        slot.compile_and_install([list(rules)], &resources).unwrap();
        assert!(!slot.scriptlets("https://example.com/").is_empty());
        let custom = ListSource {
            text: rules.to_string(),
            trusted: false,
        };
        slot.compile_and_install([custom], &resources).unwrap();
        assert!(slot.scriptlets("https://example.com/").is_empty());
    }

    #[test]
    fn directives_select_the_chromium_mobile_branch() {
        let text = "a\n!#if env_firefox\nb\n!#else\nc\n!#endif\n!#if env_chromium && !env_mobile\nd\n!#if env_mobile\ne\n!#endif\n!#endif\n!#if !cap_html_filtering || env_safari\nf\n!#endif\ng";
        assert_eq!(preprocess_list(text), "a\nc\nf\ng\n");
    }

    #[test]
    fn serialized_cache_reloads_rules_and_resources() {
        let slot = EngineSlot::new();
        let bytes = slot
            .compile_and_install([list("||ads.example^\n")], &SharedResources::default())
            .unwrap();
        assert!(!bytes.is_empty());

        let reloaded = EngineSlot::new();
        reloaded
            .load_and_install(&bytes, &SharedResources::default())
            .unwrap();
        assert!(reloaded.is_ready());
        assert!(reloaded.blocks("https://ads.example/x.js", "https://site.test/", "script"));

        // Cosmetic rules survive cache load, and resources are reattached.
        let content =
            "ZnVuY3Rpb24gc2V0Q29uc3RhbnQobmFtZSwgdmFsdWUpIHsgd2luZG93W25hbWVdID0gdmFsdWU7IH0=";
        let resources_json = format!(
            r#"[{{"name":"set-constant.js","aliases":[],"kind":{{"mime":"application/javascript"}},"content":"{content}"}}]"#
        );
        let resources = parse_resources(&resources_json).unwrap();
        let bytes = slot
            .compile_and_install(
                [list(
                    "example.com##.ad\n example.com##+js(set-constant, x, 1)\n",
                )],
                &resources,
            )
            .unwrap();
        let reloaded = EngineSlot::new();
        reloaded.load_and_install(&bytes, &resources).unwrap();
        let page = document(&reloaded, "https://example.com/");
        assert_eq!(page["css"], ".ad{display:none!important}");
        assert!(page["script"].as_str().unwrap().contains("setConstant"));
    }

    #[test]
    fn failed_load_or_compile_keeps_previous_engine() {
        let slot = EngineSlot::new();
        slot.compile_and_install([list("||ads.example^\n")], &SharedResources::default())
            .unwrap();
        assert!(slot.blocks("https://ads.example/a.js", "https://site.test/", "script"));

        assert!(slot
            .load_and_install(b"not a cache", &SharedResources::default())
            .is_err());
        assert!(slot.blocks("https://ads.example/a.js", "https://site.test/", "script"));

        assert!(parse_resources("{broken").is_err());
        assert!(slot.is_ready());
        assert!(slot.blocks("https://ads.example/a.js", "https://site.test/", "script"));
    }

    #[test]
    fn concurrent_checks_during_atomic_swaps() {
        let resources = SharedResources::default();
        let slot_a = EngineSlot::new();
        let bytes_a = slot_a
            .compile_and_install([list("||ads-a.test^\n")], &resources)
            .unwrap();
        let slot_b = EngineSlot::new();
        let bytes_b = slot_b
            .compile_and_install([list("||ads-b.test^\n")], &resources)
            .unwrap();

        let slot = Arc::new(EngineSlot::new());
        slot.load_and_install(&bytes_a, &resources).unwrap();
        let stop = Arc::new(AtomicBool::new(false));
        let mut handles = Vec::new();
        for _ in 0..4 {
            let slot = Arc::clone(&slot);
            let stop = Arc::clone(&stop);
            handles.push(thread::spawn(move || {
                let mut checks = 0usize;
                let mut hits = 0usize;
                while !stop.load(Ordering::Relaxed) {
                    if slot.blocks("https://ads-a.test/x.js", "https://page.test/", "script") {
                        hits += 1;
                    }
                    if slot.blocks("https://ads-b.test/x.js", "https://page.test/", "script") {
                        hits += 1;
                    }
                    checks += 1;
                }
                (checks, hits)
            }));
        }
        for i in 0..40 {
            if i % 2 == 0 {
                slot.load_and_install(&bytes_b, &resources).unwrap();
            } else {
                slot.load_and_install(&bytes_a, &resources).unwrap();
            }
        }
        stop.store(true, Ordering::Relaxed);
        let mut total_checks = 0usize;
        let mut total_hits = 0usize;
        for handle in handles {
            let (checks, hits) = handle.join().unwrap();
            total_checks += checks;
            total_hits += hits;
        }
        assert!(total_checks > 0);
        assert!(total_hits > 0);
    }

    #[test]
    fn bundled_resources_parse() {
        let resources_json = fs::read_to_string(asset_path("resources.json"))
            .expect("bundled resources.json must exist");
        let resources = parse_resources(&resources_json).expect("bundled resources must parse");
        for name in ["noop.js", "set-constant.js", "1x1.gif"] {
            assert!(resources.get_resource(name).is_some(), "{name}");
        }
    }

    #[cfg(target_os = "linux")]
    fn current_rss_kb() -> Option<u64> {
        let status = fs::read_to_string("/proc/self/status").ok()?;
        for line in status.lines() {
            if let Some(rest) = line.strip_prefix("VmRSS:") {
                return rest.split_whitespace().next()?.parse().ok();
            }
        }
        None
    }

    fn percentile(values: &[u128], fraction: f64) -> u128 {
        if values.is_empty() {
            return 0;
        }
        let index = ((values.len() - 1) as f64 * fraction).round() as usize;
        values[index]
    }

    #[test]
    fn bundled_default_lists_benchmark() {
        let catalog_text =
            fs::read_to_string(asset_path("catalog.json")).expect("catalog.json must exist");
        let catalog: serde_json::Value = serde_json::from_str(&catalog_text).unwrap();
        let lists = catalog["lists"].as_array().expect("lists array");
        let mut texts = Vec::new();
        for entry in lists {
            let asset = entry["asset"].as_str().expect("asset path");
            let path = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
                .join("../app/src/main/assets")
                .join(asset);
            let text = fs::read_to_string(&path)
                .unwrap_or_else(|err| panic!("read {}: {err}", path.display()));
            texts.push(ListSource {
                text,
                trusted: entry["trusted"].as_bool().unwrap_or(false),
            });
        }
        assert!(texts.len() >= 20);
        let resources_json = fs::read_to_string(asset_path("resources.json")).unwrap();
        let resources = parse_resources(&resources_json).unwrap();

        let rss_before = current_rss_kb();

        let compile_start = Instant::now();
        let slot = EngineSlot::new();
        let cache = slot.compile_and_install(texts, &resources).unwrap();
        let compile_ms = compile_start.elapsed().as_secs_f64() * 1000.0;

        let rss_after_compile = current_rss_kb();
        let cache_mib = cache.len() as f64 / (1024.0 * 1024.0);

        let mut load_ms = Vec::new();
        for _ in 0..3 {
            let start = Instant::now();
            let loaded = EngineSlot::new();
            loaded.load_and_install(&cache, &resources).unwrap();
            load_ms.push(start.elapsed().as_secs_f64() * 1000.0);
            assert!(loaded.is_ready());
        }
        let rss_after_load = current_rss_kb();

        let cold = EngineSlot::new();
        cold.load_and_install(&cache, &resources).unwrap();

        let requests = [
            (
                "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
                "https://example.com/",
                "script",
            ),
            (
                "https://www.google-analytics.com/analytics.js",
                "https://example.com/",
                "script",
            ),
            (
                "https://example.com/assets/app.js",
                "https://example.com/",
                "script",
            ),
            (
                "https://news.example.org/image/photo.jpg",
                "https://news.example.org/",
                "image",
            ),
            (
                "https://cdn.example.net/styles/site.css",
                "https://cdn.example.net/",
                "stylesheet",
            ),
        ];
        // Warm up the regex cache and allocator.
        for _ in 0..20 {
            for (url, source, request_type) in requests {
                let _ = cold.blocks(url, source, request_type);
            }
        }
        let mut latencies_ns = Vec::with_capacity(2500);
        for _ in 0..500 {
            for (url, source, request_type) in requests {
                let start = Instant::now();
                let _ = cold.blocks(url, source, request_type);
                latencies_ns.push(start.elapsed().as_nanos());
            }
        }
        latencies_ns.sort_unstable();
        let p50_us = percentile(&latencies_ns, 0.50) as f64 / 1000.0;
        let p95_us = percentile(&latencies_ns, 0.95) as f64 / 1000.0;
        let p99_us = percentile(&latencies_ns, 0.99) as f64 / 1000.0;

        let cosmetic_start = Instant::now();
        let cosmetic = cold.document_resources("https://example.com/", "");
        let cosmetic_ms = cosmetic_start.elapsed().as_secs_f64() * 1000.0;
        let _ = cosmetic;

        let rss_delta_compile = rss_after_compile
            .zip(rss_before)
            .map(|(after, before)| after.saturating_sub(before))
            .unwrap_or(0);
        let rss_delta_load = rss_after_load
            .zip(rss_before)
            .map(|(after, before)| after.saturating_sub(before))
            .unwrap_or(0);

        println!(
            "POV_ADBLOCK_BENCHMARK lists={} compile_ms={:.1} cache_mib={:.2} load_ms={:?} rss_before_kb={:?} rss_after_compile_kb={:?} rss_after_load_kb={:?} rss_delta_compile_kb={} rss_delta_load_kb={} match_p50_us={:.2} match_p95_us={:.2} match_p99_us={:.2} cosmetic_ms={:.3}",
            lists.len(),
            compile_ms,
            cache_mib,
            load_ms
                .iter()
                .map(|v| format!("{v:.1}"))
                .collect::<Vec<_>>(),
            rss_before,
            rss_after_compile,
            rss_after_load,
            rss_delta_compile,
            rss_delta_load,
            p50_us,
            p95_us,
            p99_us,
            cosmetic_ms,
        );

        // Debug builds do not represent on-device release latency; keep a
        // generous guard there and enforce the release budget when optimized.
        let max_p95_us = if cfg!(debug_assertions) {
            50_000.0
        } else {
            10_000.0
        };
        assert!(
            p95_us < max_p95_us,
            "p95 matching latency too high: {p95_us}us"
        );
        assert!(
            cosmetic_ms < 1000.0,
            "cosmetic lookup too slow: {cosmetic_ms}ms"
        );
    }
}
