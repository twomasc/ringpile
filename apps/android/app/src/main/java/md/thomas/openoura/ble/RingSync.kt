package md.thomas.openoura.ble

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import kotlinx.coroutines.launch
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.Prefs
import md.thomas.openoura.store.RingKeyStore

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
    }

    private fun onWorkInfos(infos: List<WorkInfo>) {
        val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        busy = running != null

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
    fun sync() = SyncScheduler.syncNow(context, RingSyncWorker.SOURCE_MANUAL)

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

    fun resetLocalDatabase() {
        if (SyncEngine.isRunning()) {
            status = "can't reset while a sync is running — wait for it to finish"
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
        status = "local sync database reset — sync again"
        log("db", "writable sync database reset")
    }
}
