//! JNI bridge between the Android app (`dev.codebench.lab.native.Core`) and the Rust core.
//!
//! The bridge is intentionally "string in / string out": it keeps the JNI surface tiny,
//! avoids a fragile struct layout across languages and makes the contract easy to test
//! on the host. All payloads are compact JSON or plain strings.
//!
//! Native library name: `libcbench_core.so` (packaged as `cbench_core` by `System.loadLibrary`).
//!
//! Exported functions (`Java_dev_codebench_lab_native_Core_*`):
//! - `nativeKernelInfo() -> String` — JSON array describing all kernels.
//! - `nativeRunKernel(kernel: i32, n: i64, warmup: i32, iters: i32) -> String` — JSON result.
//! - `nativeCatalog() -> String` — embedded catalog JSON.
//! - `nativeValidateCatalog(json: String) -> String` — validation report JSON.
//! - `nativeSummary(samples: f64[]) -> String` — statistics JSON.
//! - `nativeHostSelfTest() -> String` — runs every kernel once and returns digests (diagnostics).
//! - `nativeVersion() -> String` — core version string.

use jni::objects::{JClass, JDoubleArray, JString};
use jni::sys::{jint, jlong};
use jni::JNIEnv;

/// Core version reported to the app.
pub const CORE_VERSION: &str = env!("CARGO_PKG_VERSION");

/// JSON string escaping for the few strings we embed.
pub fn json_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 8);
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out
}

/// Builds the kernel info JSON.
pub fn kernel_info_json() -> String {
    let mut out = String::from("[");
    for (id, name) in cb_bench::KERNEL_NAMES.iter().enumerate() {
        if id > 0 {
            out.push(',');
        }
        out.push_str(&format!(
            "{{\"id\":{},\"name\":\"{}\",\"description\":\"{}\",\"unit\":\"{}\",\"defaultN\":{},\"maxN\":{}}}",
            id,
            json_escape(name),
            json_escape(cb_bench::KERNEL_DESCRIPTIONS[id]),
            json_escape(cb_bench::KERNEL_UNITS[id]),
            cb_bench::KERNEL_DEFAULT_N[id],
            cb_bench::KERNEL_MAX_N[id]
        ));
    }
    out.push(']');
    out
}

/// Runs one kernel and returns the JSON result object.
pub fn run_kernel_json(kernel: i32, n: i64, warmup: i32, iters: i32) -> String {
    if n < 0 || warmup < 0 || iters < 0 {
        return "{\"ok\":false,\"error\":\"negative argument\"}".to_string();
    }
    match cb_bench::bench(kernel, n as u64, warmup as u32, iters as u32) {
        Ok((digest, samples)) => {
            let mut s = String::from("{\"ok\":true,\"digest\":\"");
            s.push_str(&digest.to_string());
            s.push_str("\",\"samples\":[");
            for (i, v) in samples.iter().enumerate() {
                if i > 0 {
                    s.push(',');
                }
                s.push_str(&format!("{v:.3}"));
            }
            s.push_str("]}");
            s
        }
        Err(e) => format!(
            "{{\"ok\":false,\"error\":\"{}\"}}",
            json_escape(&e.to_string())
        ),
    }
}

/// Validates a catalog JSON string and returns the report as JSON.
pub fn validate_catalog_json(json: &str) -> String {
    let r = cb_catalog::validate_str(json);
    let errors: Vec<String> = r
        .errors
        .iter()
        .map(|e| format!("\"{}\"", json_escape(e)))
        .collect();
    let warnings: Vec<String> = r
        .warnings
        .iter()
        .map(|e| format!("\"{}\"", json_escape(e)))
        .collect();
    format!(
        "{{\"valid\":{},\"languages\":{},\"platforms\":{},\"graphicsApis\":{},\"kernels\":{},\"versions\":{},\"errors\":[{}],\"warnings\":[{}]}}",
        r.is_valid(),
        r.languages,
        r.platforms,
        r.graphics_apis,
        r.kernels,
        r.versions,
        errors.join(","),
        warnings.join(",")
    )
}

/// Summary of raw samples (ns) as JSON.
pub fn summary_json(samples: &[f64]) -> String {
    match cb_stats::summary(samples) {
        Some(s) => s.to_json(),
        None => "null".to_string(),
    }
}

