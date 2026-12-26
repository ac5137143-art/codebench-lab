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
import math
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
    (5, 1), (5, 7), (5, 64),
    (6, 1), (6, 64), (6, 1000), (6, 65536),
    (7, 16), (7, 256),
    (8, 8), (8, 32),
    (9, 64), (9, 1024),
]
NAMES = ["int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot",
         "scene_render", "sha256", "ray_trace", "image_filter", "gpu_compute"]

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


def fnv_bytes(h: int, data: bytes) -> int:
    """FNV-1a over bytes starting from state h (used by kernels 5..8)."""
    for b in data:
        h ^= b
        h = (h * 0x100000001B3) & U64
    return h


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


# ---------------- kernel spec v1 (ids 5..8) ----------------

SCENE_W = 64
SCENE_H = 64


def scene_render(n: int) -> int:
    zbuf = [1e30] * (SCENE_W * SCENE_H)
    col = [0] * (SCENE_W * SCENE_H)
    s = 0x13579BDF
    for _ in range(n):
        vx = []
        vy = []
        vz = []
        for _v in range(3):
            s = (s * 1664525 + 1013904223) & U32; u1 = s / 4294967296.0
            s = (s * 1664525 + 1013904223) & U32; u2 = s / 4294967296.0
            s = (s * 1664525 + 1013904223) & U32; u3 = s / 4294967296.0
            x = u1 * 2.0 - 1.0
            y = u2 * 2.0 - 1.0
            z = 1.0 + u3 * 3.0
            vx.append((x / z + 1.0) * 32.0)
            vy.append((y / z + 1.0) * 32.0)
            vz.append(z)
        x0, x1, x2 = vx
        y0, y1, y2 = vy
        z0, z1, z2 = vz
        inten = 1.0 - (z0 + z1 + z2 - 3.0) / 9.0
        if inten < 0.0:
            inten = 0.0
        if inten > 1.0:
            inten = 1.0
        cval = int(inten * 255.0)
        minx = max(0, int(math.floor(min(x0, x1, x2))))
        maxx = min(SCENE_W - 1, int(math.ceil(max(x0, x1, x2))))
        miny = max(0, int(math.floor(min(y0, y1, y2))))
        maxy = min(SCENE_H - 1, int(math.ceil(max(y0, y1, y2))))
        if minx > maxx or miny > maxy:
            continue
        for py in range(miny, maxy + 1):
            cy = py + 0.5
            for px in range(minx, maxx + 1):
                cx = px + 0.5
                e0 = (x1 - x0) * (cy - y0) - (y1 - y0) * (cx - x0)
                e1 = (x2 - x1) * (cy - y1) - (y2 - y1) * (cx - x1)
                e2 = (x0 - x2) * (cy - y2) - (y0 - y2) * (cx - x2)
                inside = (e0 >= 0.0 and e1 >= 0.0 and e2 >= 0.0) or (e0 <= 0.0 and e1 <= 0.0 and e2 <= 0.0)
                if not inside:
                    continue
                area = e0 + e1 + e2
                if area == 0.0:
                    continue
                depth = (z0 * e1 + z1 * e2 + z2 * e0) / area
                idx = py * SCENE_W + px
                if depth < zbuf[idx]:
                    zbuf[idx] = depth
                    col[idx] = cval
    h = 0xCBF29CE484222325
    for i in range(SCENE_W * SCENE_H):
        d = 0xFFFFFFFF if zbuf[i] >= 1e29 else (int(zbuf[i] * 1024.0) & U32)
        h = fnv_bytes(h, struct.pack("<I", d))
        h = fnv_bytes(h, bytes([col[i]]))
    return h


SHA256_K = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]


