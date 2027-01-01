// SPDX-License-Identifier: AGPL-3.0-or-later
//! Proves that Rust can call the Blood library. Test only: the app does not use it yet.

type CleanText = unsafe extern "C" fn(*const u8, usize, *mut u8, usize) -> u64;

#[test]
fn rust_calls_blood() {
    // Set by .github/workflows/blood.yml; without it there is no library to load.
    let Ok(path) = std::env::var("VF_BLOOD_LIB") else {
        return;
    };
    let input = "Kapitel\u{00A0}1\u{200B}: Über\u{FEFF}all";
    let mut out = vec![0u8; input.len()];
    // SAFETY: the signature matches `vf_clean_text`; both buffers live for the whole call.
    let n = unsafe {
        let library = libloading::Library::new(path).expect("load Blood library");
        let clean: libloading::Symbol<CleanText> =
            library.get(b"vf_clean_text\0").expect("find vf_clean_text");
        clean(input.as_ptr(), input.len(), out.as_mut_ptr(), out.len())
    };
    out.truncate(n as usize);
    assert_eq!(String::from_utf8(out).unwrap(), "Kapitel 1: Überall");
}
