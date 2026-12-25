package md.thomas.openoura.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import md.thomas.openoura.data.ActivitySpell
import md.thomas.openoura.data.Move
import md.thomas.openoura.data.MoveBook
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.Sleep
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.WakingActivityTimeline
import md.thomas.openoura.data.clockLabel
import md.thomas.openoura.data.wakingActivityTimeline
import md.thomas.openoura.models.ModelPipeline
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Full-page, research-grade sleep & activity reports — the Android counterpart to
// apps/ios/OuraApp/Reports.swift and the web dashboard's `sleepReport`/`activityReport`.
// The raw per-night signal series arrive from build_summary (NightRow.series); the
// hypnogram is the on-device SleepNet output (NightRow.stages, `full` flavor).

/** A big mono datum with a tiny uppercase caption — the readout atom. */
@Composable
fun Readout(value: String, caption: String, accent: Color = Obs.colors.ink, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, fontFamily = Obs.mono, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = accent)
        Text(
            caption.uppercase(),
            fontFamily = Obs.mono,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = Obs.colors.ink2,
        )
    }
}

@Composable
private fun ReadoutRow(items: List<Pair<String, String>>) {
    // Two and two where the text is too large for four abreast.
    val abreast = if (LocalDensity.current.fontScale > 1.4f) 2 else items.size.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in items.chunked(abreast)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((value, caption) in row) Readout(value, caption, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Sleep ⇄ Activity, the two halves of one day. Port of `DayReportView`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayReportScreen(
    s: Summary,
    day: String,
    startOnSleep: Boolean,
    moves: MoveBook,
    onSay: (ActivitySpell, Move?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    var sleep by remember(day) { mutableStateOf(startOnSleep) }

    Column(modifier.fillMaxSize().background(colors.paper)) {
        // Wraps: at a large font size the three do not fit on one line.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BackLabel(onBack)
            Text(day, Modifier.align(Alignment.CenterVertically).weight(1f), fontFamily = Obs.mono, fontSize = 13.sp, color = colors.muted, maxLines = 1)
            Segmented(
                options = listOf("Sleep", "Activity"),
                modifier = Modifier.align(Alignment.CenterVertically),
                selectedIndex = if (sleep) 0 else 1,
                onSelect = { sleep = it == 0 },
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (sleep) {
                val night = s.nightForDay(day)
                if (night == null) {
                    item { EmptyNote("No sleep recorded for this morning.") }
                } else {
                    item { SleepReport(s, night) }
                }
            } else {
                item { ActivityReport(s, day, moves, onSay) }
            }
        }
    }
}

@Composable
fun SleepReport(s: Summary, night: NightRow, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    // The core's own figures, from the whole hypnogram. Recomputing them from the 120 cells the
    // chart draws lost every short awakening. Only a build with its own models does it here.
    val smoothed = remember(night) { night.stages?.takeIf { it.size > 1 }?.let { Sleep.smooth(it, 5) } }
    val metrics = remember(night, smoothed) {
        night.metrics ?: smoothed?.let { Sleep.metrics(it, (night.inBedH ?: 0.0) * 3600) }
    }
    val autonomic = remember(night, smoothed) {
        night.autonomic?.takeIf { it.any } ?: smoothed?.let {
            Sleep.autonomic(
                hr = night.series?.hr ?: emptyList(),
                hrv = night.series?.hrv ?: emptyList(),
                stages = it,
            )
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ReadoutRow(
            listOf(
                fmtHours(night.inBedH) to "in bed",
                fmtMinutes(metrics?.asleepMin) to "asleep",
                (night.efficiency?.let { "${it.roundToInt()}%" } ?: "-") to "efficiency",
                (night.start ?: "-") to "bedtime",
            )
        )

        night.sleepScore?.score?.let { score ->
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${score.roundToInt()}",
                    fontFamily = Obs.mono, fontSize = 34.sp, fontWeight = FontWeight.Medium, color = colors.ink,
                )
                Text(
                    "sleep score, from published sleep research. It is not Oura's.",
                    Modifier.padding(bottom = 6.dp),
                    fontFamily = Obs.prose, fontSize = 12.sp, color = colors.muted,
                )
            }
        }

        if (smoothed != null) {
            Rule(if (night.estimated) "sleep stages · estimate" else "sleep stages")
            if (night.estimated) {
                EmptyNote(
                    "Your ring does not send its own sleep stages, so these are worked out from heart " +
                        "rate, HRV and movement. Time asleep is the surest part; deep and REM are a guide."
                )
            }
            Polysomnograph(night)
            StageLegend()
            StageBar(night.deepPct, night.lightPct, night.remPct, night.wakePct)
            ReadoutRow(
                listOf(
                    pct(night.deepPct) to "deep",
                    pct(night.lightPct) to "light",
                    pct(night.remPct) to "rem",
                    pct(night.wakePct) to "awake",
                )
            )
        } else {
            // Too little heart rate that night to stage it. Say so rather than draw an empty frame.
            EmptyNote("Not enough heart rate from this night to work out sleep stages.")
            night.series?.let { if (it.hr.size > 1) Polysomnograph(night) }
        }

        metrics?.let { m ->
            Rule("details")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ObsStat("time to fall asleep", fmtMinutes(m.solMin))
                ObsStat("time to first rem", fmtMinutes(m.remLatencyMin))
                ObsStat("awake in the night", fmtMinutes(m.wasoMin))
                ObsStat("awakenings", "${m.awakenings}")
                ObsStat("sleep cycles", "${m.cycles}")
                ObsStat("stage changes", "%.1f /h".format(m.fragIndex))
                night.breathRate?.let { ObsStat("breathing", "%.1f /min".format(it)) }
            }
        }

        if (autonomic?.any == true) {
            Rule("autonomic recovery")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ObsStat("hrv · deep", fmt(autonomic.hrvDeep) + " ms")
                ObsStat("hrv · light", fmt(autonomic.hrvLight) + " ms")
                ObsStat("hrv · rem", fmt(autonomic.hrvRem) + " ms")
                ObsStat("hr · deep", fmt(autonomic.hrDeep) + " bpm")
                ObsStat("hr · light", fmt(autonomic.hrLight) + " bpm")
                ObsStat("hr · rem", fmt(autonomic.hrRem) + " bpm")
            }
            Text(
                "Deep-sleep HRV is the recovery-relevant number. A single overnight HRV " +
                    "trend is deliberately not shown: nocturnal HRV is stage-driven, so a " +
                    "slope tracks stage order rather than recovery.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
        }

        metrics?.let { m ->
            Rule("interpretation")
            for (line in sleepInterpretation(night, m)) {
                Text(line, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
            }
        }

        s.sleepDebt?.takeIf { it.valid }?.let { debt ->
            Text(
                "Sleep debt over the last ${debt.windowDays} days: ${fmtMinutes(debt.debtMin)} " +
                    "against a nightly need of ${"%.1f".format(debt.needH)} h.",
                fontFamily = Obs.prose,
                fontSize = 13.sp,
                color = colors.muted,
            )
        }
    }
}

@Composable
private fun StageLegend() {
    val colors = Obs.colors
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for ((code, name) in listOf(1 to "deep", 2 to "light", 3 to "rem", 4 to "awake")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.width(10.dp).height(3.dp).background(colors.stage(code)))
                Text(name, fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
            }
        }
    }
}

