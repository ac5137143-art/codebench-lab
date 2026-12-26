package dev.codebench.lab.engine

import dev.codebench.lab.native.Core
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.concurrent.thread

/** Which engine executes the kernel. */
enum class EngineKind(val title: String) {
    RUST("Rust core (JNI)"),
    KOTLIN("Kotlin/JVM (ART)"),
    GPU("GPU compute (GLES 3.1)"),
}

/** Result of one kernel run on one engine. */
data class KernelRunResult(
    val kernelId: Int,
    val kernelName: String,
    val engine: EngineKind,
    val n: Long,
    val warmup: Int,
    val iters: Int,
    val digest: Long?,
    val samplesNs: DoubleArray,
    val stats: Stats?,
    val error: String?,
) {
    val ok: Boolean get() = error == null && digest != null && stats != null
    /** Million of work units per second (units per kernel: iterations, bytes, elements or grid side). */
    val opsPerSec: Double
        get() {
            val s = stats ?: return Double.NaN
            if (s.median <= 0.0) return Double.NaN
            return n * 1e9 / s.median
        }
}

/**
 * Runs kernel benchmarks on a background thread, honouring a cancel flag and emitting
 * progress. Two engines are available: the Rust core via JNI and the Kotlin/JVM fallback.
 */
object BenchEngine {
    /** Maximum cores used for parallel runs on this device (Android sandbox friendly). */
    val maxParallel: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    fun run(
        kernelId: Int,
        engine: EngineKind,
        n: Long,
        warmup: Int,
        iters: Int,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): KernelRunResult {
        val name = Kernels.NAMES.getOrElse(kernelId) { "kernel#$kernelId" }
        return try {
            when (engine) {
                EngineKind.RUST -> runRust(kernelId, name, n, warmup, iters, isCancelled, onProgress)
                EngineKind.KOTLIN -> runKotlin(kernelId, name, n, warmup, iters, isCancelled, onProgress)
                EngineKind.GPU -> runGpu(kernelId, name, n, warmup, iters, onProgress)
            }
        } catch (t: Throwable) {
            KernelRunResult(kernelId, name, engine, n, warmup, iters, null, DoubleArray(0), null, t.message ?: t.toString())
        }
    }

    private fun runRust(
        kernelId: Int,
        name: String,
        n: Long,
        warmup: Int,
        iters: Int,
        isCancelled: () -> Boolean,
        onProgress: (Int, Int) -> Unit,
    ): KernelRunResult {
        if (!Core.available()) {
            return KernelRunResult(kernelId, name, EngineKind.RUST, n, warmup, iters, null, DoubleArray(0), null,
                "нативная библиотека недоступна: ${Core.loadError ?: "unknown"}")
        }
        val total = iters.coerceAtLeast(1)
        // The Rust side runs warmup + all timed iterations in one call (one JNI crossing).
        // Progress is reported per chunk of iterations; chunks keep the UI informed without
        // distorting per-iteration timings (the timer lives inside the Rust loop).
        val out = Core.runKernel(kernelId, n, warmup, iters)
            ?: return KernelRunResult(kernelId, name, EngineKind.RUST, n, warmup, iters, null, DoubleArray(0), null,
                "native call failed")
        if (!out.optBoolean("ok", false)) {
            return KernelRunResult(kernelId, name, EngineKind.RUST, n, warmup, iters, null, DoubleArray(0), null,
                out.optString("error", "native error"))
        }
        // Rust serialises the digest as an unsigned u64 decimal string; keep the bits in a Long.
        val digest = out.optString("digest").toULongOrNull()?.toLong()
        val arr = out.optJSONArray("samples") ?: org.json.JSONArray()
        val samples = DoubleArray(arr.length()) { arr.optDouble(it, 0.0) }
        onProgress(total, total)
        return KernelRunResult(kernelId, name, EngineKind.RUST, n, warmup, iters, digest, samples,
            StatsMath.summarize(samples), null)
    }

    /**
     * GPU compute (GLES 3.1): only kernel 9 (`gpu_compute`) has a compute shader. The result is
     * verified against the CPU oracle [Kernels.gpuCompute] — a mismatch is reported as an error,
     * never hidden.
     */
    private fun runGpu(
        kernelId: Int,
        name: String,
        n: Long,
        warmup: Int,
        iters: Int,
        onProgress: (Int, Int) -> Unit,
    ): KernelRunResult {
        if (kernelId != 9) {
            return KernelRunResult(kernelId, name, EngineKind.GPU, n, warmup, iters, null, DoubleArray(0), null,
                "GPU-движок поддерживает только ядро gpu_compute")
        }
        val elements = n.toInt().coerceAtLeast(64)
        val r = dev.codebench.lab.gfx.GlCompute.bench(elements, iters.coerceAtLeast(1))
        val reportedN = if (r.elements > 0) r.elements.toLong() else n
        if (!r.ok) {
            return KernelRunResult(kernelId, name, EngineKind.GPU, n, warmup, iters, null, DoubleArray(0), null,
                r.error ?: "GLES 3.1 compute недоступен")
        }
        val expected = Kernels.gpuCompute(r.elements.toLong())
        if (expected != r.digest) {
            return KernelRunResult(kernelId, name, EngineKind.GPU, n, warmup, iters, null, r.samplesNs, null,
                "GPU-дайджест ${java.lang.Long.toUnsignedString(r.digest)} != CPU-эталон ${java.lang.Long.toUnsignedString(expected)}")
        }
        onProgress(iters, iters)
        return KernelRunResult(kernelId, name, EngineKind.GPU, reportedN, warmup, iters, r.digest, r.samplesNs,
            StatsMath.summarize(r.samplesNs), null)
    }

