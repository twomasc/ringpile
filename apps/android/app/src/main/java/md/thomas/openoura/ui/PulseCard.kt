package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import md.thomas.openoura.ble.LivePulse
import md.thomas.openoura.core.Core
import md.thomas.openoura.data.Sample
import md.thomas.openoura.data.Signals
import md.thomas.openoura.data.TimeWindow
import md.thomas.openoura.data.Timeline
import md.thomas.openoura.data.VitalKind

/**
 * The pulse right now. It needs no history, so it has something to say from the first hour:
 * the newest measurement, the last day of them, and a button that asks the ring for one live.
 */
@Composable
internal fun PulseCard(
    pulse: LivePulse?,
    refresh: Any?,
    onMeasure: () -> Unit,
    onStop: () -> Unit,
    onOpen: () -> Unit,
    onBreathe: () -> Unit,
) {
    val colors = Obs.colors
    val context = LocalContext.current
    var day by remember { mutableStateOf<Signals?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis() / 1000.0) }
    LaunchedEffect(refresh, pulse?.busy) {
        now = System.currentTimeMillis() / 1000.0
        day = withContext(Dispatchers.IO) { Core.signals(context, now - 24 * TimeWindow.HOUR, now) }
    }
    val today = day?.of(VitalKind.HEART_RATE).orEmpty()
    val live = pulse?.takeIf { it.busy || it.bpm != null }
    // What was just measured stays until something newer has been synced.
    val last = pulse?.beats?.lastOrNull()?.takeIf { pulse.bpm != null && it.at > (today.lastOrNull()?.at ?: 0.0) }
        ?.copy(value = pulse.bpm!!.toDouble()) ?: today.lastOrNull()

    Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ObsTag(if (pulse?.busy == true) "pulse · live" else "pulse")
            Row(verticalAlignment = Alignment.Bottom) {
                val number = if (pulse?.busy == true) pulse.bpm?.toDouble() else last?.value
                Text(fmt(number, 0), fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                Spacer(Modifier.width(6.dp))
                Text("bpm", Modifier.padding(bottom = 6.dp).weight(1f), fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink2)
                Text(
                    when {
                        pulse?.busy == true -> ""
                        last != null -> fmtAgo(((now - last.at) * 1000).toLong().coerceAtLeast(0))
                        else -> ""
                    },
                    Modifier.padding(bottom = 6.dp), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.muted,
                )
            }
            if (live?.phase == LivePulse.Phase.MEASURING) {
                val start = live.beats.first().at
                Line(live.beats, TimeWindow(start + LivePulse.SECONDS, LivePulse.SECONDS.toDouble()))
            } else if (today.size > 1) {
                Line(today, TimeWindow(now, 24 * TimeWindow.HOUR))
                Row(Modifier.fillMaxWidth()) {
                    Text("last 24 hours", Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
                    Text("Zoom in ›", fontFamily = Obs.mono, fontSize = 11.sp, color = colors.link)
                }
            }
        }
        when (pulse?.phase) {
            LivePulse.Phase.REACHING -> Said("Reaching the ring. Keep the phone close…")
            LivePulse.Phase.WAITING -> Said("Connected. Hold your hand still while the ring finds your pulse…")
            LivePulse.Phase.MEASURING -> Said("${live?.beats?.size ?: 0} heartbeats. Measures for one minute.")
            LivePulse.Phase.FAILED -> pulse.problem?.let { Said(it, strong = true) }
            else -> if (last == null) Said("No pulse from the last 24 hours yet. Sync, or measure it now.")
        }
        if (pulse?.busy == true) {
            if (pulse.phase != LivePulse.Phase.REACHING) ActionRow("Stop", onClick = onStop)
        } else {
            ActionRow("Measure my pulse now", onClick = onMeasure)
            ActionRow("Breathing exercise", go = true, onClick = onBreathe)
        }
    }
}

@Composable
private fun Line(samples: List<Sample>, window: TimeWindow) {
    val colors = Obs.colors
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val points = Timeline.thinned(samples.filter { window.shows(it.at) }, Timeline.bin(window.width, 240))
        if (points.isEmpty()) return@Canvas
        val low = points.minOf { it.value } - 2
        val high = points.maxOf { it.value } + 2
        fun at(s: Sample) = Offset(
            (size.width * (s.at - window.start) / window.width).toFloat(),
            (size.height * (1 - (s.value - low) / (high - low))).toFloat(),
        )
        for (run in Timeline.runs(points, silence = maxOf(20.0, window.width / 48))) {
            val path = Path()
            run.forEachIndexed { i, s -> at(s).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
            drawPath(path, colors.ink, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (run.size == 1) drawCircle(colors.ink, 1.6.dp.toPx(), at(run[0]))
        }
    }
}
