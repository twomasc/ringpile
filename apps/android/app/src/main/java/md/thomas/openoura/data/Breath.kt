package md.thomas.openoura.data

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sqrt

/** How long each part of a breath takes, in seconds. The two pauses may be nothing. */
@Serializable
data class BreathPattern(
    val breatheIn: Double = 4.0,
    val holdFull: Double = 0.0,
    val breatheOut: Double = 6.0,
    val holdEmpty: Double = 0.0,
) {
    enum class Part(val word: String) { IN("in"), FULL("hold"), OUT("out"), EMPTY("hold") }

    /** Where in the breathing one is: [fullness] is 0 with empty lungs and 1 with full ones. */
    data class Moment(val part: Part, val left: Double, val fullness: Double, val turn: Int)

    val cycle: Double get() = breatheIn + holdFull + breatheOut + holdEmpty
    val perMinute: Double get() = 60 / cycle

    /** For reading: a pause of nothing is not mentioned. */
    val words: String
        get() = Part.entries.filter { of(it) > 0 }.joinToString(" · ") { "${it.word} ${short(of(it))}" }

    val label: String
        get() = listOf(breatheIn, holdFull, breatheOut, holdEmpty)
            .joinToString(" · ", transform = ::short)

    private fun short(seconds: Double) = if (seconds % 1.0 == 0.0) "${seconds.toInt()}" else "$seconds"

    fun of(part: Part): Double = when (part) {
        Part.IN -> breatheIn
        Part.FULL -> holdFull
        Part.OUT -> breatheOut
        Part.EMPTY -> holdEmpty
    }

    fun with(part: Part, seconds: Double): BreathPattern {
        val s = seconds.coerceIn(range(part))
        return when (part) {
            Part.IN -> copy(breatheIn = s)
            Part.FULL -> copy(holdFull = s)
            Part.OUT -> copy(breatheOut = s)
            Part.EMPTY -> copy(holdEmpty = s)
        }
    }

    fun at(seconds: Double): Moment {
        val whole = (seconds / cycle).toInt()
        var into = seconds - whole * cycle
        for (part in Part.entries) {
            val length = of(part)
            if (into < length) {
                val done = (1 - cos(PI * into / length)) / 2 // slow at the turns, as lungs are
                val fullness = when (part) {
                    Part.IN -> done
                    Part.FULL -> 1.0
                    Part.OUT -> 1 - done
                    Part.EMPTY -> 0.0
                }
                return Moment(part, length - into, fullness, whole * 4 + part.ordinal)
            }
            into -= length
        }
        return Moment(Part.IN, breatheIn, 0.0, (whole + 1) * 4)
    }

    companion object {
        const val STEP = 0.5

        fun range(part: Part) = when (part) {
            Part.IN, Part.OUT -> 2.0..12.0
            Part.FULL, Part.EMPTY -> 0.0..10.0
        }

        val PRESETS = listOf(
            "Calm" to BreathPattern(4.0, 0.0, 6.0, 0.0),
            "Even" to BreathPattern(5.0, 0.0, 5.0, 0.0),
            "Box" to BreathPattern(4.0, 4.0, 4.0, 4.0),
        )
    }
}

/** A session: a minute of ordinary breathing, the exercise, and a minute of ordinary breathing again. */
data class BreathPlan(val pattern: BreathPattern, val exercise: Double, val measured: Boolean) {
    enum class Stage { BEFORE, EXERCISE, AFTER, DONE }

    data class Moment(val stage: Stage, val into: Double, val left: Double)

    private val before: Double get() = if (measured) MEASURE else 0.0
    private val after: Double get() = if (measured) SETTLE + MEASURE else 0.0
    val total: Double get() = before + exercise + after

    fun at(elapsed: Double): Moment = when {
        elapsed < before -> Moment(Stage.BEFORE, elapsed, before - elapsed)
        elapsed < before + exercise -> Moment(Stage.EXERCISE, elapsed - before, before + exercise - elapsed)
        elapsed < total -> Moment(Stage.AFTER, elapsed - before - exercise, total - elapsed)
        else -> Moment(Stage.DONE, elapsed - total, 0.0)
    }

    /** When the pulse of a stage counts, in seconds from the start. The first breaths after do not. */
    fun window(stage: Stage): ClosedFloatingPointRange<Double> = when (stage) {
        Stage.BEFORE -> 0.0..before
        Stage.EXERCISE -> before..before + exercise
        else -> total - MEASURE..total
    }

    /** The same session with the exercise ended at [elapsed]. */
    fun endedAt(elapsed: Double): BreathPlan = copy(exercise = (elapsed - before).coerceIn(0.0, exercise))

