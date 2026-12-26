package dev.codebench.lab

import dev.codebench.lab.engine.Kernels
import dev.codebench.lab.engine.StatsMath
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Cross-engine verification of kernel spec v1 on the JVM: every digest in tests/refdata.json
 * (generated independently in Python) must be reproduced by the Kotlin implementation.
 * The same vectors are checked for Rust and C in CI.
 */
class KernelSpecTest {
    private fun refdata(): JSONObject {
        val candidates = listOf(
            File("tests/refdata.json"),
            File("../tests/refdata.json"),
            File("../../tests/refdata.json"),
        )
        val f = candidates.firstOrNull { it.isFile }
        assertNotNull("tests/refdata.json not found (cwd=${File(".").absolutePath})", f)
        return JSONObject(f!!.readText())
    }

    @Test
    fun kotlinDigestsMatchReferenceVectors() {
        val root = refdata()
        val vectors = root.getJSONArray("vectors")
        assertTrue("expected at least 20 vectors", vectors.length() >= 20)
        for (i in 0 until vectors.length()) {
            val v = vectors.getJSONObject(i)
            val id = v.getInt("id")
            val n = v.getLong("n")
            val expected = v.getString("digest")
            val actual = java.lang.Long.toUnsignedString(Kernels.digest(id, n))
            assertEquals("kernel ${v.getString("kernel")} n=$n", expected, actual)
        }
    }

    @Test
    fun statsMatchReferenceSemantics() {
        val s = StatsMath.summarize(doubleArrayOf(10.0, 20.0, 30.0, 40.0))!!
        assertEquals(25.0, s.mean, 1e-12)
        assertEquals(25.0, s.median, 1e-12)
        assertEquals(10.0, s.min, 0.0)
        assertEquals(40.0, s.max, 0.0)
        assertEquals(kotlin.math.sqrt(125.0), s.stddev, 1e-12)
        val trimmed = mutableListOf<Double>()
        for (i in 0 until 100) trimmed.add(1000.0 + (i % 5))
        trimmed.add(1_000_000.0)
        val ts = StatsMath.summarize(trimmed.toDoubleArray())!!
        assertEquals(1, ts.outliersRemoved)
        assertTrue(ts.trimmedMean < 1100.0)
    }

    @Test
    fun invalidInputGivesNull() {
        assertEquals(null, StatsMath.summarize(DoubleArray(0)))
        assertEquals(null, StatsMath.summarize(doubleArrayOf(1.0, Double.NaN)))
    }
}
