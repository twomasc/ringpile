package md.thomas.openoura.data

import kotlinx.serialization.Serializable

/** What a stretch on the move was, said by the one who moved. */
@Serializable
enum class Move(val label: String) { WALK("Walk"), RUN("Run"), CYCLE("Cycle"), OTHER("Other") }

@Serializable
data class MoveLabel(val day: String, val start: String, val minutes: Int, val move: Move)

/**
 * Every answer given. They are shown in place of "Moderate activity", and they are the examples
 * that telling a walk from a ride will be learned from and tried against.
 */
@Serializable
data class MoveBook(val labels: List<MoveLabel> = emptyList()) {
    /** A later sync can move the beginning of a spell a little, so the nearest answer that touches it counts. */
    fun of(day: String, spell: ActivitySpell): Move? = touching(day, spell).minByOrNull { kotlin.math.abs(minute(it.start) - minute(spell.start)) }?.move

    /** [move] null takes the answer back. */
    fun say(day: String, spell: ActivitySpell, move: Move?): MoveBook {
        val rest = labels - touching(day, spell).toSet()
        return MoveBook(if (move == null) rest else rest + MoveLabel(day, spell.start, spell.minutes, move))
    }

    private fun touching(day: String, spell: ActivitySpell) = labels.filter {
        it.day == day && minute(it.start) < minute(spell.start) + spell.minutes && minute(spell.start) < minute(it.start) + it.minutes
    }

    private fun minute(hm: String): Int = hm.split(":").let { it[0].toInt() * 60 + it[1].toInt() }
}
