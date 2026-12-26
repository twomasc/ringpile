package md.thomas.openoura.ui

import androidx.compose.foundation.clickable
import md.thomas.openoura.data.Degrees
import md.thomas.openoura.data.How
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.Readiness
import md.thomas.openoura.data.ReadinessPart
import md.thomas.openoura.data.ReadinessStats
import kotlin.math.roundToInt

/** The morning's number, what pulled it down the most, and all it is made of behind a fold. */
@Composable
fun ReadinessCard(readiness: Readiness, day: String, today: Boolean, series: List<Double>, onOpen: () -> Unit) {
    val colors = Obs.colors
    Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ObsTag("readiness")
            if (!today) Text(day, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${readiness.score.roundToInt()}", fontFamily = Obs.mono, fontSize = 40.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Text(readiness.word, Modifier.padding(bottom = 6.dp), fontFamily = Obs.serif, fontSize = 20.sp, color = colors.ink)
        }
        if (series.size > 1) Sparkline(series = series, accent = colors.good, trace = colors.rule, modifier = Modifier.height(36.dp))
        }
        Folded("What it is made of", heldBack(readiness)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (p in readiness.parts) PartRow(p)
                HowLink(How.READINESS)
            }
        }
        ActionRow("Readiness over time", go = true, onClick = onOpen)
    }
}

/** Under the chart: the morning that is picked, how the mornings fell, and what held them back. */
@Composable
internal fun ReadinessDetails(picked: Readiness?, day: String, shown: List<Readiness>) {
    val colors = Obs.colors
    if (picked != null) {
        Rule("the morning of $day")
        Said("${picked.word}. ${heldBack(picked)}", strong = true)
        for (p in picked.parts) PartRow(p)
    }
    if (shown.size < 2) return
    val stats = ReadinessStats(shown)
    Rule("how your mornings fell")
    val tones = listOf(colors.good, colors.good.copy(alpha = 0.5f), colors.bad.copy(alpha = 0.6f), colors.alert)
    Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(5.dp)).clearAndSetSemantics { }) {
        stats.words.forEachIndexed { i, (_, n) -> if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(tones[i])) }
    }
    stats.words.forEachIndexed { i, (word, n) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).background(tones[i], RoundedCornerShape(3.dp)))
            Text(word, Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink)
            Text("$n · ${(100.0 * n / shown.size).roundToInt()}%", fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink2)
        }
    }
    Rule("what holds you back")
    for (p in stats.parts) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(name(p.key), Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink)
                Text(
                    when (p.heldBack) { 0 -> "never the most"; 1 -> "most, 1 morning"; else -> "most, ${p.heldBack} mornings" },
                    fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2,
                )
            }
            Meter(p.average)
        }
    }
    Said("The bars are each part's average: the shorter, the more it cost you.")
}

internal fun heldBack(r: Readiness): String {
    val worst = r.heldBackBy ?: return "Nothing stands out."
    return "Held back most by ${if (worst.key == "hrv") "HRV" else name(worst.key).lowercase()}: ${figure(worst)}"
}

private fun name(key: String): String = when (key) {
    "hrv" -> "HRV"
    "pulse" -> "Lowest pulse"
    "sleep" -> "Sleep"
    "debt" -> "Sleep debt"
    "temperature" -> "Skin temperature"
    "load" -> "Yesterday's activity"
    else -> key
}

internal fun figure(p: ReadinessPart): String {
    fun said(v: Double) = when (p.key) {
        "hrv" -> "${v.roundToInt()} ms"
        "pulse" -> "${v.roundToInt()} bpm"
        "temperature" -> "${fmt(Degrees.now.of(v), 1)} ${Degrees.now.unit}"
        else -> fmtMinutes(v)
    }
    return when {
        p.usual == null -> said(p.value)
        p.key == "sleep" -> "${said(p.value)} of ${said(p.usual)}"
        else -> "${said(p.value)}, usually ${said(p.usual)}"
    }
}

@Composable
private fun PartRow(p: ReadinessPart) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(name(p.key), Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink)
            Text(figure(p), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
        }
        Meter(p.score)
    }
}

@Composable
private fun Meter(score: Double) {
    val colors = Obs.colors
    val color: Color = if (score >= 75) colors.good else if (score >= 50) colors.bad else colors.alert
    Box(Modifier.fillMaxWidth().height(6.dp).background(colors.rule, RoundedCornerShape(3.dp))) {
        Box(Modifier.fillMaxWidth((score / 100).toFloat().coerceIn(0.02f, 1f)).height(6.dp).background(color, RoundedCornerShape(3.dp)))
    }
}
