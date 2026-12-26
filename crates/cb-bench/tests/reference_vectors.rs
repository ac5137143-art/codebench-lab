//! Kernel limit checks and verification against tests/refdata.tsv.
//! refdata.tsv is generated independently in Python (scripts/gen_refdata.py);
//! Rust, C and Kotlin digests must all match it.

use cb_bench::{digest, validate, KERNEL_DEFAULT_N, KERNEL_MAX_N, KERNEL_NAMES, MAX_ITERS};

#[test]
fn defaults_are_valid() {
    for (k, name) in KERNEL_NAMES.iter().enumerate() {
        let n = KERNEL_DEFAULT_N[k];
        assert!(n > 0 && n <= KERNEL_MAX_N[k], "default n for {name}");
        assert!(validate(k as i32, n, 0, 1).is_ok());
    }
}

#[test]
fn every_kernel_has_a_digest_for_small_n() {
    for (k, name) in KERNEL_NAMES.iter().enumerate() {
        let d = digest(k as i32, 9).unwrap();
        assert!(
            d > 0 || k == 0,
            "kernel {name} produced zero digest for n=9"
        );
    }
}

#[test]
fn limits_are_enforced() {
    assert!(validate(0, KERNEL_MAX_N[0] + 1, 0, 1).is_err());
    assert!(validate(2, 64 * 1024 * 1024, 0, 1).is_ok());
    assert!(validate(4, 4096, 0, 1).is_ok());
    assert!(validate(4, 4097, 0, 1).is_err());
    assert!(validate(5, 20_000_000, 0, 1).is_ok());
    assert!(validate(5, 20_000_001, 0, 1).is_err());
    assert!(validate(6, 64 * 1024 * 1024, 0, 1).is_ok());
    assert!(validate(7, 50_000_000, 0, 1).is_ok());
    assert!(validate(8, 4096, 0, 1).is_ok());
    assert!(validate(8, 4097, 0, 1).is_err());
    assert!(validate(0, 1, MAX_ITERS, MAX_ITERS).is_ok());
    assert!(validate(0, 1, 0, MAX_ITERS + 1).is_err());
}

#[test]
fn digests_match_refdata_if_present() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../../tests/refdata.tsv");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!(
            "refdata.tsv not found at {}; run scripts/gen_refdata.py",
            path.display()
        );
        return;
    };
    let mut checked = 0;
    for line in text.lines() {
        if line.starts_with('#') || line.trim().is_empty() {
            continue;
        }
        let mut parts = line.split('\t');
        let name = parts.next().unwrap();
        let n: u64 = parts.next().unwrap().parse().unwrap();
        let expected: u64 = parts.next().unwrap().parse().unwrap();
        let id = KERNEL_NAMES
            .iter()
            .position(|&k| k == name)
            .unwrap_or_else(|| panic!("unknown kernel {name}"));
        let actual = digest(id as i32, n).unwrap();
        assert_eq!(actual, expected, "kernel {name} n={n}");
        checked += 1;
    }
    assert_eq!(checked, 33, "expected 33 reference vectors");
}
