package md.thomas.openoura.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.Sleep
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The polysomnograph: hypnogram + aligned signal lanes + a scrubber. Port of the
// `Polysomnograph` / `HypnoCanvas` / `SignalCanvas` views in apps/ios/OuraApp/Reports.swift.
//
// One deliberate divergence, already noted in docs/clients.md: the web has a hover
// crosshair, while touch clients use a drag scrubber. Same idea, adapted to the input.

private val HYP_H = 104.dp
private val STAGE_LINE = 7.dp
private val LANE_H = 44.dp

private class SignalLane(val v: List<Double>, val color: Color, val dp: Int, val span: List<Double>)
private class Lane(val label: String, val unit: String, val signal: SignalLane?, val stages: List<Int>?)

@Composable
fun Polysomnograph(night: NightRow, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val lanes = remember(night) { buildLanes(night, colors.chart) }
    if (lanes.isEmpty()) return

    val win = remember(night) { nightWindow(night) }
    var cursorF by remember { mutableStateOf<Float?>(null) }
    var bubble by remember { mutableIntStateOf(0) }
    val hours = remember(win) { hourTicks(win).map { (it - win.a).toFloat() / win.span } }

    Box(
        modifier
            .fillMaxWidth()
            .semantics { contentDescription = "The night from ${clockAt(win, 0.0)} to ${clockAt(win, 1.0)}: " + lanes.joinToString { it.label } }
            .pointerInput(lanes.size) {
                // Sideways only: a drag up or down is the page's, or it cannot be scrolled past.
                detectHorizontalDragGestures(
                    onDragStart = { pos -> cursorF = (pos.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> cursorF = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { cursorF = null },
                    onDragCancel = { cursorF = null },
                )
            }
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (lane in lanes) LaneRow(lane, cursorF, hours)
            ClockRow(win)
        }

        cursorF?.let { f ->
            Canvas(Modifier.matchParentSize()) {
                val x = size.width * f
                drawLine(colors.ink.copy(alpha = 0.85f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            }
            Box(Modifier.matchParentSize()) {
                Text(
                    text = clockAt(win, f.toDouble()),
                    // On the finger's side of the line until there is no more room, and never outside the chart.
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val placed = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                            bubble = placed.width
                            layout(constraints.maxWidth, placed.height) {
                                placed.place((constraints.maxWidth * f - bubble / 2f).toInt().coerceIn(0, max(0, constraints.maxWidth - bubble)), 0)
                            }
                        }
                        .background(colors.ink, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    fontFamily = Obs.mono,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.paper,
                )
            }
        }
    }
}

/** What it is and its number on a line of their own, so that no text size can cut them, and the chart in full width under it. */
@Composable
private fun LaneRow(lane: Lane, cursorF: Float?, hours: List<Float>) {
    val colors = Obs.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            Text(lane.label, Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
            Text(gutterValue(lane, cursorF), fontFamily = Obs.mono, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.ink, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().height(if (lane.stages != null) HYP_H else LANE_H)) {
            Canvas(Modifier.fillMaxSize()) {
                for (h in hours) drawLine(colors.rule.copy(alpha = 0.5f), Offset(size.width * h, 0f), Offset(size.width * h, size.height), 0.5.dp.toPx())
            }
            when {
                lane.stages != null -> HypnoCanvas(lane.stages, colors)
                lane.signal != null -> SignalCanvas(lane.signal, colors.rule)
            }
        }
    }
}

/** From when to when, and the whole hours between them that there is room for. */
@Composable
private fun ClockRow(win: NightWindow) {
    val colors = Obs.colors
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
    val high = with(LocalDensity.current) { measurer.measure("00:00", style).size.height.toDp() }
    Canvas(Modifier.fillMaxWidth().height(high)) {
        val from = measurer.measure(clockAt(win, 0.0), style.copy(color = colors.ink))
        val to = measurer.measure(clockAt(win, 1.0), style.copy(color = colors.ink))
        val gap = 8.dp.toPx()
        drawText(from, topLeft = Offset.Zero)
        drawText(to, topLeft = Offset(size.width - to.size.width, 0f))
        for ((x, hour) in hourLabels(win, size.width, from.size.width + gap, to.size.width + gap) { measurer.measure(it, style).size.width + gap }) {
            val text = measurer.measure(hour, style)
            drawText(text, topLeft = Offset(x - text.size.width / 2f, 0f))
        }
    }
}

/** The hours that fit between the two ends, every one of them or every second, third or fourth: where on [width], and what it says. */
internal fun hourLabels(win: NightWindow, width: Float, left: Float, right: Float, wide: (String) -> Float): List<Pair<Float, String>> {
    val all = hourTicks(win).map { width * (it - win.a) / win.span to "%02d".format(it / 60 % 24) }
    for (every in 1..4) {
        val some = all.filter { (it.second.toInt()) % every == 0 }
            .filter { (x, says) -> x - wide(says) / 2 >= left && x + wide(says) / 2 <= width - right }
        if (some.zipWithNext().all { (a, b) -> b.first - a.first >= (wide(a.second) + wide(b.second)) / 2 }) return some
    }
    return emptyList()
}

/** Stepped clinical hypnogram: y = stage level (Awake top → Deep bottom), coloured runs. */
@Composable
private fun HypnoCanvas(stages: List<Int>, colors: ObsColors) {
    Canvas(Modifier.fillMaxSize()) {
        val n = stages.size
        if (n <= 1) return@Canvas
        val thick = STAGE_LINE.toPx()
        val padT = thick / 2
        val plotH = size.height - thick
        fun lvl(c: Int) = when (c) { 1 -> 3f; 2 -> 2f; 3 -> 1f; else -> 0f }
        fun yOf(l: Float) = padT + l / 3f * plotH
        fun xOf(i: Int) = size.width * i / (n - 1).toFloat()

        for (l in 0..3) {
            val y = yOf(l.toFloat())
            drawLine(colors.rule.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 0.5.dp.toPx())
        }

        var i = 0
        var prev: Float? = null
        while (i < n) {
            val code = stages[i]
            var j = i
            while (j < n && stages[j] == code) j++
            val x1 = xOf(i)
            val x2 = xOf(min(j, n - 1))
            val y = yOf(lvl(code))
            prev?.let { p ->
                drawLine(colors.rule.copy(alpha = 0.6f), Offset(x1, p), Offset(x1, y), strokeWidth = 0.8.dp.toPx())
            }
            // A short awakening is narrower than it is thick, and still has to be seen.
            drawLine(colors.stage(code), Offset(x1, y), Offset(max(x2, x1 + 1.5.dp.toPx()), y), strokeWidth = thick)
            prev = y
            i = j
        }
    }
}

/** Auto-scaled polyline + faint fill + dashed mean for one signal lane. */
@Composable
private fun SignalCanvas(s: SignalLane, ruleColor: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val v = s.v
        if (v.size <= 1) return@Canvas
        val lo = v.min()
        val hi = v.max()
        val rng = max(hi - lo, 1e-6)
        val pad = 5f
        fun pt(i: Int) = Offset(
            (size.width * (s.span[0] + (s.span[1] - s.span[0]) * i / (v.size - 1).toDouble())).toFloat(),
            pad + (1f - ((v[i] - lo) / rng).toFloat()) * (size.height - 2 * pad),
        )

        val line = Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until v.size) lineTo(pt(i).x, pt(i).y)
        }
        val x0 = (size.width * s.span[0]).toFloat()
        val x1 = (size.width * s.span[1]).toFloat()
        val area = Path().apply {
            addPath(line)
            lineTo(x1, size.height)
            lineTo(x0, size.height)
            close()
        }
        drawPath(area, s.color.copy(alpha = 0.10f))

        val mean = v.sum() / v.size
        val my = pad + (1f - ((mean - lo) / rng).toFloat()) * (size.height - 2 * pad)
        drawLine(
            s.color.copy(alpha = 0.4f),
            Offset(x0, my),
            Offset(x1, my),
            strokeWidth = 0.6.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
        )
        drawPath(line, s.color, style = Stroke(1.3.dp.toPx()))
    }
}