    companion object {
        const val MEASURE = 60.0

        /** Ordinary breathing takes a moment to come back, and its first beats belong to the exercise. */
        const val SETTLE = 15.0

        /** At least [minutes], and always whole breaths. */
        fun of(pattern: BreathPattern, minutes: Int, measured: Boolean) =
            BreathPlan(pattern, ceil(minutes * 60 / pattern.cycle) * pattern.cycle, measured)
    }
}

/** One heartbeat: when it reached the phone (unix seconds), and the time since the one before it. */
data class Beat(val at: Double, val ibiMs: Int)

/** Pulse and HRV of a stretch. [hrv] is RMSSD, and null when too much of it was lost to tell. */
@Serializable
data class BeatReading(val bpm: Double, val hrv: Double?, val beats: Int)

object Rhythm {
    /** Of the beats there must have been, how many have to be good before HRV means anything. */
    private const val ENOUGH = 0.7
    private const val FEWEST = 20

    /**
     * Pulse and RMSSD of [beats], which cover [seconds]. A beat far from its neighbours is a
     * misreading or an extra beat, and either would swamp the small differences HRV is made of; so
     * is the step over a beat that never came. Those are left out, and when many are, so is the HRV.
     */
    fun read(beats: List<Beat>, seconds: Double): BeatReading? {
        val good = beats.indices.map { i -> plausible(beats, i) }
        val kept = beats.filterIndexed { i, _ -> good[i] }
        if (kept.size < 5) return null
        val mean = kept.map { it.ibiMs }.average()
        val broken = gaps(beats)
        var sum = 0.0
        var pairs = 0
        for (i in 1 until beats.size) {
            if (!good[i] || !good[i - 1] || broken[i]) continue
            val step = (beats[i].ibiMs - beats[i - 1].ibiMs).toDouble()
            sum += step * step
            pairs++
        }
        val enough = pairs >= FEWEST && pairs >= ENOUGH * (seconds * 1000 / mean)
        return BeatReading(60_000 / mean, if (enough) sqrt(sum / pairs) else null, kept.size)
    }

    private fun plausible(beats: List<Beat>, i: Int): Boolean {
        val ibi = beats[i].ibiMs
        if (ibi !in 300..2000) return false
        val near = (maxOf(0, i - 3)..minOf(beats.lastIndex, i + 3)).filter { it != i }.map { beats[it].ibiMs }.sorted()
        if (near.isEmpty()) return true
        return abs(ibi - near[near.size / 2]) <= 0.3 * near[near.size / 2]
    }

    /**
     * Whether a beat was lost just before each one. Arrival runs ahead of the sum of the intervals
     * for good when one is lost, but only for a moment when Bluetooth hands over several at once.
     */
    private fun gaps(beats: List<Beat>): List<Boolean> {
        var sum = 0.0
        val ahead = beats.map { sum += it.ibiMs / 1000.0; it.at - sum }
        val settled = ahead.indices.map { i -> (i..minOf(ahead.lastIndex, i + 3)).minOf { ahead[it] } }
        return beats.indices.map { i -> i > 0 && settled[i] - settled[i - 1] > 0.6 * beats[i].ibiMs / 1000.0 }
    }
}

/** A session that was carried through, with the pulse on either side of it. */
@Serializable
data class BreathSession(
    val atUnix: Long,
    val pattern: BreathPattern,
    val seconds: Int,
    val before: BeatReading?,
    val after: BeatReading?,
) {
    companion object {
        /** Seconds of exercise under which before and after say nothing about it. */
        const val LEAST = 30
    }
}

/** What is kept about breathing: the choices last made, and every session, oldest first. */
@Serializable
data class BreathBook(
    val pattern: BreathPattern = BreathPattern(),
    val minutes: Int = 3,
    val buzz: Boolean = true,
    val sessions: List<BreathSession> = emptyList(),
    /** Whether the ring is asked for pulse and HRV. */
    val measure: Boolean = true,
    /** The seconds set by hand, kept while a preset is used, and whether they are the ones in use. */
    val own: BreathPattern? = null,
    val usesOwn: Boolean = false,
) {
    /** Which of the presets is in use; one past the last for one's own. */
    val choice: Int
        get() = BreathPattern.PRESETS.indexOfFirst { it.second == pattern }
            .takeIf { it >= 0 && !usesOwn } ?: BreathPattern.PRESETS.size

    fun choose(i: Int): BreathBook {
        val mine = own ?: pattern.takeIf { choice == BreathPattern.PRESETS.size }
        val preset = BreathPattern.PRESETS.getOrNull(i)?.second
        return copy(pattern = preset ?: mine ?: pattern, own = mine, usesOwn = preset == null)
    }

    /** Changing a second of a preset makes it one's own. */
    fun set(part: BreathPattern.Part, seconds: Double): BreathBook =
        pattern.with(part, seconds).let { copy(pattern = it, own = it, usesOwn = true) }
}
