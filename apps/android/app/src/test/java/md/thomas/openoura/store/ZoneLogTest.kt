package md.thomas.openoura.store

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoneLogTest {
    private val now = 1_800_000_000L
    private val autumn = 1_792_890_000L // 2026-10-25 01:00 UTC, when Copenhagen went back
    private val landed = 1_794_744_000L // 2026-11-15 12:00 UTC

    private fun at(offsets: List<Pair<Long, Double>>, unix: Long) = offsets.last { it.first <= unix }.second

    @Test
    fun `the clock changes of a zone are all there`() {
        val offsets = ZoneLog.offsets(listOf(ZoneLog.Entry(0, "Europe/Copenhagen")), now)
        assertEquals(2.0, at(offsets, autumn - 1), 0.0)
        assertEquals(1.0, at(offsets, autumn), 0.0)
        assertEquals(1.0, offsets.last().second, 0.0)
        assertEquals("none from the future", true, offsets.all { it.first <= now })
    }

    @Test
    fun `a trip moves the nights of the trip and no others`() {
        val log = listOf(
            ZoneLog.Entry(0, "Europe/Copenhagen"),
            ZoneLog.Entry(landed, "Europe/Istanbul"),
            ZoneLog.Entry(landed + 1_000_000, "Europe/Copenhagen"),
        )
        val offsets = ZoneLog.offsets(log, now)
        assertEquals(2.0, at(offsets, autumn - 1), 0.0)
        assertEquals(1.0, at(offsets, landed - 1), 0.0)
        assertEquals(3.0, at(offsets, landed), 0.0)
        assertEquals(1.0, at(offsets, landed + 1_000_000), 0.0)
    }

    @Test
    fun `half hour zones keep their half hour`() {
        assertEquals(5.5, ZoneLog.offsets(listOf(ZoneLog.Entry(0, "Asia/Kolkata")), now).last().second, 0.0)
    }

    @Test
    fun `the log reads back what it wrote, and passes over what it cannot read`() {
        val log = listOf(ZoneLog.Entry(0, "Europe/Copenhagen"), ZoneLog.Entry(landed, "Europe/Istanbul"))
        assertEquals(log, ZoneLog.parse(ZoneLog.format(log)))
        assertEquals(log, ZoneLog.parse("nonsense;${ZoneLog.format(log)};5|Atlantis/Centre;x|Asia/Tokyo"))
        assertEquals(emptyList<ZoneLog.Entry>(), ZoneLog.parse(""))
    }
}
