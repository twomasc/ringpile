package md.thomas.openoura.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTextTest {
    @Test
    fun `a stretch says when it ended, past midnight too`() {
        assertEquals("07:30 → 08:30", fromTo("07:30", 60))
        assertEquals("23:50 → 00:10", fromTo("23:50", 20))
        assertEquals("", fromTo("", 20))
    }

    @Test
    fun `the hours under a night never run into each other or the ends`() {
        val night = NightWindow(3, 495, 492) // 00:03 to 08:15
        fun labels(width: Float) = hourLabels(night, width, 50f, 50f) { 20f }
        assertEquals(listOf("01", "02", "03", "04", "05", "06", "07"), labels(1000f).map { it.second })
        for (width in 100..1000 step 20) {
            val got = labels(width.toFloat())
            assertTrue("$width: $got", got.zipWithNext().all { (a, b) -> b.first - a.first >= 20 })
            assertTrue("$width: $got", got.all { it.first >= 60 && it.first <= width - 60 })
        }
    }

    @Test
    fun `a profile is only saved whole`() {
        assertNull(missingIn("45", "178", "75", "10"))
        for (bad in listOf("", ".", "0", "999")) {
            assertNotNull(missingIn(bad, "178", "75", "10"))
            assertNotNull(missingIn("45", bad, "75", "10"))
            assertNotNull(missingIn("45", "178", bad, "10"))
            assertNotNull(missingIn("45", "178", "75", bad))
        }
    }

    @Test
    fun `a night's stages are drawn from one end to the other without a gap`() {
        val runs = stageRuns(listOf(4, 2, 2, 1, 1, 1, 3, 4))
        assertEquals(listOf(4, 2, 1, 3, 4), runs.map { it.stage })
        assertEquals(0f, runs.first().from)
        assertEquals(1f, runs.last().to)
        assertTrue(runs.zipWithNext().all { (a, b) -> a.to == b.from })
        assertEquals(emptyList<StageRun>(), stageRuns(emptyList()))
        assertEquals(listOf(3, 2, 1, 0), listOf(1, 2, 3, 4).map(::depth))
    }
}
