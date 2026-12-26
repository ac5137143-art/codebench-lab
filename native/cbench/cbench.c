/* CodeBench Lab — native C benchmark module.
 * Kernel specification v1; must match crates/cb-bench bit-for-bit.
 * Compile with -O3 -ffp-contract=off (no -ffast-math).
 */
#define _POSIX_C_SOURCE 199309L /* clock_gettime(CLOCK_MONOTONIC) under -std=c11 */
#include "cbench.h"

#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <math.h>

#define FNV_OFFSET 0xcbf29ce484222325ULL
#define FNV_PRIME  0x00000100000001b3ULL
#define MANDELBROT_MAX_ITER 60u

static const char *const KERNEL_NAMES[CBENCH_KERNEL_COUNT] = {
    "int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot",
    "scene_render", "sha256", "ray_trace", "image_filter", "gpu_compute"
};
static const char *const KERNEL_UNITS[CBENCH_KERNEL_COUNT] = {
    "iterations", "iterations", "bytes", "elements", "grid_side",
    "triangles", "bytes", "rays", "image_side", "elements"
};
static const uint64_t KERNEL_DEFAULT_N[CBENCH_KERNEL_COUNT] = {
    20000000ULL, 5000000ULL, 1048576ULL, 200000ULL, 384ULL,
    100000ULL, 4194304ULL, 500000ULL, 512ULL, 262144ULL
};
static const uint64_t KERNEL_MAX_N[CBENCH_KERNEL_COUNT] = {
    2000000000ULL, 2000000000ULL, 64ULL * 1024 * 1024, 16ULL * 1024 * 1024, 4096ULL,
    20000000ULL, 64ULL * 1024 * 1024, 50000000ULL, 4096ULL, 4000000ULL
};

int cbench_kernel_count(void) { return CBENCH_KERNEL_COUNT; }

const char *cbench_kernel_name(int kernel) {
    if (kernel < 0 || kernel >= CBENCH_KERNEL_COUNT) return NULL;
    return KERNEL_NAMES[kernel];
}

const char *cbench_kernel_unit(int kernel) {
    if (kernel < 0 || kernel >= CBENCH_KERNEL_COUNT) return NULL;
    return KERNEL_UNITS[kernel];
}

uint64_t cbench_kernel_default_n(int kernel) {
    if (kernel < 0 || kernel >= CBENCH_KERNEL_COUNT) return 0;
    return KERNEL_DEFAULT_N[kernel];
}

uint64_t cbench_kernel_max_n(int kernel) {
    if (kernel < 0 || kernel >= CBENCH_KERNEL_COUNT) return 0;
    return KERNEL_MAX_N[kernel];
}

const char *cbench_version(void) { return "cbench-c 0.1.0"; }

static inline uint32_t rotl32(uint32_t v, unsigned r) {
    return (v << r) | (v >> (32u - r));
}

/* Kernel 0: LCG + rotate + XOR fold. */
static uint64_t k_int_sum(uint64_t n) {
    uint32_t x = 0x12345678u;
    uint32_t acc = 0u;
    for (uint64_t i = 0; i < n; i++) {
        x = x * 1664525u + 1013904223u;
        acc ^= rotl32(x, 13u);
    }
    return (uint64_t)acc;
}

/* Kernel 1: loop-carried f64 recurrence; digest = raw bits. */
static uint64_t k_fp_poly(uint64_t n) {
    double x = 0.5;
    double acc = 0.0;
    for (uint64_t i = 0; i < n; i++) {
        double t = x * 1.0000001;
        x = t - 0.0000001;
        acc += x * 0.9999999;
    }
    uint64_t bits = 0;
    memcpy(&bits, &acc, sizeof(bits));
    return bits;
}

