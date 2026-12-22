use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;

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
