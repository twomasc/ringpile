package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the core really sends (`cargo run -p oura-core --example phone_summary`, synthetic data). */
class PhoneSummaryTest {
    private val summary = SummaryJson.decodeFromString(
        Summary.serializer(),
        javaClass.getResource("/phone-summary.json")!!.readText(),
    )

    @Test
    fun `the core's own sleep figures arrive`() {
        val night = summary.nights.first()
        assertTrue(night.estimated)
        assertEquals(426.5, night.metrics!!.asleepMin, 0.01)
        assertEquals(2, night.metrics!!.awakenings)
        assertTrue(night.autonomic!!.any)
        assertTrue(night.sleepScore!!.score!! in 1.0..100.0)
        assertTrue(night.stagesFull!!.size > night.stages!!.size)
        assertEquals("2026-12-23", summary.wakeYmd(night))
    }

    @Test
    fun `so do the symptom signs, the sleep debt and the active minutes`() {
        assertEquals(4, summary.symptoms!!.biomarkers.size)
        assertTrue(summary.sleepDebt!!.valid)
        assertEquals(106, summary.activityDaily.toSortedMap().values.last().activeMin)
        assertTrue(summary.device!!.syncedUnix!! > 1_700_000_000)
    }
}