static uint64_t fnv1a_u64_words(const uint8_t *data, size_t len) {
    uint64_t h = FNV_OFFSET;
    size_t i = 0;
    for (; i + 8 <= len; i += 8) {
        uint64_t w = (uint64_t)data[i]
                   | ((uint64_t)data[i + 1] << 8)
                   | ((uint64_t)data[i + 2] << 16)
                   | ((uint64_t)data[i + 3] << 24)
                   | ((uint64_t)data[i + 4] << 32)
                   | ((uint64_t)data[i + 5] << 40)
                   | ((uint64_t)data[i + 6] << 48)
                   | ((uint64_t)data[i + 7] << 56);
        h ^= w;
        h *= FNV_PRIME;
    }
    for (; i < len; i++) {
        h ^= (uint64_t)data[i];
        h *= FNV_PRIME;
    }
    return h;
}

/* Kernel 2: fill pattern, copy, FNV-1a over destination. */
static int k_mem_copy(uint64_t n, uint64_t *out, int *err) {
    size_t len = (size_t)n;
    uint8_t *src = (uint8_t *)malloc(len);
    uint8_t *dst = (uint8_t *)malloc(len);
    if (!src || !dst) {
        free(src);
        free(dst);
        *err = -4;
        return *err;
    }
    for (size_t i = 0; i < len; i++) {
        src[i] = (uint8_t)((uint32_t)i * 31u + 7u);
    }
    memcpy(dst, src, len);
    *out = fnv1a_u64_words(dst, len);
    free(src);
    free(dst);
    *err = 0;
    return 0;
}

static void sift_down(uint32_t *a, size_t root, size_t end) {
    for (;;) {
        size_t left = 2 * root + 1;
        if (left >= end) break;
        size_t swap = root;
        if (a[swap] < a[left]) swap = left;
        size_t right = left + 1;
        if (right < end && a[swap] < a[right]) swap = right;
        if (swap == root) break;
        uint32_t t = a[root];
        a[root] = a[swap];
        a[swap] = t;
        root = swap;
    }
}

static void heapsort_u32(uint32_t *a, size_t len) {
    if (len < 2) return;
    for (size_t start = len / 2; start > 0; start--) {
        sift_down(a, start - 1, len);
    }
    for (size_t end = len - 1; end > 0; end--) {
        uint32_t t = a[0];
        a[0] = a[end];
        a[end] = t;
        sift_down(a, 0, end);
    }
}

/* Kernel 3: xorshift32 fill, heapsort, FNV-1a fold. */
static int k_sort(uint64_t n, uint64_t *out, int *err) {
    size_t len = (size_t)n;
    uint32_t *a = (uint32_t *)malloc(len * sizeof(uint32_t));
    if (!a) {
        *err = -4;
        return *err;
    }
    uint32_t s = 0x9E3779B9u;
    for (size_t i = 0; i < len; i++) {
        s ^= s << 13;
        s ^= s >> 17;
        s ^= s << 5;
        a[i] = s;
    }
    heapsort_u32(a, len);
    uint64_t h = FNV_OFFSET;
    for (size_t i = 0; i < len; i++) {
        h ^= (uint64_t)a[i];
        h *= FNV_PRIME;
    }
    free(a);
    *out = h;
    *err = 0;
    return 0;
}

/* Kernel 4: Mandelbrot n x n, sum of escape iterations. */
static uint64_t k_mandelbrot(uint64_t n) {
    uint64_t total = 0;
    for (uint64_t py = 0; py < n; py++) {
        for (uint64_t px = 0; px < n; px++) {
            double cx = -2.0 + 3.0 * (double)px / (double)n;
            double cy = -1.5 + 3.0 * (double)py / (double)n;
            double zr = 0.0, zi = 0.0;
            uint32_t k = 0;
            while (k < MANDELBROT_MAX_ITER && zr * zr + zi * zi <= 4.0) {
                double nzr = zr * zr - zi * zi + cx;
                double nzi = 2.0 * zr * zi + cy;
                zr = nzr;
                zi = nzi;
                k++;
            }
            total += (uint64_t)k;
        }
    }
    return total;
}


