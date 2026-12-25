package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val hour = TimeWindow.HOUR

    @Test
    fun `zooming keeps what is under the fingers where it is`() {
        val day = TimeWindow(end = 24 * hour, width = 24 * hour)
        val near = day.zoomed(4.0, around = 12 * hour, latest = 24 * hour)
        assertEquals(6 * hour, near.width, 1e-6)
        assertEquals(12 * hour, near.middle, 1e-6)
        assertEquals(TimeWindow.NARROWEST, day.zoomed(1e6, 12 * hour, 24 * hour).width, 1e-6)
    }

    @Test
    fun `there is nothing to see after now`() {
        val w = TimeWindow(end = 10 * hour, width = hour)
        assertEquals(10.5 * hour, w.panned(3 * hour, latest = 10.5 * hour).end, 1e-6)
        assertEquals(8 * hour, w.panned(-2 * hour, latest = 10.5 * hour).end, 1e-6)
    }

    @Test
    fun `a chart opens where there is something`() {
        val now = 1000 * hour
        assertEquals(now, TimeWindow.opening(hour, now - 600, now).end, 1e-6)
        assertTrue(TimeWindow.opening(hour, now - 9 * hour, now).shows(now - 9 * hour))
        assertEquals(now, TimeWindow.opening(hour, null, now).end, 1e-6)
    }

    @Test
    fun `a silence breaks the line`() {
        val s = listOf(0.0, 60.0, 120.0, 4000.0, 4060.0).map { Sample(it, 60.0) }
        assertEquals(listOf(3, 2), Timeline.runs(s, 1200.0).map { it.size })
        assertTrue(Timeline.runs(emptyList(), 1200.0).isEmpty())
    }

    @Test
    fun `thinning keeps the shape and drops the odd beat`() {
        val w = TimeWindow(end = 4000.0, width = 4000.0)
        val many = (0 until 4000).map { Sample(it.toDouble(), if (it == 2005) 190.0 else 60.0) }
        val few = Timeline.thinned(many, w)
        assertTrue(few.size in 390..401)
        assertEquals(60.0, few.maxOf { it.value }, 1e-9)
    }

    @Test
    fun `ticks stand on round clock times`() {
        // 90 minutes from 10:07 on a clock two hours ahead of UTC
        val from = 8 * hour + 7 * 60
        val ticks = Timeline.ticks(TimeWindow(from + 1.5 * hour, 1.5 * hour), offset = 2 * hour)
        assertEquals(listOf("10:30", "11:00", "11:30"), ticks.map {
            val local = (it + 2 * hour).toInt(); "%d:%02d".format(local / 3600, local % 3600 / 60)
        })
    }
}