private fun buildLanes(night: NightRow, chart: Color): List<Lane> {
    val out = ArrayList<Lane>()
    // The whole hypnogram where the core has it, which is smoothed already where it should be.
    val stages = night.stagesFull?.takeIf { it.size > 1 }
        ?: night.stages?.takeIf { it.size > 1 }?.let { Sleep.smooth(it, 5) }
    stages?.let { out.add(Lane("Stages", "", null, it)) }
    fun sig(label: String, unit: String, v: List<Double>?, dp: Int = 0, span: List<Double>? = null) {
        if (v == null || v.size <= 1) return
        // `temp_span` records the actual coverage inside an extended sleep window, so we
        // leave a visible gap after the last trustworthy sample rather than stretching the
        // series across the whole night. See docs/clients.md.
        val coverage = span?.takeIf { it.size == 2 } ?: listOf(0.0, 1.0)
        out.add(Lane(label, unit, SignalLane(v, chart, dp, coverage), null))
    }
    val s = night.series
    sig("Heart rate", "bpm", s?.hr)
    sig("HRV", "ms", s?.hrv)
    sig("Blood O₂", "%", s?.spo2)
    sig("Skin temp", "°C", s?.temp, dp = 1, span = s?.tempSpan)
    sig("Motion", "s", s?.motion)
    return out
}

