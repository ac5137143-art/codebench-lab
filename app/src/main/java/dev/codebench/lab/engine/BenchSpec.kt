package dev.codebench.lab.engine

import java.util.Locale

/**
 * Benchmark suite v2: the five kernel-spec-v1 kernels, three size tiers, 0..1000 score and
 * letter grades (S/A/B/C/D).
 *
 * Two independent scores are reported per kernel+tier:
 *  - [referenceScore]: absolute, against a calibrated reference table (1000 = reference),
 *    log-scaled so that every 120 points is one doubling of speed;
 *  - [relativeScore]: device-relative, 1000 = the best median stored on this device for the
 *    same kernel+tier (any engine), i.e. "how close to the best result here".
 *
 * The overall suite score is the weight-averaged mean of per-kernel [referenceScore]s (weights
 * approximate relative cost of one work unit so slow kernels are not drowned out by fast ones).
 */
enum class Tier(val id: String, val title: String, val scale: Double) {
    S("s", "S", 0.25),
    M("m", "M", 1.0),
    L("l", "L", 4.0);

    fun work(defaultN: Long): Long = (defaultN * scale).toLong().coerceAtLeast(1L)

    companion object {
        fun byId(id: String): Tier = entries.firstOrNull { it.id == id } ?: M
    }
}

enum class BenchGrade(val letter: String, val title: String) {
    S("S", "отлично"),
    A("A", "хорошо"),
    B("B", "средне"),
    C("C", "слабо"),
    D("D", "очень слабо");

    companion object {
        fun of(score: Int): BenchGrade = when {
            score >= 850 -> S
            score >= 700 -> A
            score >= 550 -> B
            score >= 400 -> C
            else -> D
        }
    }
}

/** One kernel of the suite. [id] matches kernel spec v1. */
data class KernelSpec(
    val id: Int,
    val name: String,
    val description: String,
    val unit: String,
    val defaultN: Long,
    val maxN: Long,
    /** Relative cost of one work unit compared with one iteration of int_sum. */
    val weight: Double,
    /** Median nanoseconds at n = defaultN on the primary test device (RMX3834, 4 GB). */
    val referenceNs: Double,
) {
    fun work(tier: Tier): Long = tier.work(defaultN).coerceAtMost(maxN)
}

object BenchSpec {
    /**
     * Reference medians are measured on the primary test device for engine "Rust core" at tier M
     * (see docs/BENCHMARKS.md). They only anchor the absolute score; the relative score and the
     * per-device bests are what matter for comparisons.
     */
    val kernels: List<KernelSpec> = listOf(
        KernelSpec(0, "int_sum", "Целочисленный LCG + rotate + xor", "итераций", 20_000_000, 2_000_000_000, 1.0, 55_000_000.0),
        KernelSpec(1, "fp_poly", "Полином f64 (без FMA-контракции)", "итераций", 5_000_000, 2_000_000_000, 3.2, 34_000_000.0),
        KernelSpec(2, "mem_copy", "Копирование буфера + FNV-1a u64", "байт", 1_048_576, 67_108_864, 0.09, 1_200_000.0),
        KernelSpec(3, "sort", "xorshift32 + heapsort (u32) + FNV-1a", "элементов", 200_000, 16_777_216, 30.0, 13_000_000.0),
        KernelSpec(4, "mandelbrot", "Фрактал n×n, до 60 итераций (f64)", "сторона сетки", 384, 4096, 900.0, 14_000_000.0),
    )

    val byId: Map<Int, KernelSpec> = kernels.associateBy { it.id }

    fun score(medianNs: Double, core: KernelSpec, n: Long): Int {
        if (medianNs <= 0.0 || !medianNs.isFinite() || core.referenceNs <= 0.0) return 0
        val refForN = core.referenceNs * (n.toDouble() / core.defaultN.toDouble())
        val ratio = refForN / medianNs
        val score = 500.0 + 120.0 * kotlin.math.log2(ratio)
        return score.toInt().coerceIn(0, 1000)
    }

    fun relativeScore(medianNs: Double, bestMedianNs: Double?): Int {
        if (medianNs <= 0.0 || !medianNs.isFinite()) return 0
        val best = bestMedianNs?.takeIf { it > 0.0 && it.isFinite() } ?: return 0
        return (best / medianNs * 1000.0).toInt().coerceIn(0, 1000)
    }

    fun aggregate(perKernelScore: Map<Int, Int>): Int {
        if (perKernelScore.isEmpty()) return 0
        var sum = 0.0
        var wsum = 0.0
        for ((id, sc) in perKernelScore) {
            val w = byId[id]?.weight ?: 1.0
            sum += sc * w
            wsum += w
        }
        return if (wsum > 0) (sum / wsum).toInt().coerceIn(0, 1000) else 0
    }

    fun formatScore(score: Int): String = String.format(Locale.US, "%d", score)
}
