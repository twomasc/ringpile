package md.thomas.openoura.ui

import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableLongStateOf
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.ble.BreathRun
import md.thomas.openoura.ble.LivePulse
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.data.Beat
import md.thomas.openoura.data.BreathBook
import md.thomas.openoura.data.BreathPattern
import md.thomas.openoura.data.BreathPattern.Part
import md.thomas.openoura.data.BreathPlan.Stage
import md.thomas.openoura.data.BreathSession
import md.thomas.openoura.data.Rhythm
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

private val MINUTES = listOf(1, 3, 5, 10)

/** A breathing exercise with the pulse beside it, and what it did to pulse and HRV. */
@Composable
fun BreathScreen(ring: RingSync) {
    val run = ring.breath
    val context = LocalContext.current
    var asked by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = run != null) {
        val now = System.currentTimeMillis()
        val underWay = run?.startedAt != null && run.result == null
        // An edge touched by a resting hand is not a wish to stop.
        if (underWay && now - asked > 3000) {
            asked = now
            Toast.makeText(context, "Go back once more to stop", Toast.LENGTH_SHORT).show()
        } else ring.leaveBreathing()
    }
    Sheet("Breathing") {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                run == null -> Choose(ring)
                run.result != null -> Result(run, ring.breathBook) { ring.leaveBreathing() }
                run.startedAt == null -> Reaching(run, ring)
                else -> Session(run, ring)
            }
        }
    }
}

@Composable
private fun ColumnScope.Choose(ring: RingSync) {
    val book = ring.breathBook
    val pattern = book.pattern
    val connected = remember { ring.hasStoredKey() }
    Said("Follow a circle with your breath, and see your pulse move with it.")
    Segmented(
        options = BreathPattern.PRESETS.map { it.first } + "My own",
        selectedIndex = book.choice,
        onSelect = { ring.keepBreathing(book.choose(it)) },
    )
    Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Shape(pattern)
        Text(pattern.words, fontFamily = Obs.mono, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Obs.colors.ink)
        Folded("Change the seconds", "${fmt(pattern.perMinute, 1)} breaths a minute") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (part in Part.entries) {
                    Seconds(name(part), pattern.of(part), BreathPattern.range(part)) { ring.keepBreathing(book.set(part, it)) }
                }
            }
        }
    }
    Rule("minutes")
    Segmented(
        options = MINUTES.map { "$it" },
        selectedIndex = MINUTES.indexOf(book.minutes),
        onSelect = { ring.keepBreathing(book.copy(minutes = MINUTES[it])) },
    )
    if (connected) {
        Toggle("Measure pulse and HRV", "A minute before and a minute after.", book.measure) { ring.keepBreathing(book.copy(measure = it)) }
    }
    BigButton("Start", enabled = true) { ring.startBreathing(measured = connected && book.measure) }
    Said("Sit or lie down, never while driving or in water. If you get dizzy, stop and breathe as you like. Shorter pauses are easier.")
    History(book.sessions)
}

