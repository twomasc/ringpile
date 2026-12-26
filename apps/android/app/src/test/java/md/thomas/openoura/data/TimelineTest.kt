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
        val many = (0 until 4000).map { Sample(it.toDouble(), if (it == 2005) 190.0 else 60.0) }
        val few = Timeline.thinned(many, Timeline.bin(4000.0))
        assertTrue(few.size in 200..401)
        assertEquals(60.0, few.maxOf { it.value }, 1e-9)
    }

    @Test
    fun `dragging moves the points and makes no new ones`() {
        val beats = (0 until 9000).map { Sample(it * 10.0 + it % 7, 60.0 + it * 31 % 17) }
        val all = Timeline.thinned(beats, Timeline.bin(6 * hour))
        val here = TimeWindow(end = 12 * hour, width = 6 * hour)
        val there = here.panned(-97.0, latest = 24 * hour)
        val both = Timeline.near(all, here).toSet() intersect Timeline.near(all, there).toSet()
        assertTrue(both.size >= Timeline.near(all, here).size - 3)
        // More read in, as when a drag reaches the end of what there was, leaves the drawn ones alone too.
        val less = Timeline.thinned(beats.filter { it.at > 3 * hour }, Timeline.bin(6 * hour))
        assertEquals(Timeline.near(all, here), Timeline.near(less, here))
    }

    @Test
    fun `a trembling pinch does not change how fine the line is`() {
        val edge = 400 * 64.0
        val bin = Timeline.bin(edge)
        for (w in listOf(0.97, 1.03, 0.9, 1.2)) assertEquals(bin, Timeline.bin(edge * w, held = bin), 0.0)
        assertTrue(Timeline.bin(edge / 8, held = bin) < bin)
        assertTrue(Timeline.bin(edge * 8, held = bin) > bin)
    }

    @Test
    fun `a line runs on to the point outside the edge`() {
        val s = (0..10).map { Sample(it * 100.0, 60.0) }
        assertEquals(listOf(200.0, 300.0, 400.0, 500.0), Timeline.near(s, TimeWindow(end = 450.0, width = 200.0)).map { it.at })
        assertEquals(2, Timeline.near(s, TimeWindow(end = 50.0, width = 60.0)).size)
        assertTrue(Timeline.near(emptyList(), TimeWindow(end = 50.0, width = 60.0)).isEmpty())
    }

    @Test
    fun `the scale stands on round numbers and only makes room under a finger`() {
        val scale = Scale.around(52.0, 88.0, least = 1.0)
        assertEquals(Scale(50.0, 90.0, 10.0), scale)
        assertEquals(scale, Scale.around(53.0, 87.0, least = 1.0))
        assertEquals(listOf(50.0, 60.0, 70.0, 80.0, 90.0), scale.lines)
        assertEquals(scale, scale.with(Scale.around(60.0, 70.0, 1.0)))
        assertEquals(120.0, scale.with(Scale.around(60.0, 111.0, 1.0)).top, 1e-9)
        val warm = Scale.around(35.1, 35.1, least = 0.1)
        assertTrue(warm.bottom < 35.1 && warm.top > 35.1 && warm.lines.size in 3..7)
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

    @Test
    fun `numbers beside a chart have a decimal only when they need it`() {
        assertEquals(0, Scale.around(31.5, 36.1, least = 0.1).decimals)
        assertEquals(1, Scale.around(34.2, 35.5, least = 0.1).decimals)
        assertEquals(0, Scale.around(52.0, 88.0, least = 1.0).decimals)
        for ((low, high) in listOf(31.5 to 36.1, 30.2 to 37.4, 20.0 to 36.0)) {
            val scale = Scale.around(low, high, least = 0.1)
            if (scale.decimals == 0) assertTrue(scale.lines.all { kotlin.math.abs(it - Math.round(it)) < 1e-6 })
        }
    }

    @Test
    fun `no line stands where no number can be`() {
        val lines = Scale.around(82.0, 100.0, least = 1.0).lines
        assertTrue(lines.last() > 100)
        assertEquals(100.0, lines.filter(VitalKind.READINESS::canBe).last(), 1e-9)
        assertEquals(100.0, lines.filter(VitalKind.OXYGEN::canBe).last(), 1e-9)
        assertEquals(lines, lines.filter(VitalKind.HEART_RATE::canBe))
    }
}
