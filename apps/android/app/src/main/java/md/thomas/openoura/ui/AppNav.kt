package md.thomas.openoura.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.ble.RingSyncWorker
import md.thomas.openoura.ble.SyncScheduler
import md.thomas.openoura.data.VitalKind
import md.thomas.openoura.health.HealthExport
import md.thomas.openoura.store.ProfileStore

/**
 * Destinations. iOS presents these as sheets over a single root; here they are
 * full-screen destinations with system-back wired up, which is the platform's idiom for
 * the same "drill in and come back" shape.
 */
sealed interface Route {
    data object Home : Route
    data class DayReport(val day: String, val sleep: Boolean) : Route
    data object AllDays : Route
    data object Sync : Route
    data object Breathe : Route
    data object Profile : Route
    data object SleepDebt : Route
    data class Vital(val kind: VitalKind, val day: Boolean = false) : Route
    data object Settings : Route

    /** One line that [parse] reads back, so the place survives a rotation, dark mode and a killed process. */
    fun format(): String = when (this) {
        Home -> "home"
        is DayReport -> "day $day $sleep"
        AllDays -> "days"
        Sync -> "sync"
        Breathe -> "breathe"
        Profile -> "profile"
        SleepDebt -> "debt"
        is Vital -> "vital ${kind.name}" + if (day) " day" else ""
        Settings -> "settings"
    }

    companion object {
        fun parse(line: String): Route {
            val parts = line.split(" ")
            return when (parts[0]) {
                "day" -> DayReport(parts[1], parts[2].toBoolean())
                "days" -> AllDays
                "sync" -> Sync
                "breathe" -> Breathe
                "profile" -> Profile
                "debt" -> SleepDebt
                "vital" -> Vital(VitalKind.valueOf(parts[1]), parts.getOrNull(2) == "day")
                "settings" -> Settings
                else -> Home
            }
        }
    }
}

