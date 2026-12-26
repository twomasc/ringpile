package md.thomas.openoura.ui

import androidx.compose.ui.platform.LocalDensity
import md.thomas.openoura.data.How
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.MonthOf
import md.thomas.openoura.data.Night
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.Trends
import md.thomas.openoura.data.Versus
import md.thomas.openoura.data.VitalKind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

internal enum class Span(val label: String, val days: Int?) {
    DAY("day", 1), WEEK("7d", 7), MONTH("30d", 30), QUARTER("90d", 90), YEAR("1y", 365), ALL("all", null)
}

/** One nightly number over time: last night against the usual, where it is going, and what it was. */
@Composable
fun VitalTrendScreen(s: Summary, kind: VitalKind, startOnDay: Boolean) {
    val colors = Obs.colors
    val context = LocalContext.current
    var span by rememberSaveable { mutableStateOf(if (startOnDay && kind.hasDay) Span.DAY else LastView.span(context, kind)) }
    val trends = remember(s, kind) { Trends(kind.series(s)) }
    val usual = kind.baseline(s)
    val spans = Span.entries.filter { it != Span.DAY || kind.hasDay }
    var picked by remember(span, trends) { mutableStateOf<Night?>(null) }

    Sheet(kind.heading) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Segmented(
                options = spans.map { it.label },
                selectedIndex = spans.indexOf(span),
                onSelect = { span = spans[it]; LastView.keepSpan(context, kind, span) },
            )
            if (span == Span.DAY) {
                if (kind == VitalKind.ENERGY) EnergyDays(s) else DayTimeline(kind, refresh = s)
                HowLink(How.of(kind))
                return@Column
            }
            Text(kind.caption, fontFamily = Obs.prose, fontSize = 14.sp, lineHeight = 20.sp, color = colors.ink2)
            val latest = trends.latest
            if (latest == null) {
                EmptyNote(
                    if (kind == VitalKind.ENERGY) "No whole day yet. The first one is here when you have worn the ring from one night to the next."
                    else "No nights yet. The first one is here the morning after you have slept with the ring on."
                )
                return@Column
            }
            LastNight(kind, picked ?: latest, isLatest = picked == null || picked == latest, usual = usual)

            val shown = span.days?.let { trends.window(it) } ?: trends.nights
            if (trends.nights.size > 1) {
                TrendChart(
                    kind = kind,
                    nights = shown,
                    line = trends.weekly(shown),
                    from = span.days?.takeIf { trends.reach >= it }?.let { latest.day.minusDays(it - 1L) } ?: shown.first().day,
                    band = usual?.let { u -> trends.spread?.let { u - it to u + it } },
                    picked = picked,
                    onPick = { picked = it },
                )
                Said(
                    listOfNotNull(
                        "Each dot is ${if (kind == VitalKind.ENERGY) "an" else "a"} ${kind.noun}. Touch the chart to read one.",
                        "The line is the average of the last 7 days.".takeIf { trends.weekly(shown).size > 1 },
                        "The grey band is where most of your ${kind.noun}s lie.".takeIf { usual != null && trends.spread != null },
                    ).joinToString(" ")
                )
                HowLink(How.of(kind))
                InThisStretch(kind, shown)
            }
            if (kind == VitalKind.READINESS) {
                val on = (picked ?: latest).day.toString()
                ReadinessDetails(s.readiness[on], on, shown.mapNotNull { s.readiness[it.day.toString()] })
            }

            if (kind == VitalKind.ENERGY) {
                EnergyDetails(s, (picked ?: latest).day.toString(), shown.mapNotNull { s.energy[it.day.toString()] })
            }

            Rule("compared")
            val versus = trends.versus
            for (v in versus) VersusRow(kind, v)
            comingUp(trends)?.let { Said(it) }

            if (trends.months.size > 1) {
                Rule("month by month")
                Bars(kind, trends.months.take(12).map { Bar(it.month.toString(), it.average, countIn(kind, it)) })
            }
            trends.weekdays?.let { days ->
                Rule(if (kind == VitalKind.ENERGY) "by the day of the week" else "by the day you woke up")
                Bars(kind, days.map { (d, v) -> Bar(dayName(d), v, null) })
                Said("The last six months." + if (kind == VitalKind.ENERGY) "" else " Mornings after late nights or alcohol often stand out here.")
            }
        }
    }
}

private fun countIn(kind: VitalKind, m: MonthOf): String {
    val noun = if (kind == VitalKind.ENERGY) "day" else "night"
    return if (m.nights == 1) "1 $noun" else "${m.nights} ${noun}s"
}

