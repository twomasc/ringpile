package md.thomas.openoura.data

/** What the ring can be told to measure by itself. [id] is the ring's own number for it. */
enum class RingFeature(val id: Int, val label: String, val about: String) {
    STEPS(11, "Step sensor", "The rhythm of your stride, to tell a walk from a ride."),
    EXERCISE(3, "Pulse while you move", "Pulse and movement during exercise. Needs the step sensor."),
    OXYGEN(4, "Blood oxygen at night", "The Oura app switches this on. A ring reset and paired here may have it off."),
    ;

    companion object {
        /** What has to be asked for so that [feature] can be [on]: one of them leans on another. */
        fun change(feature: RingFeature, on: Boolean): Map<RingFeature, Boolean> = when {
            feature == EXERCISE && on -> mapOf(STEPS to true, EXERCISE to true)
            feature == STEPS && !on -> mapOf(STEPS to false, EXERCISE to false)
            else -> mapOf(feature to on)
        }
    }
}

/**
 * What is [wanted] of the ring (null: never touched), the [mode] it last gave (null: never asked, or
 * no answer) and when a reading last came. Rings of other generations may answer differently or not
 * at all, so what has arrived counts for more than what the ring says of itself.
 */
data class FeatureState(val wanted: Boolean?, val mode: Int?, val asking: Boolean) {
    fun arriving(lastUnix: Double?, nowUnix: Double): Boolean = lastUnix != null && nowUnix - lastUnix < 2 * 86_400

    fun shown(lastUnix: Double?, nowUnix: Double): Boolean =
        wanted ?: (arriving(lastUnix, nowUnix) || (mode ?: 0) != 0)

    /** One line about how it goes, or null when there is nothing to say. */
    fun said(lastUnix: Double?, nowUnix: Double, ago: (Double) -> String): String? = when {
        asking -> "The ring is told at the next sync."
        arriving(lastUnix, nowUnix) -> if (wanted == false) null else "Last reading ${ago(lastUnix!!)}."
        wanted == true -> "No readings yet. They come once you have worn the ring for a while, and not every ring can do this."
        else -> null
    }
}