/* ---- kernel 5: scene_render (64x64 z-buffered triangles) ---- */
#define SCENE_W 64
#define SCENE_H 64

static uint64_t k_scene_render(uint64_t n) {
    double zbuf[SCENE_W * SCENE_H];
    uint8_t col[SCENE_W * SCENE_H];
    for (int i = 0; i < SCENE_W * SCENE_H; i++) { zbuf[i] = 1e30; col[i] = 0; }
    uint32_t s = 0x13579BDFu;
    for (uint64_t v = 0; v < n; v++) {
        double vx[3], vy[3], vz[3];
        for (int k = 0; k < 3; k++) {
            s = s * 1664525u + 1013904223u; double u1 = (double)s / 4294967296.0;
            s = s * 1664525u + 1013904223u; double u2 = (double)s / 4294967296.0;
            s = s * 1664525u + 1013904223u; double u3 = (double)s / 4294967296.0;
            double x = u1 * 2.0 - 1.0, y = u2 * 2.0 - 1.0, z = 1.0 + u3 * 3.0;
            vx[k] = (x / z + 1.0) * 32.0;
            vy[k] = (y / z + 1.0) * 32.0;
            vz[k] = z;
        }
        double x0 = vx[0], x1 = vx[1], x2 = vx[2];
        double y0 = vy[0], y1 = vy[1], y2 = vy[2];
        double z0 = vz[0], z1 = vz[1], z2 = vz[2];
        double inten = 1.0 - (z0 + z1 + z2 - 3.0) / 9.0;
        if (inten < 0.0) inten = 0.0;
        if (inten > 1.0) inten = 1.0;
        uint8_t cval = (uint8_t)(int)(inten * 255.0);
        double minxd = x0 < x1 ? (x0 < x2 ? x0 : x2) : (x1 < x2 ? x1 : x2);
        double maxxd = x0 > x1 ? (x0 > x2 ? x0 : x2) : (x1 > x2 ? x1 : x2);
        double minyd = y0 < y1 ? (y0 < y2 ? y0 : y2) : (y1 < y2 ? y1 : y2);
        double maxyd = y0 > y1 ? (y0 > y2 ? y0 : y2) : (y1 > y2 ? y1 : y2);
        int minx = (int)floor(minxd), maxx = (int)ceil(maxxd);
        int miny = (int)floor(minyd), maxy = (int)ceil(maxyd);
        if (minx < 0) minx = 0;
        if (miny < 0) miny = 0;
        if (maxx > SCENE_W - 1) maxx = SCENE_W - 1;
        if (maxy > SCENE_H - 1) maxy = SCENE_H - 1;
        if (minx > maxx || miny > maxy) continue;
        for (int py = miny; py <= maxy; py++) {
            double cy = py + 0.5;
            for (int px = minx; px <= maxx; px++) {
                double cx = px + 0.5;
                double e0 = (x1 - x0) * (cy - y0) - (y1 - y0) * (cx - x0);
                double e1 = (x2 - x1) * (cy - y1) - (y2 - y1) * (cx - x1);
                double e2 = (x0 - x2) * (cy - y2) - (y0 - y2) * (cx - x2);
                int inside = (e0 >= 0.0 && e1 >= 0.0 && e2 >= 0.0) || (e0 <= 0.0 && e1 <= 0.0 && e2 <= 0.0);
                if (!inside) continue;
                double area = e0 + e1 + e2;
                if (area == 0.0) continue;
                double depth = (z0 * e1 + z1 * e2 + z2 * e0) / area;
                int idx = py * SCENE_W + px;
                if (depth < zbuf[idx]) { zbuf[idx] = depth; col[idx] = cval; }
            }
        }
    }
    uint64_t h = FNV_OFFSET;
    for (int i = 0; i < SCENE_W * SCENE_H; i++) {
        uint32_t d = zbuf[i] >= 1e29 ? 0xFFFFFFFFu : ((uint32_t)(int64_t)(zbuf[i] * 1024.0)) & 0xFFFFFFFFu;
        for (int b = 0; b < 4; b++) {
            h ^= (uint8_t)(d >> (8 * b));
            h *= FNV_PRIME;
        }
        h ^= col[i];
        h *= FNV_PRIME;
    }
    return h;
}

