package md.thomas.openoura.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** The ring's battery as the core reads it (`oura_summary::battery`): each charge, and how long it lasted. */
@Serializable
data class Battery(
    @SerialName("at_unix") val atUnix: Double,
    val pct: Int,
    val charging: Boolean = false,
    @SerialName("per_day_now") val perDayNow: Double? = null,
    @SerialName("per_day_usual") val perDayUsual: Double? = null,
    @SerialName("hours_left") val hoursLeft: Double? = null,
    @SerialName("minutes_to_full") val minutesToFull: Int? = null,
    @SerialName("per_hour") val perHour: Double? = null,
    /** Newest first. */
    val charges: List<Charge> = emptyList(),
) {
    @Serializable
    data class Charge(
        @SerialName("start_unix") val startUnix: Double,
        @SerialName("end_unix") val endUnix: Double,
        val from: Int,
        val to: Int,
        val minutes: Int? = null,
        @SerialName("lasted_h") val lastedH: Double? = null,
        @SerialName("down_to") val downTo: Int? = null,
    )

    /** What is left, seen from [now]: the newest reading may be hours old, and the ring has run since. */
    fun left(now: Double): String? {
        if (charging) {
            val full = minutesToFull ?: return if (now - atUnix < 3600) "Charging" else "It was charging then"
            val still = full - (now - atUnix) / 60
            return if (still >= 1) "Full in about ${minutes(still)}" else "Full by now, if it is still on the charger"
        }
        val hours = (hoursLeft ?: return null) - (now - atUnix) / 3600
        return if (hours < 1) "Empty by now, or close to it" else "About ${span(hours)} left"
    }

    /** When it is empty if it goes on like this. */
    val emptyAt: Double? get() = hoursLeft?.takeIf { !charging }?.let { atUnix + it * 3600 }

    /** Days from full to empty at the usual pace. */
    val fullLasts: Double? get() = (perDayUsual ?: perDayNow)?.takeIf { it > 0 }?.let { 2400 / it }

    val emptyToFull: Double? get() = perHour?.takeIf { it > 0 }?.let { 6000 / it }

    companion object {
        /** "5 days", "31 hours": as exact as the reading allows, and no more. */
        fun span(hours: Double): String = when {
            hours >= 48 -> "${(hours / 24).roundToInt()} days"
            hours >= 1.5 -> "${hours.roundToInt()} hours"
            else -> "an hour"
        }

        fun minutes(m: Double): String = m.roundToInt().let { if (it >= 60) "${it / 60}h ${"%02d".format(it % 60)}m" else "$it min" }
    }
}
