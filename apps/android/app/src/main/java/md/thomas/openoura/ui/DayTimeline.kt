package md.thomas.openoura.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import md.thomas.openoura.core.Core
import md.thomas.openoura.data.Sample
import md.thomas.openoura.data.Scale
import md.thomas.openoura.data.Signals
import md.thomas.openoura.data.TimeWindow
import md.thomas.openoura.data.Timeline
import md.thomas.openoura.data.VitalKind
import md.thomas.openoura.store.ZoneLog
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val YMD_HM = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** Unix seconds on a clock [offset] seconds from UTC. */
private fun clock(at: Double, offset: Double, format: DateTimeFormatter): String =
    Instant.ofEpochSecond(at.toLong()).atOffset(ZoneOffset.ofTotalSeconds(offset.toInt())).format(format)

internal fun hm(at: Double, offset: Double): String = clock(at, offset, HM)

private val windowSaver = listSaver<TimeWindow?, Double>({ w -> w?.let { listOf(it.end, it.width) }.orEmpty() }, { it.takeIf { it.size == 2 }?.let { (end, width) -> TimeWindow(end, width) } })

private val WIDTHS = listOf(24.0 to "24 h", 6.0 to "6 h", 1.0 to "1 h")

/** Every measurement of one kind on a timeline: a day, zoomed as far in as ten minutes. */
@Composable
internal fun DayTimeline(kind: VitalKind, refresh: Any?) {
    val colors = Obs.colors
    val context = LocalContext.current
    val offsetAt = remember { ZoneLog.clock(context) }
    var now by remember { mutableDoubleStateOf(System.currentTimeMillis() / 1000.0) }
    // Kept for the one who looks something up and comes back.
    val width = LastView.width(context, kind) ?: (24 * TimeWindow.HOUR)
    val known = remember(kind) { LastRead.of(refresh) }
    var window by rememberSaveable(kind, stateSaver = windowSaver) {
        mutableStateOf(known?.let { TimeWindow.opening(width, it.signals.newest(kind), now) })
    }
    val opens = remember(kind) { known?.takeIf { k -> window?.let { it.start >= k.reach.start } == true } }
    var signals by remember(kind) { mutableStateOf(opens?.signals) }
    // What has been read reaches past the window on both sides, so a drag has something to show.
    var read by remember(kind) { mutableStateOf(opens?.reach) }
    var picked by remember(kind) { mutableStateOf<Sample?>(null) }
    // Where the chart last lay still. The figures around it follow this and not every step of a finger.
    var settled by remember(kind) { mutableStateOf<TimeWindow?>(null) }
    fun jump(to: TimeWindow) { window = to; settled = to }

    LaunchedEffect(kind, refresh) {
        now = System.currentTimeMillis() / 1000.0
        if (window != null && opens != null && LastRead.of(refresh) != null) return@LaunchedEffect
        read = null
        val newest = withContext(Dispatchers.IO) { Core.signals(context, now, now) }.newest(kind)
        if (window == null) jump(TimeWindow.opening(width, newest, now))
    }
    LaunchedEffect(kind, refresh, window) {
        val w = window ?: return@LaunchedEffect
        val have = read
        if (have != null && w.start >= have.start && (w.end <= have.end || have.end >= now)) return@LaunchedEffect
        if (signals != null) delay(120) // still moving
        val reach = TimeWindow(w.end + 24 * TimeWindow.HOUR, w.width + 72 * TimeWindow.HOUR)
        signals = withContext(Dispatchers.IO) { Core.signals(context, reach.start, reach.end) }.also { LastRead.keep(refresh, it, reach) }
        read = reach
    }

    LaunchedEffect(window) {
        val w = window ?: return@LaunchedEffect
        delay(200)
        settled = w
        LastView.keepWidth(context, kind, w.width)
    }

    val w = window
    val got = signals
    got?.error?.let { return EmptyNote("Could not read the measurements: $it") }
    val seen = comingForward(w != null && got != null)

    Box {
    if (seen < 1f) DayWaiting(kind, w?.width ?: width, seen)
    if (w != null && got != null) {
    val still = settled ?: w
    val offset = offsetAt(still.middle)
    val all = remember(got, kind) { got.of(kind).sortedBy { it.at } }
    val shown = remember(all, still) { all.filter { still.shows(it.at) } }
    val held = remember(kind) { doubleArrayOf(0.0) }
    val bin = Timeline.bin(w.width, held = held[0]).also { held[0] = it }
    val points = remember(all, bin) { Timeline.thinned(all, bin) }
    // A point is read off the line as it is drawn, also after a zoom has drawn it finer.
    val mark = remember(points, picked) { picked?.let { p -> points.minByOrNull { abs(it.at - p.at) } } }
    val at = mark?.takeIf { still.shows(it.at) } ?: shown.lastOrNull()

    Column(Modifier.graphicsLayer { alpha = seen }, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ObsTag(at?.let { clock(it.at, offset, YMD_HM) } ?: "nothing here")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    at?.let { fmt(it.value, kind.decimals) } ?: "-",
                    fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium, color = colors.ink,
                )
                Spacer(Modifier.width(6.dp))
                Text(kind.unit, Modifier.padding(bottom = 6.dp), fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink2)
            }
        }
        Segmented(
            options = WIDTHS.map { it.second },
            selectedIndex = WIDTHS.indexOfFirst { abs(it.first * TimeWindow.HOUR - w.width) < 1 },
            onSelect = { i ->
                val width = WIDTHS[i].first * TimeWindow.HOUR
                // Zoom in on what was touched; with nothing touched, on the newest there is.
                jump(
                    picked?.takeIf { w.shows(it.at) }?.let { w.zoomed(w.width / width, it.at, now) }
                        ?: TimeWindow.opening(width, got.newest(kind)?.takeIf { w.shows(it) } ?: shown.lastOrNull()?.at ?: got.newest(kind), now)
                )
            },
        )
        TimeChart(kind, points, bin, w, moving = w != still, offset, mark, onPick = { picked = it }) { moved -> window = moved(window ?: w, now) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionRow("‹ Earlier", modifier = Modifier.weight(1f)) { picked = null; jump(w.panned(-w.width, now)) }
            ActionRow("Later ›", enabled = w.end < now - 1, modifier = Modifier.weight(1f)) { picked = null; jump(w.panned(w.width, now)) }
        }
        if (shown.isNotEmpty()) {
            val low = shown.minBy { it.value }
            val high = shown.maxBy { it.value }
            Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ObsStat("average", "${fmt(shown.map { it.value }.average(), kind.decimals)} ${kind.unit}")
                ObsStat("highest", "${fmt(high.value, kind.decimals)}  ${clock(high.at, offset, HM)}")
                ObsStat("lowest", "${fmt(low.value, kind.decimals)}  ${clock(low.at, offset, HM)}")
                ObsStat("measurements", "${shown.size}")
            }
        }
        DayNotes(kind)
    }
    }
    }
}

