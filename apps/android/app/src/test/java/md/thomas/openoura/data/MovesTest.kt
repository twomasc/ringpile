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
        assertEquals(Move.WALK, book.of(day, ActivitySpell("11:52", 40)))
        assertNull(book.of("2026-05-02", lunch))
        assertNull(book.of(day, ActivitySpell("12:28", 22)))
    }

    @Test
    fun `one spell has one answer, and it can be taken back`() {
        val book = MoveBook().say(day, lunch, Move.WALK).say(day, lunch, Move.CYCLE)
        assertEquals(1, book.labels.size)
        assertEquals(Move.CYCLE, book.of(day, lunch))
        assertEquals(MoveBook(), book.say(day, lunch, null))
    }

    @Test
    fun `when two spells have grown into one the nearest answer is shown`() {
        val book = MoveBook().say(day, lunch, Move.WALK).say(day, ActivitySpell("12:35", 20), Move.CYCLE)
        assertEquals(Move.WALK, book.of(day, ActivitySpell("12:00", 55)))
    }
}
