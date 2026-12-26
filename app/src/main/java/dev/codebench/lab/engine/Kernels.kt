package dev.codebench.lab.engine

/**
 * Kotlin/JVM implementation of kernel spec v1 (see crates/cb-bench/src/lib.rs).
 *
 * Digests must be bit-identical to the Rust, C and Python reference implementations
 * (`tests/refdata.tsv`); the unit test `KernelSpecTest` checks all 20 reference vectors.
 * The Kotlin engine is the in-app fallback when the native library cannot be loaded and
 * provides the "Kotlin/JVM (ART)" comparator for language benchmark runs.
 */
object Kernels {
    const val KERNEL_COUNT = 10
    val NAMES = arrayOf(
        "int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot",
        "scene_render", "sha256", "ray_trace", "image_filter", "gpu_compute",
    )
    const val MANDELBROT_MAX_ITER = 60
    private val DEFAULT_N = longArrayOf(
        20_000_000L, 5_000_000L, 1_048_576L, 200_000L, 384L,
        100_000L, 4_194_304L, 500_000L, 512L, 262_144L,
    )
    private val MAX_N = longArrayOf(
        2_000_000_000L, 2_000_000_000L, 67_108_864L, 16_777_216L, 4096L,
        20_000_000L, 67_108_864L, 50_000_000L, 4096L, 4_000_000L,
    )

    fun defaultN(id: Int): Long = DEFAULT_N.getOrElse(id) { 1_000_000L }
    fun maxN(id: Int): Long = MAX_N.getOrElse(id) { 1_000_000_000L }

    private const val FNV_OFFSET = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    private val FNV_PRIME = 0x00000100000001b3L

    fun intSum(n: Long): Long {
        var x = 0x12345678
        var acc = 0
        var i = 0L
        while (i < n) {
            x = x * 1664525 + 1013904223
            acc = acc xor Integer.rotateLeft(x, 13)
            i++
        }
        return acc.toLong() and 0xFFFFFFFFL // u32 -> unsigned value in Long
    }

    fun fpPoly(n: Long): Long {
        var x = 0.5
        var acc = 0.0
        var i = 0L
        while (i < n) {
            val t = x * 1.0000001
            x = t - 0.0000001
            acc += x * 0.9999999
            i++
        }
        return java.lang.Double.doubleToRawLongBits(acc)
    }

    private fun fnv1aWords(data: ByteArray): Long {
        var h = FNV_OFFSET
        val full = data.size - data.size % 8
        var i = 0
        while (i < full) {
            var w = 0L
            var k = 0
            while (k < 8) {
                w = w or ((data[i + k].toLong() and 0xFFL) shl (8 * k))
                k++
            }
            h = h xor w
            h *= FNV_PRIME
            i += 8
        }
        while (i < data.size) {
            h = h xor (data[i].toLong() and 0xFFL)
            h *= FNV_PRIME
            i++
        }
        return h
    }

    fun memCopy(n: Long): Long {
        val len = n.toInt()
        val src = ByteArray(len)
        for (i in 0 until len) {
            src[i] = ((i * 31 + 7) and 0xFF).toByte()
        }
        val dst = src.copyOf()
        return fnv1aWords(dst)
    }

    private fun siftDown(a: IntArray, rootIn: Int, end: Int) {
        var root = rootIn
        while (true) {
            val left = 2 * root + 1
            if (left >= end) break
            var swap = root
            if (java.lang.Integer.compareUnsigned(a[swap], a[left]) < 0) swap = left
            val right = left + 1
            if (right < end && java.lang.Integer.compareUnsigned(a[swap], a[right]) < 0) swap = right
            if (swap == root) break
            val t = a[root]
            a[root] = a[swap]
            a[swap] = t
            root = swap
        }
    }

    fun sort(n: Long): Long {
        val len = n.toInt()
        val a = IntArray(len)
        var s = 0x9E3779B9.toInt()
        for (i in 0 until len) {
            s = s xor (s shl 13)
            s = s xor (s ushr 17)
            s = s xor (s shl 5)
            a[i] = s
        }
        if (len >= 2) {
            var start = len / 2 - 1
            while (start >= 0) {
                siftDown(a, start, len)
                start--
            }
            var end = len - 1
            while (end > 0) {
                val t = a[0]
                a[0] = a[end]
                a[end] = t
                siftDown(a, 0, end)
                end--
            }
        }
        var h = FNV_OFFSET
        for (v in a) {
            h = h xor (v.toLong() and 0xFFFFFFFFL)
            h *= FNV_PRIME
        }
        return h
    }

