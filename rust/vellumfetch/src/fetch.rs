// SPDX-License-Identifier: AGPL-3.0-or-later
//! GET with redirects, size limit, cookies and URL check. See `NativeFetch.kt` for the wire format.

use std::io::Read;
use std::sync::OnceLock;
use std::time::Duration;

use reqwest::blocking::{Client, Response};
use reqwest::header::{HeaderMap, HeaderName, HeaderValue, COOKIE, LOCATION, REFERER, RETRY_AFTER, SET_COOKIE};
use reqwest::Url;

use crate::guard;

const MAX_REDIRECTS: usize = 10;

/// The cookie session of the in-app browser.
pub trait Cookies {
    fn get(&mut self, url: &str) -> Option<String>;
    fn set(&mut self, url: &str, cookie: &str);
}

pub struct Request<'a> {
    pub url: &'a str,
    /// Flat list: name, value, name, value …
    pub headers: &'a [String],
    pub max_bytes: u64,
    pub timeout: Duration,
    /// Refuse private and non-http(s) addresses, on every hop.
    pub guarded: bool,
}

/// [u32 BE head length][head lines][body]. Head line 1: status, -1 timeout, -2 error, -3 blocked.
pub fn frame(head: String, body: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(4 + head.len() + body.len());
    out.extend_from_slice(&(head.len() as u32).to_be_bytes());
    out.extend_from_slice(head.as_bytes());
    out.extend_from_slice(body);
    out
}

fn failure(message: impl std::fmt::Display) -> Vec<u8> {
    frame(format!("-2\n{message}"), &[])
}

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

fn header_map(pairs: &[String]) -> HeaderMap {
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
    headers
}

fn send(client: &Client, url: &Url, headers: &HeaderMap, timeout: Duration) -> Result<Response, reqwest::Error> {
    let mut attempt = 0;
    loop {
        let response = client.get(url.clone()).headers(headers.clone()).timeout(timeout).send()?;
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

fn same_origin(a: &Url, b: &Url) -> bool {
    a.scheme() == b.scheme() && a.host_str() == b.host_str() && a.port_or_known_default() == b.port_or_known_default()
}

pub fn run(request: &Request, mut cookies: Option<&mut dyn Cookies>) -> Vec<u8> {
    let client = match client() {
        Ok(c) => c,
        Err(e) => return failure(e),
    };
    let mut current = match Url::parse(request.url) {
        Ok(u) => u,
        Err(e) => return failure(e),
    };
    let mut headers = header_map(request.headers);
    for _ in 0..=MAX_REDIRECTS {
        if request.guarded && !guard::allowed(current.as_str()) {
            return frame("-3".into(), &[]);
        }
        let mut hop = headers.clone();
        if let Some(jar) = cookies.as_mut() {
            if let Some(value) = jar.get(current.as_str()).and_then(|c| HeaderValue::from_str(&c).ok()) {
                hop.insert(COOKIE, value);
            }
        }
        let response = match send(client, &current, &hop, request.timeout) {
            Ok(r) => r,
            Err(e) if e.is_timeout() => return frame("-1".into(), &[]),
            Err(e) => return failure(e),
        };
        if let Some(jar) = cookies.as_mut() {
            for value in response.headers().get_all(SET_COOKIE) {
                jar.set(current.as_str(), &String::from_utf8_lossy(value.as_bytes()));
            }
        }
        let status = response.status();
        if status.is_redirection() {
            let Some(location) = response.headers().get(LOCATION) else {
                return failure("Redirect without target");
            };
            let next = match current.join(&String::from_utf8_lossy(location.as_bytes())) {
                Ok(u) => u,
                Err(e) => return failure(e),
            };
            if current.scheme() == "https" && next.scheme() != "https" {
                return failure("Insecure redirect");
            }
            // A cross-origin hop must not learn which page led to it.
            if !same_origin(&current, &next) {
                headers.remove(REFERER);
            }
            current = next;
            continue;
        }
        let mut head = status.as_u16().to_string();
        if let Some(value) = response.headers().get("content-type") {
            head.push_str(&format!("\ncontent-type\t{}", String::from_utf8_lossy(value.as_bytes())));
        }
        head.push_str(&format!("\nurl\t{current}"));
        let mut body = Vec::new();
        if status.is_success() {
            if let Err(e) = response.take(request.max_bytes.saturating_add(1)).read_to_end(&mut body) {
                return failure(e);
            }
            if body.len() as u64 > request.max_bytes {
                return failure("File is too large");
            }
        }
        return frame(head, &body);
    }
    failure("Too many redirects")
}
