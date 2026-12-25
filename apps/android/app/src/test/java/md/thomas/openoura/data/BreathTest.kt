package md.thomas.openoura.data

import md.thomas.openoura.data.BreathPattern.Part
import md.thomas.openoura.data.BreathPlan.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class BreathTest {
    /** [n] beats whose intervals are [ibi], each arriving when it happens. */
    private fun beats(n: Int, ibi: (Int) -> Int): List<Beat> {
        var at = 1000.0
        return (0 until n).map { i -> at += ibi(i) / 1000.0; Beat(at, ibi(i)) }
    }

    @Test
    fun `a breath goes through its four parts`() {
        val box = BreathPattern(4.0, 2.0, 6.0, 1.0)
        assertEquals(listOf(Part.IN, Part.FULL, Part.OUT, Part.EMPTY, Part.IN), listOf(1.0, 5.0, 7.0, 12.5, 13.5).map { box.at(it).part })
        assertEquals(0.5, box.at(2.0).fullness, 1e-9)
        assertEquals(1.0, box.at(5.0).fullness, 1e-9)
        assertEquals(0.5, box.at(9.0).fullness, 1e-9)
        assertEquals(3.0, box.at(9.0).left, 1e-9)
        assertTrue(box.at(13.5).turn > box.at(12.5).turn)
    }

    @Test
    fun `a pause of nothing is not there`() {
        val calm = BreathPattern(4.0, 0.0, 6.0, 0.0)
        val parts = (0 until 200).map { calm.at(it / 10.0).part }.toSet()
        assertEquals(setOf(Part.IN, Part.OUT), parts)
        assertEquals(6.0, calm.perMinute, 1e-9)
        assertEquals("4 · 0 · 6 · 0", calm.label)
        assertEquals("4 · 0 · 6.5 · 0", calm.with(Part.OUT, 6.5).label)
    }

    @Test
    fun `a preset changed by hand becomes ones own, and is there to come back to`() {
        val box = BreathBook().choose(2)
        assertEquals("in 4 · hold 4 · out 4 · hold 4", box.pattern.words)
        assertEquals("in 4 · out 6", BreathPattern().words)
        val mine = box.set(Part.OUT, 7.0)
        assertEquals(3, mine.choice)
        assertEquals(0, mine.choose(0).choice)
        assertEquals(mine.pattern, mine.choose(0).choose(3).pattern)
        assertEquals(3, BreathBook().choose(3).choice)
        // set by hand in 0.4.0, before there was a place for it
        val old = BreathBook(pattern = BreathPattern(4.0, 0.5, 6.0, 0.0))
        assertEquals(3, old.choice)
        assertEquals(old.pattern, old.choose(1).choose(3).pattern)
    }

    @Test
    fun `no part can be set out of reach`() {
        val p = BreathPattern()
        assertEquals(2.0, p.with(Part.IN, 0.0).breatheIn, 0.0)
        assertEquals(0.0, p.with(Part.FULL, -0.5).holdFull, 0.0)
        assertEquals(12.0, p.with(Part.OUT, 99.0).breatheOut, 0.0)
    }

    @Test
    fun `a session measures, breathes whole breaths, and measures again`() {
        val plan = BreathPlan.of(BreathPattern(4.0, 0.0, 7.0, 0.0), minutes = 3, measured = true)
        assertEquals(17 * 11.0, plan.exercise, 1e-9)
        assertEquals(listOf(Stage.BEFORE, Stage.EXERCISE, Stage.AFTER, Stage.DONE), listOf(10.0, 61.0, 250.0, 400.0).map { plan.at(it).stage })
        assertEquals(plan.total - 60, plan.window(Stage.AFTER).start, 1e-9)
        val short = plan.endedAt(100.0)
        assertEquals(Stage.AFTER, short.at(100.0).stage)
        assertEquals(40.0, short.exercise, 1e-9)
    }

    @Test
    fun `without the ring there is only the exercise`() {
        val plan = BreathPlan.of(BreathPattern(), minutes = 1, measured = false)
        assertEquals(Stage.EXERCISE, plan.at(0.0).stage)
        assertEquals(Stage.DONE, plan.at(60.0).stage)
    }

    @Test
    fun `HRV is the step from beat to beat`() {
        val r = Rhythm.read(beats(66) { if (it % 2 == 0) 900 else 940 }, 60.0)!!
        assertEquals(40.0, r.hrv!!, 1e-6)
        assertEquals(65.2, r.bpm, 0.1)
    }

    @Test
    fun `one misread beat does not make the HRV`() {
        val clean = beats(66) { if (it % 2 == 0) 900 else 940 }
        val odd = clean.toMutableList().also { it[30] = it[30].copy(ibiMs = 1700) }
        assertEquals(40.0, Rhythm.read(odd, 60.0)!!.hrv!!, 1e-6)
    }

    @Test
    fun `the step over a lost beat is not counted`() {
        // The pulse rises and falls; the beat at 800 between two others goes missing.
        val all = beats(66) { (900 + 60 * sin(it / 2.0)).toInt() }
        val whole = Rhythm.read(all, 60.0)!!.hrv!!
        val holed = Rhythm.read(all.filterIndexed { i, _ -> i % 12 != 5 }, 60.0)!!.hrv
        assertNotNull(holed)
        assertEquals(whole, holed!!, whole * 0.1)
    }

    @Test
    fun `beats handed over three at a time are still in a row`() {
        val even = beats(66) { if (it % 2 == 0) 900 else 940 }
        val lumps = even.mapIndexed { i, b -> b.copy(at = even[minOf(i - i % 3 + 2, even.lastIndex)].at) }
        assertEquals(40.0, Rhythm.read(lumps, 60.0)!!.hrv!!, 1e-6)
    }

    @Test
    fun `too much lost gives a pulse and no HRV`() {
        val all = beats(66) { if (it % 2 == 0) 900 else 940 }
        val r = Rhythm.read(all.filterIndexed { i, _ -> i % 2 == 0 }, 60.0)!!
        assertNull(r.hrv)
        assertTrue(r.bpm in 60.0..70.0)
        assertNull(Rhythm.read(all.take(3), 60.0))
    }
}
