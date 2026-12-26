package md.thomas.openoura.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnRingTest {
    private val four = "C9:00:00:00:00:04"
    private val three = "C9:00:00:00:00:03"

    @Test
    fun `two rings on a phone are told apart`() {
        assertEquals(three, OwnRing.pick(listOf(four, three), mine = three, others = setOf(four)))
        assertEquals(four, OwnRing.pick(listOf(three, four), mine = four, others = setOf(three)))
        // Ours is gone from the phone: the other one is still not ours.
        assertNull(OwnRing.pick(listOf(four), mine = three, others = setOf(four)))
    }

    @Test
    fun `one ring and nothing learnt yet works as before`() {
        assertEquals(four, OwnRing.pick(listOf(four), null, emptySet()))
        assertEquals(four, OwnRing.pick(listOf(four), "an address from before", emptySet()))
        assertNull(OwnRing.pick(emptyList(), four, emptySet()))
    }

    @Test
    fun `a refused key means the wrong ring only when it was a guess`() {
        assertTrue(OwnRing.wasAGuess(three, listOf(three, four), null, emptySet()))
        assertFalse(OwnRing.wasAGuess(three, listOf(three, four), mine = three, others = emptySet()))
        assertFalse(OwnRing.wasAGuess(four, listOf(four), null, emptySet())) // no other to try
        assertFalse(OwnRing.wasAGuess(four, listOf(three, four), null, setOf(three)))
    }

    @Test
    fun `a ring in the air is left alone when it is somebody else's`() {
        fun passes(ring: String, bonded: Boolean, mine: String?, others: Set<String> = emptySet(), fresh: Boolean = false) =
            OwnRing.passBy(ring, bonded, listOf(four, three), mine, others, fresh)
        // ours is asleep, and the other one, paired by another app since we last looked, answers
        assertTrue(passes(three, bonded = true, mine = four))
        assertFalse(passes(four, bonded = true, mine = four))
        assertTrue(passes(three, bonded = false, mine = four, others = setOf(three)))
        // nothing learnt yet: any of them may be ours
        assertFalse(passes(three, bonded = true, mine = null))
        // looking for a new one: not among those the phone knows
        assertTrue(passes(three, bonded = true, mine = null, fresh = true))
        assertFalse(passes("7F:new", bonded = false, mine = four, fresh = true))
    }

    @Test
    fun `the new ring is the one that was not there before`() {
        assertEquals(three, OwnRing.added(listOf(four), listOf(four, three), "7F:random"))
        assertEquals(three, OwnRing.added(listOf(four, three), listOf(four, three), three))
    }
}