/* ---- kernel 6: sha256 over a virtual n-byte message ---- */
static const uint32_t SHA256_K[64] = {
0x428a2f98u,0x71374491u,0xb5c0fbcfu,0xe9b5dba5u,0x3956c25bu,0x59f111f1u,0x923f82a4u,0xab1c5ed5u,
0xd807aa98u,0x12835b01u,0x243185beu,0x550c7dc3u,0x72be5d74u,0x80deb1feu,0x9bdc06a7u,0xc19bf174u,
0xe49b69c1u,0xefbe4786u,0x0fc19dc6u,0x240ca1ccu,0x2de92c6fu,0x4a7484aau,0x5cb0a9dcu,0x76f988dau,
0x983e5152u,0xa831c66du,0xb00327c8u,0xbf597fc7u,0xc6e00bf3u,0xd5a79147u,0x06ca6351u,0x14292967u,
0x27b70a85u,0x2e1b2138u,0x4d2c6dfcu,0x53380d13u,0x650a7354u,0x766a0abbu,0x81c2c92eu,0x92722c85u,
0xa2bfe8a1u,0xa81a664bu,0xc24b8b70u,0xc76c51a3u,0xd192e819u,0xd6990624u,0xf40e3585u,0x106aa070u,
0x19a4c116u,0x1e376c08u,0x2748774cu,0x34b0bcb5u,0x391c0cb3u,0x4ed8aa4au,0x5b9cca4fu,0x682e6ff3u,
0x748f82eeu,0x78a5636fu,0x84c87814u,0x8cc70208u,0x90befffau,0xa4506cebu,0xbef9a3f7u,0xc67178f2u};

static uint32_t rotr32(uint32_t x, int n) { return (x >> n) | (x << (32 - n)); }

static void sha256_block(uint32_t h[8], const uint8_t blk[64]) {
    uint32_t w[64];
    for (int i = 0; i < 16; i++) w[i] = ((uint32_t)blk[4*i]<<24) | ((uint32_t)blk[4*i+1]<<16) | ((uint32_t)blk[4*i+2]<<8) | blk[4*i+3];
    for (int i = 16; i < 64; i++) {
        uint32_t s0 = rotr32(w[i-15],7) ^ rotr32(w[i-15],18) ^ (w[i-15]>>3);
        uint32_t s1 = rotr32(w[i-2],17) ^ rotr32(w[i-2],19) ^ (w[i-2]>>10);
        w[i] = w[i-16] + s0 + w[i-7] + s1;
    }
    uint32_t a=h[0],b=h[1],c=h[2],d=h[3],e=h[4],f=h[5],g=h[6],hh=h[7];
    for (int i = 0; i < 64; i++) {
        uint32_t S1 = rotr32(e,6) ^ rotr32(e,11) ^ rotr32(e,25);
        uint32_t ch = (e & f) ^ ((~e) & g);
        uint32_t t1 = hh + S1 + ch + SHA256_K[i] + w[i];
        uint32_t S0 = rotr32(a,2) ^ rotr32(a,13) ^ rotr32(a,22);
        uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
        uint32_t t2 = S0 + maj;
        hh=g; g=f; f=e; e=d+t1; d=c; c=b; b=a; a=t1+t2;
    }
    h[0]+=a; h[1]+=b; h[2]+=c; h[3]+=d; h[4]+=e; h[5]+=f; h[6]+=g; h[7]+=hh;
}

