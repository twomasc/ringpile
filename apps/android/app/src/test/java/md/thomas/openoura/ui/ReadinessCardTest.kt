package md.thomas.openoura.ui

import md.thomas.openoura.data.Readiness
import md.thomas.openoura.data.ReadinessPart
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadinessCardTest {
    private val hrv = ReadinessPart("hrv", 48.0, 41.4, 52.0)

    @Test
    fun `it names what cost the most, and only when something did`() {
        val sleep = ReadinessPart("sleep", 90.0, 440.0, 450.0)
        assertEquals("Held back most by HRV: 41 ms, usually 52 ms", heldBack(Readiness(70.0, listOf(sleep, hrv))))
        assertEquals("Nothing stands out.", heldBack(Readiness(92.0, listOf(sleep))))
    }

    @Test
    fun `figures read with their units`() {
        assertEquals("7h 20m of 7h 30m", figure(ReadinessPart("sleep", 90.0, 440.0, 450.0)))
        assertEquals("35.4 °C, usually 35.0 °C", figure(ReadinessPart("temperature", 60.0, 35.4, 35.0)))
        assertEquals("3h 00m", figure(ReadinessPart("debt", 80.0, 180.0)))
    }
}