private fun dayName(d: DayOfWeek): String = d.name.take(3).lowercase().replaceFirstChar { it.uppercase() }

/** What more nights will bring, so an empty part of the page explains itself. */
private fun comingUp(t: Trends): String? = when {
    t.versus.isEmpty() -> "After about two weeks the last 7 days are set against the 7 before them."
    t.versus.none { it.title.startsWith("30 days against the 30") } -> "After about two months: 30 days against the 30 before."
    t.versus.none { it.title.endsWith("year ago") } -> "After a year: 30 days against the same 30 a year ago."
    else -> null
}

@Composable
private fun LastNight(kind: VitalKind, night: Night, isLatest: Boolean, usual: Double?) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ObsTag(if (isLatest) "latest ${kind.noun} · ${night.day}" else if (kind.noun == "night") "night to ${night.day}" else "${night.day}")
        Row(verticalAlignment = Alignment.Bottom) {
            Text(fmt(night.value, kind.decimals), fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Spacer(Modifier.width(6.dp))
            Text(kind.unit, Modifier.padding(bottom = 6.dp), fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink2)
        }
        if (usual != null) {
            val off = night.value - usual
            val small = if (kind.decimals > 0) 0.05 else 0.5
            Text(
                if (abs(off) < small) "exactly your usual, ${fmt(usual, kind.decimals)}"
                else "${kind.said(fmt(abs(off), kind.decimals))} ${if (off > 0) "above" else "below"} your usual ${fmt(usual, kind.decimals)}",
                fontFamily = Obs.prose, fontSize = 14.sp,
                color = colors.tone(off / usual * 100, kind.goodWhenPositive).let { if (it == colors.chart) colors.ink2 else it },
            )
        }
    }
}

@Composable
private fun InThisStretch(kind: VitalKind, nights: List<Night>) {
    if (nights.isEmpty()) return
    val low = nights.minBy { it.value }
    val high = nights.maxBy { it.value }
    Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ObsStat("average", kind.said(fmt(nights.map { it.value }.average(), kind.decimals.coerceAtLeast(1))))
        ObsStat("highest", "${fmt(high.value, kind.decimals)}  ${high.day}")
        ObsStat("lowest", "${fmt(low.value, kind.decimals)}  ${low.day}")
        ObsStat("${kind.noun}s", "${nights.size}")
    }
}

@Composable
private fun VersusRow(kind: VitalKind, v: Versus) {
    val colors = Obs.colors
    val decimals = kind.decimals.coerceAtLeast(1)
    val sign = if (v.change >= 0) "+" else "-"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(v.title, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                "${fmt(v.before, decimals)} → ${fmt(v.now, decimals)}",
                Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = colors.ink,
            )
            // A temperature in percent means nothing: 0.3 degrees is the news, not 0.9%.
            val percent = v.percent?.takeIf { kind != VitalKind.TEMP && !kind.isScore }
            Text(
                kind.said("$sign${fmt(abs(v.change), decimals)}") + (percent?.let { " · $sign${fmt(abs(it))}%" } ?: ""),
                fontFamily = Obs.mono, fontSize = 13.sp,
                color = colors.tone(if (kind.isScore) v.percent else percent, kind.goodWhenPositive, threshold = 5.0),
            )
        }
        Text("${v.beforeNights} ${kind.noun}s, then ${v.nowNights}", fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
    }
}

private data class Bar(val name: String, val value: Double, val note: String?)

/** Bars that start a little under the lowest: the differences are small beside the numbers themselves. */
@Composable
private fun Bars(kind: VitalKind, bars: List<Bar>) {
    val colors = Obs.colors
    val lo = bars.minOf { it.value }
    val hi = bars.maxOf { it.value }
    val room = (hi - lo).coerceAtLeast(1e-6)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in bars) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                @Composable
                fun bar() = Box(
                    Modifier.fillMaxWidth(if (hi - lo < 1e-6) 0.6f else (0.2 + 0.8 * (b.value - lo) / room).toFloat())
                        .height(if (b.note == null) 14.dp else 8.dp).background(colors.muted.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                )
                val figure = fmt(b.value, kind.decimals.coerceAtLeast(1))
                if (b.note == null) {
                    // The columns grow with the text, or it is cut.
                    val large = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    Text(b.name, Modifier.width(36.dp * large), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2, maxLines = 1)
                    Box(Modifier.weight(1f)) { bar() }
                    Text(
                        figure, Modifier.width(50.dp * large), fontFamily = Obs.mono, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        color = colors.ink, textAlign = TextAlign.End, maxLines = 1,
                    )
                } else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                        Text(b.name, fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink)
                        Text(b.note, Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
                        Text(figure, fontFamily = Obs.mono, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                    }
                    bar()
                }
            }
        }
        Said("The bars show the differences: they do not start at zero.")
    }
}

