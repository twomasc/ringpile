package md.thomas.openoura.data

import java.time.LocalDate
import kotlin.math.ceil

/** One calendar day of energy, midnight to midnight on the wearer's clock, in hours. */
class EnergyChart(energy: Map<String, EnergyDay>, date: String, private val offsetAt: (Double) -> Double) {
    data class Point(val hour: Double, val level: Double)
    data class Quarter(val hour: Double, val kind: Char, val height: Double)

    private val midnight = LocalDate.parse(date).toEpochDay() * 86_400.0
    private fun hour(unix: Double) = (unix + offsetAt(unix) - midnight) / 3600

    private val near = listOf(-1L, 0L, 1L).mapNotNull { energy[LocalDate.parse(date).plusDays(it).toString()] }

    /** 24, or later when the day went on past midnight. */
    val hours: Double = maxOf(24.0, energy[date]?.let { ceil(hour(it.endUnix)) } ?: 24.0)

    /** A line for each time awake. */
    val awake: List<List<Point>> = near.map { day -> day.samples.map { Point(hour(it.at), it.value) }.filter(::inside) }.filter { it.isNotEmpty() }

    /** From going to bed to waking up: only the two ends are known. */
    val nights: List<Pair<Point, Point>> = near.zipWithNext().filter { (a, b) -> a.whole && b.sleptFrom - a.endUnix in -3600.0..3600.0 }
        .map { (a, b) -> Point(hour(a.endUnix), a.now) to Point(hour(b.wokeUnix), b.start) }
        .filter { (a, b) -> b.hour > 0 && a.hour < hours }

    val asleep: List<ClosedFloatingPointRange<Double>> = near.filter { it.sleptFrom > 0 }
        .map { hour(it.sleptFrom).coerceAtLeast(0.0)..hour(it.wokeUnix).coerceAtMost(hours) }
        .filter { it.start < it.endInclusive }

    val quarters: List<Quarter> = near.flatMap { day ->
        day.kinds.mapIndexed { i, kind -> Quarter(hour(day.wokeUnix + i * 900.0), kind, day.heights.getOrElse(i) { 0.0 }) }
    }.filter { it.hour >= 0 && it.hour < hours }

    /** What there is to read at a touch: the level there, and the quarter it lies in. */
    fun at(hour: Double): Pair<Point, Quarter?>? {
        val point = awake.flatten().minByOrNull { kotlin.math.abs(it.hour - hour) } ?: return null
        return point to quarters.firstOrNull { kotlin.math.abs(it.hour - point.hour) < 0.01 }
    }

    private fun inside(p: Point) = p.hour in 0.0..hours
}
