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
    const val KERNEL_COUNT = 5
    val NAMES = arrayOf("int_sum", "fp_poly", "mem_copy", "sort", "mandelbrot")
    const val MANDELBROT_MAX_ITER = 60
    private val DEFAULT_N = longArrayOf(20_000_000L, 5_000_000L, 1_048_576L, 200_000L, 384L)
    private val MAX_N = longArrayOf(2_000_000_000L, 2_000_000_000L, 67_108_864L, 16_777_216L, 4096L)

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
        else -> throw IllegalArgumentException("unknown kernel id $id")
    }
}