/** Nights on a real calendar, so a week without the ring is a gap and not a jump. */
@Composable
private fun TrendChart(
    kind: VitalKind,
    nights: List<Night>,
    line: List<Night>,
    from: LocalDate,
    band: Pair<Double, Double>?,
    picked: Night?,
    onPick: (Night?) -> Unit,
) {
    if (nights.isEmpty()) return EmptyNote("No ${kind.noun}s in this stretch.")
    val colors = Obs.colors
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
    val to = nights.last().day
    val days = ChronoUnit.DAYS.between(from, to).coerceAtLeast(1)
    val low = minOf(nights.minOf { it.value }, band?.first ?: Double.MAX_VALUE)
    val high = maxOf(nights.maxOf { it.value }, band?.second ?: -Double.MAX_VALUE)
    val pad = ((high - low) * 0.1).coerceAtLeast(if (kind.decimals > 0) 0.1 else 1.0)
    val bottom = low - pad
    val top = high + pad
    val gutter = 34f // dp kept free on the left for the numbers

    fun nearest(x: Float, width: Float, density: Float): Night {
        val left = gutter * density
        val at = ((x - left) / (width - left - 8 * density)).coerceIn(0f, 1f) * days
        return nights.minBy { abs(ChronoUnit.DAYS.between(from, it.day) - at) }
    }

    Canvas(
        Modifier.fillMaxWidth().height(230.dp)
            .semantics {
                contentDescription = "${kind.heading}, ${nights.size} ${kind.noun}s from ${nights.first().day} to $to, " +
                    "from ${fmt(nights.minOf { it.value }, kind.decimals)} to ${fmt(nights.maxOf { it.value }, kind.decimals)} ${kind.unit}"
            }
            .pointerInput(nights) { detectTapGestures { onPick(nearest(it.x, size.width.toFloat(), density)) } }
            .pointerInput(nights) {
                // Sideways only: up and down still scrolls the page.
                detectHorizontalDragGestures { change, _ -> onPick(nearest(change.position.x, size.width.toFloat(), density)) }
            }
    ) {
        val left = gutter * density
        val right = size.width - 8.dp.toPx()
        val floor = size.height - 22.dp.toPx()
        val ceiling = 8.dp.toPx()
        fun x(day: LocalDate) = left + (right - left) * ChronoUnit.DAYS.between(from, day) / days.toFloat()
        fun y(value: Double) = floor - (floor - ceiling) * ((value - bottom) / (top - bottom)).toFloat()

        band?.let { (lo, hi) ->
            drawRect(colors.rule.copy(alpha = 0.6f), Offset(left, y(hi)), Size(right - left, y(lo) - y(hi)))
        }
        for (step in 0..3) {
            val value = bottom + (top - bottom) * (step + 0.5) / 4
            val text = measurer.measure(fmt(value, kind.decimals), label)
            drawLine(colors.rule, Offset(left, y(value)), Offset(right, y(value)), 0.75.dp.toPx())
            drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y(value) - text.size.height / 2))
        }
        val first = measurer.measure(from.toString(), label)
        drawText(first, topLeft = Offset(left, size.height - first.size.height))
        val last = measurer.measure(to.toString(), label)
        drawText(last, topLeft = Offset(right - last.size.width, size.height - last.size.height))

        val dot = (if (days <= 45) 3.2f else if (days <= 120) 2.3f else 1.5f).dp.toPx()
        for (n in nights) drawCircle(colors.muted.copy(alpha = 0.65f), dot, Offset(x(n.day), y(n.value)))

        val path = Path()
        var before: Night? = null
        for (n in line) {
            val gap = before?.let { ChronoUnit.DAYS.between(it.day, n.day) > 7 } ?: true
            if (gap) path.moveTo(x(n.day), y(n.value)) else path.lineTo(x(n.day), y(n.value))
            before = n
        }
        drawPath(path, colors.ink, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        picked?.let {
            val at = Offset(x(it.day), y(it.value))
            drawLine(colors.ink.copy(alpha = 0.35f), Offset(at.x, ceiling), Offset(at.x, floor), 1.dp.toPx())
            drawCircle(colors.paper, 7.dp.toPx(), at)
            drawCircle(colors.ink, 5.dp.toPx(), at)
        }
    }
}
