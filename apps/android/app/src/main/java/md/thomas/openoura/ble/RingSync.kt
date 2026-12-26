package md.thomas.openoura.ble

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import md.thomas.openoura.data.BreathBook
import md.thomas.openoura.data.BreathPlan
import md.thomas.openoura.data.BreathSession
import md.thomas.openoura.data.Rhythm
import md.thomas.openoura.data.MoveBook
import md.thomas.openoura.data.SleepBook
import md.thomas.openoura.data.RingFeature
import md.thomas.openoura.store.FeatureStore
import md.thomas.openoura.store.BreathStore
import md.thomas.openoura.store.MoveStore
import md.thomas.openoura.store.SleepStore
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.Prefs
import md.thomas.openoura.store.RingKeyStore

/** How long a button may promise a sync that Android has not started. */
private const val ANSWER_MS = 5_000L

/**
 * UI-facing controller over the WorkManager-driven sync. The BLE work itself runs in
 * [RingSyncWorker] / [SyncEngine]; this ViewModel only enqueues it and mirrors the observed
 * [WorkInfo] into Compose state for the sync screen and the home header. Mirrors the surface
 * RingSync.swift exposes on iOS, minus the sync loop (which moved to the worker so it can run
 * in the background).
 */
class RingSync(app: android.app.Application) : AndroidViewModel(app) {

    var status by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    /** When a sync was asked for that Android has not started yet, or never. */
    private var askedAtMs = Long.MAX_VALUE
    private var underWay = false
    var lastSummary by mutableStateOf<SyncSummary?>(null)
        private set
    /** What stopped the newest sync that ran, or null when it went through. */
    var trouble by mutableStateOf<Trouble?>(null)
        private set
    /** While [busy]: the ring has answered, and how far its history has come. */
    var linked by mutableStateOf(false)
        private set
    var drain by mutableStateOf<Drain?>(null)
        private set
    var lastSuccessfulSyncAtMs by mutableStateOf<Long?>(null)
        private set

    /** What the ring measures by itself; read again when a sync ends, which is when it has answered. */
    var features by mutableStateOf(FeatureStore.states(app))
        private set

    private val context: Context get() = getApplication()

