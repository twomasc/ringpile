package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MovesTest {
    private val day = "2026-05-01"
    private val lunch = ActivitySpell("12:00", 28)

    @Test
    fun `an answer follows a spell that a later sync made longer`() {
        val book = MoveBook().say(day, lunch, Move.WALK)
        assertEquals(Move.WALK, book.of(day, ActivitySpell("11:52", 40))?.move)
        assertNull(book.of("2026-05-02", lunch))
        assertNull(book.of(day, ActivitySpell("12:28", 22)))
    }

    @Test
    fun `one spell has one answer, and it can be taken back`() {
        val book = MoveBook().say(day, lunch, Move.WALK).say(day, lunch, Move.CYCLE)
        assertEquals(1, book.labels.size)
        assertEquals(Move.CYCLE, book.of(day, lunch)?.move)
        assertEquals(MoveBook(), book.say(day, lunch, null))
    }

    @Test
    fun `when two spells have grown into one the nearest answer is shown`() {
        val book = MoveBook().say(day, lunch, Move.WALK).say(day, ActivitySpell("12:35", 20), Move.CYCLE)
        assertEquals(Move.WALK, book.of(day, ActivitySpell("12:00", 55))?.move)
    }

    @Test
    fun `other times keep the guess beside them, and the spell they make is still theirs`() {
        val book = MoveBook().correct(day, lunch, start = "11:50").correct(day, lunch, end = "12:40")
        val label = book.labels.single()
        assertEquals(listOf("12:00", "28", "11:50", "50", "12:40"), listOf(label.start, "${label.minutes}", label.saidStart, "${label.saidMinutes}", label.until))
        assertNull(label.move)
        assertEquals(label, book.of(day, ActivitySpell("11:50", 50)))
        assertEquals(50, book.say(day, ActivitySpell("11:50", 50), Move.RUN).labels.single().saidMinutes)
        assertEquals(book, book.correct(day, lunch, end = "11:50"))
    }

    @Test
    fun `what was no exercise can be found again`() {
        val book = MoveBook().say(day, lunch, Move.NOTHING)
        assertEquals("12:28", book.nothingOn(day).single().until)
        assertEquals(MoveBook(), book.takeBack(book.nothingOn(day).single()))
    }
}
