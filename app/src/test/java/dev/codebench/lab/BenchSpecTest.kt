package dev.codebench.lab

import dev.codebench.lab.engine.BenchGrade
import dev.codebench.lab.engine.BenchSpec
import dev.codebench.lab.engine.Tier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deterministic checks of the scoring model (docs/BENCHMARKS.md, "Оценки и баллы"). */
class BenchSpecTest {
    @Test
    fun referenceMedianScoresFiveHundred() {
        val k = BenchSpec.byId[0]!!
        assertEquals(500, BenchSpec.score(k.referenceNs, k, k.defaultN))
    }

    @Test
    fun doublingSpeedAddsOneHundredTwentyPoints() {
        val k = BenchSpec.byId[3]!!
        val base = BenchSpec.score(k.referenceNs, k, k.defaultN)
        val doubled = BenchSpec.score(k.referenceNs / 2.0, k, k.defaultN)
        assertEquals(120, doubled - base)
    }

    @Test
    fun scoreIsMonotonicAndClamped() {
        val k = BenchSpec.byId[4]!!
        val slow = BenchSpec.score(k.referenceNs * 1_000_000.0, k, k.defaultN)
        val fast = BenchSpec.score(k.referenceNs / 1_000_000.0, k, k.defaultN)
        assertEquals(0, slow)
        assertEquals(1000, fast)
    }

    @Test
    fun scoreScalesWithN() {
        val k = BenchSpec.byId[1]!!
        // Twice the work at twice the time is the same score.
        val a = BenchSpec.score(k.referenceNs, k, k.defaultN)
        val b = BenchSpec.score(k.referenceNs * 2.0, k, k.defaultN * 2)
        assertEquals(a, b)
    }

    @Test
    fun gradesFollowThresholds() {
        assertEquals(BenchGrade.S, BenchGrade.of(900))
        assertEquals(BenchGrade.A, BenchGrade.of(750))
        assertEquals(BenchGrade.B, BenchGrade.of(600))
        assertEquals(BenchGrade.C, BenchGrade.of(450))
        assertEquals(BenchGrade.D, BenchGrade.of(100))
    }

    @Test
    fun aggregateIsWeightedMean() {
        val allSame = BenchSpec.kernels.associate { it.id to 700 }
        assertEquals(700, BenchSpec.aggregate(allSame))
        val onlyHeavy = mapOf(4 to 900)
        assertEquals(900, BenchSpec.aggregate(onlyHeavy))
    }

    @Test
    fun relativeScoreUsesBestMedian() {
        assertEquals(1000, BenchSpec.relativeScore(10.0, 10.0))
        assertEquals(500, BenchSpec.relativeScore(20.0, 10.0))
        assertEquals(0, BenchSpec.relativeScore(10.0, null))
    }

    @Test
    fun tiersScaleWorkAndStayInRange() {
        for (k in BenchSpec.kernels) {
            val s = k.work(Tier.S)
            val m = k.work(Tier.M)
            val l = k.work(Tier.L)
            assertTrue("${k.name}: tiers must grow", s < m && m <= l)
            assertTrue("${k.name}: max respected", l <= k.maxN)
        }
    }
}
