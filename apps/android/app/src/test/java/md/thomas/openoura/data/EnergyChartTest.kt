package md.thomas.openoura.data

import md.thomas.openoura.ui.clockOf
import md.thomas.openoura.ui.overnight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EnergyChartTest {
    // A clock an hour ahead of UTC.
    private val offset = { _: Double -> 3600.0 }
    private fun unix(date: String, hour: Double) = LocalDate.parse(date).toEpochDay() * 86_400.0 + (hour - 1) * 3600
    private fun day(date: String, bed: Double, woke: Double, end: Double, whole: Boolean = true) = ((end - woke) * 4).toInt().let { n ->
        EnergyDay(
            sleptFrom = unix(date, bed), wokeUnix = unix(date, woke), endUnix = unix(date, end), start = 80.0, now = 80.0 - n,
            levels = List(n + 1) { 80.0 - it }, kinds = "m".repeat(n), heights = List(n) { 40.0 }, whole = whole,
        )
    }
    private val days = mapOf(
        "2026-05-01" to day("2026-05-01", -1.0, 7.0, 23.0),
        "2026-05-02" to day("2026-05-02", -1.0, 6.0, 18.0, whole = false),
    )

    @Test
    fun `a day runs from midnight to midnight with the night before it`() {
        val c = EnergyChart(days, "2026-05-02", offset)
        assertEquals(24.0, c.hours, 1e-9)
        assertEquals(EnergyChart.Point(6.0, 80.0), c.awake.single().first())
        assertEquals(18.0, c.awake.single().last().hour, 1e-9)
        assertEquals(listOf(0.0..6.0), c.asleep)
        assertEquals(EnergyChart.Point(-1.0, 16.0) to EnergyChart.Point(6.0, 80.0), c.nights.single())
        assertEquals(48, c.quarters.size)
        assertEquals(64.0, overnight(Summary(energy = days), "2026-05-02")!!, 1e-9)
        assertNull(overnight(Summary(energy = days), "2026-05-01"))
    }

    @Test
    fun `the evening before midnight already shows the sleep that began there`() {
        assertEquals(listOf(0.0..7.0, 23.0..24.0), EnergyChart(days, "2026-05-01", offset).asleep)
    }

    @Test
    fun `a day that went on past midnight keeps its end, and the next begins with it`() {
        val late = mapOf("2026-05-01" to day("2026-05-01", -1.0, 8.0, 25.5), "2026-05-02" to day("2026-05-02", 1.5, 9.0, 20.0))
        val first = EnergyChart(late, "2026-05-01", offset)
        assertEquals(26.0, first.hours, 1e-9)
        assertEquals(25.5, first.awake.last().last().hour, 1e-9)
        val second = EnergyChart(late, "2026-05-02", offset)
        assertEquals(listOf(0.0, 9.0), second.awake.map { it.first().hour })
        assertEquals(24.0, second.hours, 1e-9)
    }

    @Test
    fun `a missing night is not drawn as one`() {
        val gap = days.mapValues { (d, e) -> if (d == "2026-05-01") e.copy(whole = false) else e }
        assertTrue(EnergyChart(gap, "2026-05-02", offset).nights.isEmpty())
        assertTrue(EnergyChart(emptyMap(), "2026-05-02", offset).awake.isEmpty())
    }

    @Test
    fun `a touch reads the nearest quarter`() {
        val (point, quarter) = EnergyChart(days, "2026-05-02", offset).at(6.3)!!
        assertEquals("06:15", clockOf(point.hour))
        assertEquals('m', quarter!!.kind)
        assertNull(EnergyChart(days, "2026-05-02", offset).at(23.0)!!.second)
    }
}