/** Two breaths as the lungs would draw them. */
@Composable
private fun Shape(pattern: BreathPattern) {
    val colors = Obs.colors
    Canvas(Modifier.fillMaxWidth().height(64.dp).clearAndSetSemantics { }) {
        val room = 2.dp.toPx()
        val line = Path()
        for (i in 0..160) {
            val m = pattern.at(2 * pattern.cycle * i / 160.0001)
            val at = Offset(size.width * i / 160, room + (size.height - 2 * room) * (1 - m.fullness).toFloat())
            if (i == 0) line.moveTo(at.x, at.y) else line.lineTo(at.x, at.y)
        }
        val under = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(under, colors.light.copy(alpha = 0.25f))
        drawPath(line, colors.light, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun name(part: Part) = when (part) {
    Part.IN -> "Breathe in"
    Part.FULL -> "Hold"
    Part.OUT -> "Breathe out"
    Part.EMPTY -> "Hold, empty"
}

private fun spoken(part: Part) = when (part) {
    Part.IN -> "Breathe in"
    Part.FULL, Part.EMPTY -> "Hold"
    Part.OUT -> "Breathe out"
}

private fun short(seconds: Double) = if (seconds % 1.0 == 0.0) "${seconds.toInt()}" else fmt(seconds, 1)

@Composable
private fun Seconds(label: String, value: Double, range: ClosedFloatingPointRange<Double>, onChange: (Double) -> Unit) {
    val colors = Obs.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 15.sp, color = colors.ink)
        Step("-", "$label, shorter", value > range.start) { onChange(value - BreathPattern.STEP) }
        Text(
            "${short(value)} s",
            Modifier.widthIn(min = 84.dp).semantics { liveRegion = LiveRegionMode.Polite },
            fontFamily = Obs.mono, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            color = if (value == 0.0) colors.muted else colors.ink, textAlign = TextAlign.Center, maxLines = 1,
        )
        Step("+", "$label, longer", value < range.endInclusive) { onChange(value + BreathPattern.STEP) }
    }
}

@Composable
private fun Step(sign: String, says: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = Obs.colors
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(colors.raised)
            .border(1.dp, if (enabled) colors.edge else colors.rule, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        Text(sign, fontFamily = Obs.mono, fontSize = 20.sp, color = if (enabled) colors.ink else colors.edge)
    }
}

@Composable
private fun ColumnScope.Reaching(run: BreathRun, ring: RingSync) {
    val failed = run.ring?.phase == LivePulse.Phase.FAILED || run.ring?.phase == LivePulse.Phase.DONE
    if (failed) {
        Said(run.ring?.problem ?: "The ring stopped before a pulse was found.", strong = true)
        BigButton("Try again", enabled = true) { ring.startBreathing(measured = true) }
        ActionRow("Breathe without measuring") { ring.startBreathing(measured = false) }
    } else {
        Heading(if (run.ring?.phase == LivePulse.Phase.REACHING) "Reaching the ring" else "Finding your pulse")
        Said("Sit comfortably, keep the phone close, and let the hand with the ring rest. It starts by itself.")
        ActionRow("Cancel") { ring.leaveBreathing() }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, Modifier.fillMaxWidth().padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
    fontFamily = Obs.serif, fontSize = 26.sp, color = Obs.colors.ink, textAlign = TextAlign.Center,
)

@Composable
private fun ColumnScope.Session(run: BreathRun, ring: RingSync) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableDoubleStateOf(System.currentTimeMillis() / 1000.0) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { now = System.currentTimeMillis() / 1000.0 } }

    val moment = run.plan.at(run.elapsed(now))
    val haptic = LocalHapticFeedback.current
    val buzz = ring.breathBook.buzz
    LaunchedEffect(moment.stage) { if (buzz) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }

    if (moment.stage == Stage.EXERCISE) {
        val breath = run.plan.pattern.at(moment.into)
        LaunchedEffect(breath.turn) { if (buzz) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        Circle(breath.fullness, spoken(breath.part), "${ceil(breath.left).toInt()}")
    } else {
        Circle(null, clock(moment.left), if (moment.stage == Stage.BEFORE) "before" else "after")
        Heading("Breathe as you normally do")
        Said(
            if (moment.stage == Stage.BEFORE) "A minute to see where you start. Sit still; the exercise comes by itself."
            else "Let go of the rhythm. This last minute is what the first one is compared with."
        )
    }

    if (run.ring != null) {
        val lately = run.beats.filter { now - it.at <= 60 }
        val lost = run.beats.isEmpty() || now - run.beats.last().at > 6
        Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Number("pulse", if (lost) null else run.ring.bpm?.toDouble() ?: lately.lastOrNull()?.let { 60_000.0 / it.ibiMs }, "bpm", Modifier.weight(1f))
                // One number a second is enough: it covers a minute and moves slowly.
                val second = now.toInt()
                val hrv = remember(second) { Rhythm.read(lately, minOf(60.0, run.elapsed(now)))?.hrv?.takeIf { run.elapsed(now) >= 30 } }
                Number("hrv, last minute", hrv, "ms", Modifier.weight(1f))
            }
            Wave(lately, now, run)
            if (lost) Said("Waiting for the ring. Keep the phone close and the hand still; the exercise goes on.")
        }
    }
    if (moment.stage == Stage.EXERCISE) {
        Text(
            "${clock(moment.left)} left", Modifier.fillMaxWidth(), fontFamily = Obs.mono, fontSize = 13.sp,
            color = Obs.colors.ink2, textAlign = TextAlign.Center,
        )
        if (run.plan.measured) ActionRow("End here and measure") { ring.skipToLastMinute() }
    }
    ActionRow("Stop") { ring.leaveBreathing() }
}

