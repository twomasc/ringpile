package md.thomas.openoura.data

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow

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
        VitalKind.TEMP -> temp.map { if (it.size == 2) listOf(it[0], Degrees.now.of(it[1])) else it }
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

/** What a chart reaches from and to, on round numbers a [step] apart. */
data class Scale(val bottom: Double, val top: Double, val step: Double) {
    /** Round values from bottom to top. */
    val lines: List<Double> get() = (0..((top - bottom) / step + 0.5).toInt()).map { bottom + it * step }

    /** 35, 36 and 37 need no ".0"; 35.5 and 36.0 do. */
    val decimals: Int get() = if (step < 1 - 1e-9) 1 else 0

    /** Room for [other] as well. */
    fun with(other: Scale): Scale =
        if (other.bottom >= bottom && other.top <= top) this
        else maxOf(step, other.step).let { s -> Scale(floor(minOf(bottom, other.bottom) / s + 1e-9) * s, ceil(maxOf(top, other.top) / s - 1e-9) * s, s) }

    companion object {
        /** Around [low] to [high], with lines no closer than [least]. */
        fun around(low: Double, high: Double, least: Double): Scale {
            val span = maxOf(high - low, least * 3)
            val rough = maxOf(span / 5, least)
            val ten = 10.0.pow(floor(log10(rough) + 1e-9))
            val step = listOf(1.0, 2.0, 5.0, 10.0).map { it * ten }.first { it >= rough - 1e-9 }
            val room = span * 0.05
            return Scale(floor((low - room) / step) * step, ceil((high + room) / step) * step, step)
        }
    }
}

object Timeline {
    /**
     * Seconds that one drawn point covers, for about [most] points in [width]. Always a power of two,
     * and [held] stays until it is clearly wrong, so a pinch does not go back and forth between two.
     */
    fun bin(width: Double, most: Int = 400, held: Double? = null): Double {
        val ideal = width / most
        return held?.takeIf { it in ideal * 0.8..ideal * 2.5 } ?: 2.0.pow(ceil(log2(ideal)))
    }

    /**
     * Neighbours become their median, so one odd beat does not rule. The groups stand on the clock and
     * not on the edge of the screen: dragging a chart moves the same points, it does not make new ones.
     */
    fun thinned(samples: List<Sample>, bin: Double): List<Sample> {
        val out = ArrayList<Sample>()
        val near = ArrayList<Sample>()
        fun close() {
            if (near.size == 1) out += near[0]
            else if (near.size > 1) out += Sample(near.sumOf { it.at } / near.size, near.map { it.value }.sorted()[near.size / 2])
            near.clear()
        }
        var group = Double.NaN
        for (s in samples.sortedBy { it.at }) {
            val at = floor(s.at / bin)
            if (at != group) close()
            group = at
            near += s
        }
        close()
        return out
    }

    /** Those of [samples] that [window] shows and one more to each side, so a line runs to the edge. */
    fun near(samples: List<Sample>, window: TimeWindow): List<Sample> {
        fun before(at: Double) = samples.binarySearch { if (it.at < at) -1 else 1 }.let { -it - 1 }
        val from = (before(window.start) - 1).coerceAtLeast(0)
        val to = (before(window.end + 1e-3) + 1).coerceAtMost(samples.size)
        return if (from < to) samples.subList(from, to) else emptyList()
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
