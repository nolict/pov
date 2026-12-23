//! Adblock engine integration backed by Brave's `adblock` crate.
//!
//! The engine is stored as an `Arc` snapshot behind an `RwLock`. The request
//! path only clones the `Arc` and reads from it; compiling a new engine and
//! swapping the snapshot happens on a background thread.

use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::resources::Resource;
use adblock::Engine;
use serde_json::json;
use std::sync::{Arc, OnceLock, RwLock};

pub fn parse_resources(json_text: &str) -> Result<Vec<Resource>, String> {
    serde_json::from_str(json_text).map_err(|err| format!("invalid resources: {err}"))
}

fn compile_engine_with_resources(
    list_texts: impl IntoIterator<Item = String>,
    resources: &[Resource],
) -> Engine {
    let mut filter_set = FilterSet::new(false);
    for text in list_texts {
        filter_set.add_filter_list(text, ParseOptions::default());
    }
    let mut engine = Engine::new_with_filter_set(filter_set);
    engine.use_resources(resources.to_vec());
    engine
}

fn load_engine_with_resources(cache: &[u8], resources: &[Resource]) -> Result<Engine, String> {
    let mut engine = Engine::default();
    engine
        .deserialize(cache)
        .map_err(|err| format!("invalid cache: {err}"))?;
    engine.use_resources(resources.to_vec());
    Ok(engine)
}

