use jni::objects::{JBooleanArray, JByteArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jbyteArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::sync::atomic::{AtomicBool, Ordering};

use crate::adblock::{global_slot, Decision, ListSource};
use adblock::resources::Resource;
use std::sync::{Arc, OnceLock, RwLock};

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_resolveAddress<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    input: JString<'local>,
) -> jstring {
    let resolved = match env.get_string(&input) {
        Ok(value) => crate::omnibox::resolve_address(&value.to_string_lossy()),
        Err(_) => crate::omnibox::HOME_URL.to_string(),
    };
    match env.new_string(resolved) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn resources_lock() -> &'static RwLock<Option<Arc<Vec<Resource>>>> {
    static RESOURCES: OnceLock<RwLock<Option<Arc<Vec<Resource>>>>> = OnceLock::new();
    RESOURCES.get_or_init(|| RwLock::new(None))
}

static RESOURCES_LOADED: AtomicBool = AtomicBool::new(false);

fn cached_resources() -> Vec<Resource> {
    if !RESOURCES_LOADED.load(Ordering::Acquire) {
        return Vec::new();
    }
    resources_lock()
        .read()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .as_deref()
        .cloned()
        .unwrap_or_default()
}

fn read_jstring(env: &mut JNIEnv<'_>, input: &JString<'_>) -> Option<String> {
    env.get_string(input)
        .ok()
        .map(|value| value.to_string_lossy().into_owned())
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeSetAdblockResources<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    resources: JString<'local>,
) -> jboolean {
    let Some(json_text) = read_jstring(&mut env, &resources) else {
        return JNI_FALSE;
    };
    match crate::adblock::parse_resources(&json_text) {
        Ok(parsed) => {
            *resources_lock()
                .write()
                .unwrap_or_else(|poisoned| poisoned.into_inner()) = Some(Arc::new(parsed));
            RESOURCES_LOADED.store(true, Ordering::Release);
            JNI_TRUE
        }
        Err(_) => {
            *resources_lock()
                .write()
                .unwrap_or_else(|poisoned| poisoned.into_inner()) = None;
            RESOURCES_LOADED.store(false, Ordering::Release);
            JNI_FALSE
        }
    }
}

fn to_jstring(env: &JNIEnv<'_>, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn read_lists<'local>(
    env: &mut JNIEnv<'local>,
    texts: &JObjectArray<'local>,
    trusted: &JBooleanArray<'local>,
) -> jni::errors::Result<Vec<ListSource>> {
    let count = env.get_array_length(texts)?;
    let mut flags = vec![JNI_FALSE; count as usize];
    env.get_boolean_array_region(trusted, 0, &mut flags)?;
    let mut lists = Vec::with_capacity(flags.len());
    for (index, flag) in flags.into_iter().enumerate() {
        let element = JString::from(env.get_object_array_element(texts, index as i32)?);
        let text = env.get_string(&element)?.to_string_lossy().into_owned();
        env.delete_local_ref(element)?;
        lists.push(ListSource {
            text,
            trusted: flag == JNI_TRUE,
        });
    }
    Ok(lists)
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeCompileAdblock<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    texts: JObjectArray<'local>,
    trusted: JBooleanArray<'local>,
) -> jbyteArray {
    let Ok(lists) = read_lists(&mut env, &texts, &trusted) else {
        return std::ptr::null_mut();
    };
    let resources = cached_resources();
    match global_slot().compile_and_install(lists, &resources) {
        Ok(serialized) => match env.byte_array_from_slice(&serialized) {
            Ok(array) => array.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeLoadAdblock<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    cache: JByteArray<'local>,
) -> jboolean {
    let cache_bytes = match env.convert_byte_array(&cache) {
        Ok(bytes) => bytes,
        Err(_) => return JNI_FALSE,
    };
    let resources = cached_resources();
    match global_slot().load_and_install(&cache_bytes, &resources) {
        Ok(()) => JNI_TRUE,
        Err(_) => JNI_FALSE,
    }
}

/// Returns null to allow, an empty string to block, or a `data:` URL to serve.
#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeCheckNetwork<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    source_url: JString<'local>,
    request_types: JString<'local>,
    method: JString<'local>,
) -> jstring {
    let (Some(url), Some(source_url), Some(request_types), Some(method)) = (
        read_jstring(&mut env, &url),
        read_jstring(&mut env, &source_url),
        read_jstring(&mut env, &request_types),
        read_jstring(&mut env, &method),
    ) else {
        return std::ptr::null_mut();
    };
    match global_slot().check_request(&url, &source_url, &request_types, &method) {
        Decision::Allow => std::ptr::null_mut(),
        Decision::Block => to_jstring(&env, ""),
        Decision::Redirect(data_url) => to_jstring(&env, &data_url),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeRewriteNavigation<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    source_url: JString<'local>,
) -> jstring {
    let (Some(url), Some(source_url)) = (
        read_jstring(&mut env, &url),
        read_jstring(&mut env, &source_url),
    ) else {
        return std::ptr::null_mut();
    };
    match global_slot().rewrite_navigation(&url, &source_url) {
        Some(rewritten) => to_jstring(&env, &rewritten),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeScriptlets<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = read_jstring(&mut env, &url).unwrap_or_default();
    to_jstring(&env, &global_slot().scriptlets(&url))
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeDocumentResources<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    top_url: JString<'local>,
) -> jstring {
    let url = read_jstring(&mut env, &url).unwrap_or_default();
    let top_url = read_jstring(&mut env, &top_url).unwrap_or_default();
    to_jstring(&env, &global_slot().document_resources(&url, &top_url))
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeHiddenSelectors<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    query: JString<'local>,
) -> jstring {
    let query = read_jstring(&mut env, &query).unwrap_or_default();
    to_jstring(&env, &global_slot().hidden_selectors(&query))
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeAdblockReady<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jboolean {
    if global_slot().is_ready() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}