static uint64_t k_sha256(uint64_t n) {
    uint32_t h[8] = {0x6a09e667u,0xbb67ae85u,0x3c6ef372u,0xa54ff53au,0x510e527fu,0x9b05688cu,0x1f83d9abu,0x5be0cd19u};
    uint8_t blk[64];
    uint64_t pos = 0, total = n;
    while (pos + 64 <= n) {
        for (int i = 0; i < 64; i++) blk[i] = (uint8_t)(((pos + (uint64_t)i) * 31 + 7) & 0xFF);
        sha256_block(h, blk);
        pos += 64;
    }
    uint8_t tail[128];
    memset(tail, 0, sizeof tail);
    uint64_t rem = n - pos;
    for (uint64_t i = 0; i < rem; i++) tail[i] = (uint8_t)(((pos + i) * 31 + 7) & 0xFF);
    tail[rem] = 0x80;
    uint64_t bits = total * 8;
    for (int i = 0; i < 8; i++) tail[(rem + 9 <= 64 ? 56 : 120) + i] = (uint8_t)(bits >> (56 - 8*i));
    sha256_block(h, tail);
    if (rem + 9 > 64) sha256_block(h, tail + 64);
    return ((uint64_t)h[0] << 32) | h[1];
}

/* ---- kernel 7: ray_trace (8 spheres) ---- */
static const double RT_SPH[8][4] = {
    {-1.5, 0.0, 4.0, 0.6}, {0.0, 0.0, 5.0, 0.8}, {1.5, 0.2, 4.5, 0.6}, {-0.6, 1.0, 6.0, 0.5},
    {0.8, -0.9, 5.5, 0.5}, {0.0, 1.2, 8.0, 1.0}, {-2.0, -0.5, 7.0, 0.7}, {1.2, 0.6, 7.5, 0.7}};

static uint64_t k_ray_trace(uint64_t n) {
    uint32_t s = 0x2468ACE0u;
    uint64_t hits = 0; double acc = 0.0;
    for (uint64_t i = 0; i < n; i++) {
        s = s * 1664525u + 1013904223u; double u1 = (double)s / 4294967296.0;
        s = s * 1664525u + 1013904223u; double u2 = (double)s / 4294967296.0;
        s = s * 1664525u + 1013904223u; double u3 = (double)s / 4294967296.0;
        double dx = u1 * 2.0 - 1.0, dy = u2 * 2.0 - 1.0, dz = 1.0 + u3 * 3.0;
        double inv = 1.0 / sqrt(dx*dx + dy*dy + dz*dz);
        dx *= inv; dy *= inv; dz *= inv;
        double best = 1e30;
        for (int k = 0; k < 8; k++) {
            double ox = -RT_SPH[k][0], oy = -RT_SPH[k][1], oz = -RT_SPH[k][2], r = RT_SPH[k][3];
            double b = ox*dx + oy*dy + oz*dz;
            double c = ox*ox + oy*oy + oz*oz - r*r;
            double disc = b*b - c;
            if (disc > 0.0) {
                double t = -b - sqrt(disc);
                if (t > 0.01 && t < best) best = t;
            }
        }
        if (best < 1e29) { hits++; acc += best; }
    }
    uint64_t h = FNV_OFFSET;
    for (int b = 0; b < 8; b++) { h ^= (uint8_t)(hits >> (8*b)); h *= FNV_PRIME; }
    uint64_t q = (uint64_t)(int64_t)(acc * 1e6);
    for (int b = 0; b < 8; b++) { h ^= (uint8_t)(q >> (8*b)); h *= FNV_PRIME; }
    return h;
}

