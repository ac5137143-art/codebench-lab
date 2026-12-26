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
        KernelSpec(0, "int_sum", "Целочисленный LCG + rotate + xor (u32)", "итераций", 20_000_000, 2_000_000_000, 1.0, 55_000_000.0),
        KernelSpec(1, "fp_poly", "Полином f64 (без FMA-контракции)", "итераций", 5_000_000, 2_000_000_000, 3.2, 34_000_000.0),
        KernelSpec(2, "mem_copy", "Копирование буфера + FNV-1a u64", "байт", 1_048_576, 67_108_864, 0.09, 1_200_000.0),
        KernelSpec(3, "sort", "xorshift32 + heapsort (u32) + FNV-1a", "элементов", 200_000, 16_777_216, 30.0, 13_000_000.0),
        KernelSpec(4, "mandelbrot", "Фрактал n×n, до 60 итераций (f64)", "сторона сетки", 384, 4096, 900.0, 14_000_000.0),
        KernelSpec(5, "scene_render", "Рендер сцены: n треугольников, 64×64, z-буфер, закраска", "треугольников", 100_000, 20_000_000, 120.0, 40_000_000.0),
        KernelSpec(6, "sha256", "SHA-256 потока n байт (шаблон i*31+7)", "байт", 4_194_304, 67_108_864, 5.0, 650_000.0),
        KernelSpec(7, "ray_trace", "Трассировка n лучей против 8 сфер (f64)", "лучей", 500_000, 50_000_000, 400.0, 30_000_000.0),
        KernelSpec(8, "image_filter", "Фильтр изображения n×n (1-2-1, 2 прохода) + FNV", "пикселей", 512, 4096, 1.5, 5_000_000.0),
        KernelSpec(9, "gpu_compute", "GPU compute (GLES 3.1 shader): 2×LCG-шаг над n элементами u32", "элементов", 262_144, 4_000_000, 0.5, 3_000_000.0),
    )

    /** Kernels that run on the CPU suite (gpu_compute runs only on the GPU). */
    val cpuKernels: List<KernelSpec> get() = kernels.filter { it.id != 9 }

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

    /** Human-readable Russian name of a kernel. */
    fun label(id: Int): String = when (id) {
        0 -> "int_sum — целочисленная арифметика"
        1 -> "fp_poly — плавающая точка f64"
        2 -> "mem_copy — память и копирование"
        3 -> "sort — сортировка (heapsort)"
        4 -> "mandelbrot — фрактал f64"
        5 -> "scene_render — рендер сцены"
        6 -> "sha256 — криптография (SHA-256)"
        7 -> "ray_trace — трассировка лучей"
        8 -> "image_filter — обработка изображения"
        9 -> "gpu_compute — вычисления на GPU (GLES 3.1)"
        else -> "kernel $id"
    }

    /** Benchmark category used for grouping and comparison profiles. */
    fun category(id: Int): String = when (id) {
        0, 1 -> "CPU"
        2 -> "Память"
        3 -> "Алгоритмы"
        4 -> "Числа"
        5 -> "Графика"
        6 -> "Криптография"
        7 -> "Графика"
        8 -> "Изображения"
        9 -> "GPU"
        else -> "Прочее"
    }

    /** Short display name for chips and rows. */
    fun shortName(id: Int): String = when (id) {
        5 -> "render"
        6 -> "sha256"
        7 -> "raytrace"
        8 -> "image"
        9 -> "gpu"
        else -> byId[id]?.name ?: "k$id"
    }

    /** Throughput unit label for OPS values, e.g. "треуг./с", "лучей/с", "МБ/с". */
    fun unitLabel(id: Int): String = when (id) {
        0, 1 -> "итер/с"
        2 -> "байт/с"
        3 -> "элем/с"
        4 -> "пикс/с"
        5 -> "треуг./с"
        6 -> "байт/с"
        7 -> "лучей/с"
        8 -> "пикс/с"
        9 -> "элем/с"
        else -> "ед/с"
    }

    /** Converts the raw work-unit rate to a display string in the kernel's natural units. */
    fun formatThroughput(id: Int, opsPerSec: Double): String {
        if (!opsPerSec.isFinite() || opsPerSec <= 0.0) return "—"
        if (id == 2 || id == 6) {
            val mib = opsPerSec / (1024.0 * 1024.0)
            return if (mib >= 1024.0) String.format(Locale.US, "%.2f ГиБ/с", mib / 1024.0)
            else String.format(Locale.US, "%.2f МиБ/с", mib)
        }
        val unit = unitLabel(id)
        return when {
            opsPerSec >= 1e9 -> String.format(Locale.US, "%.2f Г%s", opsPerSec / 1e9, unit)
            opsPerSec >= 1e6 -> String.format(Locale.US, "%.2f М%s", opsPerSec / 1e6, unit)
            opsPerSec >= 1e3 -> String.format(Locale.US, "%.1f К%s", opsPerSec / 1e3, unit)
            else -> String.format(Locale.US, "%.1f %s", opsPerSec, unit)
        }
    }}
