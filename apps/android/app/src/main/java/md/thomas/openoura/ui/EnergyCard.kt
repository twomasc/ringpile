package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import md.thomas.openoura.data.EnergyChart
import md.thomas.openoura.data.EnergyDay
import md.thomas.openoura.data.EnergyStats
import md.thomas.openoura.data.Summary
import md.thomas.openoura.store.ZoneLog

/** What is left of the day as of the newest reading, how it got there, and what it went on. */
@Composable
fun EnergyCard(s: Summary, day: String, today: Boolean, onOpen: () -> Unit) {
    val colors = Obs.colors
    val context = LocalContext.current
    val energy = s.energy.getValue(day)
    val offsetAt = remember { ZoneLog.clock(context) }
    val usual = remember(s.energy, day) { EnergyStats(s.energy).usualBefore(day) }
    val chart = remember(s.energy, day) { EnergyChart(s.energy, day, offsetAt) }
    val at = hm(energy.endUnix, offsetAt(energy.endUnix))
    Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ObsTag("energy left")
            Text(if (today) "at $at" else "$day $at", fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${energy.now.roundToInt()}", fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Text(energy.word, Modifier.padding(bottom = 6.dp), fontFamily = Obs.serif, fontSize = 20.sp, color = colors.ink)
        }
        EnergyDayChart(chart, 150.dp)
        againstUsual(energy, usual)?.let { Said(it) }
        Folded("Where it went", tookTheMost(energy)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EnergyParts(energy, overnight(s, day))
                Said(
                    "It starts at your readiness and follows your movement and pulse, up to the newest reading from the ring. " +
                        "The amounts are Ringpile's own judgement, not a measurement of your body, and not medical advice."
                )
            }
        }
        ActionRow("Energy over time", go = true, onClick = onOpen)
    }
}

/** On the page about it: one day in full, then what the days in view cost on average. */
@Composable
internal fun EnergyDetails(s: Summary, day: String, shown: List<EnergyDay>) {
    val context = LocalContext.current
    val offsetAt = remember { ZoneLog.clock(context) }
    s.energy[day]?.let { energy ->
        val usual = remember(s.energy, day) { EnergyStats(s.energy).usualBefore(day) }
        Rule("the day of $day")
        EnergyDayChart(remember(s.energy, day) { EnergyChart(s.energy, day, offsetAt) }, 200.dp)
        againstUsual(energy, usual)?.let { Said(it) }
        EnergyParts(energy, overnight(s, day))
    }
    if (shown.size < 2) return
    val average = EnergyStats.average(shown) ?: return
    Rule("an average day here")
    EnergyParts(average)
}

/** One day at a time, midnight to midnight, with a finger on it to read a point. */
@Composable
internal fun EnergyDays(s: Summary) {
    val colors = Obs.colors
    val context = LocalContext.current
    val offsetAt = remember { ZoneLog.clock(context) }
    val newest = s.energy.keys.maxOrNull() ?: return EmptyNote("Nothing yet. Energy starts with your first readiness, after about a week of nights.")
    val oldest = s.energy.keys.min()
    var day by rememberSaveable { mutableStateOf(newest) }
    var hour by remember(day) { mutableStateOf<Double?>(null) }
    val chart = remember(s.energy, day) { EnergyChart(s.energy, day, offsetAt) }
    val energy = s.energy[day]
    val read = hour?.let(chart::at)
    val level = read?.first?.level ?: energy?.now

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ObsTag(
            when {
                read != null -> "$day ${clockOf(read.first.hour)}"
                energy == null -> day
                else -> "$day ${hm(energy.endUnix, offsetAt(energy.endUnix))}"
            }
        )
        Text(level?.let { "${it.roundToInt()}" } ?: "-", fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium, color = colors.ink)
        val said = if (read != null) quarterSaid(read.second?.kind)?.replaceFirstChar { it.uppercase() } else energy?.word
        Text(said ?: if (energy == null) "Not worked out for this day" else " ", fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
    }
    EnergyDayChart(chart, 240.dp, picked = read?.first) { hour = it }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ActionRow("‹ Day before", enabled = day > oldest, modifier = Modifier.weight(1f)) { day = LocalDate.parse(day).minusDays(1).toString() }
        ActionRow("Day after ›", enabled = day < newest, modifier = Modifier.weight(1f)) { day = LocalDate.parse(day).plusDays(1).toString() }
    }
    if (energy != null) {
        againstUsual(energy, remember(s.energy, day) { EnergyStats(s.energy).usualBefore(day) })?.let { Said(it) }
        EnergyParts(energy, overnight(s, day))
    }
    Said(
        "The line is what you had left. The bars are what each quarter of an hour was: how hard you moved, or how high your pulse was " +
            "while you sat still, against your own quiet pulse. A raised pulse can be stress, but also coffee, heat, a meal or an illness. " +
            "Through the night only the two ends are known, so the line there is dashed."
    )
}

