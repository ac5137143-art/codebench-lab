package dev.codebench.lab.engine

/** Aggregated statistics for one sample set (all values in nanoseconds). */
data class Stats(
    val n: Int,
    val min: Double,
    val max: Double,
    val mean: Double,
    val median: Double,
    val stddev: Double,
    val p95: Double,
    val p99: Double,
    val trimmedMean: Double,
    val outliersRemoved: Int,
)

/** Statistics matching cb-stats (crates/cb-stats): linear-interpolation percentiles + Tukey fences. */
object StatsMath {
    fun percentileSorted(sorted: DoubleArray, p: Double): Double {
        if (sorted.isEmpty()) return Double.NaN
        if (sorted.size == 1) return sorted[0]
        val rank = (p / 100.0) * (sorted.size - 1)
        val lo = kotlin.math.floor(rank).toInt()
        val hi = kotlin.math.ceil(rank).toInt()
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo)
    }

    fun summarize(samples: DoubleArray): Stats? {
        if (samples.isEmpty() || samples.any { !it.isFinite() }) return null
        val sorted = samples.sortedArray()
        val n = sorted.size
        var sum = 0.0
        for (v in sorted) sum += v
        val mean = sum / n
        var sq = 0.0
        for (v in sorted) {
            val d = v - mean
            sq += d * d
        }
        val stddev = kotlin.math.sqrt(sq / n)
        val q1 = percentileSorted(sorted, 25.0)
        val q3 = percentileSorted(sorted, 75.0)
        val iqr = q3 - q1
        val lo = q1 - 1.5 * iqr
        val hi = q3 + 1.5 * iqr
        var keptSum = 0.0
        var kept = 0
        for (v in sorted) {
            if (v >= lo && v <= hi) {
                keptSum += v
                kept++
            }
        }
        return Stats(
            n = n,
            min = sorted[0],
            max = sorted[n - 1],
            mean = mean,
            median = percentileSorted(sorted, 50.0),
            stddev = stddev,
            p95 = percentileSorted(sorted, 95.0),
            p99 = percentileSorted(sorted, 99.0),
            trimmedMean = if (kept > 0) keptSum / kept else mean,
            outliersRemoved = n - kept,
        )
    }
}
