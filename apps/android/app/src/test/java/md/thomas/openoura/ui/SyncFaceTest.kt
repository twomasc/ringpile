package md.thomas.openoura.ui

import md.thomas.openoura.ble.Drain
import md.thomas.openoura.ble.DrainMeter
import md.thomas.openoura.ble.Trouble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncFaceTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun face(
        busy: Boolean = false, linked: Boolean = false, drain: Drain? = null,
        trouble: Trouble? = null, last: Long? = now - hour, nights: Boolean = true,
    ) = syncFace(busy, linked, drain, trouble, last, nights, now)

    @Test
    fun `a sync says how far it is`() {
        assertEquals("Looking for the ring", face(busy = true).title)
        assertEquals("Connected", face(busy = true, linked = true).title)
        val f = face(busy = true, linked = true, drain = Drain(0.4f, 12_345, 150))
        assertEquals("Fetching your data", f.title)
        assertEquals("About 3 min left · 12,345 readings so far", f.line)
    }

    @Test
    fun `an old failure does not show while a sync runs`() {
        assertEquals(SyncFace.Mood.WORKING, face(busy = true, trouble = Trouble.INTERRUPTED).mood)
    }

    @Test
    fun `a worn ring out of reach is no alarm until a day has gone`() {
        assertEquals(SyncFace.Mood.QUIET, face(trouble = Trouble.OUT_OF_REACH).mood)
        assertEquals(SyncFace.Mood.PROBLEM, face(trouble = Trouble.OUT_OF_REACH, last = now - 30 * hour).mood)
        assertEquals("Can't find the ring", face(trouble = Trouble.OUT_OF_REACH, last = null).title)
    }

    @Test
    fun `synced is only up to date when there is something to look at`() {
        assertEquals("Up to date", face().title)
        assertEquals("Connected and synced", face(nights = false).title)
        assertEquals("Connected", face(last = null, nights = false).title)
        assertEquals("Time for a sync", face(last = now - 30 * hour).title)
    }

    @Test
    fun `every kind of trouble says what to do`() {
        for (t in Trouble.entries) assertTrue(t.name, face(trouble = t, last = null).line.length > 20)
    }

    @Test
    fun `the meter measures each round from its own start`() {
        val m = DrainMeter()
        assertNull(m.at(0uL, 0, null).fraction)
        assertEquals(0f, m.at(1000uL, 5, null).fraction!!, 0.001f)
        assertEquals(0.75f, m.at(250uL, 50, null).fraction!!, 0.001f)
        assertEquals(0f, m.at(4000uL, 60, null).fraction!!, 0.001f)
        assertEquals(1f, m.at(0uL, 90, null).fraction!!, 0.001f)
    }
}
