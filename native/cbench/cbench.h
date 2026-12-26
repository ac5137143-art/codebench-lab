/* CodeBench Lab — native C benchmark module.
 *
 * Implements the same kernel specification v1 as crates/cb-bench (normative).
 * Build requirements: C11, IEEE-754 double, no FMA contraction (-ffp-contract=off),
 * no fast-math reassociation.
 */
#ifndef CBENCH_H
#define CBENCH_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define CBENCH_KERNEL_COUNT 10
#define CBENCH_MAX_ITERS 10000u
#define CBENCH_MAX_SAMPLES 1024u

/* Kernel ids: 0 int_sum, 1 fp_poly, 2 mem_copy, 3 sort, 4 mandelbrot,
 * 5 scene_render, 6 sha256, 7 ray_trace, 8 image_filter, 9 gpu_compute. */
int cbench_kernel_count(void);
const char *cbench_kernel_name(int kernel);
const char *cbench_kernel_unit(int kernel);
uint64_t cbench_kernel_default_n(int kernel);
uint64_t cbench_kernel_max_n(int kernel);

/* Returns 0 on success, negative on error:
 *  -1 unknown kernel, -2 size out of range, -3 bad iteration count,
 *  -4 allocation failure. */
int cbench_digest(int kernel, uint64_t n, uint64_t *out_digest);

/* Runs `warmup` untimed calls and `iters` timed calls.
 * `samples_ns` must hold at least `iters` doubles (both <= CBENCH_MAX_ITERS).
 * Returns 0 on success, negative on error (see cbench_digest). Writes the last digest. */
int cbench_bench(int kernel, uint64_t n, uint32_t warmup, uint32_t iters,
                 uint64_t *out_digest, double *samples_ns, uint32_t *out_count);

const char *cbench_version(void);

#ifdef __cplusplus
}
#endif

#endif /* CBENCH_H */