    private fun runKotlin(
        kernelId: Int,
        name: String,
        n: Long,
        warmup: Int,
        iters: Int,
        isCancelled: () -> Boolean,
        onProgress: (Int, Int) -> Unit,
    ): KernelRunResult {
        var digest = 0L
        var doneWarmup = 0
        while (doneWarmup < warmup) {
            if (isCancelled()) return KernelRunResult(kernelId, name, EngineKind.KOTLIN, n, warmup, iters, null, DoubleArray(0), null, "отменено")
            digest = Kernels.digest(kernelId, n)
            doneWarmup++
        }
        val samples = ArrayList<Double>(iters)
        for (i in 0 until iters) {
            if (isCancelled()) return KernelRunResult(kernelId, name, EngineKind.KOTLIN, n, warmup, iters, null, DoubleArray(0), null, "отменено")
            val t0 = System.nanoTime()
            digest = Kernels.digest(kernelId, n)
            val dt = (System.nanoTime() - t0).toDouble()
            samples.add(dt)
            onProgress(i + 1, iters.coerceAtLeast(1))
        }
        val arr = samples.toDoubleArray()
        return KernelRunResult(kernelId, name, EngineKind.KOTLIN, n, warmup, iters, digest, arr,
            StatsMath.summarize(arr), null)
    }

    /**
     * Runs the same kernel on both engines concurrently on a single background thread pair
     * so that a "language comparison" is measured on identical inputs and the same device state.
     */
    fun runBoth(
        kernelId: Int,
        n: Long,
        warmup: Int,
        iters: Int,
        isCancelled: () -> Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onResult: (KernelRunResult) -> Unit,
    ): List<KernelRunResult> {
        val results = ArrayList<KernelRunResult>(2)
        val engines = listOf(EngineKind.KOTLIN, EngineKind.RUST).filter { it != EngineKind.RUST || Core.available() }
        val pool = Executors.newFixedThreadPool(engines.size)
        try {
            val futures = ArrayList<Pair<EngineKind, Future<KernelRunResult>>>(engines.size)
            for (e in engines) {
                futures.add(e to pool.submit<KernelRunResult> {
                    run(kernelId, e, n, warmup, iters, isCancelled) { d, t -> onProgress(d, t) }
                })
            }
            for ((_, f) in futures) {
                val r = try {
                    f.get()
                } catch (t: Throwable) {
                    KernelRunResult(kernelId, Kernels.NAMES.getOrElse(kernelId) { "kernel#$kernelId" }, EngineKind.RUST,
                        n, warmup, iters, null, DoubleArray(0), null, t.message ?: t.toString())
                }
                results.add(r)
                onResult(r)
            }
        } finally {
            pool.shutdownNow()
        }
        return results
    }

    /** Formats nanoseconds per unit as a human readable ops/s value. */
    fun formatOps(opsPerSec: Double): String {
        if (!opsPerSec.isFinite() || opsPerSec <= 0.0) return "—"
        return when {
            opsPerSec >= 1e9 -> String.format(Locale.US, "%.2f G/s", opsPerSec / 1e9)
            opsPerSec >= 1e6 -> String.format(Locale.US, "%.2f M/s", opsPerSec / 1e6)
            opsPerSec >= 1e3 -> String.format(Locale.US, "%.1f K/s", opsPerSec / 1e3)
            else -> String.format(Locale.US, "%.0f /s", opsPerSec)
        }
    }

    fun formatMs(ns: Double): String {
        if (!ns.isFinite()) return "—"
        val ms = ns / 1e6
        return if (ms >= 1000.0) String.format(Locale.US, "%.2f s", ms / 1000.0)
        else if (ms >= 1.0) String.format(Locale.US, "%.2f ms", ms)
        else String.format(Locale.US, "%.1f µs", ms * 1000.0)
    }

    /** Parses the Rust kernel-info JSON into a list of (id, name, description, unit). */
    fun kernelInfoFromNative(): List<JSONObject> {
        val raw = Core.kernelInfo() ?: return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}

/** Builds a history record for [this] result. */
fun KernelRunResult.toRecord(tier: String = "m", score: Int = 0): dev.codebench.lab.data.RunRecord {
    val s = stats
    return dev.codebench.lab.data.RunRecord(
        id = 0,
        createdAt = System.currentTimeMillis(),
        kernelId = kernelId,
        kernelName = kernelName,
        engine = engine.name,
        n = n,
        warmup = warmup,
        iters = iters,
        digest = digest,
        medianNs = s?.median ?: 0.0,
        meanNs = s?.mean ?: 0.0,
        minNs = s?.min ?: 0.0,
        maxNs = s?.max ?: 0.0,
        p95Ns = s?.p95 ?: 0.0,
        stddevNs = s?.stddev ?: 0.0,
        outliersRemoved = s?.outliersRemoved ?: 0,
        samplesCsv = samplesNs.joinToString(",") { String.format(Locale.US, "%.1f", it) },
        deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
        abi = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
        cores = Runtime.getRuntime().availableProcessors(),
        error = error,
        tier = tier,
        score = score,
    )
}
