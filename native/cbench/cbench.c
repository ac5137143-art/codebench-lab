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

#define FNV_OFFSET 0xcbf29ce484222325ULL
#define FNV_PRIME  0x00000100000001b3ULL
#define MANDELBROT_MAX_ITER 60u

static const char *const KERNEL_NAMES[CBENCH_KERNEL_COUNT] = {
    "int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot"
};
static const char *const KERNEL_UNITS[CBENCH_KERNEL_COUNT] = {
    "iterations", "iterations", "bytes", "elements", "grid_side"
};
static const uint64_t KERNEL_DEFAULT_N[CBENCH_KERNEL_COUNT] = {
    20000000ULL, 5000000ULL, 1048576ULL, 200000ULL, 384ULL
};
static const uint64_t KERNEL_MAX_N[CBENCH_KERNEL_COUNT] = {
    2000000000ULL, 2000000000ULL, 64ULL * 1024 * 1024, 16ULL * 1024 * 1024, 4096ULL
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
