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
pub const KERNEL_NAMES: [&str; 10] = [
    "int_sum",
    "fp_poly",
    "mem_copy",
    "sort",
    "mandelbrot",
    "scene_render",
    "sha256",
    "ray_trace",
    "image_filter",
    "gpu_compute",
];
/// Human-readable kernel descriptions.
pub const KERNEL_DESCRIPTIONS: [&str; 10] = [
    "Целочисленная арифметика: LCG + rotate + XOR (u32)",
    "Плавающая точка f64: последовательная рекуррентная цепочка (mul-add)",
    "Память: копирование буфера + контрольная сумма FNV-1a (u64 слова)",
    "Сортировка: heapsort (u32), буфер генерируется xorshift32",
    "Mandelbrot f64: сетка n×n, не более 60 итераций на пиксель",
    "Рендер сцены: n треугольников, растеризация 64×64, z-буфер, закраска",
    "Криптография: SHA-256 потока n байт (шаблон i*31+7 mod 256)",
    "Трассировка лучей: n лучей против 8 сфер, пересечения",
    "Обработка изображения: n×n, сепарабельный box-фильтр 1-2-1 + FNV",
    "GPU compute (GLES 3.1 shader): LCG-шаг над n элементами u32 (только на GPU)",
];
/// Work unit labels of all kernels.
pub const KERNEL_UNITS: [&str; 10] = [
    "итераций",
    "итераций",
    "байт",
    "элементов",
    "сторона сетки",
    "треугольников",
    "байт",
    "лучей",
    "сторона изображения",
    "элементов",
];

/// Default work size per kernel used by the app and the reference generator.
pub const KERNEL_DEFAULT_N: [u64; 10] = [
    20_000_000, 5_000_000, 1_048_576, 200_000, 384, 100_000, 4_194_304, 500_000, 512, 262_144,
];