    fun mandelbrot(n: Long): Long {
        var total = 0L
        var py = 0L
        while (py < n) {
            var px = 0L
            while (px < n) {
                val cx = -2.0 + 3.0 * px.toDouble() / n.toDouble()
                val cy = -1.5 + 3.0 * py.toDouble() / n.toDouble()
                var zr = 0.0
                var zi = 0.0
                var k = 0
                while (k < MANDELBROT_MAX_ITER && zr * zr + zi * zi <= 4.0) {
                    val nzr = zr * zr - zi * zi + cx
                    val nzi = 2.0 * zr * zi + cy
                    zr = nzr
                    zi = nzi
                    k++
                }
                total += k.toLong()
                px++
            }
            py++
        }
        return total
    }

    /** Runs the digest of kernel [id] for work size [n]. */
    fun digest(id: Int, n: Long): Long = when (id) {
        0 -> intSum(n)
        1 -> fpPoly(n)
        2 -> memCopy(n)
        3 -> sort(n)
        4 -> mandelbrot(n)
        5 -> sceneRender(n)
        6 -> sha256(n)
        7 -> rayTrace(n)
        8 -> imageFilter(n)
        9 -> gpuCompute(n)
        else -> throw IllegalArgumentException("unknown kernel id $id")
    }

    // ---------------- kernel spec v1, ids 5..8 ----------------

    private const val FNV_OFFSET_U = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    private const val FNV_PRIME_U = 0x00000100000001b3L

    private fun fnvByte(hIn: Long, b: Int): Long {
        var h = hIn xor (b.toLong() and 0xFFL)
        h *= FNV_PRIME_U
        return h
    }

    private fun fnvU64le(hIn: Long, v: Long): Long {
        var h = hIn
        for (i in 0 until 8) h = fnvByte(h, ((v ushr (8 * i)) and 0xFFL).toInt())
        return h
    }

    private const val SCENE_W = 64
    private const val SCENE_H = 64

    /** Kernel 5: rasterise n triangles into a 64x64 z-buffered frame (f64). */
    fun sceneRender(n: Long): Long {
        val zbuf = DoubleArray(SCENE_W * SCENE_H) { 1e30 }
        val col = IntArray(SCENE_W * SCENE_H)
        var s = 0x13579BDF
        var tri = 0L
        while (tri < n) {
            val vx = DoubleArray(3)
            val vy = DoubleArray(3)
            val vz = DoubleArray(3)
            for (k in 0 until 3) {
                s = s * 1664525 + 1013904223
                val u1 = (s.toLong() and 0xFFFFFFFFL) / 4294967296.0
                s = s * 1664525 + 1013904223
                val u2 = (s.toLong() and 0xFFFFFFFFL) / 4294967296.0
                s = s * 1664525 + 1013904223
                val u3 = (s.toLong() and 0xFFFFFFFFL) / 4294967296.0
                val x = u1 * 2.0 - 1.0
                val y = u2 * 2.0 - 1.0
                val z = 1.0 + u3 * 3.0
                vx[k] = (x / z + 1.0) * 32.0
                vy[k] = (y / z + 1.0) * 32.0
                vz[k] = z
            }
            val x0 = vx[0]; val x1 = vx[1]; val x2 = vx[2]
            val y0 = vy[0]; val y1 = vy[1]; val y2 = vy[2]
            val z0 = vz[0]; val z1 = vz[1]; val z2 = vz[2]
            var inten = 1.0 - (z0 + z1 + z2 - 3.0) / 9.0
            if (inten < 0.0) inten = 0.0
            if (inten > 1.0) inten = 1.0
            val cval = (inten * 255.0).toInt() and 0xFF
            val minxd = minOf(x0, x1, x2); val maxxd = maxOf(x0, x1, x2)
            val minyd = minOf(y0, y1, y2); val maxyd = maxOf(y0, y1, y2)
            var minx = kotlin.math.floor(minxd).toInt()
            var maxx = kotlin.math.ceil(maxxd).toInt()
            var miny = kotlin.math.floor(minyd).toInt()
            var maxy = kotlin.math.ceil(maxyd).toInt()
            if (minx < 0) minx = 0
            if (miny < 0) miny = 0
            if (maxx > SCENE_W - 1) maxx = SCENE_W - 1
            if (maxy > SCENE_H - 1) maxy = SCENE_H - 1
            if (minx <= maxx && miny <= maxy) {
                var py = miny
                while (py <= maxy) {
                    val cy = py + 0.5
                    var px = minx
                    while (px <= maxx) {
                        val cx = px + 0.5
                        val e0 = (x1 - x0) * (cy - y0) - (y1 - y0) * (cx - x0)
                        val e1 = (x2 - x1) * (cy - y1) - (y2 - y1) * (cx - x1)
                        val e2 = (x0 - x2) * (cy - y2) - (y0 - y2) * (cx - x2)
                        val inside = (e0 >= 0.0 && e1 >= 0.0 && e2 >= 0.0) || (e0 <= 0.0 && e1 <= 0.0 && e2 <= 0.0)
                        if (inside) {
                            val area = e0 + e1 + e2
                            if (area != 0.0) {
                                val depth = (z0 * e1 + z1 * e2 + z2 * e0) / area
                                val idx = py * SCENE_W + px
                                if (depth < zbuf[idx]) {
                                    zbuf[idx] = depth
                                    col[idx] = cval
                                }
                            }
                        }
                        px++
                    }
                    py++
                }
            }
            tri++
        }
        var h = FNV_OFFSET_U
        for (i in 0 until SCENE_W * SCENE_H) {
            val d: Int = if (zbuf[i] == 1e30) -1 else (zbuf[i] * 1024.0).toLong().toInt()
            h = fnvByte(h, d and 0xFF)
            h = fnvByte(h, (d ushr 8) and 0xFF)
            h = fnvByte(h, (d ushr 16) and 0xFF)
            h = fnvByte(h, (d ushr 24) and 0xFF)
            h = fnvByte(h, col[i])
        }
        return h
    }