def sha256_kernel(n: int) -> int:
    h = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19]
    total_bits = (n * 8) & U64
    msg = bytes(((i * 31 + 7) & 0xFF) for i in range(n))
    padded = msg + b"\x80"
    while len(padded) % 64 != 56:
        padded += b"\x00"
    padded += struct.pack(">Q", total_bits)
    for off in range(0, len(padded), 64):
        blk = padded[off:off + 64]
        w = [0] * 64
        for i in range(16):
            w[i] = struct.unpack(">I", blk[4 * i:4 * i + 4])[0]
        for i in range(16, 64):
            s0 = ((w[i - 15] >> 7) | (w[i - 15] << 25)) & U32
            s0 ^= ((w[i - 15] >> 18) | (w[i - 15] << 14)) & U32
            s0 ^= w[i - 15] >> 3
            s1 = ((w[i - 2] >> 17) | (w[i - 2] << 15)) & U32
            s1 ^= ((w[i - 2] >> 19) | (w[i - 2] << 13)) & U32
            s1 ^= w[i - 2] >> 10
            w[i] = (w[i - 16] + s0 + w[i - 7] + s1) & U32
        a, b, c, d, e, f, g, hh = h
        for i in range(64):
            S1 = ((e >> 6) | (e << 26)) & U32
            S1 ^= ((e >> 11) | (e << 21)) & U32
            S1 ^= ((e >> 25) | (e << 7)) & U32
            ch = (e & f) ^ ((~e & U32) & g)
            t1 = (hh + S1 + ch + SHA256_K[i] + w[i]) & U32
            S0 = ((a >> 2) | (a << 30)) & U32
            S0 ^= ((a >> 13) | (a << 19)) & U32
            S0 ^= ((a >> 22) | (a << 10)) & U32
            maj = (a & b) ^ (a & c) ^ (b & c)
            t2 = (S0 + maj) & U32
            hh, g, f, e, d, c, b, a = g, f, e, (d + t1) & U32, c, b, a, (t1 + t2) & U32
        for i, v in enumerate((a, b, c, d, e, f, g, hh)):
            h[i] = (h[i] + v) & U32
    return (h[0] << 32) | h[1]


RT_SPHERES = [
    (-1.5, 0.0, 4.0, 0.6), (0.0, 0.0, 5.0, 0.8), (1.5, 0.2, 4.5, 0.6), (-0.6, 1.0, 6.0, 0.5),
    (0.8, -0.9, 5.5, 0.5), (0.0, 1.2, 8.0, 1.0), (-2.0, -0.5, 7.0, 0.7), (1.2, 0.6, 7.5, 0.7),
]


def ray_trace(n: int) -> int:
    s = 0x2468ACE0
    hits = 0
    acc = 0.0
    for _ in range(n):
        s = (s * 1664525 + 1013904223) & U32; u1 = s / 4294967296.0
        s = (s * 1664525 + 1013904223) & U32; u2 = s / 4294967296.0
        s = (s * 1664525 + 1013904223) & U32; u3 = s / 4294967296.0
        dx = u1 * 2.0 - 1.0
        dy = u2 * 2.0 - 1.0
        dz = 1.0 + u3 * 3.0
        inv = 1.0 / math.sqrt(dx * dx + dy * dy + dz * dz)
        dx *= inv
        dy *= inv
        dz *= inv
        best = 1e30
        for (cx, cy, cz, r) in RT_SPHERES:
            ox = -cx
            oy = -cy
            oz = -cz
            b = ox * dx + oy * dy + oz * dz
            c = ox * ox + oy * oy + oz * oz - r * r
            disc = b * b - c
            if disc > 0.0:
                t = -b - math.sqrt(disc)
                if t > 0.01 and t < best:
                    best = t
        if best < 1e29:
            hits += 1
            acc += best
    h = 0xCBF29CE484222325
    h = fnv_bytes(h, struct.pack("<Q", hits))
    h = fnv_bytes(h, struct.pack("<Q", int(acc * 1e6) & U64))
    return h


def image_filter(n: int) -> int:
    img = [((i * 31 + 7) & 0xFF) for i in range(n * n)]
    tmp = [0] * (n * n)
    for y in range(n):
        for x in range(n):
            xl = x - 1 if x > 0 else 0
            xr = x + 1 if x < n - 1 else n - 1
            tmp[y * n + x] = (img[y * n + xl] + 2 * img[y * n + x] + img[y * n + xr]) >> 2
    out = [0] * (n * n)
    for y in range(n):
        yu = y - 1 if y > 0 else 0
        yd = y + 1 if y < n - 1 else n - 1
        for x in range(n):
            out[y * n + x] = (tmp[yu * n + x] + 2 * tmp[y * n + x] + tmp[yd * n + x]) >> 2
    h = 0xCBF29CE484222325
    for v in out:
        h = fnv_bytes(h, bytes([v]))
    return h


def gpu_compute(n: int) -> int:
    """CPU oracle for the GLES 3.1 compute kernel: two LCG+rotate steps per element."""
    acc = 0
    for i in range(n):
        x = (i * 31 + 7) & U32
        x = (x * 1664525 + 1013904223) & U32
        x = ((x << 13) | (x >> 19)) & U32
        x = (x * 1664525 + 1013904223) & U32
        x = ((x << 13) | (x >> 19)) & U32
        acc ^= x
    return acc


FUNCS = [int_sum, fp_poly, mem_copy, sort_kernel, mandelbrot,
         scene_render, sha256_kernel, ray_trace, image_filter, gpu_compute]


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
