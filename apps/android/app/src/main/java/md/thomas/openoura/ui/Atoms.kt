package md.thomas.openoura.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalDensity
import md.thomas.openoura.data.minuteOf
import md.thomas.openoura.data.clock
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import md.thomas.openoura.data.Sample
import md.thomas.openoura.data.TimeWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

// The small shared pieces of Theme.swift / Components.swift: ObsTag, ObsStat, Rule,
// VitalCell, SessionRow. Kept together so the Quiet Ink type scale lives in one place.

/** Small all-caps mono label with wide tracking. Port of `ObsTag`. */
@Composable
fun ObsTag(text: String, modifier: Modifier = Modifier, color: Color = Obs.colors.muted) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        fontFamily = Obs.mono,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.6.sp,
        color = color,
    )
}

/** A hairline with a small all-caps mono label riding it. Port of `Rule`. */
@Composable
fun Rule(text: String, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text.uppercase(),
            fontFamily = Obs.mono,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 2.sp,
            color = colors.ink2,
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .weight(1f)
                .height(0.5.dp)
                .background(colors.rule.copy(alpha = 0.5f))
        )
    }
}

/** Label on the left, mono value on the right. Port of `ObsStat`. */
@Composable
fun ObsStat(label: String, value: String, accent: Color = Obs.colors.ink, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(label, fontFamily = Obs.mono, fontSize = 13.sp, color = Obs.colors.ink2)
        Spacer(Modifier.width(16.dp))
        Text(
            value, fontFamily = Obs.mono, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = accent,
            textAlign = TextAlign.End,
        )
    }
}

/** One number, what it is from, and the measurements behind it. */
@Composable
internal fun VitalCell(
    tag: String,
    value: String,
    unit: String,
    about: String,
    modifier: Modifier = Modifier,
    /** Better or worse than usual, in percent, when there is a usual. */
    delta: Double? = null,
    deltaGoodWhenPositive: Boolean = true,
    samples: List<Sample> = emptyList(),
    window: TimeWindow? = null,
    /** The measurements are still being read: keep their room. */
    waiting: Boolean = false,
    pad: Double = 2.0,
    offsetAt: (Double) -> Double = { 0.0 },
    onClick: () -> Unit,
) {
    val colors = Obs.colors
    Column(modifier.fillMaxWidth().clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            ObsTag(tag, Modifier.weight(1f))
            Text("›", Modifier.clearAndSetSemantics { }, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontFamily = Obs.mono, fontSize = 26.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Spacer(Modifier.width(4.dp))
            Text(unit, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
        }
        Text(about, fontFamily = Obs.prose, fontSize = 12.sp, color = colors.tone(delta, deltaGoodWhenPositive).let { if (it == colors.chart) colors.ink2 else it })
        if (window != null && (waiting || samples.size > 1)) {
            val come = Modifier.appears(!waiting)
            Box(come) { SampleLine(samples, window, 44.dp, pad) }
            Row(come.fillMaxWidth()) {
                Text(hm(window.start, offsetAt(window.start)), Modifier.weight(1f), fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
                Text(hm(window.end, offsetAt(window.end)), fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
            }
        }
    }
}

/** A labelled activity/workout row: name, duration, start time. */
@Composable
fun SessionRow(label: String, durationMin: Int, startHM: String, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(actLabel(label), fontFamily = Obs.mono, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Text(fromTo(startHM, durationMin), fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
        }
        Text("$durationMin min", fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink, maxLines = 1, softWrap = false)
    }
}

/** `07:30 → 08:30` */
internal fun fromTo(startHM: String, minutes: Int): String =
    if (Regex("\\d\\d:\\d\\d").matches(startHM)) "$startHM → ${clock(minuteOf(startHM) + minutes)}" else startHM

/** Capitalise an activity label's first letter for display. Port of `actLabel`. */
fun actLabel(s: String): String = if (s.isEmpty()) s else s[0].uppercase() + s.substring(1)

/** `12.3` / `47` — the mono number formatting used across the readouts. */
fun fmt(value: Double?, decimals: Int = 0, placeholder: String = "-"): String {
    if (value == null || !value.isFinite()) return placeholder
    return if (decimals > 0) "%.${decimals}f".format(value) else "${Math.round(value)}"
}

/** Pixels to keep free left of a chart for its numbers. Measured, because they grow with the phone's text size. */
@Composable
internal fun numberRoom(measurer: TextMeasurer, style: TextStyle, widest: String): Float =
    measurer.measure(widest, style).size.width + with(LocalDensity.current) { 8.dp.toPx() }

/** `7h 54m` from decimal hours. */
fun fmtHours(hours: Double?): String {
    if (hours == null || !hours.isFinite() || hours <= 0) return "-"
    val total = Math.round(hours * 60).toInt()
    return "${total / 60}h ${"%02d".format(total % 60)}m"
}

/** `2h 06m` / `54m` from minutes, for sleep debt and clinical metrics. */
fun fmtMinutes(minutes: Double?): String {
    if (minutes == null || !minutes.isFinite()) return "-"
    val total = Math.round(abs(minutes)).toInt()
    val sign = if (minutes < 0) "-" else ""
    return if (total >= 60) "$sign${total / 60}h ${"%02d".format(total % 60)}m" else "$sign${total}m"
}

/** `2026-12-23 07:12`: a date that reads the same in every country. */
fun fmtMoment(unix: Long): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(unix))

fun fmtAgo(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 2 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** The way back, with room for a thumb. It does what the phone's own back does, whatever that is just now. */
@Composable
fun BackLabel() {
    val phone = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    Text(
        "‹ Back",
        modifier = Modifier.clickable(role = Role.Button) { phone?.onBackPressed() }.padding(vertical = 14.dp),
        fontFamily = Obs.prose,
        fontSize = 15.sp,
        color = Obs.colors.ink2,
        maxLines = 1,
    )
}
