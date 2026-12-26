package md.thomas.openoura.data

import md.thomas.openoura.ui.awakeSaid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepLabelsTest {
    private val day = "2026-05-02"
    private fun sleep(from: Double?, hours: Double, start: String, end: String) = NightRow(
        ymd = day, wakeYmd = day, start = start, end = end, inBedH = hours, startUnix = from, endUnix = from?.plus(hours * 3600),
    )
    private val sofa = sleep(6000.0, 1.5, "21:12", "22:42")

    @Test
    fun `a film is said, shown and taken back`() {
        val book = SleepBook().say(day, sofa, Awake.FILM)
        val label = book.on(day).single()
        assertEquals(6000.0 to 11400.0, label.from to label.to)
        assertEquals("You were awake from 21:12 to 22:42: film or TV.", awakeSaid(label))
        assertTrue(book.on("2026-05-03").isEmpty())
        assertEquals(SleepBook(), book.takeBack(label))
    }

    @Test
    fun `the core reads the names the file is written with`() {
        val book = SleepBook().say(day, sofa, Awake.FILM).correct(day, sofa, end = "22:12")
        val json = SummaryJson.encodeToString(SleepBook.serializer(), book)
        for (name in listOf("labels", "times", "from_unix", "to_unix", "end_unix", "FILM")) assertTrue(json, "\"$name\"" in json)
        assertEquals(book, SummaryJson.decodeFromString(SleepBook.serializer(), json))
    }

    @Test
    fun `waking earlier moves one end, and a change of mind keeps the first guess`() {
        val book = SleepBook().correct(day, sofa, end = "22:12")
        assertEquals(9600.0, book.times.single().saidEnd!!, 1e-9)
        assertNull(book.times.single().saidStart)
        val now = sleep(6000.0, 1.0, "21:12", "22:12")
        val again = book.correct(day, now, start = "20:42", end = "22:22").times.single()
        assertEquals(listOf("21:12", "22:42", 6000.0, 11400.0, 4200.0, 10200.0), listOf(again.start, again.end, again.from, again.to, again.saidStart, again.saidEnd))
        assertEquals(SleepBook(), book.takeBack(now))
    }

    @Test
    fun `a time over midnight is the nearest one, and an impossible one changes nothing`() {
        assertEquals(listOf(20, -20, 0), listOf(shift("23:50", "00:10"), shift("00:10", "23:50"), shift("07:00", "07:00")))
        assertEquals(SleepBook(), SleepBook().correct(day, sofa, end = "21:30"))
        assertEquals(SleepBook(), SleepBook().say(day, sleep(null, 1.0, "21:12", "22:12"), Awake.OTHER))
    }

    @Test
    fun `a sleep the ring missed is told, moved and removed`() {
        val cet = { _: Double -> 3600.0 }
        val noon = unixOf(day, 12 * 60, cet)
        val night = sleep(unixOf(day, 0, cet), 7.0, "00:00", "07:00")
        val book = SleepBook().add(day, "23:30", "07:15", emptyList(), noon, cet).book!!
        val own = book.added.single()
        assertEquals(7.75 * 3600, own.to - own.from, 1e-9)
        assertEquals(unixOf(day, 7 * 60 + 15, cet), own.to, 1e-9)
        assertEquals(own, book.addedOf(night))
        assertEquals("07:30", book.add(day, "23:30", "07:30", listOf(night.copy(added = true)), noon, cet, old = own).book!!.added.single().end)
        assertEquals(SleepBook(), book.takeBack(own))
        assertTrue("00:00 to 07:00" in SleepBook().add(day, "06:00", "08:00", listOf(night), noon, cet).refused!!)
        assertEquals("That has not happened yet.", SleepBook().add(day, "13:00", "14:00", emptyList(), noon, cet).refused)
        assertNull(SleepBook().add(day, "08:00", "08:05", emptyList(), noon, cet).book)
        assertTrue("\"added\"" in SummaryJson.encodeToString(SleepBook.serializer(), book))
    }

    @Test
    fun `a time is found on the clock of its own day`() {
        // Copenhagen, the night the clocks went back: 00:30 was still summer time, 07:00 was not.
        val change = 1_792_890_000.0 // 2026-10-25 01:00 UTC
        val clock = { at: Double -> if (at < change) 7200.0 else 3600.0 }
        assertEquals(change - 2.5 * 3600, unixOf("2026-10-25", 30, clock), 1e-9)
        assertEquals(change + 5 * 3600, unixOf("2026-10-25", 7 * 60, clock), 1e-9)
    }

    @Test
    fun `the sleeps beside the night can be reached`() {
        val night = sleep(100_000.0, 7.5, "23:30", "07:00")
        assertEquals(listOf(sofa), Summary(nights = listOf(night, sofa)).otherSleepOn(day))
        assertTrue(Summary(nights = listOf(sofa)).otherSleepOn(day).isEmpty())
        val both = Summary(nights = listOf(night, sofa)).sleepsOn(day)
        assertEquals(listOf(sofa, night), both)
        // Still the same one when its ends have been moved, and nobody once it is gone.
        assertEquals(sofa, sameSleep(both, sleep(6600.0, 1.0, "21:22", "22:22")))
        assertNull(sameSleep(listOf(night), sofa))
        assertNull(sameSleep(both, null))
    }
}
