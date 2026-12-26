package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import md.thomas.openoura.data.Battery
import md.thomas.openoura.data.How
import md.thomas.openoura.data.Summary
import md.thomas.openoura.store.ZoneLog

private const val DAY = 86_400.0
private val DAYS = listOf(1, 3, 7, 14)

/** Longer than this without a word from the ring, and the line between two levels is a guess. */
private const val SILENT = DAY / 2

/** What the ring's battery holds, how fast it goes, how fast it comes back, and every charge. */
@Composable
fun BatteryScreen(s: Summary) {
    val colors = Obs.colors
    val context = LocalContext.current
    val offsetAt = remember { ZoneLog.clock(context) }
    val battery = s.battery
    var days by remember { mutableIntStateOf(LastView.batteryDays(context).takeIf { it in DAYS } ?: 7) }
    var picked by remember(s) { mutableStateOf<List<Double>?>(null) }
    fun moment(at: Double) = day(at, offsetAt(at)) + " " + hm(at, offsetAt(at))

    Sheet("Battery") {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (battery == null) {
                EmptyNote("Nothing from the ring's battery yet. It comes with the next sync.")
                return@Column
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val at = picked?.get(0) ?: battery.atUnix
                val pct = picked?.get(1)?.toInt() ?: battery.pct
                Text(moment(at), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.muted)
                Text(
                    "$pct%", fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium,
                    color = if (pct < 20) colors.bad else colors.ink,
                )
                val now = System.currentTimeMillis() / 1000.0
                val left = battery.left(now) ?: "Too early to say how long it lasts"
                Text(if (picked == null) left else "Read from the chart", fontFamily = Obs.serif, fontSize = 20.sp, color = colors.ink)
                if (picked != null) Said("The newest level is ${battery.pct}%. $left.")
                else battery.emptyAt?.takeIf { it > now }?.let {
                    Said("Empty around ${if (it - now < 1.5 * DAY) moment(it) else day(it, offsetAt(it))}, if it goes on like this.")
                }
            }
            val history = s.device?.batteryHistory.orEmpty()
            if (history.size > 1) {
                Segmented(
                    options = DAYS.map { if (it == 1) "1 day" else "$it days" },
                    selectedIndex = DAYS.indexOf(days),
                    onSelect = { days = DAYS[it]; picked = null; LastView.keepBatteryDays(context, days) },
                )
                BatteryChart(history, days, offsetAt, picked) { picked = it }
                Said("Green is on the charger. Touch the chart to read a level." + if (history.gaps(days)) " Dashed is a time the ring said nothing." else "")
            }
            HowLink(How.BATTERY)

            Rule("running down")
            if (battery.perDayNow == null && battery.perDayUsual == null) {
                Said("This takes half a day away from the charger, with the ring's levels synced.")
            } else {
                battery.perDayNow?.let { ObsStat("this charge", "${percent(it)} a day") }
                battery.perDayUsual?.let { ObsStat("usually", "${percent(it)} a day") }
                battery.fullLasts?.let { ObsStat("full to empty", Battery.span(it)) }
            }

            Rule("charging")
            if (battery.perHour == null) {
                Said("How fast it charges shows after a charge the ring has told about step by step.")
            } else {
                ObsStat("on the charger", "${percent(battery.perHour)} an hour")
                battery.emptyToFull?.let { ObsStat("empty to full", Battery.minutes(it)) }
            }

            if (battery.charges.isNotEmpty()) {
                Rule("every charge")
                for (charge in battery.charges.take(5)) ChargeRow(charge, moment(charge.startUnix), running = charge == battery.charges.first())
                val older = battery.charges.drop(5)
                if (older.isNotEmpty()) Folded("Older charges", "${older.size} more") {
                    for (charge in older) ChargeRow(charge, moment(charge.startUnix), running = false)
                }
            }
        }
    }
}

/** A small number needs its decimal. */
private fun percent(value: Double): String = fmt(value, if (value < 3) 1 else 0) + "%"

private fun day(at: Double, offset: Double): String =
    java.time.LocalDate.ofEpochDay(floor((at + offset) / DAY).toLong()).toString()

private fun List<List<Double>>.gaps(days: Int): Boolean {
    val from = last()[0] - days * DAY
    return zipWithNext().any { (a, b) -> b[0] > from && b[0] - a[0] > SILENT }
}

