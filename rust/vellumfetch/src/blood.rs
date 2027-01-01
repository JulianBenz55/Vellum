// SPDX-License-Identifier: AGPL-3.0-or-later
//! Loads the Blood library (blood/vfblood). It is optional: without it the Kotlin code is used.

use std::sync::OnceLock;

use libloading::Library;

type ChapterInfo = unsafe extern "C" fn(*const u8, usize) -> u64;
type CleanText = unsafe extern "C" fn(*const u8, usize, *mut u8, usize) -> u64;

/// Set in every real answer; a trap inside Blood returns 0.
const VALID: u64 = 1 << 34;

fn library() -> Option<&'static Library> {
    static LIBRARY: OnceLock<Option<Library>> = OnceLock::new();
    LIBRARY
        .get_or_init(|| {
            let path = std::env::var("VF_BLOOD_LIB").unwrap_or_else(|_| "libvfblood.so".into());
            // SAFETY: our own library; loading it runs no code of ours.
            unsafe { Library::new(path) }.ok()
        })
        .as_ref()
}

/// Bit 32: chapter title, bit 33: has a number, bits 0..32: the number.
pub fn chapter_info(title: &str) -> Option<u64> {
    // SAFETY: the signature matches `vf_chapter_info`.
    let info = unsafe {
        let f = library()?.get::<ChapterInfo>(b"vf_chapter_info\0").ok()?;
        f(title.as_ptr(), title.len())
    };
    (info & VALID != 0).then_some(info & !VALID)
}

pub fn clean_text(input: &[u8]) -> Option<Vec<u8>> {
    let mut out = vec![0u8; input.len()];
    // SAFETY: the signature matches `vf_clean_text`; both buffers live for the whole call.
    let result = unsafe {
        let f = library()?.get::<CleanText>(b"vf_clean_text\0").ok()?;
        f(input.as_ptr(), input.len(), out.as_mut_ptr(), out.len())
    };
    // length + 1, so that 0 stays free for "failed"
    let length = usize::try_from(result.checked_sub(1)?).ok()?;
    (length <= out.len()).then(|| {
        out.truncate(length);
        out
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const CHAPTER: u64 = 1 << 32;
    const NUMBER: u64 = 1 << 33;

    // Runs in .github/workflows/blood.yml, which sets VF_BLOOD_LIB.
    #[test]
    fn rust_calls_blood() {
        if std::env::var("VF_BLOOD_LIB").is_err() {
            return;
        }
        let input = "a\u{200B}b\u{FEFF}c";
        assert_eq!(clean_text(input.as_bytes()).unwrap(), b"abc");
        for (title, number) in [
            ("Chapter 12: Home", 12),
            ("ch. 7", 7),
            ("EPISODE 3", 3),
            ("15. The End", 15),
            ("第一百零一章", 101),
            ("第１２話", 12),
            ("第一卷 第六章", 6),
        ] {
            assert_eq!(chapter_info(title).unwrap(), CHAPTER | NUMBER | number, "{title}");
        }
        assert_eq!(chapter_info("Prologue").unwrap(), 0);
        assert_eq!(chapter_info("Search 5").unwrap(), 0);
    }
}
