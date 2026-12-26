package dev.codebench.lab.engine

import dev.codebench.lab.data.ResultsDb

/** One scored kernel result inside a suite run. */
data class KernelScore(
    val kernelId: Int,
    val kernelName: String,
    val engine: EngineKind,
    val tier: Tier,
    val n: Long,
    val result: KernelRunResult,
    /** Absolute score 0..1000 against the reference table (see [BenchSpec.score]). */
    val score: Int,
    /** Device-relative score 0..1000 (1000 = best median on this device for the same kernel+tier). */
    val relative: Int,
) {
    val grade: BenchGrade get() = BenchGrade.of(score)
}

/** Result of a full suite (all kernels of one tier on one engine). */
data class SuiteResult(
    val tier: Tier,
    val engine: EngineKind,
    val scores: List<KernelScore>,
    val aggregate: Int,
    val elapsedMs: Long,
) {
    val grade: BenchGrade get() = BenchGrade.of(aggregate)
    val passed: Int get() = scores.count { it.result.ok }
}

/**
 * Runs the whole benchmark suite (all kernels for one tier) on a background executor and
 * computes scores. Every kernel is executed exactly like a single run (same warmup/iters,
 * same digest check), so results stay comparable with single-kernel runs in the history.
 */
object SuiteRunner {
    /**
     * Executes all kernels for [tier] on [engine].
     *
     * @param onProgress (doneKernels, totalKernels, currentKernelIndex, currentKernelProgress 0..1)
     * @param onKernel   called after every finished kernel on the worker thread
     */
    fun run(
        tier: Tier,
        engine: EngineKind,
        warmup: Int,
        iters: Int,
        db: ResultsDb?,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int, kernelIndex: Int, kernelFraction: Float) -> Unit = { _, _, _, _ -> },
        onKernel: (KernelScore) -> Unit = {},
    ): SuiteResult {
        val started = System.currentTimeMillis()
        // GPU kernel 9 is part of the suite only when the GPU engine is selected.
        val specs = if (engine == EngineKind.GPU) BenchSpec.kernels.filter { it.id == 9 } else BenchSpec.cpuKernels
        val out = ArrayList<KernelScore>(specs.size)
        val best = db?.bestMedianByKernel(tier.id, engine.name) ?: emptyMap()

        for ((index, spec) in specs.withIndex()) {
            if (isCancelled()) break
            val n = spec.work(tier)
            val res = BenchEngine.run(
                kernelId = spec.id,
                engine = engine,
                n = n,
                warmup = warmup,
                iters = iters,
                isCancelled = isCancelled,
                onProgress = { d, t -> onProgress(index, specs.size, index, d.toFloat() / t.coerceAtLeast(1)) },
            )
            val median = res.stats?.median ?: 0.0
            val score = if (res.ok) BenchSpec.score(median, spec, n) else 0
            val bestMedian = best[spec.id]
            val relative = if (res.ok) BenchSpec.relativeScore(median, bestMedian ?: median) else 0
            val ks = KernelScore(spec.id, spec.name, engine, tier, n, res, score, relative)
            out.add(ks)
            if (res.ok && db != null) {
                db.insert(res.toRecord(tier.id, score))
            }
            onKernel(ks)
            onProgress(index + 1, specs.size, index, 1f)
        }
        val perKernel = out.filter { it.result.ok }.associate { it.kernelId to it.score }
        return SuiteResult(tier, engine, out, BenchSpec.aggregate(perKernel), System.currentTimeMillis() - started)
    }

    /** Progress-weighted aggregate of a partial suite (for a live "running score"). */
    fun partialAggregate(scores: List<KernelScore>): Int =
        BenchSpec.aggregate(scores.filter { it.result.ok }.associate { it.kernelId to it.score })
}
