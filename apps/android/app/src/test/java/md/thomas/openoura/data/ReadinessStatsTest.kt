package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadinessStatsTest {
    private fun morning(score: Double, hrv: Double, sleep: Double) =
        Readiness(score, listOf(ReadinessPart("hrv", hrv, 50.0), ReadinessPart("sleep", sleep, 400.0)))

    private val three = listOf(morning(90.0, 95.0, 90.0), morning(60.0, 40.0, 80.0), morning(50.0, 45.0, 60.0))

    @Test
    fun `the costliest part comes first, with how often it was the one`() {
        val parts = ReadinessStats(three).parts
        assertEquals(listOf("hrv" to 2, "sleep" to 0), parts.map { it.key to it.heldBack })
        assertEquals(60.0, parts[0].average, 1e-9)
    }

    @Test
    fun `every morning has one word, and a good one is held back by nothing`() {
        assertEquals(listOf(1, 0, 1, 1), ReadinessStats(three).words.map { it.second })
        assertNull(three[0].heldBackBy)
    }

    @Test
    fun `readiness is a series like the others`() {
        val s = Summary(readiness = mapOf("2026-05-02" to three[1], "2026-05-01" to three[0]))
        assertEquals(listOf("2026-05-01", "2026-05-02"), VitalKind.READINESS.series(s).map { it.date })
        assertEquals("6", VitalKind.READINESS.said("6"))
        assertEquals("6 ms", VitalKind.HRV.said("6"))
    }
}
