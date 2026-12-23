use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jboolean, jbyteArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::sync::atomic::{AtomicBool, Ordering};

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

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeCompileAdblock<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    lists: JString<'local>,
) -> jbyteArray {
    let Some(lists_text) = read_jstring(&mut env, &lists) else {
        return std::ptr::null_mut();
    };
    let resources = cached_resources();
    match crate::adblock::global_slot().compile_and_install([lists_text], &resources) {
        Ok(serialized) => match env.byte_array_from_slice(&serialized) {
            Ok(array) => array.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeLoadAdblock<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    cache: JByteArray<'local>,
) -> jboolean {
    let cache_bytes = match env.convert_byte_array(&cache) {
        Ok(bytes) => bytes,
        Err(_) => return JNI_FALSE,
    };
    let resources = cached_resources();
    match crate::adblock::global_slot().load_and_install(&cache_bytes, &resources) {
        Ok(()) => JNI_TRUE,
        Err(_) => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeCheckNetwork<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    source_url: JString<'local>,
    request_type: JString<'local>,
    method: JString<'local>,
) -> jboolean {
    let (Some(url), Some(source_url), Some(request_type), Some(method)) = (
        read_jstring(&mut env, &url),
        read_jstring(&mut env, &source_url),
        read_jstring(&mut env, &request_type),
        read_jstring(&mut env, &method),
    ) else {
        return JNI_FALSE;
    };
    if crate::adblock::global_slot().check_request(&url, &source_url, &request_type, &method) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeCosmeticScript<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let Some(url) = read_jstring(&mut env, &url) else {
        return std::ptr::null_mut();
    };
    let script = crate::adblock::global_slot().cosmetic_script(&url);
    match env.new_string(script) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pov_browser_core_PovCore_nativeAdblockReady<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jboolean {
    if crate::adblock::global_slot().is_ready() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}
