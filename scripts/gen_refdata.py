#!/usr/bin/env python3
"""Generates cross-engine reference vectors (tests/refdata.json, tests/refdata.tsv).

This is an independent Python implementation of kernel spec v1
(see crates/cb-bench/src/lib.rs). CI verifies that:
  * Rust (cb-bench test digests_match_refdata_if_present) reproduces refdata.tsv;
  * C    (native/cbench/host_selftest) reproduces refdata.tsv;
  * Kotlin (app unit test KernelSpecTest) reproduces refdata.json.
Any divergence in any engine breaks the build.

Run: python3 scripts/gen_refdata.py
"""
from __future__ import annotations

import json
import os
import struct

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_JSON = os.path.join(ROOT, "tests", "refdata.json")
OUT_TSV = os.path.join(ROOT, "tests", "refdata.tsv")

VECTORS = [
    (0, 1), (0, 10), (0, 1000), (0, 100000),
    (1, 1), (1, 10), (1, 1000), (1, 50000),
    (2, 1), (2, 7), (2, 64), (2, 4097),
    (3, 1), (3, 2), (3, 100), (3, 5000),
    (4, 1), (4, 8), (4, 32), (4, 64),
]
NAMES = ["int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot"]

U32 = 0xFFFFFFFF
U64 = 0xFFFFFFFFFFFFFFFF


def int_sum(n: int) -> int:
    x = 0x12345678
    acc = 0
    for _ in range(n):
        x = (x * 1664525 + 1013904223) & U32
        rot = ((x << 13) | (x >> 19)) & U32
        acc ^= rot
    return acc


def fp_poly(n: int) -> int:
    x = 0.5
    acc = 0.0
    for _ in range(n):
        t = x * 1.0000001
        x = t - 0.0000001
        acc += x * 0.9999999
    return struct.unpack("<Q", struct.pack("<d", acc))[0]


def fnv1a_words(data: bytes) -> int:
    h = 0xCBF29CE484222325
    for (w,) in struct.iter_unpack("<Q", data[: len(data) - len(data) % 8]):
        h ^= w
        h = (h * 0x100000001B3) & U64
    rem = len(data) % 8
    if rem:
        for b in data[len(data) - rem:]:
            h ^= b
            h = (h * 0x100000001B3) & U64
    return h


def mem_copy(n: int) -> int:
    src = bytes(((i * 31 + 7) & 0xFF) for i in range(n))
    dst = bytearray(src)
    return fnv1a_words(bytes(dst))


def xorshift_fill(n: int):
    a = []
    s = 0x9E3779B9
    for _ in range(n):
        s ^= (s << 13) & U32
        s ^= s >> 17
        s ^= (s << 5) & U32
        s &= U32
        a.append(s)
    return a


def heapsort(a):
    n = len(a)
    if n < 2:
        return

    def sift(root, end):
        while True:
            left = 2 * root + 1
            if left >= end:
                break
            swap = root
            if a[swap] < a[left]:
                swap = left
            right = left + 1
            if right < end and a[swap] < a[right]:
                swap = right
            if swap == root:
                break
            a[root], a[swap] = a[swap], a[root]
            root = swap

    for start in range(n // 2 - 1, -1, -1):
        sift(start, n)
    for end in range(n - 1, 0, -1):
        a[0], a[end] = a[end], a[0]
        sift(0, end)


def sort_kernel(n: int) -> int:
    a = xorshift_fill(n)
    heapsort(a)
    h = 0xCBF29CE484222325
    for v in a:
        h ^= v
        h = (h * 0x100000001B3) & U64
    return h


def mandelbrot(n: int) -> int:
    total = 0
    for py in range(n):
        for px in range(n):
            cx = -2.0 + 3.0 * px / n
            cy = -1.5 + 3.0 * py / n
            zr = 0.0
            zi = 0.0
            k = 0
            while k < 60 and zr * zr + zi * zi <= 4.0:
                nzr = zr * zr - zi * zi + cx
                nzi = 2.0 * zr * zi + cy
                zr, zi = nzr, nzi
                k += 1
            total += k
    return total


FUNCS = [int_sum, fp_poly, mem_copy, sort_kernel, mandelbrot]


def main() -> int:
    os.makedirs(os.path.dirname(OUT_JSON), exist_ok=True)
    vectors = []
    tsv = ["# kernel\tn\tdigest\n"]
    for k, n in VECTORS:
        d = FUNCS[k](n)
        vectors.append({"kernel": NAMES[k], "id": k, "n": n, "digest": str(d)})
        tsv.append(f"{NAMES[k]}\t{n}\t{d}\n")

    doc = {
        "schema": 1,
        "description": "Reference digests for kernel spec v1. Generated independently in Python "
                       "(scripts/gen_refdata.py); CI verifies Rust, C and Kotlin engines agree.",
        "vectors": vectors,
    }
    with open(OUT_JSON, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, indent=2)
        f.write("\n")
    with open(OUT_TSV, "w", encoding="utf-8") as f:
        f.write("".join(tsv))
    print(f"refdata: {len(vectors)} vectors -> {os.path.relpath(OUT_JSON, ROOT)}, {os.path.relpath(OUT_TSV, ROOT)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
