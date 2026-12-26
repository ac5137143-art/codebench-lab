/* Host self-test for the C module: compares every digest with the Rust-generated
 * reference vectors (tests/refdata.tsv).
 * Usage: cbench_selftest <path/to/refdata.tsv>
 */
#include "cbench.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int name_to_id(const char *name) {
    for (int i = 0; i < cbench_kernel_count(); i++) {
        if (strcmp(cbench_kernel_name(i), name) == 0) return i;
    }
    return -1;
}

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: %s <refdata.tsv>\n", argv[0]);
        return 2;
    }
    FILE *f = fopen(argv[1], "r");
    if (!f) {
        fprintf(stderr, "cannot open %s\n", argv[1]);
        return 2;
    }
    printf("%s\n", cbench_version());
    char line[256];
    int checked = 0, failed = 0;
    while (fgets(line, sizeof(line), f)) {
        if (line[0] == '#' || line[0] == '\n') continue;
        char name[64];
        unsigned long long n = 0, expected = 0;
        if (sscanf(line, "%63s %llu %llu", name, &n, &expected) != 3) continue;
        int id = name_to_id(name);
        if (id < 0) {
            printf("FAIL unknown kernel %s\n", name);
            failed++;
            continue;
        }
        uint64_t actual = 0;
        int rc = cbench_digest(id, (uint64_t)n, &actual);
        if (rc != 0) {
            printf("FAIL %s n=%llu rc=%d\n", name, n, rc);
            failed++;
        } else if (actual != (uint64_t)expected) {
            printf("FAIL %s n=%llu expected=%llu actual=%llu\n", name, n, expected,
                   (unsigned long long)actual);
            failed++;
        } else {
            printf("ok   %s n=%llu digest=%llu\n", name, n, (unsigned long long)actual);
            checked++;
        }
    }
    fclose(f);

    /* Error handling checks. */
    uint64_t d = 0;
    if (cbench_digest(99, 1, &d) != -1) { printf("FAIL unknown kernel must return -1\n"); failed++; }
    if (cbench_digest(0, 0, &d) != -2) { printf("FAIL n=0 must return -2\n"); failed++; }
    if (cbench_digest(4, 5000, &d) != -2) { printf("FAIL mandelbrot n=5000 must return -2\n"); failed++; }

    /* Timed run sanity. */
    double samples[8];
    uint32_t count = 0;
    int rc = cbench_bench(0, 100000, 1, 5, &d, samples, &count);
    if (rc != 0 || count != 5 || d == 0) {
        printf("FAIL bench rc=%d count=%u\n", rc, count);
        failed++;
    }

    printf("checked=%d failed=%d\n", checked, failed);
    return (failed == 0 && checked > 0) ? 0 : 1;
}
