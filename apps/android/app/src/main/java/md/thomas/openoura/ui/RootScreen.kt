package md.thomas.openoura.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.height
import androidx.compose.ui.res.stringResource
import md.thomas.openoura.R
import md.thomas.openoura.data.MoveBook
import md.thomas.openoura.data.SleepBook
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.ble.LivePulse
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.VitalKind
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.ZoneLog
import md.thomas.openoura.core.Core
import md.thomas.openoura.data.Signals
import md.thomas.openoura.data.TimeWindow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The home screen: one scrolling column, no bottom nav — the same shape as `RootView` in
 * apps/ios/OuraApp/OuraApp.swift. The hero is the most recent day; "show all N days"
 * opens the rest.
 */
@Composable
fun RootScreen(
    vm: SummaryViewModel,
    s: Summary?,
    syncBusy: Boolean,
    recentlySynced: Boolean,
    onOpenSync: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenDay: (String, Boolean) -> Unit,
    onOpenAllDays: () -> Unit,
    onOpenSleepDebt: () -> Unit,
    onOpenVital: (VitalKind) -> Unit,
    onOpenPulse: () -> Unit,
    onBreathe: () -> Unit,
    pulse: LivePulse?,
    onMeasure: () -> Unit,
    onStopMeasuring: () -> Unit,
    lastSyncAtMs: Long?,
    profileKnown: Boolean,
    moves: MoveBook,
    sleeps: SleepBook,
    onOpenSettings: () -> Unit,
    /** Why the sync that was asked for here came to nothing. */
    trouble: String?,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val context = LocalContext.current
    // The front page is about the last day. A night reaches further back than that when it has just ended.
    var now by remember { mutableDoubleStateOf(System.currentTimeMillis() / 1000.0) }
    var lately by remember { mutableStateOf(LastRead.of(s)?.signals) }
    LaunchedEffect(s, pulse?.busy) {
        val at = System.currentTimeMillis() / 1000.0
        val reach = TimeWindow(at, 44 * TimeWindow.HOUR)
        lately = withContext(Dispatchers.IO) { Core.signals(context, reach.start, reach.end) }.also { LastRead.keep(s, it, reach) }
        now = at
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Header(
                loading = vm.loading,
                progress = vm.modelProgress,
                syncBusy = syncBusy,
                recentlySynced = recentlySynced,
                lastSyncAtMs = lastSyncAtMs,
                onOpenSync = onOpenSync,
                onOpenSettings = onOpenSettings,
            )
            if (trouble != null) Said("$trouble Tap Ring to see more.")
        }

        if (!DB.file(context).exists() && s?.nights.isNullOrEmpty()) {
            item { Welcome(onOpenSync, onOpenSettings) }
            return@LazyColumn
        }

        if (s == null) {
            item {
                val block = breathing()
                Column(Modifier.clearAndSetSemantics { contentDescription = "Reading your nights" }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    for (high in listOf(150, 190, 120)) Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Placeholder(block) { ObsTag("measurements") }
                        Placeholder(block) { Text("000", fontFamily = Obs.mono, fontSize = 40.sp) }
                        Placeholder(block) { Box(Modifier.fillMaxWidth().height((high / 2).dp)) }
                    }
                }
            }
            return@LazyColumn
        }

        s.error?.let { error ->
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ObsTag("no data yet")
                    Text(error, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
                    Text(
                        "Pair the ring and run a sync to populate the local database.",
                        fontFamily = Obs.prose,
                        fontSize = 13.sp,
                        color = colors.muted,
                    )
                }
            }
        }

        item { PulseCard(pulse, lately, now, onMeasure, onStopMeasuring, onOpenPulse, onBreathe) }

        s.energy.keys.maxOrNull()?.let { day ->
            item {
                EnergyCard(s, day, today = day == java.time.LocalDate.now().toString(), onOpen = { onOpenVital(VitalKind.ENERGY) })
            }
        }

        // The newest morning there is. Two nights say nothing about what is usual, so until then no verdict.
        val morning = s.readiness.keys.maxOrNull()
        if (morning != null) item {
            ReadinessCard(
                readiness = s.readiness.getValue(morning), day = morning, today = morning == java.time.LocalDate.now().toString(),
                series = VitalKind.READINESS.series(s).takeLast(30).map { it.value },
                onOpen = { onOpenVital(VitalKind.READINESS) },
            )
        } else if (s.nights.isNotEmpty()) item {
            val nights = s.nights.mapNotNull(s::wakeYmd).toSet().size
            EmptyNote("Readiness and energy compare you with your own usual. They are here after about a week of nights: $nights so far.")
        }

        val days = s.days
        days.firstOrNull()?.let { today ->
            item {
                TodayCard(
                    s = s,
                    day = today,
                    onSleep = { onOpenDay(today, true) },
                    onActivity = { onOpenDay(today, false) },
                    moves = moves,
                    sleeps = sleeps,
                )
            }
        }

        item { VitalsGrid(s, lately, now, onOpenVital) }

        s.sleepDebt?.let { debt ->
            item { SleepDebtCard(debt, onOpenSleepDebt) }
        }

        (s.illness ?: s.symptoms)?.let { illness ->
            item { IllnessCard(illness) }
        }

        item { CardioCard(s.cardio, s.fitness, profileKnown, onOpenProfile) }

        if (days.size > 1) {
            item {
                ActionRow("All ${days.size} days", go = true, onClick = onOpenAllDays)
            }
        }

        if (s.modelErrors.isNotEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Rule("on-device models")
                    for (e in s.modelErrors) {
                        Text(e, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.bad)
                    }
                }
            }
        }

        s.clock?.warnings?.takeIf { it.isNotEmpty() }?.let { warnings ->
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Rule("the ring's clock")
                    for (warning in warnings) EmptyNote(warning)
                }
            }
        }
    }
}

