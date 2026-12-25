package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingFeatureTest {
    @Test
    fun `the pulse in exercise brings the step sensor with it, and goes with it`() {
        assertEquals(mapOf(RingFeature.STEPS to true, RingFeature.EXERCISE to true), RingFeature.change(RingFeature.EXERCISE, true))
        assertEquals(mapOf(RingFeature.EXERCISE to false), RingFeature.change(RingFeature.EXERCISE, false))
        assertEquals(mapOf(RingFeature.STEPS to false, RingFeature.EXERCISE to false), RingFeature.change(RingFeature.STEPS, false))
    }

    private val now = 1_000_000.0
    private fun said(s: FeatureState, last: Double?) = s.said(last, now) { "1 h ago" }

    @Test
    fun `readings that arrive count for more than what the ring says`() {
        for (mode in listOf(null, 0, 1, 7)) {
            assertTrue(FeatureState(null, mode, false).shown(now - 3_600, now))
            assertEquals("Last reading 1 h ago.", said(FeatureState(true, mode, false), now - 3_600))
        }
        assertFalse(FeatureState(false, 1, false).shown(now - 3_600, now))
    }

    @Test
    fun `a ring that never answers is not a fault`() {
        val silent = FeatureState(null, null, false)
        assertFalse(silent.shown(null, now))
        assertNull(said(silent, null))
        assertTrue(said(FeatureState(true, null, false), null)!!.startsWith("No readings yet."))
        assertTrue(said(FeatureState(true, 0, false), now - 5 * 86_400)!!.startsWith("No readings yet."))
    }
}
