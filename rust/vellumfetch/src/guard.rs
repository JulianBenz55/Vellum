// SPDX-License-Identifier: AGPL-3.0-or-later
//! Only public http(s) addresses may be imported.

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};

use reqwest::Url;

pub fn allowed(url: &str) -> bool {
    // `Url` normalizes hex, octal and decimal IPv4 spellings before we look at the host.
    let Ok(url) = Url::parse(url) else { return false };
    if !matches!(url.scheme(), "http" | "https") {
        return false;
    }
    url.host_str().is_some_and(|host| !blocked_host(host))
}

fn blocked_host(host: &str) -> bool {
    let h = host
        .trim_matches(|c| c == '[' || c == ']')
        .trim_end_matches('.')
        .to_ascii_lowercase();
    if let Ok(ip) = h.parse::<IpAddr>() {
        return match ip {
            IpAddr::V4(v4) => blocked_v4(v4),
            IpAddr::V6(v6) => blocked_v6(v6),
        };
    }
    h.is_empty()
        || !h.contains('.')
        || [".localhost", ".local", ".internal", ".lan"]
            .iter()
            .any(|end| h.ends_with(end))
}

fn blocked_v4(ip: Ipv4Addr) -> bool {
    let [a, b, c, _] = ip.octets();
    matches!(a, 0 | 10 | 127)
        || a >= 224
        || (a == 169 && b == 254)
        || (a == 172 && (16..=31).contains(&b))
        || (a == 192 && b == 168)
        || (a == 192 && b == 0 && c == 0)
        || (a == 100 && (64..=127).contains(&b))
        || (a == 198 && (b == 18 || b == 19))
}

fn blocked_v6(ip: Ipv6Addr) -> bool {
    if ip.is_loopback() || ip.is_unspecified() || ip.is_multicast() {
        return true;
    }
    let s = ip.segments();
    // unique-local, link-local, site-local
    if (s[0] & 0xfe00) == 0xfc00 || (s[0] & 0xffc0) == 0xfe80 || (s[0] & 0xffc0) == 0xfec0 {
        return true;
    }
    // IPv4 inside IPv6 (::a.b.c.d and ::ffff:a.b.c.d)
    if s[..5].iter().all(|&x| x == 0) && (s[5] == 0 || s[5] == 0xffff) {
        let [a, b] = s[6].to_be_bytes();
        let [c, d] = s[7].to_be_bytes();
        return blocked_v4(Ipv4Addr::new(a, b, c, d));
    }
    false
}

#[cfg(test)]
mod tests {
    use super::allowed;

    #[test]
    fn public_addresses_pass() {
        for url in ["https://example.com/a", "http://93.184.216.34/", "https://[2606:4700::1111]/"] {
            assert!(allowed(url), "{url}");
        }
    }

    #[test]
    fn private_and_odd_addresses_are_blocked() {
        for url in [
            "ftp://example.com/",
            "http://localhost/",
            "http://intranet/",
            "http://router.lan./",
            "http://127.0.0.1/",
            "http://2130706433/",
            "http://0x7f.1/",
            "http://192.168.1.1/",
            "http://100.100.1.1/",
            "http://[::1]/",
            "http://[fd00::1]/",
            "http://[::ffff:10.0.0.1]/",
        ] {
            assert!(!allowed(url), "{url}");
        }
    }
}