private fun gutterValue(lane: Lane, cursorF: Float?): String {
    lane.stages?.let { st ->
        val f = cursorF ?: return ""
        val code = st[(f * (st.size - 1)).toInt().coerceIn(0, st.size - 1)]
        return stageName(code)
    }
    val s = lane.signal ?: return ""
    fun format(x: Double) = if (s.dp > 0) "%.${s.dp}f".format(x) else "${x.roundToInt()}"
    if (cursorF != null) {
        val f = cursorF.toDouble()
        if (f < s.span[0] || f > s.span[1]) return "-"
        val local = (f - s.span[0]) / max(1e-9, s.span[1] - s.span[0])
        val v = s.v[(local * (s.v.size - 1)).toInt().coerceIn(0, s.v.size - 1)]
        return "${format(v)} ${lane.unit}"
    }
    return "${format(s.v.sum() / s.v.size)} ${lane.unit}"
}

// ── time helpers (ports of the private helpers in Reports.swift) ─────────────

internal class NightWindow(val a: Int, val b: Int, val span: Int)

internal fun hm2min(s: String?): Int {
    val p = (s ?: "0:0").split(":").map { it.toIntOrNull() ?: 0 }
    return (p.firstOrNull() ?: 0) * 60 + (if (p.size > 1) p[1] else 0)
}

internal fun nightWindow(n: NightRow): NightWindow {
    val a = hm2min(n.start)
    var b = hm2min(n.end)
    if (b <= a) b += 1440
    return NightWindow(a, b, max(1, b - a))
}

internal fun clockAt(win: NightWindow, f: Double): String {
    val t = (win.a + (win.span * f).roundToInt()) % 1440
    return "%02d:%02d".format(t / 60, t % 60)
}

internal fun hourTicks(win: NightWindow): List<Int> {
    var t = ((win.a + 59) / 60) * 60
    val out = ArrayList<Int>()
    while (t <= win.b) {
        out.add(t)
        t += 60
    }
    return out
}

internal fun stageName(c: Int): String = when (c) {
    1 -> "Deep"
    2 -> "Light"
    3 -> "REM"
    else -> "Awake"
}