/// Maximum accepted work size per kernel (guards against OOM on device).
pub const KERNEL_MAX_N: [u64; 10] = [
    2_000_000_000,
    2_000_000_000,
    64 * 1024 * 1024,
    16 * 1024 * 1024,
    4096,
    20_000_000,
    64 * 1024 * 1024,
    50_000_000,
    4096,
    4_000_000,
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
        5 => scene_render(n),
        6 => sha256_kernel(n),
        7 => ray_trace(n),
        8 => image_filter(n),
        9 => gpu_compute_cpu_ref(n),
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
    let full = data.len() - data.len() % 8;
    for c in data[..full].as_chunks::<8>().0 {
        h ^= u64::from_le_bytes(*c);
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    for &b in &data[full..] {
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

// ---------------------------------------------------------------------------
// Kernel spec v1, ids 5..8 (scene_render, sha256, ray_trace, image_filter)
// ---------------------------------------------------------------------------

const SCENE_W: usize = 64;
const SCENE_H: usize = 64;

/// Kernel 5: rasterise `n` procedural triangles into a 64x64 z-buffered frame.
///
/// Vertices come from an LCG: per triangle six u32 steps produce three vertices
/// `x = u*2-1, y = u*2-1`, `z = 1 + u*3`, projected to screen `(x/z + 1) * 32`.
/// Shade `c = trunc(clamp(1 - (z0+z1+z2-3)/9, 0, 1) * 255)`, barycentric test with
/// edge functions, depth = interpolated z (screen space), strict `<` on the z-buffer.
/// Digest: FNV-1a over per-pixel `depth_u32` (LE) + colour byte, where `depth_u32`
/// is `0xFFFFFFFF` for untouched pixels or `trunc(depth * 1024)` as u32.
pub fn scene_render(n: u64) -> u64 {
    let mut zbuf = [f64::MAX; SCENE_W * SCENE_H];
    let mut col = [0u8; SCENE_W * SCENE_H];
    let mut s: u32 = 0x1357_9BDF;
    let mut next_u = || {
        s = s.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        (s as f64) / 4_294_967_296.0
    };
    for _ in 0..n {
        let mut vx = [0f64; 3];
        let mut vy = [0f64; 3];
        let mut vz = [0f64; 3];
        for k in 0..3 {
            let u1 = next_u();
            let u2 = next_u();
            let u3 = next_u();
            let x = u1 * 2.0 - 1.0;
            let y = u2 * 2.0 - 1.0;
            let z = 1.0 + u3 * 3.0;
            vx[k] = (x / z + 1.0) * 32.0;
            vy[k] = (y / z + 1.0) * 32.0;
            vz[k] = z;
        }
        let (x0, x1, x2) = (vx[0], vx[1], vx[2]);
        let (y0, y1, y2) = (vy[0], vy[1], vy[2]);
        let (z0, z1, z2) = (vz[0], vz[1], vz[2]);
        let mut inten = 1.0 - (z0 + z1 + z2 - 3.0) / 9.0;
        if inten < 0.0 {
            inten = 0.0;
        }
        if inten > 1.0 {
            inten = 1.0;
        }
        let cval = (inten * 255.0) as u8;
        let minx = x0.min(x1).min(x2).floor().max(0.0) as i64;
        let maxx = x0.max(x1).max(x2).ceil().min((SCENE_W - 1) as f64) as i64;
        let miny = y0.min(y1).min(y2).floor().max(0.0) as i64;
        let maxy = y0.max(y1).max(y2).ceil().min((SCENE_H - 1) as f64) as i64;
        if minx > maxx || miny > maxy {
            continue;
        }
        for py in miny..=maxy {
            let cy = py as f64 + 0.5;
            for px in minx..=maxx {
                let cx = px as f64 + 0.5;
                let e0 = (x1 - x0) * (cy - y0) - (y1 - y0) * (cx - x0);
                let e1 = (x2 - x1) * (cy - y1) - (y2 - y1) * (cx - x1);
                let e2 = (x0 - x2) * (cy - y2) - (y0 - y2) * (cx - x2);
                let inside =
                    (e0 >= 0.0 && e1 >= 0.0 && e2 >= 0.0) || (e0 <= 0.0 && e1 <= 0.0 && e2 <= 0.0);
                if !inside {
                    continue;
                }
                let area = e0 + e1 + e2;
                if area == 0.0 {
                    continue;
                }
                let depth = (z0 * e1 + z1 * e2 + z2 * e0) / area;
                let idx = (py as usize) * SCENE_W + px as usize;
                if depth < zbuf[idx] {
                    zbuf[idx] = depth;
                    col[idx] = cval;
                }
            }
        }
    }
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for i in 0..SCENE_W * SCENE_H {
        let d: u32 = if zbuf[i] == f64::MAX {
            0xFFFF_FFFF
        } else {
            ((zbuf[i] * 1024.0) as i64) as u32
        };
        for b in d.to_le_bytes() {
            h ^= b as u64;
            h = h.wrapping_mul(0x0000_0100_0000_01b3);
        }
        h ^= col[i] as u64;
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h
}

/// SHA-256 round constants (FIPS 180-4).
const SHA256_K: [u32; 64] = [
    0x428a_2f98,
    0x7137_4491,
    0xb5c0_fbcf,
    0xe9b5_dba5,
    0x3956_c25b,
    0x59f1_11f1,
    0x923f_82a4,
    0xab1c_5ed5,
    0xd807_aa98,
    0x1283_5b01,
    0x2431_85be,
    0x550c_7dc3,
    0x72be_5d74,
    0x80de_b1fe,
    0x9bdc_06a7,
    0xc19b_f174,
    0xe49b_69c1,
    0xefbe_4786,
    0x0fc1_9dc6,
    0x240c_a1cc,
    0x2de9_2c6f,
    0x4a74_84aa,
    0x5cb0_a9dc,
    0x76f9_88da,
    0x983e_5152,
    0xa831_c66d,
    0xb003_27c8,
    0xbf59_7fc7,
    0xc6e0_0bf3,
    0xd5a7_9147,
    0x06ca_6351,
    0x1429_2967,
    0x27b7_0a85,
    0x2e1b_2138,
    0x4d2c_6dfc,
    0x5338_0d13,
    0x650a_7354,
    0x766a_0abb,
    0x81c2_c92e,
    0x9272_2c85,
    0xa2bf_e8a1,
    0xa81a_664b,
    0xc24b_8b70,
    0xc76c_51a3,
    0xd192_e819,
    0xd699_0624,
    0xf40e_3585,
    0x106a_a070,
    0x19a4_c116,
    0x1e37_6c08,
    0x2748_774c,
    0x34b0_bcb5,
    0x391c_0cb3,
    0x4ed8_aa4a,
    0x5b9c_ca4f,
    0x682e_6ff3,
    0x748f_82ee,
    0x78a5_636f,
    0x84c8_7814,
    0x8cc7_0208,
    0x90be_fffa,
    0xa450_6ceb,
    0xbef9_a3f7,
    0xc671_78f2,
];

fn sha256_compress(h: &mut [u32; 8], blk: &[u8; 64]) {
    let mut w = [0u32; 64];
    for i in 0..16 {
        w[i] = u32::from_be_bytes([blk[4 * i], blk[4 * i + 1], blk[4 * i + 2], blk[4 * i + 3]]);
    }
    for i in 16..64 {
        let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
        let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
        w[i] = w[i - 16]
            .wrapping_add(s0)
            .wrapping_add(w[i - 7])
            .wrapping_add(s1);
    }
    let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut hh] = *h;
    for i in 0..64 {
        let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
        let ch = (e & f) ^ ((!e) & g);
        let t1 = hh
            .wrapping_add(s1)
            .wrapping_add(ch)
            .wrapping_add(SHA256_K[i])
            .wrapping_add(w[i]);
        let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
        let maj = (a & b) ^ (a & c) ^ (b & c);
        let t2 = s0.wrapping_add(maj);
        hh = g;
        g = f;
        f = e;
        e = d.wrapping_add(t1);
        d = c;
        c = b;
        b = a;
        a = t1.wrapping_add(t2);
    }
    h[0] = h[0].wrapping_add(a);
    h[1] = h[1].wrapping_add(b);
    h[2] = h[2].wrapping_add(c);
    h[3] = h[3].wrapping_add(d);
    h[4] = h[4].wrapping_add(e);
    h[5] = h[5].wrapping_add(f);
    h[6] = h[6].wrapping_add(g);
    h[7] = h[7].wrapping_add(hh);
}

/// Kernel 6: SHA-256 over a virtual `n`-byte message `m[i] = (i*31 + 7) & 0xFF`,
/// digest = first 8 bytes of the hash (big-endian u64 value).
pub fn sha256_kernel(n: u64) -> u64 {
    let mut h: [u32; 8] = [
        0x6a09_e667,
        0xbb67_ae85,
        0x3c6e_f372,
        0xa54f_f53a,
        0x510e_527f,
        0x9b05_688c,
        0x1f83_d9ab,
        0x5be0_cd19,
    ];
    let mut pos: u64 = 0;
    let mut blk = [0u8; 64];
    while pos + 64 <= n {
        for i in 0..64 {
            blk[i] = (((pos + i as u64) * 31 + 7) & 0xFF) as u8;
        }
        sha256_compress(&mut h, &blk);
        pos += 64;
    }
    let rem = (n - pos) as usize;
    let mut tail = [0u8; 128];
    for i in 0..rem {
        tail[i] = (((pos + i as u64) * 31 + 7) & 0xFF) as u8;
    }
    tail[rem] = 0x80;
    let bits = n.wrapping_mul(8);
    let m = bits.to_be_bytes();
    if rem + 9 <= 64 {
        tail[56..64].copy_from_slice(&m);
        let first: [u8; 64] = tail[..64].try_into().unwrap();
        sha256_compress(&mut h, &first);
    } else {
        tail[120..128].copy_from_slice(&m);
        let first: [u8; 64] = tail[..64].try_into().unwrap();
        let second: [u8; 64] = tail[64..128].try_into().unwrap();
        sha256_compress(&mut h, &first);
        sha256_compress(&mut h, &second);
    }
    ((h[0] as u64) << 32) | h[1] as u64
}

/// Eight spheres of the ray-tracing scene: (cx, cy, cz, radius).
const RT_SPHERES: [(f64, f64, f64, f64); 8] = [
    (-1.5, 0.0, 4.0, 0.6),
    (0.0, 0.0, 5.0, 0.8),
    (1.5, 0.2, 4.5, 0.6),
    (-0.6, 1.0, 6.0, 0.5),
    (0.8, -0.9, 5.5, 0.5),
    (0.0, 1.2, 8.0, 1.0),
    (-2.0, -0.5, 7.0, 0.7),
    (1.2, 0.6, 7.5, 0.7),
];

/// Kernel 7: `n` primary rays from the origin against 8 spheres (closest hit, t > 0.01).
/// Digest: FNV-1a over (hit_count u64 LE, trunc(sum_t * 1e6) u64 LE).
pub fn ray_trace(n: u64) -> u64 {
    let mut s: u32 = 0x2468_ACE0;
    let mut hits: u64 = 0;
    let mut acc: f64 = 0.0;
    for _ in 0..n {
        s = s.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        let u1 = (s as f64) / 4_294_967_296.0;
        s = s.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        let u2 = (s as f64) / 4_294_967_296.0;
        s = s.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        let u3 = (s as f64) / 4_294_967_296.0;
        let mut dx = u1 * 2.0 - 1.0;
        let mut dy = u2 * 2.0 - 1.0;
        let mut dz = 1.0 + u3 * 3.0;
        let inv = 1.0 / (dx * dx + dy * dy + dz * dz).sqrt();
        dx *= inv;
        dy *= inv;
        dz *= inv;
        let mut best = f64::MAX;
        for &(cx, cy, cz, r) in RT_SPHERES.iter() {
            let (ox, oy, oz) = (-cx, -cy, -cz);
            let b = ox * dx + oy * dy + oz * dz;
            let c = ox * ox + oy * oy + oz * oz - r * r;
            let disc = b * b - c;
            if disc > 0.0 {
                let t = -b - disc.sqrt();
                if t > 0.01 && t < best {
                    best = t;
                }
            }
        }
        if best < f64::MAX {
            hits += 1;
            acc += best;
        }
    }
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for b in hits.to_le_bytes() {
        h ^= b as u64;
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    let q = (acc * 1e6) as i64 as u64;
    for b in q.to_le_bytes() {
        h ^= b as u64;
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h
}

/// Kernel 8: separable 1-2-1 box filter (two passes) over an `n x n` u8 image
/// `img[i] = (i*31+7) & 0xFF`; digest = FNV-1a over the filtered bytes.
pub fn image_filter(n: u64) -> u64 {
    let n = n as usize;
    let mut img = vec![0u8; n * n];
    for (i, b) in img.iter_mut().enumerate() {
        *b = (i.wrapping_mul(31).wrapping_add(7) & 0xFF) as u8;
    }
    let mut tmp = vec![0u8; n * n];
    for y in 0..n {
        for x in 0..n {
            let xl = if x > 0 { x - 1 } else { 0 };
            let xr = if x + 1 < n { x + 1 } else { n - 1 };
            tmp[y * n + x] = ((img[y * n + xl] as u32
                + 2 * img[y * n + x] as u32
                + img[y * n + xr] as u32)
                >> 2) as u8;
        }
    }
    let mut out = vec![0u8; n * n];
    for y in 0..n {
        let yu = if y > 0 { y - 1 } else { 0 };
        let yd = if y + 1 < n { y + 1 } else { n - 1 };
        for x in 0..n {
            out[y * n + x] = ((tmp[yu * n + x] as u32
                + 2 * tmp[y * n + x] as u32
                + tmp[yd * n + x] as u32)
                >> 2) as u8;
        }
    }
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for &b in &out {
        h ^= b as u64;
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h
}

/// CPU reference for kernel 9 (GPU compute, GLES 3.1): one pass of the compute shader
/// transform `x = rotl(x * 1664525 + 1013904223, 13)` applied twice to every element of
/// `data[i] = (i * 31 + 7)`, digest = XOR of all outputs (u32 -> u64).
///
/// This is the *bit-exact* expected result of `GlCompute.bench` on the device; it lets the
/// GPU result be verified against a deterministic CPU oracle.
pub fn gpu_compute_cpu_ref(n: u64) -> u64 {
    let n = n as usize;
    let mut acc: u32 = 0;
    for i in 0..n {
        let mut x = (i.wrapping_mul(31).wrapping_add(7)) as u32;
        x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        x = x.rotate_left(13);
        x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        x = x.rotate_left(13);
        acc ^= x;
    }
    acc as u64
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn names_and_validation() {
        assert_eq!(kernel_name(0), Some("int_sum"));
        assert_eq!(kernel_name(4), Some("mandelbrot"));
        assert_eq!(kernel_name(5), Some("scene_render"));
        assert_eq!(kernel_name(8), Some("image_filter"));
        assert_eq!(kernel_name(9), Some("gpu_compute"));
        assert_eq!(kernel_name(10), None);
        assert_eq!(kernel_name(-1), None);
        assert!(validate(10, 1, 0, 1).is_err());
        assert!(validate(8, 1, 0, 1).is_ok());
        assert!(validate(9, 1, 0, 1).is_ok());
        assert!(validate(0, 0, 0, 1).is_err());
        assert!(validate(2, 64 * 1024 * 1024 + 1, 0, 1).is_err());
        assert!(validate(0, 1, 0, MAX_ITERS + 1).is_err());
        assert!(validate(0, 1, 0, 1).is_ok());
    }

    #[test]
    fn digests_are_deterministic() {
        for k in 0..KERNEL_NAMES.len() {
            let a = digest(k as i32, 1000).unwrap();
            let b = digest(k as i32, 1000).unwrap();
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
    fn new_kernels_match_reference_vectors() {
        // tests/refdata.tsv, generated by scripts/gen_refdata.py (independent Python).
        assert_eq!(scene_render(1), 3_289_190_766_104_733_533);
        assert_eq!(scene_render(64), 8_359_740_254_994_283_995);
        assert_eq!(sha256_kernel(64), 14_315_702_024_319_383_207);
        assert_eq!(sha256_kernel(1000), 5_807_365_148_800_003_920);
        assert_eq!(sha256_kernel(65536), 17_241_528_226_298_298_510);
        assert_eq!(ray_trace(16), 335_919_482_721_681_890);
        assert_eq!(ray_trace(256), 7_838_305_851_639_578_947);
        assert_eq!(image_filter(8), 8_780_504_976_492_921_637);
        assert_eq!(image_filter(32), 13_109_455_874_232_532_261);
        assert_eq!(gpu_compute_cpu_ref(64), 4_115_018_331);
        assert_eq!(gpu_compute_cpu_ref(1024), 838_388_896);
    }

    #[test]
    fn digests_stable_across_sizes() {
        // Changing n changes the digest (sanity against constant results).
        assert_ne!(digest(0, 100).unwrap(), digest(0, 101).unwrap());
        assert_ne!(digest(3, 100).unwrap(), digest(3, 101).unwrap());
    }
}