@Composable
fun AppNav(vm: SummaryViewModel, ring: RingSync, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val context = LocalContext.current
    // Where the user has been: back goes one step, from a day to the list it was opened from.
    var trail by rememberSaveable { mutableStateOf(listOf(Route.Home.format())) }
    val route = Route.parse(trail.last())
    fun go(to: Route) { trail = trail + to.format() }
    // The front page and the list of days stand where they were left when coming back to them.
    val places = rememberSaveableStateHolder()
    fun back() {
        if (trail.size < 2) return
        if (route == Route.AllDays) places.removeState("days")
        trail = trail.dropLast(1)
    }
    var profileKnown by remember { mutableStateOf(ProfileStore.path(context).exists()) }
    var healthNote by remember { mutableStateOf<String?>(null) }
    var healthExportEnabled by remember { mutableStateOf(HealthExport.isEnabled(context)) }

    BackHandler(enabled = trail.size > 1) { back() }

    // Opportunistic refresh on launch and when returning to the app — the same policy as
    // iOS's scenePhase hook, now routed through the same WorkManager worker as every other
    // sync. The worker applies the cooldown / eager-resume decision, and the KEEP policy
    // plus the engine's process lock make it a no-op when a background sync is already
    // running.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                SyncScheduler.syncNow(context, RingSyncWorker.SOURCE_AUTOMATIC)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A sync that lands while a screen is open should refresh the rendered summary.
    LaunchedEffect(ring.lastSummary) {
        if (ring.lastSummary != null) vm.reload()
    }

    // Calories are weight times movement: with a guessed weight they are nobody's.
    val s = remember(vm.summary, profileKnown) {
        vm.summary?.let { all ->
            if (profileKnown) all else all.copy(
                activityDaily = all.activityDaily.mapValues { it.value.copy(activeKcal = null, totalKcal = null) }
            )
        }
    }
    // enableEdgeToEdge() lets the Quiet Ink paper fill the window, but then EVERY
    // destination must keep its controls out from under the system bars — a header drawn
    // there is not merely ugly, it is untappable, because the system consumes the touch.
    // Applying it once here covers destinations that take no modifier of their own.
    val base = Modifier.fillMaxSize()

    Box(
        modifier
            .fillMaxSize()
            .background(colors.paper)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
    // A screen about data that is not there (any more) is left on its own.
    val empty = s == null && (route is Route.DayReport || route == Route.AllDays || route is Route.Vital)
    if (empty || (route == Route.SleepDebt && s?.sleepDebt == null)) LaunchedEffect(route) { back() }

    when (val r = route) {
        Route.Home -> places.SaveableStateProvider("home") { RootScreen(
            vm = vm,
            s = s,
            syncBusy = ring.busy,
            recentlySynced = ring.wasRecentlySynced(),
            onOpenSync = { go(Route.Sync) },
            onOpenProfile = { go(Route.Profile) },
            onOpenDay = { day, sleep -> go(Route.DayReport(day, sleep)) },
            onOpenAllDays = { go(Route.AllDays) },
            onOpenSleepDebt = { go(Route.SleepDebt) },
            onOpenVital = { go(Route.Vital(it)) },
            onOpenPulse = { go(Route.Vital(VitalKind.HEART_RATE, day = true)) },
            onBreathe = { go(Route.Breathe) },
            pulse = ring.pulse,
            onMeasure = ring::measurePulse,
            onStopMeasuring = ring::stopPulse,
            lastSyncAtMs = ring.lastSuccessfulSyncAtMs,
            profileKnown = profileKnown,
            moves = ring.moves,
            sleeps = ring.sleeps,
            onOpenSettings = { go(Route.Settings) },
            modifier = base,
        ) }

        is Route.DayReport -> if (s != null) DayReportScreen(
            s = s,
            opened = r.day,
            startOnSleep = r.sleep,
            moves = ring.moves,
            sleeps = ring.sleeps,
            onMoves = { ring.say(it); vm.reload() },
            onSleeps = { ring.say(it); vm.reload() },
            onBack = ::back,
            modifier = base,
        )

        Route.AllDays -> if (s != null) places.SaveableStateProvider("days") { AllDaysScreen(
            s = s,
            onOpenDay = { go(Route.DayReport(it, true)) },
            onBack = ::back,
        ) }

        Route.SleepDebt -> {
            val debt = s?.sleepDebt
            if (debt != null) SleepDebtScreen(debt, ::back)
        }

        is Route.Vital -> if (s != null) VitalTrendScreen(
            s = s,
            kind = r.kind,
            startOnDay = r.day,
            onBack = ::back,
        )

        Route.Breathe -> BreathScreen(ring, ::back)

        Route.Sync -> SyncScreen(
            ring = ring,
            s = s,
            onBack = ::back,
            onOpenSettings = { go(Route.Settings) },
        )

        Route.Settings -> SettingsScreen(
            ring = ring,
            featureLast = s?.featureLast.orEmpty(),
            onOpenRing = { go(Route.Sync) },
            onOpenProfile = { go(Route.Profile) },
            onRestored = {
                ring.reread()
                profileKnown = ProfileStore.path(context).exists()
                vm.reload()
            },
            onBack = ::back,
        )

        Route.Profile -> ProfileScreen(
            initial = s?.profile ?: ProfileStore.load(context),
            onSave = {
                ProfileStore.save(context, it)
                profileKnown = true
                // profile.json feeds build_summary (BMR, VO₂max, the CVA demographics),
                // so a change means the summary has to be rebuilt.
                vm.reload()
            },
            onImportHealth = {
                HealthExport.importProfile(context) { imported, note ->
                    healthNote = note
                    imported?.let { ProfileStore.save(context, it); vm.reload() }
                }
            },
            healthExportEnabled = healthExportEnabled,
            onHealthExportChange = {
                healthExportEnabled = it
                HealthExport.setEnabled(context, it)
                healthNote = if (it) "Ring data will be written to Health Connect after each load."
                else "Health Connect export is off."
            },
            onRemoveHealthSamples = {
                HealthExport.removeAll(context) { note -> healthNote = note }
            },
            healthNote = healthNote,
            onBack = ::back,
        )
    }
    }
}