private fun clock(seconds: Double): String = ceil(seconds).toInt().let { "%d:%02d".format(it / 60, it % 60) }

@Composable
private fun Number(label: String, value: Double?, unit: String, modifier: Modifier) {
    val colors = Obs.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ObsTag(label)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value?.let { "${it.roundToInt()}" } ?: "-", fontFamily = Obs.mono, fontSize = 28.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Spacer(Modifier.width(4.dp))
            Text(unit, Modifier.padding(bottom = 4.dp), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
        }
    }
}

/** The lungs: a disc that grows and shrinks inside the ring. Without a [fullness] it rests. */
@Composable
private fun Circle(fullness: Double?, word: String, below: String) {
    val colors = Obs.colors
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(260.dp)) {
            val full = size.minDimension / 2 - 3.dp.toPx()
            drawCircle(colors.rule, full, style = Stroke(2.dp.toPx()))
            if (fullness != null) drawCircle(colors.light.copy(alpha = 0.35f), (full * (0.35 + 0.65 * fullness)).toFloat())
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                word, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                fontFamily = Obs.serif, fontSize = 26.sp, color = colors.ink, maxLines = 1,
            )
            Text(below, fontFamily = Obs.mono, fontSize = 18.sp, color = colors.ink2, maxLines = 1)
        }
    }
}