/* ---- kernel 8: image_filter (separable 1-2-1, n x n) ---- */
static int k_image_filter(uint64_t n, uint64_t *out) {
    size_t sz = (size_t)n * (size_t)n;
    uint8_t *img = (uint8_t *)malloc(sz), *tmp = (uint8_t *)malloc(sz), *res = (uint8_t *)malloc(sz);
    if (!img || !tmp || !res) { free(img); free(tmp); free(res); return -4; }
    for (size_t i = 0; i < sz; i++) img[i] = (uint8_t)((i * 31 + 7) & 0xFF);
    for (uint64_t y = 0; y < n; y++) {
        for (uint64_t x = 0; x < n; x++) {
            uint64_t xl = x > 0 ? x - 1 : 0, xr = x + 1 < n ? x + 1 : n - 1;
            tmp[y*n + x] = (uint8_t)((img[y*n + xl] + 2*img[y*n + x] + img[y*n + xr]) >> 2);
        }
    }
    for (uint64_t y = 0; y < n; y++) {
        uint64_t yu = y > 0 ? y - 1 : 0, yd = y + 1 < n ? y + 1 : n - 1;
        for (uint64_t x = 0; x < n; x++) {
            res[y*n + x] = (uint8_t)((tmp[yu*n + x] + 2*tmp[y*n + x] + tmp[yd*n + x]) >> 2);
        }
    }
    uint64_t h = FNV_OFFSET;
    for (size_t i = 0; i < sz; i++) { h ^= res[i]; h *= FNV_PRIME; }
    free(img); free(tmp); free(res);
    *out = h;
    return 0;
}

/* kernel 9: CPU oracle for the GLES 3.1 compute kernel (gpu_compute). */
static uint64_t k_gpu_compute(uint64_t n) {
    uint32_t acc = 0;
    for (uint64_t i = 0; i < n; i++) {
        uint32_t x = (uint32_t)(i * 31 + 7);
        x = x * 1664525u + 1013904223u;
        x = (x << 13) | (x >> 19);
        x = x * 1664525u + 1013904223u;
        x = (x << 13) | (x >> 19);
        acc ^= x;
    }
    return acc;
}

static int cbench_check(int kernel, uint64_t n, uint32_t warmup, uint32_t iters) {
    if (kernel < 0 || kernel >= CBENCH_KERNEL_COUNT) return -1;
    if (n == 0 || n > KERNEL_MAX_N[kernel]) return -2;
    if (warmup > CBENCH_MAX_ITERS || iters > CBENCH_MAX_ITERS) return -3;
    return 0;
}

int cbench_digest(int kernel, uint64_t n, uint64_t *out_digest) {
    int rc = cbench_check(kernel, n, 0, 0);
    if (rc != 0) return rc;
    if (!out_digest) return -1;
    switch (kernel) {
        case 0: *out_digest = k_int_sum(n); return 0;
        case 1: *out_digest = k_fp_poly(n); return 0;
        case 2: { int err = 0; k_mem_copy(n, out_digest, &err); return err; }
        case 3: { int err = 0; k_sort(n, out_digest, &err); return err; }
        case 4: *out_digest = k_mandelbrot(n); return 0;
        case 5: *out_digest = k_scene_render(n); return 0;
        case 6: *out_digest = k_sha256(n); return 0;
        case 7: *out_digest = k_ray_trace(n); return 0;
        case 8: return k_image_filter(n, out_digest);
        case 9: *out_digest = k_gpu_compute(n); return 0;
        default: return -1;
    }
}

static double now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double)ts.tv_sec * 1e9 + (double)ts.tv_nsec;
}

int cbench_bench(int kernel, uint64_t n, uint32_t warmup, uint32_t iters,
                 uint64_t *out_digest, double *samples_ns, uint32_t *out_count) {
    int rc = cbench_check(kernel, n, warmup, iters);
    if (rc != 0) return rc;
    if (!out_digest || !out_count) return -1;
    if (iters > 0 && !samples_ns) return -1;
    uint64_t d = 0;
    for (uint32_t i = 0; i < warmup; i++) {
        rc = cbench_digest(kernel, n, &d);
        if (rc != 0) return rc;
    }
    uint32_t written = 0;
    for (uint32_t i = 0; i < iters; i++) {
        double t0 = now_ns();
        uint64_t cur = 0;
        rc = cbench_digest(kernel, n, &cur);
        double dt = now_ns() - t0;
        if (rc != 0) return rc;
        d = cur;
        samples_ns[written++] = dt;
    }
    *out_digest = d;
    *out_count = written;
    return 0;
}
