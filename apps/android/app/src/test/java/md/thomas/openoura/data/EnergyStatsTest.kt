package md.thomas.openoura.data

import kotlinx.serialization.json.Json
import md.thomas.openoura.ui.againstUsual
import md.thomas.openoura.ui.signed
import md.thomas.openoura.ui.tookTheMost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyStatsTest {
    private fun day(start: Double, whole: Boolean = true, quarters: Int = 4) = EnergyDay(
        wokeUnix = 1000.0, start = start, now = start - quarters, levels = List(quarters + 1) { start - it }, awake = 3.0, movement = 1.0, whole = whole,
    )
    private fun days(n: Int) = (1..n).associate { "2026-05-%02d".format(it) to day(80.0 + it % 3) }

    @Test
    fun `the usual day waits for seven whole ones and never looks ahead`() {
        assertTrue(EnergyStats(days(6)).usualBefore("2026-05-20").isEmpty())
        assertTrue(EnergyStats(days(10)).usualBefore("2026-05-05").isEmpty())
        assertTrue(EnergyStats(days(9).mapValues { it.value.copy(whole = false) }).usualBefore("2026-05-20").isEmpty())
        assertEquals(listOf(81.0, 80.0, 79.0, 78.0, 77.0), EnergyStats(days(9)).usualBefore("2026-05-20"))
    }

    @Test
    fun `the usual day ends where most days do`() {
        val mixed = days(20).mapValues { (d, _) -> day(80.0, quarters = if (d > "2026-05-12") 9 else 4) }
        assertEquals(5, EnergyStats(mixed).usualBefore("2026-05-25").size)
    }

    @Test
    fun `a day is set against the usual one at the same time after waking`() {
        val usual = listOf(81.0, 80.0, 79.0, 78.0, 77.0)
        assertEquals("About as usual this long after waking.", againstUsual(day(82.0), usual))
        assertEquals("9 more than usual this long after waking.", againstUsual(day(90.0, quarters = 2), usual))
        assertEquals("11 less than usual this long after waking.", againstUsual(day(70.0), usual))
        assertNull(againstUsual(day(70.0, quarters = 9), usual))
    }

    @Test
    fun `what took the most is named`() {
        assertEquals("Most on being awake: 3", tookTheMost(day(80.0)))
        assertEquals("The day has just begun.", tookTheMost(EnergyDay(start = 80.0, now = 80.0)))
        assertEquals(listOf("-3", "+3", "0"), listOf(-3.2, 2.6, -0.2).map(::signed))
    }

    @Test
    fun `only days followed to the night are in the trend and the average`() {
        val s = Summary(energy = mapOf("2026-05-02" to day(80.0), "2026-05-01" to day(70.0), "2026-05-03" to day(90.0, whole = false)))
        assertEquals(listOf(66.0, 76.0), VitalKind.ENERGY.series(s).map { it.value })
        assertEquals(75.0, EnergyStats.average(s.energy.values.toList())!!.start, 1e-9)
        assertNull(EnergyStats.average(listOf(day(90.0, whole = false))))
    }

    @Test
    fun `it reads what the core writes`() {
        val e = Json { ignoreUnknownKeys = true }.decodeFromString<EnergyDay>(
            """{"woke_unix":1000,"end_unix":1900,"start":83.0,"now":60.0,"levels":[83.0,60.0],"awake":0.5,"movement":22.1,"pulse":0.0,"rest":0.0,"blind_min":15,"whole":false}"""
        )
        assertEquals(listOf(Sample(1000.0, 83.0), Sample(1900.0, 60.0)), e.samples)
        assertEquals("Enough left", e.word)
    }
}
