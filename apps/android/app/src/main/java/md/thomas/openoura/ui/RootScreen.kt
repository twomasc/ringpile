package md.thomas.openoura.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val context = LocalContext.current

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
        }

        if (!DB.file(context).exists() && s?.nights.isNullOrEmpty()) {
            item { Welcome(onOpenSync, onOpenSettings) }
            return@LazyColumn
        }

        if (s == null) {
            item { EmptyNote("Loading…") }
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

        item { PulseCard(pulse, refresh = s, onMeasure, onStopMeasuring, onOpenPulse, onBreathe) }

        s.digest?.takeIf { it.isNotBlank() }?.let { digest ->
            item { Text(digest, fontFamily = Obs.prose, fontSize = 16.sp, color = colors.ink) }
        }

        val days = s.days
        days.firstOrNull()?.let { today ->
            item {
                TodayCard(
                    s = s,
                    day = today,
                    onSleep = { onOpenDay(today, true) },
                    onActivity = { onOpenDay(today, false) },
                )
            }
        }

        item { VitalsGrid(s, onOpenVital) }

        s.sleepDebt?.let { debt ->
            item { SleepDebtCard(debt, onOpenSleepDebt) }
        }

        (s.illness ?: s.symptoms)?.let { illness ->
            item { IllnessCard(illness) }
        }

        item { CardioCard(s.cardio, s.fitness, profileKnown, onOpenProfile) }

        if (days.size > 1) {
            item {
                Text(
                    "show all ${days.size} days ›",
                    modifier = Modifier.clickable(onClick = onOpenAllDays).padding(vertical = 14.dp),
                    fontFamily = Obs.mono,
                    fontSize = 13.sp,
                    color = colors.link,
                )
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

        s.device?.let { device ->
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Rule("device & data health")
                    ObsStat("serial", device.serial ?: "—")
                    ObsStat("firmware", device.firmware ?: "—")
                    ObsStat(
                        "battery",
                        device.batteryPct?.let { "$it%" } ?: "—",
                        accent = if ((device.batteryPct ?: 100) < 20) colors.bad else colors.ink,
                    )
                    device.syncedUnix?.let { ObsStat("synced", fmtMoment(it)) }
                    ObsStat("days of data", fmt(device.daysOfData))
                    ObsStat("nights", device.nights?.toString() ?: "—")
                    for (warning in s.clock?.warnings.orEmpty()) EmptyNote(warning)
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
        ActionRow("Connect your ring", onOpenSync)
        ActionRow("Restore from a backup", onOpenSettings)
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
                "Ringpile",
                Modifier.align(Alignment.CenterVertically).weight(1f),
                fontFamily = Obs.serif,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
                maxLines = 1,
            )
            Text(
                "settings",
                modifier = Modifier.clickable(onClick = onOpenSettings).padding(horizontal = 8.dp, vertical = 14.dp),
                fontFamily = Obs.mono,
                fontSize = 12.sp,
                color = colors.ink2,
                maxLines = 1,
            )
            Row(
                modifier = Modifier.clickable(onClick = onOpenSync).padding(start = 8.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The status light from iOS's SyncIndicatorButton: ink while busy, green
                // when a sync landed recently, otherwise a quiet outline.
                Box(
                    Modifier.size(8.dp).background(
                        when {
                            syncBusy -> colors.ink
                            recentlySynced -> colors.good
                            else -> colors.rule
                        },
                        CircleShape,
                    )
                )
                Spacer(Modifier.width(6.dp))
                Text("sync", fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2, maxLines = 1)
            }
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

/** The 2×2 vitals grid: nightly HRV, heart rate, skin temp, blood O₂. */
@Composable
private fun VitalsGrid(s: Summary, onOpenVital: (VitalKind) -> Unit) {
    val kinds = listOf(VitalKind.HRV, VitalKind.HEART_RATE, VitalKind.TEMP, VitalKind.OXYGEN)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for (row in kinds.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                for (kind in row) {
                    val points = kind.series(s)
                    VitalCell(
                        tag = kind.title,
                        value = fmt(points.lastOrNull()?.value, kind.decimals),
                        unit = kind.unit,
                        modifier = Modifier.weight(1f),
                        delta = when (kind) {
                            VitalKind.HRV -> s.vitals.hrv.deltaPct
                            VitalKind.HEART_RATE -> s.vitals.rhr.deltaPct
                            else -> null
                        },
                        series = points.map { it.value },
                        baseline = kind.baseline(s),
                        deltaGoodWhenPositive = kind.goodWhenPositive,
                        onClick = { onOpenVital(kind) },
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
