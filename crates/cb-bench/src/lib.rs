//! Deterministic compute kernels for CodeBench Lab.
//!
//! Every kernel is a pure function `f(kernel, n) -> u64` (digest) that runs the *same*
//! algorithm in every implementation (Rust core, C module, Kotlin/JVM on ART) so that
//! digests can be compared across engines and comparators.
//!
//! # Kernel specification (v1)
//!
//! | id | name         | work unit `n`        | digest                                             |
//! |----|--------------|----------------------|----------------------------------------------------|
//! | 0  | `int_sum`    | iterations           | LCG + rotate + XOR fold (u32)                      |
//! | 1  | `fp_poly`    | iterations           | `acc.to_bits()` of a loop-carried f64 recurrence   |
//! | 2  | `mem_copy`   | bytes                | FNV-1a over the copied buffer (u64 words, LE)      |
//! | 3  | `sort`       | elements             | FNV-1a over heapsort-sorted u32 array (LE)         |
//! | 4  | `mandelbrot` | grid side (n x n)    | sum of escape iterations (60 iter max)             |
//!
//! Floating-point kernels require IEEE-754 double with no FMA contraction
//! (`-ffp-contract=off` in C); Rust and the JVM do not contract by default.

use std::time::Instant;

/// Short id strings of all kernels, indexed by kernel id.
pub const KERNEL_NAMES: [&str; 5] = ["int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot"];
/// Human-readable kernel descriptions.
pub const KERNEL_DESCRIPTIONS: [&str; 5] = [
    "Целочисленная арифметика: LCG + rotate + XOR (u32)",
    "Плавающая точка f64: последовательная рекуррентная цепочка (mul-add)",
    "Память: копирование буфера + контрольная сумма FNV-1a (u64 слова)",
    "Сортировка: heapsort (u32), буфер генерируется xorshift32",
    "Mandelbrot f64: сетка n×n, не более 60 итераций на пиксель",
];
/// Work unit labels of all kernels.
pub const KERNEL_UNITS: [&str; 5] = ["итераций", "итераций", "байт", "элементов", "сторона сетки"];

/// Default work size per kernel used by the app and the reference generator.
pub const KERNEL_DEFAULT_N: [u64; 5] = [20_000_000, 5_000_000, 1_048_576, 200_000, 384];

/// Maximum accepted work size per kernel (guards against OOM on device).
pub const KERNEL_MAX_N: [u64; 5] = [
    2_000_000_000,
    2_000_000_000,
    64 * 1024 * 1024,
    16 * 1024 * 1024,
    4096,
];

/// Maximum accepted number of timed iterations in one call.
pub const MAX_ITERS: u32 = 10_000;

/// Mandelbrot iteration limit (fixed by kernel spec v1).
pub const MANDELBROT_MAX_ITER: u32 = 60;

/// Error returned by kernel entry points.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum KernelError {
    /// No kernel with this id.
    UnknownKernel(i32),
    /// `n` is outside `1..=KERNEL_MAX_N[kernel]`.
    SizeOutOfRange { kernel: i32, n: u64, max: u64 },
    /// `iters` or `warmup` exceeds [`MAX_ITERS`].
    TooManyIterations(u32),
}

impl std::fmt::Display for KernelError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            KernelError::UnknownKernel(id) => write!(f, "unknown kernel id {id}"),
            KernelError::SizeOutOfRange { kernel, n, max } => {
                write!(f, "kernel {kernel}: n={n} out of range (max {max})")
            }
            KernelError::TooManyIterations(v) => {
                write!(f, "iteration count {v} exceeds {MAX_ITERS}")
            }
        }
    }
}

impl std::error::Error for KernelError {}

/// Returns the kernel name for `id`, if known.
pub fn kernel_name(id: i32) -> Option<&'static str> {
    if id >= 0 && (id as usize) < KERNEL_NAMES.len() {
        Some(KERNEL_NAMES[id as usize])
    } else {
        None
    }
}

/// Validates `(kernel, n, warmup, iters)` against the kernel spec.
pub fn validate(kernel: i32, n: u64, warmup: u32, iters: u32) -> Result<(), KernelError> {
    if kernel < 0 || kernel as usize >= KERNEL_NAMES.len() {
        return Err(KernelError::UnknownKernel(kernel));
    }
    let max = KERNEL_MAX_N[kernel as usize];
    if n == 0 || n > max {
        return Err(KernelError::SizeOutOfRange { kernel, n, max });
    }
    if warmup > MAX_ITERS || iters > MAX_ITERS {
        return Err(KernelError::TooManyIterations(warmup.max(iters)));
    }
    Ok(())
}