/** A spell that opens to the question of what it was. */
@Composable
private fun SpellRow(spell: ActivitySpell, move: Move?, onSay: (Move?) -> Unit) {
    var open by remember(spell.start) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = "say what it was") { open = !open },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SessionRow(move?.label ?: spell.label, spell.minutes, spell.start, Modifier.weight(1f))
            Chevron(open)
        }
        if (open) Segmented(
            options = Move.entries.map { it.label },
            selectedIndex = move?.ordinal ?: -1,
            // The chosen one again takes the answer back.
            onSelect = { onSay(Move.entries[it].takeIf { m -> m != move }) },
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

@Composable
fun ActivityReport(s: Summary, day: String, moves: MoveBook, onSay: (ActivitySpell, Move?) -> Unit, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val daily = s.activityDaily[day]
    val timeline = remember(s, day) { s.wakingActivityTimeline(day) }
    val sessions = s.workoutsOn(day)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ReadoutRow(
            listOf(
                fmtSteps(daily?.steps) to "steps, est.",
                fmt(daily?.activeKcal) to "active kcal",
                fmt(daily?.totalKcal) to "total kcal",
                fmtKm(daily?.distanceM) to "distance",
            )
        )

        Rule("waking day")
        MetProfile(timeline)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeline.startCaption, fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
            Text(timeline.endCaption, fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
        }

        // Counted by the core minute by minute, by the usual limits: 3 MET is a brisk walk.
        if (daily?.activeMin != null) {
            ReadoutRow(
                listOf(
                    fmtMinutes(daily.activeMin.toDouble()) to "active",
                    fmtMinutes(daily.lightMin?.toDouble()) to "lightly active",
                )
            )
        }
        EmptyNote("Steps and distance are estimates from how hard you moved, not counted steps.")

        val spells = s.activitySpells[day].orEmpty()
        if (spells.isNotEmpty()) {
            Rule("on the move")
            Column {
                for (w in spells) SpellRow(w, moves.of(day, w)) { onSay(w, it) }
            }
            EmptyNote("Ten minutes or more at the effort of a brisk walk, or harder. Tap one to say what it was: your answers are what the app can learn to tell them apart from.")
        }

        if (sessions.isNotEmpty()) {
            Rule("detected sessions")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (w in sessions) SessionRow(w.label, w.durationMin, w.startHM)
            }
        } else if (ModelPipeline.AVAILABLE) {
            Rule("detected sessions")
            EmptyNote("No sessions detected for this day.")
        }
    }
}

