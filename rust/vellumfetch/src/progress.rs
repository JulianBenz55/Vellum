// SPDX-License-Identifier: AGPL-3.0-or-later
//! Finds where the last download of a web novel ended, so the next chapters can be pre-selected.
//! Never reads numbers from chapter names.

/// The address without the differences that do not change the chapter: scheme, `www.`/`m.`,
/// fragment and trailing slash. The query stays: many sites name the chapter only there.
fn chapter_key(url: &str) -> String {
    let url = url.split('#').next().unwrap_or("");
    let url = url.split_once("://").map_or(url, |(_, rest)| rest);
    let url = url
        .strip_prefix("www.")
        .or_else(|| url.strip_prefix("m."))
        .unwrap_or(url);
    let url = url.trim_end_matches('/');
    // webnovel.com changes language prefix and title slug; only the chapter id at the end is stable.
    let host = url.split('/').next().unwrap_or("");
    if host == "webnovel.com" {
        let path = url.split('?').next().unwrap_or("");
        let id = &path[path.trim_end_matches(|c: char| c.is_ascii_digit()).len()..];
        if id.len() >= 8 {
            return format!("webnovel:{id}");
        }
    }
    url.to_string()
}

/// Index of the last loaded chapter in the current list. Tried in this order: its address, its
/// title (only if no other chapter has it), its old position (`None`: do not guess).
pub fn last_loaded(
    urls: &[String],
    titles: &[String],
    last_url: &str,
    last_title: &str,
    last_position: Option<usize>,
) -> Option<usize> {
    let key = chapter_key(last_url);
    if let Some(index) = urls.iter().rposition(|u| chapter_key(u) == key) {
        return Some(index);
    }
    if !last_title.is_empty() {
        let mut same = titles.iter().enumerate().filter(|(_, t)| *t == last_title);
        if let (Some((index, _)), None) = (same.next(), same.next()) {
            return Some(index);
        }
    }
    last_position.filter(|&p| p < urls.len())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn list(items: &[&str]) -> Vec<String> {
        items.iter().map(|s| s.to_string()).collect()
    }

    #[test]
    fn finds_by_address_without_numbers_in_names() {
        let urls = list(&[
            "https://a.com/n/start",
            "https://a.com/n/the-road",
            "https://a.com/n/home",
        ]);
        let titles = list(&["Start", "The Road", "Home"]);
        assert_eq!(
            last_loaded(&urls, &titles, "http://www.a.com/n/the-road/#top", "", None),
            Some(1)
        );
    }

    #[test]
    fn query_addresses_stay_different() {
        let urls = list(&[
            "https://a.com/read?c=1",
            "https://a.com/read?c=2",
            "https://a.com/read?c=3",
        ]);
        assert_eq!(
            last_loaded(&urls, &[], "https://a.com/read?c=2", "", None),
            Some(1)
        );
    }

    #[test]
    fn webnovel_slug_and_language_may_change() {
        let urls = list(&[
            "https://www.webnovel.com/book/x_11/new-name_123456789",
            "https://www.webnovel.com/book/x_11/b_123456790",
        ]);
        let old = "https://m.webnovel.com/de/book/11/old-name_123456789";
        assert_eq!(last_loaded(&urls, &[], old, "", None), Some(0));
    }

    #[test]
    fn falls_back_to_title_then_position() {
        let urls = list(&["u/a", "u/b", "u/c"]);
        let titles = list(&["A", "Same", "Same"]);
        assert_eq!(last_loaded(&urls, &titles, "gone", "A", Some(2)), Some(0));
        assert_eq!(
            last_loaded(&urls, &titles, "gone", "Same", Some(2)),
            Some(2)
        );
        assert_eq!(last_loaded(&urls, &titles, "gone", "x", None), None);
        assert_eq!(last_loaded(&urls, &titles, "gone", "x", Some(9)), None);
    }
}
