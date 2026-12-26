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