    private val SHA256_K = intArrayOf(
        1116352408, 1899447441, -1245643825, -373957723, 961987163, 1508970993, -1841331548, -1424204075,
        -670586216, 310598401, 607225278, 1426881987, 1925078388, -2132889090, -1680079193, -1046744716,
        -459576895, -272742522, 264347078, 604807628, 770255983, 1249150122, 1555081692, 1996064986,
        -1740746414, -1473132947, -1341970488, -1084653625, -958395405, -710438585, 113926993, 338241895,
        666307205, 773529912, 1294757372, 1396182291, 1695183700, 1986661051, -2117940946, -1838011259,
        -1564481375, -1474664885, -1035236496, -949202525, -778901479, -694614492, -200395387, 275423344,
        430227734, 506948616, 659060556, 883997877, 958139571, 1322822218, 1537002063, 1747873779,
        1955562222, 2024104815, -2067236844, -1933114872, -1866530822, -1538233109, -1090935817, -965641998,
    )

    private fun rotr(x: Int, n: Int): Int = (x ushr n) or (x shl (32 - n))

    private fun sha256Block(h: IntArray, blk: ByteArray, off: Int) {
        val w = IntArray(64)
        for (i in 0 until 16) {
            val p = off + 4 * i
            w[i] = ((blk[p].toInt() and 0xFF) shl 24) or ((blk[p + 1].toInt() and 0xFF) shl 16) or
                ((blk[p + 2].toInt() and 0xFF) shl 8) or (blk[p + 3].toInt() and 0xFF)
        }
        for (i in 16 until 64) {
            val s0 = rotr(w[i - 15], 7) xor rotr(w[i - 15], 18) xor (w[i - 15] ushr 3)
            val s1 = rotr(w[i - 2], 17) xor rotr(w[i - 2], 19) xor (w[i - 2] ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }
        var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]
        var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
        for (i in 0 until 64) {
            val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
            val ch = (e and f) xor (e.inv() and g)
            val t1 = hh + s1 + ch + SHA256_K[i] + w[i]
            val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val t2 = s0 + maj
            hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
        }
        h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
    }

    /** Kernel 6: SHA-256 over a virtual n-byte message `m[i] = (i*31+7) & 0xFF`; first 8 bytes as u64. */
    fun sha256(n: Long): Long {
        val h = intArrayOf(
            1779033703, -1150833019, 1013904242, -1521486534, 1359893119, -1694144372, 528734635, 1541459225,
        )
        var pos = 0L
        val blk = ByteArray(64)
        while (pos + 64 <= n) {
            for (i in 0 until 64) blk[i] = (((pos + i) * 31 + 7) and 0xFF).toByte()
            sha256Block(h, blk, 0)
            pos += 64
        }
        val rem = (n - pos).toInt()
        val tail = ByteArray(128)
        for (i in 0 until rem) tail[i] = (((pos + i) * 31 + 7) and 0xFF).toByte()
        tail[rem] = 0x80.toByte()
        val bits = n * 8
        val lenOff = if (rem + 9 <= 64) 56 else 120
        for (i in 0 until 8) tail[lenOff + i] = ((bits ushr (56 - 8 * i)) and 0xFF).toByte()
        sha256Block(h, tail, 0)
        if (rem + 9 > 64) sha256Block(h, tail, 64)
        return ((h[0].toLong() and 0xFFFFFFFFL) shl 32) or (h[1].toLong() and 0xFFFFFFFFL)
    }