    init {
        lastSuccessfulSyncAtMs = Prefs.of(app).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L).takeIf { it > 0 }
        // Reflect every sync — scheduled, app-start, or manual — into Compose state.
        viewModelScope.launch {
            SyncScheduler.observe(context).collect(::onWorkInfos)
        }
    }

    /** A restored backup brings its own last sync. */
    fun reread() {
        lastSuccessfulSyncAtMs = Prefs.of(context).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L).takeIf { it > 0 }
        breathBook = BreathStore.load(context)
        moves = MoveStore.load(context)
        sleeps = SleepStore.load(context)
    }

    private fun onWorkInfos(infos: List<WorkInfo>) {
        val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        if (running != null || infos.any { it.outputData.getLong(RingSyncWorker.KEY_AT, 0L) >= askedAtMs }) askedAtMs = Long.MAX_VALUE
        underWay = running != null
        busy = underWay || askedAtMs != Long.MAX_VALUE
        if (!busy) features = FeatureStore.states(context)

        // Every kind of sync leaves its last result behind; only the newest is the truth. One that
        // was skipped (just synced, or another under way) has nothing to say.
        val finished = infos.filter { it.state.isFinished }
            .map { it.outputData }
            .filter { !it.getString(RingSyncWorker.KEY_STATUS).isNullOrEmpty() }
            .maxByOrNull { it.getLong(RingSyncWorker.KEY_AT, 0L) }
        linked = running?.progress?.getBoolean(RingSyncWorker.KEY_LINKED, false) ?: false
        drain = running?.progress
            ?.takeIf { it.getBoolean(RingSyncWorker.KEY_DRAINING, false) }
            ?.let { p ->
                Drain(
                    fraction = p.getFloat(RingSyncWorker.KEY_FRACTION, -1f).takeIf { it >= 0f },
                    events = p.getLong(RingSyncWorker.KEY_EVENTS, 0L),
                    secondsLeft = p.getInt(RingSyncWorker.KEY_SECONDS_LEFT, -1).takeIf { it >= 0 },
                )
            }
        if (running != null) {
            running.progress.getString(RingSyncWorker.KEY_STATUS)
                ?.takeIf { it.isNotEmpty() }
                ?.let { status = it }
        } else {
            finished?.getString(RingSyncWorker.KEY_STATUS)?.let { status = it }
            trouble = finished?.getString(RingSyncWorker.KEY_TROUBLE)
                ?.let { name -> Trouble.entries.firstOrNull { it.name == name } }
        }

        // A newly succeeded run publishes its summary; refresh the last-sync timestamp from
        // the same prefs the worker wrote.
        val summary = infos.filter { it.state.isFinished }
            .sortedByDescending { it.outputData.getLong(RingSyncWorker.KEY_AT, 0L) }
            .firstNotNullOfOrNull { SyncSummary.fromData(it.outputData) }
        if (summary != null && summary != lastSummary) {
            lastSummary = summary
            lastSuccessfulSyncAtMs =
                Prefs.of(context).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L).takeIf { it > 0 }
        }
    }

    fun wasRecentlySynced(nowMs: Long = System.currentTimeMillis()): Boolean =
        lastSuccessfulSyncAtMs?.let { nowMs - it < SyncEngine.AUTOMATIC_SYNC_COOLDOWN_MS } ?: false

    fun hasStoredKey(): Boolean = RingKeyStore.load(context) != null

    /** Manual "Connect & Sync". The key is read from the Keystore inside the worker. */
    fun sync() {
        // Android takes a moment to start it. The button answers now.
        val asked = System.currentTimeMillis()
        askedAtMs = asked
        busy = true
        SyncScheduler.syncNow(context, RingSyncWorker.SOURCE_MANUAL, instead = !underWay)
        viewModelScope.launch {
            delay(ANSWER_MS)
            if (askedAtMs == asked) { askedAtMs = Long.MAX_VALUE; busy = false }
        }
    }

    /** True while [pair] holds the ring; [busy] only reflects WorkManager syncs. */
    var pairing by mutableStateOf(false)
        private set

    /** Android is asking whether to pair, and does not always show it: it may be a silent notification. */
    var asking by mutableStateOf(false)
        private set

    /**
     * "Pair a factory-reset ring": pair it in Android, then give it its key.
     * Runs in the foreground, not through WorkManager — pairing is a one-off the user
     * watches, with the ring on its charger beside the phone. [onPaired] receives the new
     * key so the screen can show it for backup.
     */
    fun pair(onPaired: (String) -> Unit) {
        if (busy || pairing) return
        pairing = true
        viewModelScope.launch {
            try {
                val key = SyncEngine(context).pair(onStatus = { status = it }, onAsking = { asking = it })
                if (key != null) {
                    onPaired(key)
                    // The first night's data, and proof that the pairing holds.
                    sync()
                }
            } finally {
                pairing = false
            }
        }
    }

    /** The pulse as it is measured now, and the last one after that; null until asked for. */
    var pulse by mutableStateOf<LivePulse?>(null)
        private set
    private var measuring: SyncEngine? = null

    fun measurePulse() {
        if (pulse?.busy == true) return
        val engine = SyncEngine(context).also { measuring = it }
        pulse = LivePulse(LivePulse.Phase.REACHING)
        viewModelScope.launch {
            try {
                engine.pulse { pulse = it }
            } finally {
                measuring = null
                if (pulse?.busy == true) pulse = null
            }
        }
    }

    fun stopPulse() {
        measuring?.stopPulse()
    }

    /** What the stretches on the move were, as told. */
    var moves by mutableStateOf(MoveStore.load(app))
        private set

    /** The core counts by the answers, so the summary has to be worked out again after either of these. */
    fun say(book: MoveBook) {
        moves = book
        MoveStore.save(context, book)
    }

    /** What the sleeps really were, as told. */
    var sleeps by mutableStateOf(SleepStore.load(app))
        private set

    fun say(book: SleepBook) {
        sleeps = book
        SleepStore.save(context, book)
    }

    /** The ring is told at the next sync, so one is asked for at once. */
    fun want(feature: RingFeature, on: Boolean) {
        FeatureStore.want(context, RingFeature.change(feature, on))
        features = FeatureStore.states(context)
        if (hasStoredKey()) sync()
    }

    var breathBook by mutableStateOf(BreathStore.load(app))
        private set

    fun keepBreathing(book: BreathBook) {
        breathBook = book
        BreathStore.save(context, book)
    }

    /** The breathing session under way, or the one just ended; null when there is none. */
    var breath by mutableStateOf<BreathRun?>(null)
        private set
    private var breathing: Job? = null

    /** Start a session as [breathBook] has it, with the ring [measured] or as a guide alone. */
    fun startBreathing(measured: Boolean) {
        breathing?.cancel()
        val plan = BreathPlan.of(breathBook.pattern, breathBook.minutes, measured)
        breath = BreathRun(plan, startedAt = if (measured) null else now(), ring = if (measured) LivePulse(LivePulse.Phase.REACHING) else null)
        breathing = viewModelScope.launch {
            val ring = if (measured) launch { listen() } else null
            while (true) {
                delay(200)
                val run = breath ?: break
                if (run.startedAt != null && run.elapsed(now()) >= run.plan.total) break
            }
            measuring?.stopPulse()
            // The session is over for the one breathing, whatever the ring still has to be told.
            breath?.let(::finish)
            ring?.join()
        }
    }

    /** The ring's beats into [breath], picking up again when the link is lost on the way. */
    private suspend fun listen() {
        repeat(4) { attempt ->
            val before = breath?.beats ?: return
            val left = breath?.let { it.plan.total - it.elapsed(now()) } ?: return
            if (breath?.result != null || left <= 1) return
            val engine = SyncEngine(context).also { measuring = it }
            try {
                engine.pulse(seconds = left.toInt() + 60) { ring ->
                    val run = breath?.takeIf { it.result == null } ?: return@pulse
                    val beats = before + ring.rhythm.ifEmpty { run.beats.drop(before.size) }
                    breath = run.copy(ring = ring, beats = beats, startedAt = run.startedAt ?: now().takeIf { beats.size >= 5 })
                }
            } finally {
                measuring = null
            }
            // It never began: say why, and leave the choice of what to do.
            if (breath?.startedAt == null) return
            delay(1_000L * (attempt + 1))
        }
    }

    private fun finish(run: BreathRun) {
        fun read(stage: BreathPlan.Stage) = run.plan.window(stage).let { w ->
            Rhythm.read(run.beatsIn(w), w.endInclusive - w.start)
        }
        val done = BreathSession(
            atUnix = (run.startedAt ?: now()).toLong(),
            pattern = run.plan.pattern,
            seconds = run.plan.exercise.toInt(),
            before = if (run.plan.measured) read(BreathPlan.Stage.BEFORE) else null,
            after = if (run.plan.measured) read(BreathPlan.Stage.AFTER) else null,
        )
        breath = run.copy(result = done)
        if (done.before != null && done.after != null && done.seconds >= BreathSession.LEAST) {
            keepBreathing(breathBook.copy(sessions = breathBook.sessions + done))
        }
    }

    /** End the exercise here and go on to the last minute. */
    fun skipToLastMinute() {
        val run = breath ?: return
        breath = run.copy(plan = run.plan.endedAt(run.elapsed(now())))
    }

    /** Leave the session, finished or not. The ring is told to go back to measuring by itself. */
    fun leaveBreathing() {
        breath = null
        measuring?.stopPulse()
    }

    private fun now() = System.currentTimeMillis() / 1000.0

    fun resetLocalDatabase() {
        if (SyncEngine.isRunning()) {
            status = "can't reset while a sync is running. Wait for it to finish"
            return
        }
        DB.resetWritableStore(context)
        lastSummary = null
        lastSuccessfulSyncAtMs = null
        Prefs.of(context).edit()
            .remove(Prefs.LAST_SUCCESSFUL_SYNC_AT)
            .remove(Prefs.SYNC_INCOMPLETE)
            .remove(Prefs.LAST_AUTOMATIC_ATTEMPT_AT)
            .apply()
        status = "local sync database reset. Sync again"
        log("db", "writable sync database reset")
    }
}