@Composable
private fun ChargeRow(c: Battery.Charge, start: String, running: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ObsStat(start, "${c.from} to ${c.to}%")
        val took = c.minutes?.let { "Took ${Battery.minutes(it.toDouble())}" }
        val lasted = c.lastedH?.takeIf { it >= 1 }?.let {
            if (running) "${Battery.span(it)} since, down to ${c.downTo}% so far" else "Lasted ${Battery.span(it)}, down to ${c.downTo}%"
        }
        listOfNotNull(took, lasted).takeIf { it.isNotEmpty() }?.let { Said(it.joinToString(". ") { part -> part.replaceFirstChar(Char::uppercase) } + ".") }
    }
}

@Composable
private fun BatteryChart(
    history: List<List<Double>>, days: Int, offsetAt: (Double) -> Double, picked: List<Double>?, onPick: (List<Double>?) -> Unit,
) {
    val colors = Obs.colors
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
    val left = numberRoom(measurer, label, "100")
    val end = history.last()[0]
    val start = end - days * DAY
    // one before the edge, so that the line comes in from the side
    val shown = remember(history, days) { history.drop((history.indexOfFirst { it[0] >= start } - 1).coerceAtLeast(0)) }
    fun nearest(x: Float, width: Int): List<Double>? {
        val at = start + (x - left) / (width - left) * (end - start)
        return shown.filter { it[0] >= start }.minByOrNull { abs(it[0] - at) }
    }
    Canvas(
        Modifier.fillMaxWidth().height(200.dp)
            .semantics { contentDescription = "Battery level over the last $days days, ${history.last()[1].toInt()}% at the end" }
            .pointerInput(shown) { detectTapGestures { onPick(nearest(it.x, size.width)) } }
            .pointerInput(shown) { detectHorizontalDragGestures { change, _ -> change.consume(); onPick(nearest(change.position.x, size.width)) } },
    ) {
        val bottom = size.height - 22.dp.toPx()
        val top = 8.dp.toPx()
        fun x(at: Double) = left + (size.width - left) * ((at - start) / (end - start)).toFloat()
        fun y(pct: Double) = bottom - (bottom - top) * (pct / 100).toFloat()

        for (pct in listOf(0, 25, 50, 75, 100)) {
            drawLine(colors.rule, Offset(left, y(pct.toDouble())), Offset(size.width, y(pct.toDouble())), 0.75.dp.toPx())
            if (pct % 50 != 0) continue
            val text = measurer.measure("$pct", label)
            drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y(pct.toDouble()) - text.size.height / 2))
        }
        // Midnights, or every six hours of a single day. As many get a label as there is room for.
        val step = if (days == 1) DAY / 4 else DAY
        val offset = offsetAt(end)
        var free = left
        var tick = (floor((start + offset) / step) + 1) * step - offset
        while (tick <= end) {
            drawLine(colors.rule, Offset(x(tick), top), Offset(x(tick), bottom), 0.75.dp.toPx())
            val text = measurer.measure(if (days == 1) hm(tick, offset) else day(tick, offset).drop(5), label)
            val at = x(tick) - text.size.width / 2
            if (at >= free && at + text.size.width <= size.width) {
                drawText(text, topLeft = Offset(at, size.height - text.size.height))
                free = at + text.size.width + 8.dp.toPx()
            }
            tick += step
        }
        val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
        for ((a, b) in shown.zipWithNext()) {
            // the piece that comes in over the edge starts at it
            val from = if (a[0] >= start) a else listOf(start, a[1] + (b[1] - a[1]) * (start - a[0]) / (b[0] - a[0]))
            drawLine(
                if (b[1] > a[1]) colors.good else colors.ink, Offset(x(from[0]), y(from[1])), Offset(x(b[0]), y(b[1])),
                (if (b[1] > a[1]) 3.dp else 1.8.dp).toPx(), StrokeCap.Round, dashes.takeIf { b[0] - a[0] > SILENT },
            )
        }
        picked?.let {
            val at = Offset(x(it[0]), y(it[1]))
            drawLine(colors.ink.copy(alpha = 0.35f), Offset(at.x, top), Offset(at.x, bottom), 1.dp.toPx())
            drawCircle(colors.paper, 7.dp.toPx(), at)
            drawCircle(colors.ink, 5.dp.toPx(), at)
        }
    }
}
