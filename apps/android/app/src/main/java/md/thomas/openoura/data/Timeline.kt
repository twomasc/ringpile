package md.thomas.openoura.data

import kotlinx.serialization.Serializable
import kotlin.math.ceil

/** One measurement: when (seconds since 1970) and what. */
data class Sample(val at: Double, val value: Double)

/** What the core's `signals_json` answers. */
@Serializable
data class Signals(
    val hr: List<List<Double>> = emptyList(),
    val hrv: List<List<Double>> = emptyList(),
    val temp: List<List<Double>> = emptyList(),
    val spo2: List<List<Double>> = emptyList(),
    val newest: Map<String, Double?> = emptyMap(),
    val error: String? = null,
) {
    fun of(kind: VitalKind): List<Sample> = when (kind) {
        VitalKind.HRV -> hrv
        VitalKind.HEART_RATE -> hr
        VitalKind.TEMP -> temp
        VitalKind.OXYGEN -> spo2
        VitalKind.READINESS, VitalKind.ENERGY -> emptyList()
    }.mapNotNull { if (it.size == 2) Sample(it[0], it[1]) else null }

    fun newest(kind: VitalKind): Double? = newest[
        when (kind) {
            VitalKind.HRV -> "hrv"
            VitalKind.HEART_RATE -> "hr"
            VitalKind.TEMP -> "temp"
            VitalKind.OXYGEN -> "spo2"
            VitalKind.READINESS -> "readiness"
            VitalKind.ENERGY -> "energy"
        }
    ]
}

/** The stretch of time a chart shows, in seconds. */
data class TimeWindow(val end: Double, val width: Double) {
    val start: Double get() = end - width
    val middle: Double get() = end - width / 2

    fun panned(seconds: Double, latest: Double) = copy(end = minOf(end + seconds, latest))

    /** [factor] over 1 zooms in. What lies at [around] stays where it is on the screen. */
    fun zoomed(factor: Double, around: Double, latest: Double): TimeWindow {
        val to = (width / factor).coerceIn(NARROWEST, WIDEST)
        val right = (end - around) / width
        return TimeWindow(minOf(around + right * to, latest), to)
    }

    fun shows(at: Double) = at in start..end

    companion object {
        const val HOUR = 3600.0
        const val NARROWEST = 10 * 60.0
        const val WIDEST = 48 * HOUR

        /**
         * Where a chart of [width] opens: at now, unless the newest measurement is so old that
         * there would be nothing to see; then where that one is.
         */
        fun opening(width: Double, newest: Double?, now: Double): TimeWindow {
            val end = if (newest == null || now - newest < width * 0.75) now else newest + width * 0.04
            return TimeWindow(minOf(end, now), width)
        }
    }
}

object Timeline {
    /** At most about [most] points: neighbours become their median, so one odd beat does not rule. */
    fun thinned(samples: List<Sample>, window: TimeWindow, most: Int = 400): List<Sample> {
        if (samples.size <= most) return samples
        val bin = window.width / most
        return samples.groupBy { ((it.at - window.start) / bin).toInt() }.toSortedMap().values.map { near ->
            Sample(near.map { it.at }.average(), near.map { it.value }.sorted()[near.size / 2])
        }
    }

    /** Runs with no long silence inside: a line drawn across a silence would be made up. */
    fun runs(samples: List<Sample>, silence: Double): List<List<Sample>> {
        val out = ArrayList<MutableList<Sample>>()
        for (s in samples) {
            val last = out.lastOrNull()?.last()
            if (last == null || s.at - last.at > silence) out += mutableListOf(s) else out.last() += s
        }
        return out
    }

    /** Round clock times inside [window], on a clock [offset] seconds from UTC, at most [most]. */
    fun ticks(window: TimeWindow, offset: Double, most: Int = 5): List<Double> {
        val step = STEPS.firstOrNull { window.width / it <= most } ?: STEPS.last()
        val first = ceil((window.start + offset) / step) * step - offset
        return generateSequence(first) { it + step }.takeWhile { it <= window.end }.toList()
    }

    private val STEPS = listOf(2, 5, 10, 15, 30, 60, 120, 180, 360, 720).map { it * 60.0 }
}