@Composable
private fun DayNotes(kind: VitalKind) {
    Said("Drag to go back in time, pinch to zoom, touch to read a point.")
    Said(
        when (kind) {
            VitalKind.HEART_RATE -> "The ring measures your pulse now and then through the day and closely at night. " +
                "New measurements come with a sync."
            VitalKind.HRV -> "Averages of five minutes each. The ring measures HRV while you rest or sleep, so most of the day is empty."
            VitalKind.TEMP -> "Skin temperature is only measured reliably while you sleep."
            VitalKind.OXYGEN -> "Blood oxygen is measured while you sleep."
            VitalKind.READINESS, VitalKind.ENERGY -> ""
        }
    )
}

/** The page before its measurements: all that is known stands where it will stand. [gone] takes the blocks away again. */
@Composable
private fun DayWaiting(kind: VitalKind, width: Double, gone: Float) {
    val colors = Obs.colors
    val block = breathing() * (1 - gone)
    Column(
        Modifier.clearAndSetSemantics { contentDescription = "Reading the measurements" },
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Placeholder(block) { ObsTag("2026-01-01 00:00") }
            Row(verticalAlignment = Alignment.Bottom) {
                Placeholder(block) { Text(kind.widest.drop(if (kind.decimals > 0) 0 else 1), fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium) }
                Spacer(Modifier.width(6.dp))
                Text(kind.unit, Modifier.alpha(1 - gone).padding(bottom = 6.dp), fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink2)
            }
        }
        Segmented(WIDTHS.map { it.second }, WIDTHS.indexOfFirst { abs(it.first * TimeWindow.HOUR - width) < 1 }, onSelect = {})
        val left = numberRoom(rememberTextMeasurer(), TextStyle(fontFamily = Obs.mono, fontSize = 10.sp), kind.widest)
        Canvas(Modifier.fillMaxWidth().height(230.dp)) {
            val floor = size.height - 22.dp.toPx()
            val ceiling = 8.dp.toPx()
            for (line in 0..5) {
                val y = ceiling + (floor - ceiling) * line / 5
                drawLine(colors.rule, Offset(left, y), Offset(size.width, y), 0.75.dp.toPx(), alpha = 1 - gone)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionRow("‹ Earlier", modifier = Modifier.weight(1f)) {}
            ActionRow("Later ›", enabled = false, modifier = Modifier.weight(1f)) {}
        }
        Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((label, like) in listOf("average" to "00 xxx", "highest" to "00  00:00", "lowest" to "00  00:00", "measurements" to "000")) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Text(label, fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink2)
                    Placeholder(block) { Text(like, fontFamily = Obs.mono, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }
        DayNotes(kind)
    }
}

@Composable
private fun TimeChart(
    kind: VitalKind,
    points: List<Sample>,
    bin: Double,
    window: TimeWindow,
    moving: Boolean,
    offset: Double,
    picked: Sample?,
    onPick: (Sample?) -> Unit,
    onMove: ((TimeWindow, Double) -> TimeWindow) -> Unit,
) {
    val colors = Obs.colors
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val label = TextStyle(fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
    val runs = remember(points, bin) { Timeline.runs(points, silence = maxOf(1200.0, bin * 7)) }
    val inside = Timeline.near(points, window).filter { window.shows(it.at) }
    val want = if (inside.isEmpty()) null else Scale.around(inside.minOf { it.value }, inside.maxOf { it.value }, if (kind.decimals > 0) 0.1 else 1.0)
    // Under a finger the scale only makes room; it tightens again when the chart lies still.
    var scale by remember(kind) { mutableStateOf(want) }
    LaunchedEffect(want, moving) { if (want != null) scale = if (moving) scale?.with(want) ?: want else want }
    val drawn = scale?.let {
        val bottom by animateFloatAsState(it.bottom.toFloat(), tween(220), label = "bottom")
        val top by animateFloatAsState(it.top.toFloat(), tween(220), label = "top")
        Triple(bottom, top, it)
    }
    // The gestures outlive a recomposition, so they read these and not what they started with.
    val live by rememberUpdatedState(window)
    val near by rememberUpdatedState(inside)
    val left = numberRoom(measurer, label, kind.widest)

    Canvas(
        Modifier.fillMaxWidth().height(230.dp).clipToBounds()
            .semantics {
                contentDescription = "${kind.heading}, measurements from " +
                    "${clock(window.start, offset, YMD_HM)} to ${clock(window.end, offset, YMD_HM)}"
            }
            .pointerInput(kind, left) {
                detectTapGestures {
                    val at = live.start + (it.x - left) / (size.width - left) * live.width
                    onPick(near.minByOrNull { s -> abs(s.at - at) })
                }
            }
            .pointerInput(kind, left) {
                detectHorizontalDragGestures { change, by ->
                    change.consume()
                    val seconds = -by / (size.width - left) * live.width
                    onMove { w, now -> w.panned(seconds, now) }
                }
            }
            .pointerInput(kind, left) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val zoom = event.calculateZoom()
                            val part = ((event.calculateCentroid().x - left) / (size.width - left)).coerceIn(0f, 1f)
                            if (zoom != 1f) onMove { w, now -> w.zoomed(zoom.toDouble(), w.start + part * w.width, now) }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val floor = size.height - 22.dp.toPx()
        val ceiling = 8.dp.toPx()
        fun x(at: Double) = left + (size.width - left) * ((at - window.start) / window.width).toFloat()

        for (t in Timeline.ticks(window, offset)) {
            val text = measurer.measure(clock(t, offset, HM), label)
            drawLine(colors.rule, Offset(x(t), ceiling), Offset(x(t), floor), 0.75.dp.toPx())
            val room = (x(t) - text.size.width / 2).coerceIn(left, size.width - text.size.width)
            drawText(text, topLeft = Offset(room, size.height - text.size.height))
        }
        if (inside.isEmpty() || drawn == null) {
            val text = measurer.measure("no measurements in this stretch", label)
            drawText(text, topLeft = Offset(left + (size.width - left - text.size.width) / 2, floor / 2))
            return@Canvas
        }
        val (bottom, top, marks) = drawn
        fun y(value: Double) = floor - (floor - ceiling) * ((value - bottom) / (top - bottom)).toFloat()

        for (value in marks.lines.filter(kind::canBe)) {
            if (y(value) !in ceiling - 1..floor + 1) continue
            val text = measurer.measure(fmt(value, marks.decimals), label)
            drawLine(colors.rule, Offset(left, y(value)), Offset(size.width, y(value)), 0.75.dp.toPx())
            drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y(value) - text.size.height / 2))
        }
        // The single points come forward as they get room, not all at once.
        val dots = ((160 - inside.size) / 60f).coerceIn(0f, 1f)
        clipRect(left = left, bottom = floor + 3.dp.toPx()) {
            for (run in runs) {
                if (run.last().at < window.start || run.first().at > window.end) continue
                val part = Timeline.near(run, window)
                val path = Path()
                part.forEachIndexed { i, s -> if (i == 0) path.moveTo(x(s.at), y(s.value)) else path.lineTo(x(s.at), y(s.value)) }
                drawPath(path, colors.ink, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val strong = if (run.size == 1) 1f else dots
                if (strong > 0) for (s in part) drawCircle(colors.ink.copy(alpha = strong), 2.2.dp.toPx(), Offset(x(s.at), y(s.value)))
            }
        }
        picked?.takeIf { window.shows(it.at) }?.let {
            val at = Offset(x(it.at), y(it.value).coerceIn(ceiling, floor))
            drawLine(colors.ink.copy(alpha = 0.35f), Offset(at.x, ceiling), Offset(at.x, floor), 1.dp.toPx())
            drawCircle(colors.paper, 7.dp.toPx(), at)
            drawCircle(colors.ink, 5.dp.toPx(), at)
        }
    }
}