/** The last minute of heartbeats over the breath that was asked for, so one can be seen in the other. */
@Composable
private fun Wave(beats: List<Beat>, now: Double, run: BreathRun) {
    val colors = Obs.colors
    val points = beats.filter { it.ibiMs in 300..2000 }.map { it.at to 60_000.0 / it.ibiMs }
    Canvas(
        Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = "Your pulse over the last minute, on top of the breathing rhythm" }
    ) {
        fun x(at: Double) = (size.width * (1 - (now - at) / 60)).toFloat()
        val start = run.startedAt ?: return@Canvas
        val lungs = Path()
        var open = false
        for (i in 0..240) {
            val at = now - 60 + i / 4.0
            val m = run.plan.at(at - start)
            if (at < start || m.stage != Stage.EXERCISE) {
                if (open) { lungs.lineTo(x(at), size.height); open = false }
                continue
            }
            if (!open) { lungs.moveTo(x(at), size.height); open = true }
            lungs.lineTo(x(at), (size.height * (1 - 0.9 * run.plan.pattern.at(m.into).fullness)).toFloat())
        }
        if (open) lungs.lineTo(x(now), size.height)
        drawPath(lungs, colors.light.copy(alpha = 0.18f))
        if (points.size < 2) return@Canvas
        val middle = (points.minOf { it.second } + points.maxOf { it.second }) / 2
        val reach = maxOf(6.0, (points.maxOf { it.second } - points.minOf { it.second }) / 2 * 1.1)
        val line = Path()
        points.forEachIndexed { i, (at, bpm) ->
            val y = (size.height * (0.5 - (bpm - middle) / (2 * reach))).toFloat()
            if (i == 0 || at - points[i - 1].first > 5) line.moveTo(x(at), y) else line.lineTo(x(at), y)
        }
        drawPath(line, colors.ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val (at, bpm) = points.last()
        drawCircle(colors.ink, 3.5.dp.toPx(), Offset(x(at), (size.height * (0.5 - (bpm - middle) / (2 * reach))).toFloat()))
    }
    Text("the last minute, over your breathing", fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
}

@Composable
private fun ColumnScope.Result(run: BreathRun, book: BreathBook, onDone: () -> Unit) {
    val r = run.result ?: return
    Heading("Well done")
    if (run.plan.measured) {
        Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Change("pulse", r.before?.bpm, r.after?.bpm, "bpm", goodUp = false)
            Change("hrv", r.before?.hrv, r.after?.hrv, "ms", goodUp = true)
            ObsStat("breathing", r.pattern.words)
            ObsStat("exercise", clock(r.seconds.toDouble()))
        }
        when {
            r.before == null || r.after == null ->
                Said("Too few heartbeats came through to compare, so this one is not saved. Keep the hand still and the phone close.", strong = true)
            r.seconds < BreathSession.LEAST ->
                Said("The exercise was too short to count, so this one is not saved.", strong = true)
            r.before.hrv == null || r.after.hrv == null ->
                Said("Too many heartbeats were unclear to give an HRV on both sides. A hand at rest helps.", strong = true)
        }
        Said("Both sides are one minute of ordinary breathing. One minute is a rough measure that moves by itself, so look at many sessions, not at one. It cannot be compared with your nightly HRV.")
    }
    BigButton("Done", enabled = true, onClick = onDone)
    History(book.sessions)
}

@Composable
private fun Change(label: String, before: Double?, after: Double?, unit: String, goodUp: Boolean) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ObsTag("$label, before and after")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                "${before?.roundToInt() ?: "-"} → ${after?.roundToInt() ?: "-"}", Modifier.weight(1f),
                fontFamily = Obs.mono, fontSize = 28.sp, fontWeight = FontWeight.Medium, color = colors.ink,
            )
            if (before != null && after != null) {
                val by = after.roundToInt() - before.roundToInt()
                Text(
                    if (by == 0) "no change" else "${if (by < 0) "-" else "+"}${abs(by)} $unit", Modifier.padding(bottom = 4.dp), fontFamily = Obs.mono, fontSize = 13.sp,
                    color = colors.tone(by / before * 100, goodUp),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.History(sessions: List<BreathSession>) {
    if (sessions.isEmpty()) return
    val colors = Obs.colors
    Rule("your sessions")
    val both = sessions.filter { it.before?.hrv != null && it.after?.hrv != null }
    if (both.size >= 3) {
        val up = both.count { it.after!!.hrv!! > it.before!!.hrv!! }
        val pulse = both.map { it.after!!.bpm - it.before!!.bpm }.average()
        Said("HRV was higher afterwards in $up of ${both.size} sessions. Pulse changed by ${if (pulse < 0) "-" else "+"}${fmt(abs(pulse), 1)} bpm on average.", strong = true)
    }
    for (s in sessions.takeLast(20).reversed()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(fmtMoment(s.atUnix), Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
                Text("${s.pattern.words}, ${clock(s.seconds.toDouble())}", fontFamily = Obs.mono, fontSize = 12.sp, color = colors.muted)
            }
            fun pair(a: Double?, b: Double?) = "${a?.roundToInt() ?: "-"} → ${b?.roundToInt() ?: "-"}"
            Text(
                "pulse ${pair(s.before?.bpm, s.after?.bpm)}   hrv ${pair(s.before?.hrv, s.after?.hrv)}",
                fontFamily = Obs.mono, fontSize = 14.sp, color = colors.ink,
            )
        }
    }
}
