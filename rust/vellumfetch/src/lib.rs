// SPDX-License-Identifier: AGPL-3.0-or-later
//! Web-novel downloads (redirects, cookies, URL check) and the bridge from the app to Blood.

mod blood;
mod fetch;
mod guard;
mod progress;

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::time::Duration;

use jni::objects::{JByteArray, JClass, JObject, JObjectArray, JString, JValue};
use jni::sys::{jboolean, jbyteArray, jint, jlong};
use jni::JNIEnv;

/// `CookieBridge.kt`, seen from Rust.
struct JavaCookies<'a, 'local> {
    env: JNIEnv<'local>,
    bridge: &'a JObject<'local>,
}

impl fetch::Cookies for JavaCookies<'_, '_> {
    fn get(&mut self, url: &str) -> Option<String> {
        let result = (|| -> jni::errors::Result<Option<String>> {
            let url = self.env.new_string(url)?;
            let value = self
                .env
                .call_method(self.bridge, "get", "(Ljava/lang/String;)Ljava/lang/String;", &[JValue::Object(&url)])?
                .l()?;
            if value.is_null() {
                return Ok(None);
            }
            let value = JString::from(value);
            let text: String = self.env.get_string(&value)?.into();
            Ok(Some(text))
        })();
        result.unwrap_or_else(|_| {
            let _ = self.env.exception_clear();
            None
        })
    }

    fn set(&mut self, url: &str, cookie: &str) {
        let result = (|| -> jni::errors::Result<()> {
            let url = self.env.new_string(url)?;
            let cookie = self.env.new_string(cookie)?;
            self.env.call_method(
                self.bridge,
                "set",
                "(Ljava/lang/String;Ljava/lang/String;)V",
                &[JValue::Object(&url), JValue::Object(&cookie)],
            )?;
            Ok(())
        })();
        if result.is_err() {
            let _ = self.env.exception_clear();
        }
    }
}

fn to_java(env: &mut JNIEnv, bytes: &[u8]) -> jbyteArray {
    env.byte_array_from_slice(bytes)
        .map(|array| array.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_aryan_reader_webimport_NativeFetch_nativeFetch<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    url: JString<'local>,
    headers: JObjectArray<'local>,
    max_bytes: jlong,
    timeout_ms: jint,
    guarded: jboolean,
    cookies: JObject<'local>,
) -> jbyteArray {
    let result = (|| -> jni::errors::Result<Vec<u8>> {
        let url: String = env.get_string(&url)?.into();
        let pairs = to_strings(&mut env, &headers)?;
        let request = fetch::Request {
            url: &url,
            headers: &pairs,
            max_bytes: max_bytes.max(0) as u64,
            timeout: Duration::from_millis(timeout_ms.max(1) as u64),
            guarded: guarded != 0,
        };
        // SAFETY: the clone is used only on this thread and only during this call.
        let mut jar = JavaCookies { env: unsafe { env.unsafe_clone() }, bridge: &cookies };
        let jar: Option<&mut dyn fetch::Cookies> = if cookies.is_null() { None } else { Some(&mut jar) };
        // A panic must never cross the JNI boundary.
        Ok(catch_unwind(AssertUnwindSafe(|| fetch::run(&request, jar)))
            .unwrap_or_else(|_| fetch::frame("-2\nnative panic".into(), &[])))
    })();
    let bytes = result.unwrap_or_else(|e| fetch::frame(format!("-2\n{e}"), &[]));
    to_java(&mut env, &bytes)
}

#[no_mangle]
pub extern "system" fn Java_com_aryan_reader_webimport_NativeFetch_nativeAllowed<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    url: JString<'local>,
) -> jboolean {
    let url: Option<String> = env.get_string(&url).ok().map(Into::into);
    u8::from(url.is_some_and(|u| catch_unwind(|| guard::allowed(&u)).unwrap_or(false)))
}

fn to_strings(env: &mut JNIEnv, array: &JObjectArray) -> jni::errors::Result<Vec<String>> {
    let mut strings = Vec::new();
    for i in 0..env.get_array_length(array)? {
        let item = JString::from(env.get_object_array_element(array, i)?);
        let text: String = env.get_string(&item)?.into();
        env.delete_local_ref(item)?;
        strings.push(text);
    }
    Ok(strings)
}

/// Index of the last loaded chapter, -1: not found. `last_position` -1: do not guess by position.
#[no_mangle]
pub extern "system" fn Java_com_aryan_reader_webimport_NativeFetch_nativeLastLoaded<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    urls: JObjectArray<'local>,
    titles: JObjectArray<'local>,
    last_url: JString<'local>,
    last_title: JString<'local>,
    last_position: jint,
) -> jint {
    let result = (|| -> jni::errors::Result<Option<usize>> {
        let urls = to_strings(&mut env, &urls)?;
        let titles = to_strings(&mut env, &titles)?;
        let last_url: String = env.get_string(&last_url)?.into();
        let last_title: String = env.get_string(&last_title)?.into();
        let position = usize::try_from(last_position).ok();
        Ok(progress::last_loaded(&urls, &titles, &last_url, &last_title, position))
    })();
    result.ok().flatten().map_or(-1, |index| index as jint)
}

/// -1: Blood is not available.
#[no_mangle]
pub extern "system" fn Java_com_aryan_reader_webimport_NativeFetch_nativeChapterInfo<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    title: JString<'local>,
) -> jlong {
    let title: Option<String> = env.get_string(&title).ok().map(Into::into);
    title
        .and_then(|t| catch_unwind(|| blood::chapter_info(&t)).ok().flatten())
        .map_or(-1, |info| info as jlong)
}

/// null: Blood is not available.
#[no_mangle]
pub extern "system" fn Java_com_aryan_reader_webimport_NativeFetch_nativeCleanText<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    text: JByteArray<'local>,
) -> jbyteArray {
    let cleaned = env
        .convert_byte_array(&text)
        .ok()
        .and_then(|bytes| catch_unwind(|| blood::clean_text(&bytes)).ok().flatten());
    match cleaned {
        Some(bytes) => to_java(&mut env, &bytes),
        None => std::ptr::null_mut(),
    }
}
