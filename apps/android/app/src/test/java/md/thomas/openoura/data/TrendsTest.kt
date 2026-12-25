package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TrendsTest {
    private val start = LocalDate.of(2026, 1, 1)

    /** [n] nights in a row from [from], the i'th valued by [value]. */
    private fun run(n: Int, from: LocalDate = start, value: (Int) -> Double) =
        (0 until n).map { DatedVital(from.plusDays(it.toLong()).toString(), value(it)) }

    @Test
    fun `this week stands against the week before`() {
        val t = Trends(run(14) { if (it < 7) 40.0 else 50.0 })
        val week = t.versus.single()
        assertEquals(50.0, week.now, 1e-9)
        assertEquals(40.0, week.before, 1e-9)
        assertEquals(25.0, week.percent!!, 1e-9)
    }

    @Test
    fun `too few nights compare nothing`() {
        assertTrue(Trends(run(9) { 40.0 }).versus.isEmpty())
        assertTrue(Trends(emptyList()).versus.isEmpty())
        assertNull(Trends(run(9) { 40.0 }).spread)
        assertNull(Trends(run(20) { 40.0 }).weekdays)
    }

    @Test
    fun `a missing night is left out and not counted as zero`() {
        val t = Trends(run(14) { 40.0 }.filterIndexed { i, _ -> i != 10 && i != 12 })
        assertEquals(5, t.versus.single().nowNights)
        assertEquals(40.0, t.versus.single().now, 1e-9)
        assertEquals(40.0, t.weekly(t.nights).last().value, 1e-9)
    }

    @Test
    fun `the same month a year ago`() {
        val t = Trends(run(400) { if (it < 200) 30.0 else 45.0 })
        val year = t.versus.last()
        assertEquals("30 days against a year ago", year.title)
        assertEquals(30.0, year.before, 1e-9)
        assertEquals(45.0, year.now, 1e-9)
    }

    @Test
    fun `months come newest first with their nights`() {
        val m = Trends(run(40) { it.toDouble() }).months
        assertEquals("2026-02", m[0].month.toString())
        assertEquals(9, m[0].nights)
        assertEquals(31, m[1].nights)
        assertEquals(15.0, m[1].average, 1e-9)
    }

    @Test
    fun `weekdays start on Monday`() {
        val days = Trends(run(28) { start.plusDays(it.toLong()).dayOfWeek.value * 10.0 }).weekdays
        assertNotNull(days)
        assertEquals(10.0, days!!.first().second, 1e-9)
        assertEquals(70.0, days.last().second, 1e-9)
    }
}
