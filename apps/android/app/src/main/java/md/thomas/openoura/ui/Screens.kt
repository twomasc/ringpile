package md.thomas.openoura.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.DatedVital
import md.thomas.openoura.data.Profile
import md.thomas.openoura.data.SleepDebtSummary
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.VitalKind
import java.time.LocalDate
import kotlin.math.roundToInt

// The detail destinations: previous-days browser, vital trend, sleep-debt detail, the
// sync screen and the profile editor. Ports of `AllDaysView`, `VitalTrendView`,
// `SleepDebtDetail`, `SyncView` and `ProfileSettingsView` from the iOS app.

/** A full-screen destination with the standard back affordance. */
@Composable
fun Sheet(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val colors = Obs.colors
    Column(Modifier.fillMaxSize().background(colors.paper)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BackLabel(onBack)
            Text(
                title,
                fontFamily = Obs.serif,
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
        }
        content()
    }
}

/** Every day, newest first — mini hypnogram plus steps/kcal, opening the full report. */
@Composable
fun AllDaysScreen(s: Summary, onOpenDay: (String) -> Unit, onBack: () -> Unit) {
    val colors = Obs.colors
    Sheet("All days", onBack) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(s.days.size) { index ->
                val day = s.days[index]
                val night = s.nightForDay(day)
                val daily = s.activityDaily[day]
                Column(
                    Modifier.fillMaxWidth().obsCard().clickable { onOpenDay(day) },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(day, fontFamily = Obs.mono, fontSize = 13.sp, color = colors.ink)
                        Text(
                            night?.metrics?.let { "${fmtMinutes(it.asleepMin)} asleep" } ?: "${fmtHours(night?.inBedH)} in bed",
                            fontFamily = Obs.mono,
                            fontSize = 13.sp,
                            color = colors.ink2,
                        )
                    }
                    night?.stages?.takeIf { it.size > 1 }?.let { Hypnogram(it, height = 26.dp) }
                    for (o in s.otherSleepOn(day)) Text(
                        "also ${o.start} → ${o.end}", fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            "${fmtMinutes(daily?.activeMin?.toDouble())} active",
                            fontFamily = Obs.mono,
                            fontSize = 11.sp,
                            color = colors.muted,
                        )
                        if (daily?.activeKcal != null) Text(
                            "${fmt(daily.activeKcal)} kcal",
                            fontFamily = Obs.mono,
                            fontSize = 11.sp,
                            color = colors.muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SleepDebtScreen(debt: SleepDebtSummary, onBack: () -> Unit) {
    val colors = Obs.colors
    val context = LocalContext.current
    var cumulative by remember { mutableStateOf(LastView.debtCumulative(context)) }
    Sheet("Sleep debt", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                if (debt.valid) fmtMinutes(debt.debtMin) else "-",
                fontFamily = Obs.mono,
                fontSize = 34.sp,
                fontWeight = FontWeight.Medium,
                color = colors.debt(debt.state),
            )
            Segmented(
                options = listOf("Cumulative debt", "Total sleep"),
                selectedIndex = if (cumulative) 0 else 1,
                onSelect = { cumulative = it == 0; LastView.keepDebtCumulative(context, cumulative) },
            )
            val series = debt.days.map {
                if (cumulative) it.cumulativeDebtMin ?: 0.0 else it.totalSleepMin ?: 0.0
            }
            if (series.size > 1) {
                Sparkline(
                    series = series,
                    accent = if (cumulative) colors.debt(debt.state) else colors.chart,
                    baseline = if (cumulative) null else debt.days.lastOrNull()?.sleepNeedMin,
                    trace = colors.rule,
                    modifier = Modifier.height(140.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        debt.days.first().date,
                        fontFamily = Obs.mono,
                        fontSize = 10.sp,
                        color = colors.ink2,
                    )
                    Text(
                        debt.days.last().date,
                        fontFamily = Obs.mono,
                        fontSize = 10.sp,
                        color = colors.ink2,
                    )
                }
            }
            Rule("how it works")
            Text(
                "Every sleep session is grouped by the morning you woke on, naps included, " +
                    "and compared against a nightly need personalised from your own last 90 " +
                    "days (outlier-filtered, clamped to 7–9 h, rounded to 15 minutes). A night " +
                    "never sets its own need. The window is the last ${debt.windowDays} days " +
                    "and needs at least five with data; right now ${debt.validDays} qualify.",
                fontFamily = Obs.prose,
                fontSize = 14.sp,
                color = colors.ink2,
            )
        }
    }
}

private const val HEALTH_CONNECT_WORKS = false

/** The profile editor. `profile.json` sits beside the DB, where the Rust summary reads it. */
@Composable
fun ProfileScreen(
    initial: Profile?,
    onSave: (Profile) -> Unit,
    onImportHealth: () -> Unit,
    healthExportEnabled: Boolean,
    onHealthExportChange: (Boolean) -> Unit,
    onRemoveHealthSamples: () -> Unit,
    healthNote: String?,
    onBack: () -> Unit,
) {
    val colors = Obs.colors
    var sex by remember { mutableStateOf(initial?.sex ?: "M") }
    var age by remember { mutableStateOf((initial?.age ?: 30.0).roundToInt().toString()) }
    var heightCm by remember {
        mutableStateOf(((initial?.heightM ?: 1.78) * 100).roundToInt().toString())
    }
    var weightKg by remember { mutableStateOf((initial?.weightKg ?: 75.0).roundToInt().toString()) }
    var ringSize by remember { mutableStateOf((initial?.ringSize ?: 10.0).roundToInt().toString()) }
    val saved = remember { mutableStateOf(false) }

    fun commit() {
        onSave(
            Profile(
                sex = sex,
                age = age.toDoubleOrNull() ?: 30.0,
                heightM = (heightCm.toDoubleOrNull() ?: 178.0) / 100,
                weightKg = weightKg.toDoubleOrNull() ?: 75.0,
                ringSize = ringSize.toDoubleOrNull() ?: 10.0,
            )
        )
    }

    Sheet("Profile", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                "Your calories and fitness are worked out from these. They stay on this phone.",
                fontFamily = Obs.prose,
                fontSize = 13.sp,
                color = colors.muted,
            )
            Rule("you")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Sex", fontFamily = Obs.prose, fontSize = 15.sp, color = colors.ink)
                Spacer(Modifier.weight(1f))
                Segmented(
                    options = listOf("M", "F", "O"),
                    selectedIndex = listOf("M", "F", "O").indexOf(sex).coerceAtLeast(0),
                    onSelect = { sex = listOf("M", "F", "O")[it]; saved.value = false },
                )
            }
            NumberField("Age", age, "years") { age = it; saved.value = false }
            NumberField("Height", heightCm, "cm") { heightCm = it; saved.value = false }
            NumberField("Weight", weightKg, "kg") { weightKg = it; saved.value = false }
            NumberField("Ring size", ringSize, "us") { ringSize = it; saved.value = false }

            // Said out loud: the fields start out with guesses, and until they are saved the
            // figures built on them are not shown.
            BigButton(if (saved.value) "Saved" else "Save", enabled = !saved.value) { commit(); saved.value = true }

            // Not finished: Android is never asked for the permissions this needs, so nothing
            // was read or written, whatever the switch said.
            if (!HEALTH_CONNECT_WORKS) return@Column

            Rule("health connect")
            ActionRow("Import height & weight from Health Connect", onClick = onImportHealth)
            Text(
                // An honest divergence: Health Connect has no date-of-birth or biological-sex
                // record, so unlike iOS we cannot prefill those. Documented in docs/clients.md.
                "Health Connect stores no date of birth or biological sex, so age and sex stay " +
                    "manual entry here.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "write ring data to Health Connect",
                    fontFamily = Obs.mono,
                    fontSize = 13.sp,
                    color = colors.ink2,
                    modifier = Modifier.weight(1f),
                )
                Segmented(
                    options = listOf("off", "on"),
                    selectedIndex = if (healthExportEnabled) 1 else 0,
                    onSelect = { onHealthExportChange(it == 1) },
                )
            }
            ActionRow("Remove Ringpile records from Health Connect", onClick = onRemoveHealthSamples)
            healthNote?.let {
                Text(it, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, unit: String, onChange: (String) -> Unit) {
    val colors = Obs.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 15.sp, color = colors.ink)
        Field(
            value, { new -> onChange(new.filter { it.isDigit() || it == '.' }) }, "$label, $unit", Modifier.width(96.dp),
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), align = TextAlign.End,
        )
        Spacer(Modifier.width(8.dp))
        Text(unit, Modifier.width(52.dp), fontFamily = Obs.prose, fontSize = 13.sp, color = colors.ink2)
    }
}