pub fn build_cosmetic_script(engine: &Engine, url: &str) -> String {
    let resources = engine.url_cosmetic_resources(url);
    let mut selectors: Vec<&str> = resources
        .hide_selectors
        .iter()
        .map(String::as_str)
        .collect();
    selectors.sort_unstable();
    let mut css = String::new();
    for selector in selectors {
        css.push_str(selector);
        css.push_str(" { display: none !important; }\n");
    }
    let scriptlet = resources.injected_script;
    if css.is_empty() && scriptlet.trim().is_empty() {
        return String::new();
    }

    let mut script = String::new();
    script.push_str("(function(){\n");
    if !css.is_empty() {
        let css_js = serde_json::to_string(&css).unwrap_or_else(|_| "\"\"".to_string());
        script.push_str("try{var css=");
        script.push_str(&css_js);
        script.push_str(";if(css){var s=document.createElement('style');s.textContent=css;var a=function(){var p=document.head||document.documentElement;if(p){if(!s.isConnected)p.appendChild(s);return true;}return false;};if(!a()){try{var mo=new MutationObserver(function(){if(a())mo.disconnect();});mo.observe(document,{childList:true,subtree:true});}catch(e){}document.addEventListener('DOMContentLoaded',function(){a();},{once:true});}}}catch(e){}\n");
    }
    if !scriptlet.trim().is_empty() {
        script.push_str(&scriptlet);
        script.push('\n');
    }
    script.push_str("})();\n");
    script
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
        list_texts: impl IntoIterator<Item = String>,
        resources: &[Resource],
    ) -> Result<Vec<u8>, String> {
        let engine = compile_engine_with_resources(list_texts, resources);
        let serialized = engine.serialize();
        self.replace(engine);
        Ok(serialized)
    }

    /// Deserializes an engine cache and swaps it in only when deserialization
    /// succeeds. On failure the previous snapshot stays active.
    pub fn load_and_install(&self, cache: &[u8], resources: &[Resource]) -> Result<(), String> {
        let engine = load_engine_with_resources(cache, resources)?;
        self.replace(engine);
        Ok(())
    }

    pub fn check_request(
        &self,
        url: &str,
        source_url: &str,
        request_type: &str,
        method: &str,
    ) -> bool {
        let Some(engine) = self.read_snapshot() else {
            return false;
        };
        match Request::new(url, source_url, request_type, method) {
            Ok(request) => engine.check_network_request(&request).should_block(),
            Err(_) => false,
        }
    }

    pub fn cosmetic_script(&self, url: &str) -> String {
        let Some(engine) = self.read_snapshot() else {
            return String::new();
        };
        build_cosmetic_script(&engine, url)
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

    fn assert_send_sync<T: Send + Sync>() {}

    #[test]
    fn engine_is_send_and_sync() {
        assert_send_sync::<Engine>();
        assert_send_sync::<EngineSlot>();
    }

    #[test]
    fn network_filtering_respects_rules_types_and_exceptions() {
        let slot = EngineSlot::new();
        let list = "\
||ads.example^
||tracker.example^$third-party
||cdn.example/ads/*$script
@@||ads.example/allowed.js$script
";
        slot.compile_and_install([list.to_string()], &[]).unwrap();

        assert!(slot.check_request(
            "https://ads.example/banner.js",
            "https://news.test/",
            "script",
            "GET"
        ));
        assert!(!slot.check_request(
            "https://ads.example/allowed.js",
            "https://news.test/",
            "script",
            "GET"
        ));
        assert!(slot.check_request(
            "https://tracker.example/pixel.gif",
            "https://news.test/",
            "image",
            "GET"
        ));
        assert!(!slot.check_request(
            "https://tracker.example/pixel.gif",
            "https://tracker.example/",
            "image",
            "GET"
        ));
        assert!(slot.check_request(
            "https://cdn.example/ads/loader.js",
            "https://news.test/",
            "script",
            "GET"
        ));
        assert!(!slot.check_request(
            "https://cdn.example/ads/loader.css",
            "https://news.test/",
            "stylesheet",
            "GET"
        ));
        assert!(!slot.check_request(
            "https://clean.example/hello.js",
            "https://news.test/",
            "script",
            "GET"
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
        let list = "\
example.com##.ad-slot
example.com##.sponsored-box
example.com##+js(set-constant, adsEnabled, false)
other.test##.other-ad
";
        slot.compile_and_install([list.to_string()], &resources)
            .unwrap();

        let script = slot.cosmetic_script("https://example.com/article");
        assert!(script.contains(".ad-slot { display: none !important; }"));
        assert!(script.contains(".sponsored-box { display: none !important; }"));
        assert!(!script.contains(".other-ad"));
        assert!(script.contains(scriptlet_js));
        assert!(script.contains("setConstant(\"adsEnabled\", \"false\")"));

        let other = slot.cosmetic_script("https://other.test/page");
        assert!(other.contains(".other-ad"));
        assert!(!other.contains(".ad-slot"));

        let empty = slot.cosmetic_script("https://clean.test/page");
        assert!(empty.is_empty());
    }

    #[test]
    fn serialized_cache_reloads_rules_and_resources() {
        let slot = EngineSlot::new();
        let bytes = slot
            .compile_and_install(["||ads.example^\n".to_string()], &[])
            .unwrap();
        assert!(!bytes.is_empty());

        let reloaded = EngineSlot::new();
        reloaded.load_and_install(&bytes, &[]).unwrap();
        assert!(reloaded.is_ready());
        assert!(reloaded.check_request(
            "https://ads.example/x.js",
            "https://site.test/",
            "script",
            "GET"
        ));

        // Cosmetic rules survive cache load, and resources are reattached.
        let content =
            "ZnVuY3Rpb24gc2V0Q29uc3RhbnQobmFtZSwgdmFsdWUpIHsgd2luZG93W25hbWVdID0gdmFsdWU7IH0=";
        let resources_json = format!(
            r#"[{{"name":"set-constant.js","aliases":[],"kind":{{"mime":"application/javascript"}},"content":"{content}"}}]"#
        );
        let resources = parse_resources(&resources_json).unwrap();
        let bytes = slot
            .compile_and_install(
                ["example.com##.ad\n example.com##+js(set-constant, x, 1)\n".to_string()],
                &resources,
            )
            .unwrap();
        let reloaded = EngineSlot::new();
        reloaded.load_and_install(&bytes, &resources).unwrap();
        let script = reloaded.cosmetic_script("https://example.com/");
        assert!(script.contains(".ad"));
        assert!(script.contains("setConstant"));
    }

    #[test]
    fn failed_load_or_compile_keeps_previous_engine() {
        let slot = EngineSlot::new();
        slot.compile_and_install(["||ads.example^\n".to_string()], &[])
            .unwrap();
        assert!(slot.check_request(
            "https://ads.example/a.js",
            "https://site.test/",
            "script",
            "GET"
        ));

        assert!(slot.load_and_install(b"not a cache", &[]).is_err());
        assert!(slot.check_request(
            "https://ads.example/a.js",
            "https://site.test/",
            "script",
            "GET"
        ));

        assert!(parse_resources("{broken").is_err());
        assert!(slot.is_ready());
        assert!(slot.check_request(
            "https://ads.example/a.js",
            "https://site.test/",
            "script",
            "GET"
        ));
    }

    #[test]
    fn concurrent_checks_during_atomic_swaps() {
        let resources = Vec::new();
        let slot_a = EngineSlot::new();
        let bytes_a = slot_a
            .compile_and_install(["||ads-a.test^\n".to_string()], &resources)
            .unwrap();
        let slot_b = EngineSlot::new();
        let bytes_b = slot_b
            .compile_and_install(["||ads-b.test^\n".to_string()], &resources)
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
                    if slot.check_request(
                        "https://ads-a.test/x.js",
                        "https://page.test/",
                        "script",
                        "GET",
                    ) {
                        hits += 1;
                    }
                    if slot.check_request(
                        "https://ads-b.test/x.js",
                        "https://page.test/",
                        "script",
                        "GET",
                    ) {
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
        assert!(resources.len() > 100);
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
            if entry["defaultEnabled"].as_bool().unwrap_or(false) {
                let asset = entry["asset"].as_str().expect("asset path");
                let path = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
                    .join("../app/src/main/assets")
                    .join(asset);
                let text = fs::read_to_string(&path)
                    .unwrap_or_else(|err| panic!("read {}: {err}", path.display()));
                texts.push(text);
            }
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
                let _ = cold.check_request(url, source, request_type, "GET");
            }
        }
        let mut latencies_ns = Vec::with_capacity(2500);
        for _ in 0..500 {
            for (url, source, request_type) in requests {
                let start = Instant::now();
                let _ = cold.check_request(url, source, request_type, "GET");
                latencies_ns.push(start.elapsed().as_nanos());
            }
        }
        latencies_ns.sort_unstable();
        let p50_us = percentile(&latencies_ns, 0.50) as f64 / 1000.0;
        let p95_us = percentile(&latencies_ns, 0.95) as f64 / 1000.0;
        let p99_us = percentile(&latencies_ns, 0.99) as f64 / 1000.0;

        let cosmetic_start = Instant::now();
        let cosmetic = cold.cosmetic_script("https://example.com/");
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
            lists
                .iter()
                .filter(|e| e["defaultEnabled"].as_bool().unwrap_or(false))
                .count(),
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