/** Before the first sync. */
@Composable
private fun Welcome(onOpenSync: () -> Unit, onOpenSettings: () -> Unit) {
    val colors = Obs.colors
    Column(Modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Welcome", fontFamily = Obs.serif, fontSize = 22.sp, color = colors.ink)
        Text(
            "This app reads your ring over Bluetooth and keeps everything on this phone. There is no " +
                "account, and it has no access to the internet.",
            fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2,
        )
        BigButton("Connect your ring", enabled = true, onClick = onOpenSync)
        ActionRow("Restore from a backup", go = true, onClick = onOpenSettings)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    loading: Boolean,
    progress: String?,
    syncBusy: Boolean,
    recentlySynced: Boolean,
    lastSyncAtMs: Long?,
    onOpenSync: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Wraps: at a large font size the name takes the line, and the two buttons the next.
        FlowRow(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.app_name),
                Modifier.align(Alignment.CenterVertically).weight(1f),
                fontFamily = Obs.serif,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
                maxLines = 1,
            )
            Row(
                modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                    .background(colors.raised).border(1.dp, colors.edge, RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button, onClickLabel = "open the ring's page", onClick = onOpenSync).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The status light from iOS's SyncIndicatorButton: ink while busy, green
                // when a sync landed recently, otherwise a quiet outline.
                Box(
                    Modifier.size(8.dp).background(
                        when {
                            syncBusy -> colors.ink
                            recentlySynced -> colors.good
                            else -> colors.edge
                        },
                        CircleShape,
                    )
                )
                Spacer(Modifier.width(6.dp))
                Text("Ring", fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink, maxLines = 1)
            }
            Box(
                Modifier.align(Alignment.CenterVertically).padding(start = 4.dp).size(48.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenSettings).semantics { contentDescription = "Settings" },
                contentAlignment = Alignment.Center,
            ) { Cog() }
        }
        val quiet = lastSyncAtMs != null && System.currentTimeMillis() - lastSyncAtMs > 24 * 3_600_000L
        val note = when {
            syncBusy -> "talking to the ring…"
            progress != null -> progress
            lastSyncAtMs != null -> "last synced ${fmtAgo(System.currentTimeMillis() - lastSyncAtMs)}"
            loading -> "reading…"
            else -> null
        }
        if (note != null) {
            Text(note, fontFamily = Obs.mono, fontSize = 11.sp, color = if (quiet && !syncBusy) colors.bad else colors.muted)
        }
    }
}

/** The newest night in four numbers, with the measurements they are made of. */
@Composable
private fun VitalsGrid(s: Summary, lately: Signals?, now: Double, onOpenVital: (VitalKind) -> Unit) {
    val context = LocalContext.current
    val offsetAt = remember { ZoneLog.clock(context) }
    val kinds = listOf(VitalKind.HRV, VitalKind.HEART_RATE, VitalKind.TEMP, VitalKind.OXYGEN)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for (row in kinds.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                for (kind in row) {
                    val newest = kind.series(s).lastOrNull()
                    val night = newest?.let { s.nightForDay(it.date) }
                    val recent = night?.endUnix?.let { now - it < 24 * TimeWindow.HOUR } == true
                    val window = night?.takeIf { recent && it.startUnix != null }?.let { TimeWindow(it.endUnix!!, it.endUnix - it.startUnix!!) }
                    val delta = kind.baseline(s)?.let { usual -> newest?.let { (it.value - usual) / usual * 100 } }
                    VitalCell(
                        tag = kind.title,
                        value = fmt(newest?.value, kind.decimals),
                        unit = kind.unit,
                        about = when {
                            newest == null -> "Nothing yet"
                            !recent -> "Night to ${newest.date}"
                            delta == null -> "Last night"
                            abs(delta) < 0.5 -> "Last night, as usual"
                            else -> "Last night, ${fmt(abs(delta))}% ${if (delta > 0) "above" else "below"} usual"
                        },
                        modifier = Modifier.weight(1f),
                        delta = delta,
                        deltaGoodWhenPositive = kind.goodWhenPositive,
                        samples = remember(lately, kind, window) { lately?.of(kind).orEmpty().filter { window?.shows(it.at) == true } },
                        window = window,
                        waiting = lately == null,
                        pad = if (kind == VitalKind.TEMP) 0.1 else 2.0,
                        offsetAt = offsetAt,
                        onClick = { onOpenVital(kind) },
                    )
                }
            }
        }
    }
}
