package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTest {
    private val hour = 3600.0

    @Test
    fun `what is left counts on from the newest reading`() {
        val battery = Battery(atUnix = 0.0, pct = 50, hoursLeft = 72.0)
        assertEquals("About 3 days left", battery.left(0.0))
        assertEquals("About 24 hours left", battery.left(48 * hour))
        assertEquals("About an hour left", battery.left(71 * hour))
        assertEquals("Empty by now, or close to it", battery.left(80 * hour))
        assertEquals(72 * hour, battery.emptyAt!!, 0.1)
    }

    @Test
    fun `on the charger it is about when it is full`() {
        val battery = Battery(atUnix = 0.0, pct = 40, charging = true, minutesToFull = 65)
        assertEquals("Full in about 1h 05m", battery.left(0.0))
        assertEquals("Full in about 35 min", battery.left(1800.0))
        assertEquals("Full by now, if it is still on the charger", battery.left(2 * hour))
        assertEquals("Charging", battery.copy(minutesToFull = null).left(0.0))
        assertEquals("It was charging then", battery.copy(minutesToFull = null).left(20 * hour))
        assertNull(battery.emptyAt)
    }

    @Test
    fun `nothing known is nothing said`() {
        val battery = Battery(atUnix = 0.0, pct = 80)
        assertNull(battery.left(0.0))
        assertNull(battery.fullLasts)
        assertNull(battery.emptyToFull)
    }

    @Test
    fun `from full to empty and back`() {
        val battery = Battery(atUnix = 0.0, pct = 80, perDayNow = 30.0, perDayUsual = 20.0, perHour = 75.0)
        assertEquals("5 days", Battery.span(battery.fullLasts!!))
        assertEquals("1h 20m", Battery.minutes(battery.emptyToFull!!))
    }
}