/**
 * The waking-day MET curve. Unlike the calendar-day ridge on the home card, this one
 * runs wake → bed and crosses midnight when it needs to.
 */
@Composable
fun MetProfile(timeline: WakingActivityTimeline, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        val pts = timeline.points
        if (pts.size < 2) return@Canvas
        val span = max(timeline.endHour - timeline.startHour, 1e-6)
        val peak = max(pts.maxOf { it.met }, 1.0)

        drawHGrid(colors.rule)

        fun pt(i: Int) = Offset(
            (size.width * ((pts[i].hour - timeline.startHour) / span)).toFloat().coerceIn(0f, size.width),
            (size.height * (1 - min(1.0, pts[i].met / peak))).toFloat(),
        )

        val line = Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until pts.size) lineTo(pt(i).x, pt(i).y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(pt(pts.size - 1).x, size.height)
            lineTo(pt(0).x, size.height)
            close()
        }
        drawPath(area, colors.chart.copy(alpha = 0.14f))
        drawPath(line, colors.chart.copy(alpha = 0.9f), style = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth(),
        fontFamily = Obs.prose,
        fontSize = 13.sp,
        color = Obs.colors.muted,
    )
}

private fun pct(v: Double?): String = v?.let { "${it.roundToInt()}%" } ?: "-"

internal fun fmtSteps(steps: Double?): String {
    if (steps == null || !steps.isFinite()) return "-"
    return if (steps >= 10_000) "%.1fk".format(steps / 1000) else "${steps.roundToInt()}"
}

internal fun fmtKm(metres: Double?): String {
    if (metres == null || !metres.isFinite()) return "-"
    return "%.1f km".format(metres / 1000)
}

/**
 * Plain-language reading of one night. Deliberately conservative: it describes what the
 * hypnogram shows rather than scoring it, matching the tone of the web report.
 */
internal fun sleepInterpretation(night: NightRow, m: md.thomas.openoura.data.SleepMetrics): List<String> {
    val out = ArrayList<String>()
    out.add(
        "You were in bed for ${fmtHours(night.inBedH)} and asleep for ${fmtMinutes(m.asleepMin)}, " +
            "falling asleep in ${fmtMinutes(m.solMin)}."
    )
    m.remLatencyMin?.let {
        out.add("First REM arrived ${fmtMinutes(it)} after sleep onset, across ${m.cycles} cycle(s).")
    }
    out.add(
        "You were awake for ${fmtMinutes(m.wasoMin)} after first falling asleep, " +
            "in ${m.awakenings} awakening(s)."
    )
    m.deepFirstHalfPct?.let {
        val where = if (it >= 60) "front-loaded, as it usually is" else "spread through the night"
        out.add("Deep sleep was $where (${it.roundToInt()}% of it in the first half).")
    }
    m.remFirstHalfPct?.let {
        if (it <= 40) out.add("REM was concentrated in the second half, the normal pattern.")
    }
    return out
}