internal fun clockOf(hour: Double): String = (hour * 60).roundToInt().let { "%02d:%02d".format(it / 60 % 24, it % 60) }

/** Midnight to midnight: the level as a line, over what each quarter of an hour was. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnergyDayChart(chart: EnergyChart, height: Dp, picked: EnergyChart.Point? = null, onPick: ((Double) -> Unit)? = null) {
    val colors = Obs.colors
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
    val gutter = 28f
    fun hourAt(x: Float, width: Int, density: Float) = ((x - gutter * density) / (width - gutter * density)).coerceIn(0f, 1f) * chart.hours
    val tone = mapOf('m' to colors.good, 'h' to colors.bad, 'c' to colors.deep, 'o' to colors.edge)
    val last = chart.awake.lastOrNull()?.last()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .semantics {
                    contentDescription = if (last == null) "No energy for this day" else "Energy from midnight to midnight, ${last.level.roundToInt()} at ${clockOf(last.hour)}"
                }
                .then(
                    if (onPick == null) Modifier else Modifier
                        .pointerInput(chart) { detectTapGestures { onPick(hourAt(it.x, size.width, density)) } }
                        .pointerInput(chart) { detectHorizontalDragGestures { change, _ -> onPick(hourAt(change.position.x, size.width, density)) } }
                )
        ) {
            val left = gutter * density
            val strip = 5.dp.toPx()
            val floor = size.height - 20.dp.toPx() - strip
            val ceiling = 6.dp.toPx()
            fun x(hour: Double) = left + (size.width - left) * (hour / chart.hours).toFloat()
            fun y(level: Double) = floor - (floor - ceiling) * (level / 100).toFloat()
            for (level in listOf(0, 25, 50, 75, 100)) {
                drawLine(colors.rule, Offset(left, y(level.toDouble())), Offset(size.width, y(level.toDouble())), 0.75.dp.toPx())
                if (level % 50 == 0) {
                    val text = measurer.measure("$level", label)
                    drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y(level.toDouble()) - text.size.height / 2))
                }
            }
            for (hour in 0..chart.hours.toInt() step 6) {
                val text = measurer.measure(if (hour == 24) "24" else "%02d".format(hour % 24), label)
                drawText(text, topLeft = Offset((x(hour.toDouble()) - text.size.width / 2).coerceAtMost(size.width - text.size.width), size.height - text.size.height))
            }
            val wide = (x(0.25) - x(0.0)) * 0.72f
            for (q in chart.quarters) tone[q.kind]?.let {
                drawRect(it.copy(alpha = if (q.kind == 'o') 0.45f else 0.8f), Offset(x(q.hour), y(q.height)), Size(wide, floor - y(q.height)))
            }
            for (span in chart.asleep) drawRect(colors.deep, Offset(x(span.start), floor + 2.dp.toPx()), Size(x(span.endInclusive) - x(span.start), strip - 1.dp.toPx()))
            for (q in chart.quarters) if (q.kind == 'n') drawRect(colors.deep, Offset(x(q.hour), floor + 2.dp.toPx()), Size(x(0.25) - x(0.0), strip - 1.dp.toPx()))
            clipRect(left = left) {
                for ((from, to) in chart.nights) drawLine(
                    colors.ink2, Offset(x(from.hour), y(from.level)), Offset(x(to.hour), y(to.level)), 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
                for (line in chart.awake) {
                    val path = Path()
                    line.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.hour), y(p.level)) else path.lineTo(x(p.hour), y(p.level)) }
                    // A rim of paper keeps the line apart from the bars behind it.
                    drawPath(path, colors.paper, style = Stroke(5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(path, colors.ink, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            (picked ?: last)?.let {
                if (picked != null) drawLine(colors.ink.copy(alpha = 0.35f), Offset(x(it.hour), ceiling), Offset(x(it.hour), floor), 1.dp.toPx())
                drawCircle(colors.paper, 6.5.dp.toPx(), Offset(x(it.hour), y(it.level)))
                drawCircle(colors.ink, 4.5.dp.toPx(), Offset(x(it.hour), y(it.level)))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((color, name) in listOf(colors.good to "moving", colors.bad to "raised pulse", colors.edge to "usual pulse", colors.deep to "calm or asleep")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
                    Text(name, fontFamily = Obs.prose, fontSize = 12.sp, color = colors.ink2)
                }
            }
        }
    }
}

@Composable
private fun EnergyParts(e: EnergyDay, overnight: Double? = null) {
    val colors = Obs.colors
    @Composable
    fun line(name: String, figure: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink)
        Text(figure, fontFamily = Obs.mono, fontSize = 14.sp, color = colors.ink2)
    }
    overnight?.let { line("The night before", signed(it)) }
    line("When you woke", "${e.start.roundToInt()}")
    line("Being awake", signed(-e.awake))
    line("Moving", signed(-e.movement))
    line("Raised pulse while still", signed(-e.pulse))
    line("Rest and naps", signed(e.rest))
    line(if (e.whole) "When you went to bed" else "At the newest reading", "${e.now.roundToInt()}")
    if (e.blindMin >= 60) {
        Said("The ring sent nothing for ${fmtMinutes(e.blindMin)} of this day. Only being awake is counted there.")
    }
}

/** What the night into [day] gave, when the day before it was followed to bed. */
internal fun overnight(s: Summary, day: String): Double? {
    val before = s.energy[LocalDate.parse(day).minusDays(1).toString()]?.takeIf { it.whole } ?: return null
    return s.energy[day]?.let { it.start - before.now }
}

/** What a letter in [EnergyDay.kinds] stands for. */
internal fun quarterSaid(kind: Char?): String? = when (kind) {
    'm' -> "moving"
    'h' -> "still, with a raised pulse"
    'c' -> "still, with a calm pulse"
    'o' -> "still, with your usual pulse"
    'n' -> "asleep"
    '-' -> "nothing from the ring"
    else -> null
}

internal fun signed(points: Double): String = points.roundToInt().let { if (it > 0) "+$it" else "$it" }

internal fun tookTheMost(e: EnergyDay): String {
    val (name, points) = listOf("being awake" to e.awake, "moving" to e.movement, "a raised pulse" to e.pulse).maxBy { it.second }
    return if (points < 1) "The day has just begun." else "Most on $name: ${points.roundToInt()}"
}

internal fun againstUsual(e: EnergyDay, usual: List<Double>): String? {
    val then = usual.getOrNull(e.levels.lastIndex) ?: return null
    val off = (e.now - then).roundToInt()
    return if (abs(off) < 3) "About as usual this long after waking."
    else "${abs(off)} ${if (off > 0) "more" else "less"} than usual this long after waking."
}
