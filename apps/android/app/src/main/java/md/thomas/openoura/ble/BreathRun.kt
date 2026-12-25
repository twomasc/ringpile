package md.thomas.openoura.ble

import md.thomas.openoura.data.Beat
import md.thomas.openoura.data.BreathPlan
import md.thomas.openoura.data.BreathSession

/** A breathing session under way. */
data class BreathRun(
    val plan: BreathPlan,
    /** When its clock began, in unix seconds: with the first heartbeats. Null until then. */
    val startedAt: Double? = null,
    /** Every heartbeat since, also across a link that was lost and found again. */
    val beats: List<Beat> = emptyList(),
    /** The ring as it is now; null when it is not used. */
    val ring: LivePulse? = null,
    /** The end of it, once carried through. */
    val result: BreathSession? = null,
) {
    fun elapsed(now: Double): Double = startedAt?.let { (now - it).coerceAtLeast(0.0) } ?: 0.0

    /** The beats that came between two moments of the session, in seconds from its start. */
    fun beatsIn(window: ClosedFloatingPointRange<Double>): List<Beat> {
        val from = startedAt ?: return emptyList()
        return beats.filter { it.at - from in window }
    }
}