    private val RT_SPHERES = arrayOf(
        doubleArrayOf(-1.5, 0.0, 4.0, 0.6), doubleArrayOf(0.0, 0.0, 5.0, 0.8),
        doubleArrayOf(1.5, 0.2, 4.5, 0.6), doubleArrayOf(-0.6, 1.0, 6.0, 0.5),
        doubleArrayOf(0.8, -0.9, 5.5, 0.5), doubleArrayOf(0.0, 1.2, 8.0, 1.0),
        doubleArrayOf(-2.0, -0.5, 7.0, 0.7), doubleArrayOf(1.2, 0.6, 7.5, 0.7),
    )

    /** Kernel 7: n primary rays against 8 spheres; digest over hit count and sum of t. */
    fun rayTrace(n: Long): Long {
        var s = 0x2468ACE0
        var hits = 0L
        var acc = 0.0
        var i = 0L
        while (i < n) {
            s = s * 1664525 + 1013904223
            val u1 = (s.toLong() and 0xFFFFFFFFL) / 4294967296.0
            s = s * 1664525 + 1013904223
            val u2 = (s.toLong() and 0xFFFFFFFFL) / 4294967296.0
            s = s * 1664525 + 1013904223
            val u3 = (s.toLong() and 0xFFFFFFFFL) / 4294967296.0
            var dx = u1 * 2.0 - 1.0
            var dy = u2 * 2.0 - 1.0
            var dz = 1.0 + u3 * 3.0
            val inv = 1.0 / kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            dx *= inv; dy *= inv; dz *= inv
            var best = 1e30
            for (sp in RT_SPHERES) {
                val ox = -sp[0]; val oy = -sp[1]; val oz = -sp[2]; val r = sp[3]
                val b = ox * dx + oy * dy + oz * dz
                val c = ox * ox + oy * oy + oz * oz - r * r
                val disc = b * b - c
                if (disc > 0.0) {
                    val t = -b - kotlin.math.sqrt(disc)
                    if (t > 0.01 && t < best) best = t
                }
            }
            if (best < 1e29) {
                hits++
                acc += best
            }
            i++
        }
        var h = FNV_OFFSET_U
        h = fnvU64le(h, hits)
        h = fnvU64le(h, (acc * 1e6).toLong())
        return h
    }

    /** Kernel 8: separable 1-2-1 filter over an n x n u8 image; digest = FNV-1a over result. */
    fun imageFilter(n: Long): Long {
        val len = n.toInt()
        val img = ByteArray(len * len)
        for (i in 0 until len * len) img[i] = ((i * 31 + 7) and 0xFF).toByte()
        val tmp = ByteArray(len * len)
        for (y in 0 until len) {
            for (x in 0 until len) {
                val xl = if (x > 0) x - 1 else 0
                val xr = if (x + 1 < len) x + 1 else len - 1
                tmp[y * len + x] = (((img[y * len + xl].toInt() and 0xFF) +
                    2 * (img[y * len + x].toInt() and 0xFF) +
                    (img[y * len + xr].toInt() and 0xFF)) shr 2).toByte()
            }
        }
        val out = ByteArray(len * len)
        for (y in 0 until len) {
            val yu = if (y > 0) y - 1 else 0
            val yd = if (y + 1 < len) y + 1 else len - 1
            for (x in 0 until len) {
                out[y * len + x] = (((tmp[yu * len + x].toInt() and 0xFF) +
                    2 * (tmp[y * len + x].toInt() and 0xFF) +
                    (tmp[yd * len + x].toInt() and 0xFF)) shr 2).toByte()
            }
        }
        var h = FNV_OFFSET_U
        for (b in out) h = fnvByte(h, b.toInt() and 0xFF)
        return h
    }

    /**
     * Kernel 9: CPU oracle for the GLES 3.1 compute kernel `gpu_compute`.
     * Two LCG+rotate steps per element over `data[i] = i*31+7`, digest = XOR of all outputs.
     * Bit-exact with the compute shader in gfx/GlCompute.kt and with Rust/C/Python.
     */
    fun gpuCompute(n: Long): Long {
        var acc = 0
        var i = 0L
        while (i < n) {
            var x = ((i * 31 + 7) and 0xFFFFFFFFL).toInt()
            x = x * 1664525 + 1013904223
            x = (x shl 13) or (x ushr 19)
            x = x * 1664525 + 1013904223
            x = (x shl 13) or (x ushr 19)
            acc = acc xor x
            i++
        }
        return acc.toLong() and 0xFFFFFFFFL
    }
}
