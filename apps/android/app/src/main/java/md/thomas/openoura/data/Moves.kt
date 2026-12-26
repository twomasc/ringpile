package md.thomas.openoura.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a stretch on the move was, said by the one who moved. The core knows the names. */
@Serializable
enum class Move(val label: String) { WALK("Walk"), RUN("Run"), CYCLE("Cycle"), OTHER("Other"), NOTHING("Not exercise") }

/** [start] and [minutes] are what was found; [saidStart] and [saidMinutes] what it should have been, when that was wrong. */
@Serializable
data class MoveLabel(
    val day: String,
    val start: String,
    val minutes: Int,
    /** Null when only the times were corrected. */
    val move: Move? = null,
    @SerialName("said_start") val saidStart: String? = null,
    @SerialName("said_minutes") val saidMinutes: Int? = null,
) {
    val from: String get() = saidStart ?: start
    val long: Int get() = saidMinutes ?: minutes
    val until: String get() = clock(minuteOf(from) + long)
    /** The ring found nothing here; it was told. */
    val added: Boolean get() = minutes == 0
}

internal fun clock(minute: Int): String = Math.floorMod(minute, 1440).let { "%02d:%02d".format(it / 60, it % 60) }

/**
 * Every answer given. They are shown in place of the guess, the core counts by them, and they are the
 * examples that telling a walk from a ride will be learned from and tried against.
 */
@Serializable
data class MoveBook(val labels: List<MoveLabel> = emptyList()) {
    /** A later sync can move the beginning of a spell a little, so the nearest answer that touches it counts. */
    fun of(day: String, spell: ActivitySpell): MoveLabel? =
        touching(day, spell).minByOrNull { kotlin.math.abs(minuteOf(it.start) - minuteOf(spell.start)) }

    /** What the ring took for movement and was not: the core leaves these out, so they are only here. */
    fun nothingOn(day: String): List<MoveLabel> = labels.filter { it.day == day && it.move == Move.NOTHING }.sortedBy { it.start }

    /** [move] null takes the answer back, corrected times and all. */
    fun say(day: String, spell: ActivitySpell, move: Move?): MoveBook {
        val before = of(day, spell)
        val rest = labels - touching(day, spell).toSet()
        val now = move?.let { before?.copy(move = it) ?: MoveLabel(day, spell.start, spell.minutes, it) }
        return MoveBook(rest + listOfNotNull(now))
    }

    /** Other times for a spell, from HH:MM to HH:MM. Unchanged when that is no stretch of time. */
    fun correct(day: String, spell: ActivitySpell, start: String? = null, end: String? = null): MoveBook {
        val was = of(day, spell) ?: MoveLabel(day, spell.start, spell.minutes)
        val from = start ?: was.from
        val long = Math.floorMod(minuteOf(end ?: was.until) - minuteOf(from), 1440)
        if (long !in 1..720) return this
        return MoveBook(labels - touching(day, spell).toSet() + was.copy(saidStart = from, saidMinutes = long))
    }

    /** Something the ring did not notice, from [start] to [end], HH:MM, on [day]. Nothing was found, so [MoveLabel.minutes] is 0. */
    fun add(day: String, start: String, end: String, move: Move, known: List<ActivitySpell>, now: Double, offsetAt: (Double) -> Double): Added<MoveBook> {
        val from = minuteOf(start)
        val long = Math.floorMod(minuteOf(end) - from, 1440)
        if (long !in 10..720) return Added(refused = "An activity is from 10 minutes to 12 hours.")
        if (unixOf(day, from + long, offsetAt) > now) return Added(refused = "That has not happened yet.")
        known.firstOrNull { minuteOf(it.start) < from + long && from < minuteOf(it.start) + it.minutes }?.let {
            return Added(refused = "You already have ${it.start} to ${clock(minuteOf(it.start) + it.minutes)}. Tap that one to change its times.")
        }
        return Added(MoveBook(labels + MoveLabel(day, start, 0, move, start, long)))
    }

    fun takeBack(label: MoveLabel) = MoveBook(labels - label)

    private fun touching(day: String, spell: ActivitySpell) = labels.filter {
        fun meets(start: String, minutes: Int) =
            minuteOf(start) < minuteOf(spell.start) + spell.minutes && minuteOf(spell.start) < minuteOf(start) + minutes
        it.day == day && (meets(it.start, it.minutes) || meets(it.from, it.long))
    }
}