/// Computes the digest of `kernel` for work size `n`.
pub fn digest(kernel: i32, n: u64) -> Result<u64, KernelError> {
    validate(kernel, n, 0, 0)?;
    Ok(match kernel {
        0 => int_sum(n),
        1 => fp_poly(n),
        2 => mem_copy(n),
        3 => sort(n),
        4 => mandelbrot(n),
        _ => unreachable!("validated above"),
    })
}

/// Runs `warmup` untimed calls and `iters` timed calls of `kernel`.
///
/// Returns `(digest, samples_ns)` where `samples_ns.len() == iters`.
pub fn bench(kernel: i32, n: u64, warmup: u32, iters: u32) -> Result<(u64, Vec<f64>), KernelError> {
    validate(kernel, n, warmup, iters)?;
    for _ in 0..warmup {
        digest(kernel, n)?;
    }
    let mut samples = Vec::with_capacity(iters as usize);
    let mut last: Option<u64> = None;
    for _ in 0..iters {
        let t0 = Instant::now();
        let d = digest(kernel, n)?;
        let dt = t0.elapsed().as_secs_f64() * 1e9;
        last = Some(d);
        samples.push(dt);
    }
    // With zero timed iterations the digest is computed once so callers always get a value.
    let digest_value = match last {
        Some(d) => d,
        None => digest(kernel, n)?,
    };
    Ok((digest_value, samples))
}

/// Kernel 0: LCG + rotate + XOR fold.
pub fn int_sum(n: u64) -> u64 {
    let mut x: u32 = 0x1234_5678;
    let mut acc: u32 = 0;
    for _ in 0..n {
        x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        acc ^= x.rotate_left(13);
    }
    acc as u64
}

/// Kernel 1: loop-carried f64 recurrence, digest = raw bits of the accumulator.
pub fn fp_poly(n: u64) -> u64 {
    let mut x: f64 = 0.5;
    let mut acc: f64 = 0.0;
    for _ in 0..n {
        let t = x * 1.000_000_1;
        x = t - 0.000_000_1;
        acc += x * 0.999_999_9;
    }
    acc.to_bits()
}

/// Kernel 2: copy `n` bytes, digest = FNV-1a over the destination (u64 words, LE).
pub fn mem_copy(n: u64) -> u64 {
    let n = n as usize;
    let mut src = vec![0u8; n];
    for (i, b) in src.iter_mut().enumerate() {
        *b = (i.wrapping_mul(31).wrapping_add(7)) as u8;
    }
    let mut dst = vec![0u8; n];
    dst.copy_from_slice(&src);
    fnv1a_u64_words(&dst)
}