fn read_double_array(env: &mut JNIEnv, arr: &JDoubleArray) -> Result<Vec<f64>, String> {
    let len = env
        .get_array_length(arr)
        .map_err(|e| format!("jni array length: {e}"))?;
    if len <= 0 {
        return Ok(Vec::new());
    }
    if len > 1_000_000 {
        return Err("sample array too large".to_string());
    }
    let mut buf = vec![0.0f64; len as usize];
    env.get_double_array_region(arr, 0, &mut buf)
        .map_err(|e| format!("jni array read: {e}"))?;
    Ok(buf)
}

fn jstring_to_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| format!("jni string error: {e}"))
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeKernelInfo<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jni::sys::jstring {
    let s = kernel_info_json();
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeRunKernel<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    kernel: jint,
    n: jlong,
    warmup: jint,
    iters: jint,
) -> jni::sys::jstring {
    let s = run_kernel_json(kernel, n, warmup, iters);
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeCatalog<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jni::sys::jstring {
    env.new_string(cb_catalog::CATALOG_JSON)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeValidateCatalog<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    json: JString<'local>,
) -> jni::sys::jstring {
    let out = match jstring_to_string(&mut env, &json) {
        Ok(input) => validate_catalog_json(&input),
        Err(e) => format!("{{\"valid\":false,\"errors\":[\"{}\"]}}", json_escape(&e)),
    };
    env.new_string(out)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeSummary<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    samples: JDoubleArray<'local>,
) -> jni::sys::jstring {
    let out = match read_double_array(&mut env, &samples) {
        Ok(vec) => summary_json(&vec),
        Err(e) => format!("{{\"error\":\"{}\"}}", json_escape(&e)),
    };
    env.new_string(out)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeHostSelfTest<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jni::sys::jstring {
    let mut out = String::from("{\"kernels\":{");
    for (id, name) in cb_bench::KERNEL_NAMES.iter().enumerate() {
        let small_n = match id {
            0 | 1 => 1_000,
            2 | 3 => 256,
            _ => 16,
        };
        if id > 0 {
            out.push(',');
        }
        match cb_bench::digest(id as i32, small_n) {
            Ok(d) => out.push_str(&format!("\"{name}\":\"{d}\"")),
            Err(e) => out.push_str(&format!(
                "\"{name}\":\"ERR:{}\"",
                json_escape(&e.to_string())
            )),
        }
    }
    out.push_str("}}");
    env.new_string(out)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeVersion<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jni::sys::jstring {
    let v = format!(
        "cbench-core {CORE_VERSION} (rust {})",
        rustc_version_placeholder()
    );
    env.new_string(v)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// `env!` is not available for rustc version; keep a stable placeholder replaced at build time is not
/// necessary — the app shows the crate version only. This helper exists to keep the format string.
fn rustc_version_placeholder() -> &'static str {
    "stable"
}

/// Initialises Android logging when running on device.
#[no_mangle]
pub extern "system" fn Java_dev_codebench_lab_native_Core_nativeInitLogging<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) {
    #[cfg(target_os = "android")]
    {
        let _ = android_logger::init_once(
            android_logger::Config::default()
                .with_tag("cbench-core")
                .with_max_level(log::LevelFilter::Info),
        );
        log::info!("cbench-core {} initialized", CORE_VERSION);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn kernel_info_contains_all_kernels() {
        let j = kernel_info_json();
        for name in cb_bench::KERNEL_NAMES {
            assert!(j.contains(&format!("\"{name}\"")), "missing {name}");
        }
        assert!(j.starts_with('[') && j.ends_with(']'));
    }

    #[test]
    fn run_kernel_ok_and_error() {
        let ok = run_kernel_json(0, 1000, 0, 2);
        assert!(ok.contains("\"ok\":true"));
        assert!(ok.contains("\"digest\":\""));
        let err = run_kernel_json(99, 1, 0, 1);
        assert!(err.contains("\"ok\":false"));
        let err = run_kernel_json(0, -1, 0, 1);
        assert!(err.contains("negative"));
    }

    #[test]
    fn summary_json_handles_bad_input() {
        assert_eq!(summary_json(&[]), "null");
        let j = summary_json(&[1.0, 2.0, 3.0]);
        assert!(j.contains("\"median\":2.000"));
    }

    #[test]
    fn validate_embedded_catalog() {
        let j = validate_catalog_json(cb_catalog::CATALOG_JSON);
        assert!(j.contains("\"valid\":true"), "{j}");
    }

    #[test]
    fn escape_works() {
        assert_eq!(json_escape("a\"b\\c\nd"), "a\\\"b\\\\c\\nd");
    }
}
