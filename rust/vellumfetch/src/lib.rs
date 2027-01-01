// SPDX-License-Identifier: AGPL-3.0-or-later
//! One pooled HTTP GET hop for the web-novel importer. See `NativeFetch.kt` for the wire format:
//! [u32 BE head length][head lines][body]. Head line 1 is the status (-1 timeout, -2 error).

#[cfg(test)]
mod blood_test;

use std::io::Read;
use std::sync::OnceLock;
use std::time::Duration;

use jni::objects::{JClass, JObjectArray, JString};
use jni::sys::{jbyteArray, jint, jlong};
use jni::JNIEnv;
use reqwest::blocking::{Client, Response};
use reqwest::header::{HeaderMap, HeaderName, HeaderValue, RETRY_AFTER};

/// One client for the whole app, so chapters reuse TCP/TLS (and HTTP/2) connections.
fn client() -> Result<&'static Client, String> {
    static CLIENT: OnceLock<Result<Client, String>> = OnceLock::new();
    CLIENT
        .get_or_init(|| {
            Client::builder()
                .redirect(reqwest::redirect::Policy::none())
                .pool_max_idle_per_host(8)
                .tcp_nodelay(true)
                .build()
                .map_err(|e| e.to_string())
        })
        .as_ref()
        .map_err(Clone::clone)
}

fn frame(head: String, body: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(4 + head.len() + body.len());
    out.extend_from_slice(&(head.len() as u32).to_be_bytes());
    out.extend_from_slice(head.as_bytes());
    out.extend_from_slice(body);
    out
}

fn send(url: &str, headers: &HeaderMap, timeout: Duration) -> Result<Response, reqwest::Error> {
    let client = client().expect("checked by caller");
    let mut attempt = 0;
    loop {
        let response = client.get(url).headers(headers.clone()).timeout(timeout).send()?;
        if response.status().as_u16() != 429 || attempt == 2 {
            return Ok(response);
        }
        // Rate limited: wait as asked (at most 5 s) instead of losing the chapter.
        attempt += 1;
        let wait = response
            .headers()
            .get(RETRY_AFTER)
            .and_then(|v| v.to_str().ok())
            .and_then(|v| v.parse::<u64>().ok())
            .unwrap_or(attempt)
            .min(5);
        std::thread::sleep(Duration::from_secs(wait));
    }
}

fn get(url: &str, pairs: &[String], max_bytes: u64, timeout: Duration) -> Vec<u8> {
    if let Err(e) = client() {
        return frame(format!("-2\n{e}"), &[]);
    }
    let mut headers = HeaderMap::new();
    for pair in pairs.chunks_exact(2) {
        // reqwest sets these itself; a manual accept-encoding would disable decompression.
        if ["accept-encoding", "host", "connection", "content-length"]
            .iter()
            .any(|n| pair[0].eq_ignore_ascii_case(n))
        {
            continue;
        }
        if let (Ok(name), Ok(value)) = (
            HeaderName::from_bytes(pair[0].as_bytes()),
            HeaderValue::from_bytes(pair[1].as_bytes()),
        ) {
            headers.insert(name, value);
        }
    }
    let response = match send(url, &headers, timeout) {
        Ok(r) => r,
        Err(e) if e.is_timeout() => return frame("-1".into(), &[]),
        Err(e) => return frame(format!("-2\n{e}"), &[]),
    };
    let mut head = response.status().as_u16().to_string();
    for name in ["content-type", "location", "set-cookie"] {
        for value in response.headers().get_all(name) {
            let text = String::from_utf8_lossy(value.as_bytes());
            head.push_str(&format!("\n{name}\t{text}"));
        }
    }
    let mut body = Vec::new();
    if response.status().is_success() {
        if let Err(e) = response.take(max_bytes.saturating_add(1)).read_to_end(&mut body) {
            return frame(format!("-2\n{e}"), &[]);
        }
        if body.len() as u64 > max_bytes {
            return frame("-2\nFile is too large".into(), &[]);
        }
    }
    frame(head, &body)
}

#[no_mangle]
pub extern "system" fn Java_com_aryan_reader_webimport_NativeFetch_nativeGet<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    url: JString<'local>,
    headers: JObjectArray<'local>,
    max_bytes: jlong,
    timeout_ms: jint,
) -> jbyteArray {
    let result = (|| -> jni::errors::Result<Vec<u8>> {
        let url: String = env.get_string(&url)?.into();
        let mut pairs = Vec::new();
        for i in 0..env.get_array_length(&headers)? {
            let item = JString::from(env.get_object_array_element(&headers, i)?);
            let text: String = env.get_string(&item)?.into();
            env.delete_local_ref(item)?;
            pairs.push(text);
        }
        let timeout = Duration::from_millis(timeout_ms.max(1) as u64);
        // A panic must never cross the JNI boundary.
        Ok(std::panic::catch_unwind(|| get(&url, &pairs, max_bytes.max(0) as u64, timeout))
            .unwrap_or_else(|_| frame("-2\nnative panic".into(), &[])))
    })();
    let bytes = result.unwrap_or_else(|e| frame(format!("-2\n{e}"), &[]));
    env.byte_array_from_slice(&bytes)
        .map(|array| array.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