fn fnv1a_u64_words(data: &[u8]) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    let mut chunks = data.chunks_exact(8);
    for c in &mut chunks {
        let mut w = [0u8; 8];
        w.copy_from_slice(c);
        h ^= u64::from_le_bytes(w);
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    for &b in chunks.remainder() {
        h ^= b as u64;
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h
}

/// Kernel 3: xorshift32 fill, in-place heapsort, FNV-1a fold of sorted values.
pub fn sort(n: u64) -> u64 {
    let n = n as usize;
    let mut a = vec![0u32; n];
    let mut s: u32 = 0x9E37_79B9;
    for v in a.iter_mut() {
        s ^= s << 13;
        s ^= s >> 17;
        s ^= s << 5;
        *v = s;
    }
    heapsort(&mut a);
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for &v in &a {
        h ^= v as u64;
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h
}

fn heapsort(a: &mut [u32]) {
    let len = a.len();
    if len < 2 {
        return;
    }
    // Build max-heap.
    for start in (0..len / 2).rev() {
        sift_down(a, start, len);
    }
    for end in (1..len).rev() {
        a.swap(0, end);
        sift_down(a, 0, end);
    }
}

fn sift_down(a: &mut [u32], mut root: usize, end: usize) {
    loop {
        let left = 2 * root + 1;
        if left >= end {
            break;
        }
        let mut swap = root;
        if a[swap] < a[left] {
            swap = left;
        }
        let right = left + 1;
        if right < end && a[swap] < a[right] {
            swap = right;
        }
        if swap == root {
            break;
        }
        a.swap(root, swap);
        root = swap;
    }
}

/// Kernel 4: Mandelbrot over `n x n` grid, sum of escape iteration counts.
pub fn mandelbrot(n: u64) -> u64 {
    let n = n as u32;
    let mut total: u64 = 0;
    for py in 0..n {
        for px in 0..n {
            let cx = -2.0 + 3.0 * (px as f64) / (n as f64);
            let cy = -1.5 + 3.0 * (py as f64) / (n as f64);
            let mut zr = 0.0f64;
            let mut zi = 0.0f64;
            let mut k = 0u32;
            while k < MANDELBROT_MAX_ITER && zr * zr + zi * zi <= 4.0 {
                let nzr = zr * zr - zi * zi + cx;
                let nzi = 2.0 * zr * zi + cy;
                zr = nzr;
                zi = nzi;
                k += 1;
            }
            total += k as u64;
        }
    }
    total
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn names_and_validation() {
        assert_eq!(kernel_name(0), Some("int_sum"));
        assert_eq!(kernel_name(4), Some("mandelbrot"));
        assert_eq!(kernel_name(5), None);
        assert_eq!(kernel_name(-1), None);
        assert!(validate(9, 1, 0, 1).is_err());
        assert!(validate(0, 0, 0, 1).is_err());
        assert!(validate(2, 64 * 1024 * 1024 + 1, 0, 1).is_err());
        assert!(validate(0, 1, 0, MAX_ITERS + 1).is_err());
        assert!(validate(0, 1, 0, 1).is_ok());
    }

    #[test]
    fn digests_are_deterministic() {
        for k in 0..5 {
            let a = digest(k, 1000).unwrap();
            let b = digest(k, 1000).unwrap();
            assert_eq!(a, b, "kernel {k}");
        }
    }

    #[test]
    fn int_sum_reference_values() {
        // Pinned values from tests/refdata.tsv (independent Python implementation).
        assert_eq!(int_sum(0), 0);
        assert_eq!(int_sum(1), 1_693_380_264);
        assert_eq!(int_sum(10), 304_853_492);
        assert_eq!(int_sum(1_000), 3_439_201_077);
    }

    #[test]
    fn fp_poly_is_finite_bits() {
        let d = fp_poly(10_000);
        let f = f64::from_bits(d);
        assert!(f.is_finite());
        assert!(f > 0.0);
    }

    #[test]
    fn mem_copy_digest_matches_fnv_of_pattern() {
        let n = 64usize;
        let mut buf = vec![0u8; n];
        for (i, b) in buf.iter_mut().enumerate() {
            *b = (i.wrapping_mul(31).wrapping_add(7)) as u8;
        }
        assert_eq!(mem_copy(n as u64), fnv1a_u64_words(&buf));
    }

    #[test]
    fn sort_is_sorted_and_deterministic() {
        let n = 5000usize;
        let mut a = vec![0u32; n];
        let mut s: u32 = 0x9E37_79B9;
        for v in a.iter_mut() {
            s ^= s << 13;
            s ^= s >> 17;
            s ^= s << 5;
            *v = s;
        }
        let mut sorted = a.clone();
        sorted.sort_unstable();
        heapsort(&mut a);
        assert_eq!(a, sorted);
        assert_eq!(sort(n as u64), sort(n as u64));
    }

    #[test]
    fn mandelbrot_bounds() {
        let n = 32u64;
        let d = mandelbrot(n);
        assert!(d <= n * n * MANDELBROT_MAX_ITER as u64);
        assert!(d > 0);
    }

    #[test]
    fn bench_returns_iters_samples() {
        let (d, s) = bench(0, 10_000, 2, 5).unwrap();
        assert_eq!(s.len(), 5);
        assert_eq!(d, int_sum(10_000));
        assert!(s.iter().all(|v| *v > 0.0));
    }

    #[test]
    fn bench_zero_iters() {
        let (_, s) = bench(0, 100, 1, 0).unwrap();
        assert!(s.is_empty());
    }

    #[test]
    fn digests_stable_across_sizes() {
        // Changing n changes the digest (sanity against constant results).
        assert_ne!(digest(0, 100).unwrap(), digest(0, 101).unwrap());
        assert_ne!(digest(3, 100).unwrap(), digest(3, 101).unwrap());
    }
}
