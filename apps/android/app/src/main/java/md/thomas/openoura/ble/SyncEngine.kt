package md.thomas.openoura.ble

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import md.thomas.openoura.data.Beat
import md.thomas.openoura.data.Sample
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.FeatureStore
import md.thomas.openoura.store.Prefs
import md.thomas.openoura.store.RingKeyStore
import md.thomas.openoura.store.isValidRingKey
import md.thomas.openoura.store.secretFingerprint
import uniffi.oura_core.BleWriter
import uniffi.oura_core.FeatureChange
import uniffi.oura_core.HeartbeatListener
import uniffi.oura_core.RingSession
import uniffi.oura_core.SyncProgressListener
import uniffi.oura_core.SyncReport
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Headless BLE sync engine. Connect to the ring over BluetoothGatt ([BleTransport]), then
 * drive the SAME Rust client over FFI ([RingSession]) to authenticate + drain history
 * events into the writable SQLite DB. Mirrors `oura sync` on desktop and RingSync.swift on
 * iOS. The BLE round-trip only works against a physical ring.
 *
 * Extracted off the ViewModel so it can run from [RingSyncWorker] with only an application
 * Context — no Compose state, no `viewModelScope`. All progress is reported through the
 * `onStatus` callback the caller passes in (the worker forwards it to `setProgress` and the
 * ongoing notification; a foreground caller can drop it into Compose state).
 */
class SyncEngine(private val context: Context) {

    private var transport: BleTransport? = null
    private var lastProgressBytes: ULong? = null
    private var lastProgressAtMs: Long? = null
    private var smoothedBytesPerSecond: Double? = null
    private var markedIncompleteThisRun = false
    private var meter = DrainMeter()

    /** What stopped the last attempt; null while none has failed. Read by [RingSyncWorker]. */
    @Volatile var trouble: Trouble? = null
        private set

    /** The link to the ring is up. */
    @Volatile var linked = false
        private set

    /** How far the history has come, once it has begun. */
    @Volatile var drain: Drain? = null
        private set

    companion object {
        /**
         * A launch/foreground refresh is useful, but reconnecting twice while someone
         * briefly switches apps is not. Manual sync remains available at any time.
         */
        const val AUTOMATIC_SYNC_COOLDOWN_MS = 3L * 60 * 1000

        private const val FAILED_ATTEMPT_COOLDOWN_MS = 60L * 1000

        /** The ring came near ([RingPresenceService]): not worth a sync this soon after the last. */
        const val NEARBY_COOLDOWN_MS = 90L * 60 * 1000

        internal fun knownAlready(names: List<String>): String =
            "found no new ring. This phone already knows ${names.joinToString(" and ")}. If that is the ring " +
                "you have just reset, forget it in Bluetooth settings and pair again. If it is another ring " +
                "you use, leave it there, and keep the reset one on its charger next to the phone"

        /** Manual/automatic/resume keep the original fixed 3 s pause between attempts. */
        val FIXED_3S: (Int) -> Long = { 3_000L }

        /** Manual sync retries a handful of times, like iOS. */
        const val MANUAL_MAX_ATTEMPTS = 6

        /**
         * The scheduled 6-hour run is patient about a ring that is momentarily unreachable:
         * exponential backoff before attempts 2..5 — 5 s, 10 s, 20 s, 40 s — each capped at
         * one minute. Attempt 1 has no preceding wait, so [SCHEDULED_BACKOFF] is only ever
         * asked for attempt >= 2.
         */
        val SCHEDULED_BACKOFF: (Int) -> Long = { attempt ->
            min(60_000L, 5_000L shl (attempt - 2))
        }
        const val SCHEDULED_MAX_ATTEMPTS = 5

        // Process-wide single-flight across the periodic worker, the app-start/manual
        // one-shots, and any overlap between them. tryLock() == false is exactly the
        // "a background sync is already running" the caller wants to skip on.
        private val runLock = Mutex()

        fun isRunning(): Boolean = runLock.isLocked

        /** Run [work] with no sync beside it. False, and nothing run, when one is under way. */
        inline fun exclusively(work: () -> Unit): Boolean {
            if (!tryHold()) return false
            try {
                work()
            } finally {
                letGo()
            }
            return true
        }

        @PublishedApi internal fun tryHold(): Boolean = runLock.tryLock()
        @PublishedApi internal fun letGo() = runLock.unlock()

        internal fun isAuthenticationFailure(message: String): Boolean {
            val s = message.lowercase()
            return s.contains("authentication failed") || s.contains("ring rejected auth")
        }

        /** The core's errors arrive as "v1=what happened": the name of a field nobody asked about. */
        internal fun said(e: Throwable): String = (e.message ?: e.toString()).removePrefix("v1=")

        internal fun fmtBytes(b: ULong): String =
            if (b >= 1_048_576uL) "%.1f MB".format(b.toDouble() / 1_048_576)
            else "%.0f KB".format(b.toDouble() / 1024)

        internal fun fmtDuration(seconds: Double): String {
            val s = max(1, seconds.roundToInt())
            if (s < 60) return "${s}s"
            val minutes = (s / 60.0).roundToInt()
            if (minutes < 60) return "$minutes min"
            return "%.1f h".format(minutes / 60.0)
        }
    }

    /**
     * Tell the ring what to measure and hear what it does. The nights are already on the phone
     * here, so nothing that goes wrong with this is a failed sync.
     */
    private suspend fun applyFeatures(session: RingSession) {
        val now = System.currentTimeMillis()
        if (!FeatureStore.due(context, now)) return
        val wishes = FeatureStore.wishes(context)
        try {
            val found = withContext(Dispatchers.IO) {
                withTimeout(30_000) { session.ringFeatures(wishes.map { (f, on) -> FeatureChange(f.id.toUByte(), on) }) }
            }
            FeatureStore.heard(context, wishes, found.associate { it.id.toInt() to it.mode?.toInt() }, now)
            log("sync", "the ring measures " + found.joinToString { "${it.id}=${it.mode ?: "?"}" } + ", asked for $wishes")
        } catch (e: Exception) {
            // Out of time is not the sync being cancelled; that one has to go on up.
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            log("sync", "the ring was not asked what it measures: ${said(e)}")
        }
    }

    private val hasIncompleteSync: Boolean
        get() = Prefs.of(context).getBoolean(Prefs.SYNC_INCOMPLETE, false)

    private fun lastSuccessfulSyncAtMs(): Long? =
        Prefs.of(context).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L).takeIf { it > 0 }

    /**
     * Has THIS key completed a sync on this device before? The key is only persisted after
     * a successful sync, so a stored key that matches is one the ring has already accepted.
     */
    private fun keyHasWorkedBefore(key: String): Boolean =
        lastSuccessfulSyncAtMs() != null && RingKeyStore.load(context) == key

    private fun clearIncompleteSync() {
        Prefs.of(context).edit().remove(Prefs.SYNC_INCOMPLETE).apply()
    }

    /**
     * Opportunistic refresh used at launch and when returning to the app. It never prompts
     * for a key. Normally a timid single attempt behind a cooldown — but when the last sync
     * was interrupted mid-drain, the checkpointed cursor means data is sitting
     * half-transferred on the ring, so resume eagerly with the retry loop instead of
     * silently giving up.
     */
    suspend fun syncAutomaticallyIfNeeded(
        onStatus: (String) -> Unit,
        nowMs: Long = System.currentTimeMillis(),
    ): SyncReport? {
        val key = RingKeyStore.load(context) ?: return null
        if (!isValidRingKey(key)) return null
        val resuming = hasIncompleteSync
        if (!resuming) {
            val successful = lastSuccessfulSyncAtMs()
            if (successful != null && nowMs - successful < AUTOMATIC_SYNC_COOLDOWN_MS) return null
        }
        // A failed scan should not immediately restart because the app was resumed.
        val prefs = Prefs.of(context)
        val lastAttempt = prefs.getLong(Prefs.LAST_AUTOMATIC_ATTEMPT_AT, 0L)
        if (lastAttempt > 0 && nowMs - lastAttempt < FAILED_ATTEMPT_COOLDOWN_MS) return null
        prefs.edit().putLong(Prefs.LAST_AUTOMATIC_ATTEMPT_AT, nowMs).apply()
        if (resuming) onStatus("resuming interrupted sync from checkpoint…")
        return run(
            maxAttempts = if (resuming) 3 else 1,
            source = if (resuming) "resume" else "automatic",
            backoff = FIXED_3S,
            onStatus = onStatus,
        )
    }

    /**
     * Connect, wire the inbound-frame pump, and run a full sync into the writable DB. The
     * ring auth key is read from the Keystore here (never passed in) so it never lands in
     * WorkManager's Data. Returns null — without touching the process lock — if a sync is
     * already running.
     */
    suspend fun run(
        maxAttempts: Int,
        source: String,
        backoff: (attempt: Int) -> Long,
        onStatus: (String) -> Unit,
    ): SyncReport? {
        if (!runLock.tryLock()) {
            log("sync", "run source=$source skipped, a sync is already in progress")
            return null
        }
        try {
            return runLocked(maxAttempts, source, backoff, onStatus)
        } finally {
            runLock.unlock()
        }
    }

    private suspend fun runLocked(
        maxAttempts: Int,
        source: String,
        backoff: (attempt: Int) -> Long,
        onStatus: (String) -> Unit,
    ): SyncReport? = coroutineScope {
        lastProgressBytes = null
        lastProgressAtMs = null
        smoothedBytesPerSecond = null
        markedIncompleteThisRun = false
        trouble = null

        val key = RingKeyStore.load(context)?.trim()
        if (key == null) {
            onStatus("no ring key stored yet. Open Ring and paste your 32-hex key")
            return@coroutineScope null
        }
        // A SHA-256-derived fingerprint confirms the *right* key arrived intact without
        // exposing any key bytes (a raw slice would leak key material).
        log("sync", "run source=$source, key len=${key.length}, fp(sha256)=${secretFingerprint(key)}")
        if (!isValidRingKey(key)) {
            log("sync", "rejected key: len=${key.length} (need 32 hex chars)")
            onStatus("key must be 32 hex characters")
            return@coroutineScope null
        }
        if (BlePermissions.missing(context).isNotEmpty()) {
            trouble = Trouble.NO_PERMISSION
            onStatus("Bluetooth permission is required. Grant it and try again")
            return@coroutineScope null
        }

        // A multi-hour first sync must not die because the screen locked. Unlike iOS's
        // idle-timer trick this is a real CPU wake lock, so it also survives the app going
        // to the background alongside the foreground service WorkManager runs us on.
        WakeLockOwner.acquire(context, "ring-sync")
        var pump: Job? = null
        try {
            // The drain checkpoints its cursor after every batch, so each retry RESUMES
            // where the link dropped rather than starting over — reconnect-and-retry is
            // safe and cheap. Retries cover both connect failures and mid-sync drops.
            var attempt = 0
            var wrongRings = 0
            while (attempt < maxAttempts) {
                attempt++
                if (attempt > 1) {
                    val wait = backoff(attempt)
                    log("sync", "attempt $attempt/$maxAttempts, resuming from the checkpointed cursor in ${wait / 1000} s")
                    onStatus("connection lost, resuming (attempt $attempt/$maxAttempts)…")
                    delay(wait)
                }

                linked = false
                drain = null
                meter = DrainMeter()
                onStatus(if (attempt == 1) "connecting to ring…" else "reconnecting to ring…")
                log("sync", "connecting, scanning for the Oura service (name filter 'Oura')…")

                // Fresh transport per attempt: the previous link is dead and the
                // notification stream is per-connection.
                val t = BleTransport(context, nameContains = "Oura")
                transport = t
                try {
                    t.connect()
                } catch (e: Throwable) {
                    log("sync", "BLE connect FAILED: $e")
                    // The ring advertises reliably only ON its charger (low-power adv when
                    // worn), and it has a single BLE link — a phone running the official app
                    // holds it, leaving nothing to discover.
                    val unowned = e is BleError.Gatt && t.rememberedRing() == null
                    val forgotten = e is BleError.Gatt && e.strangers
                    trouble = if (unowned || forgotten) Trouble.STRANGER else Trouble.OUT_OF_REACH
                    onStatus(
                        if (unowned) {
                            "the ring hung up (${e.message}): it has an owner, and this phone is not in " +
                                "Android's Bluetooth settings as one of its own. Reset the ring and pair " +
                                "it here; it gets the key you already have"
                        } else if (forgotten) {
                            "the ring no longer knows this phone. If it has been reset, forget it in " +
                                "Android's Bluetooth settings and pair it here again"
                        } else {
                            "couldn't connect (${e.message ?: e}). Put the ring on its charger " +
                                "and turn off Bluetooth on the phone with the official Oura app"
                        }
                    )
                    t.shutdown()
                    transport = null
                    continue
                }
                log("sync", "BLE link ready, creating RingSession + inbound-frame pump")

                val session = RingSession(RingWriter(t, this))
                pump?.cancelAndJoin()
                pump = launch(Dispatchers.IO) {
                    t.notifications().consumeEach { session.pushFrame(it) }
                }

                linked = true
                // Asked now: after a refusal the link may already be gone, and the name with it.
                val answeredBy = t.device?.address
                val answeredName = runCatching { t.device?.name }.getOrNull()
                onStatus("syncing…")
                log("sync", "starting FFI sync(), authenticate, app stream, then event drain")
                try {
                    val report = withContext(Dispatchers.IO) {
                        session.sync(
                            dbPath = DB.writePath(context),
                            keyHex = key,
                            progress = ProgressBridge(onStatus),
                        )
                    }
                    trouble = null
                    // It took our key, so it is ours.
                    val paired = t.pairedAddresses()
                    t.device?.address?.takeIf { it in paired }?.let { OwnRing.keep(context, it, paired) }
                    RingKeyStore.save(context, key)
                    val completedAt = System.currentTimeMillis()
                    Prefs.of(context).edit()
                        .putLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, completedAt)
                        .remove(Prefs.SYNC_INCOMPLETE)
                        .apply()
                    log(
                        "sync",
                        "OK, serial=${report.serial} inserted=${report.inserted} " +
                            "events=${report.eventsSynced} cursor=${report.nextCursor}"
                    )
                    applyFeatures(session)
                    onStatus("synced, ${report.inserted} new events from ${report.serial}")
                    return@coroutineScope report
                } catch (e: Throwable) {
                    // The Rust layer packs the diagnostic detail (auth state, missing
                    // summary, cursor) into this message — log it verbatim.
                    val message = said(e)
                    log("sync", "attempt $attempt FAILED: $message")
                    val paired = t.pairedAddresses()
                    pump?.cancelAndJoin()
                    pump = null
                    t.disconnect() // release the (possibly half-dead) link before retrying
                    if (isAuthenticationFailure(message) && answeredBy != null &&
                        OwnRing.wasAGuess(answeredBy, paired, OwnRing.mine(context), OwnRing.others(context))
                    ) {
                        log("sync", "$answeredBy is another ring, trying the next one")
                        OwnRing.notThis(context, answeredBy)
                        trouble = Trouble.INTERRUPTED
                        onStatus("that was another ring. Trying the next one…")
                        // Finding the right door is not a failed try, but there is an end to it.
                        if (++wrongRings < 5) attempt--
                        continue
                    }
                    if (isAuthenticationFailure(message)) {
                        // A key that has authenticated before cannot suddenly be the wrong
                        // key. The ring serves one client session at a time, so a rejection
                        // here means something else holds it — in practice the official Oura
                        // app. Saying "bad key" in that case sends people off to re-extract a
                        // key that was already correct.
                        // Which ring, since there may be two in the house.
                        val refuser = answeredName ?: "the ring"
                        val knownKey = keyHasWorkedBefore(key)
                        trouble = if (knownKey) Trouble.OTHER_APP else Trouble.WRONG_KEY
                        onStatus(
                            if (knownKey) {
                                "$refuser would not take the key, though the key has worked before. " +
                                    "Another app is probably using the ring: force-stop the official " +
                                    "Oura app and try again" +
                                    if (answeredBy == OwnRing.mine(context)) "" else ". Or it is another ring than this app's"
                            } else {
                                "auth failed. This key was rejected by the ring; paste the key " +
                                    "exported from the phone that onboarded this exact ring"
                            }
                        )
                        log("sync", "not retrying: auth rejection is deterministic")
                        // Deterministic rejection — an eager resume would just re-fail.
                        clearIncompleteSync()
                        return@coroutineScope null
                    }
                    trouble = Trouble.INTERRUPTED
                    onStatus("sync interrupted: $message")
                } finally {
                    session.close()
                }
            }

            onStatus(
                when (source) {
                    "automatic" -> "automatic sync couldn't reach the ring. Tap Ring for more"
                    "resume" -> "couldn't resume the interrupted sync. It will retry when you return to the app"
                    "scheduled" -> "scheduled sync couldn't reach the ring. It will try again in a few hours"
                    else -> "sync failed after $maxAttempts attempts. Progress is saved. Run sync again to resume"
                }
            )
            log("sync", "giving up after $maxAttempts attempts, cursor is checkpointed, next sync resumes")
            return@coroutineScope null
        } finally {
            // Cancel the pump and drop the ring's single BLE link before releasing the lock:
            // holding it would stop the ring advertising for the official app, the Mac, AND
            // our own next scan (it would look like "no ring advertisement seen").
            pump?.cancelAndJoin()
            WakeLockOwner.release("ring-sync")
            transport?.shutdown()
            transport = null
        }
    }

    /**
     * Adopt a **factory-reset** ring from the phone alone: connect, pair it in Android's own
     * Bluetooth, install the auth key, and keep the key. Returns it as 32 hex characters.
     *
     * The order is what makes it safe to fail at any point and simply try again. The key is on
     * disk before the ring sees it ([RingKeyStore.forPairing]), and Android's pairing comes
     * before the key ([BleTransport.bond]).
     *
     * Shares the process-wide [runLock] with sync: the ring has a single BLE link, so a
     * pair and a sync must never overlap. Returns null if a sync is already running.
     * [onAsking] is true for as long as Android's own pairing question is out.
     */
    suspend fun pair(onStatus: (String) -> Unit, onAsking: (Boolean) -> Unit = {}): String? {
        if (!runLock.tryLock()) {
            log("pair", "skipped, a sync is already in progress")
            onStatus("a sync is running. Wait for it to finish, then pair")
            return null
        }
        try {
            return pairLocked(onStatus, onAsking)
        } finally {
            runLock.unlock()
        }
    }

    private suspend fun pairLocked(onStatus: (String) -> Unit, onAsking: (Boolean) -> Unit): String? {
        if (BlePermissions.missing(context).isNotEmpty()) {
            onStatus("Bluetooth permission is required. Grant it and try again")
            return null
        }
        WakeLockOwner.acquire(context, "ring-pair")
        try {
            log("pair", "start, scanning for a reset ring")
            onStatus("looking for a ring on its charger…")
            val t = BleTransport(context, nameContains = "Oura", fresh = true)
            transport = t
            // A factory reset wipes the ring's side of Android's pairing and not the phone's, and
            // the two then never understand each other. Not so for one this app made itself,
            // in an attempt that stopped half way. A ring the phone knows from elsewhere is passed
            // by: it may be another app's, in daily use.
            val remembered = t.rememberedRing()?.address
            val before = t.pairedAddresses()
            val elsewhere = t.knownFromElsewhere()
            val connected = try {
                if (elsewhere.isEmpty()) t.connect() else t.connect(timeoutMs = 25_000)
                true
            } catch (e: Throwable) {
                log("pair", "BLE connect FAILED: $e")
                onStatus(
                    if (remembered == null && elsewhere.isNotEmpty() && e is BleError.TimedOut) {
                        knownAlready(elsewhere)
                    } else if (remembered != null) {
                        "couldn't connect (${e.message ?: e}). If you have reset the ring since it was " +
                            "last paired here, forget it in Android's Bluetooth settings first"
                    } else {
                        "couldn't connect (${e.message ?: e}). Put the reset ring on its charger " +
                            "next to this phone"
                    }
                )
                false
            }
            if (!connected) return null
            onStatus("connected. Say yes if Android asks to pair…")
            onAsking(true)
            val bonded = try { t.bond() } finally { onAsking(false) }
            if (!bonded) {
                onStatus(
                    "Android could not pair with the ring, so no key was given to it and nothing " +
                        "has changed. Keep it on its charger next to the phone and try again"
                )
                return null
            }
            val paired = t.pairedAddresses()
            OwnRing.added(before, paired, t.device?.address)?.let { OwnRing.keep(context, it, paired) }
            return installKey(t, onStatus)
        } finally {
            // Free the ring's single BLE link, exactly as a sync does.
            WakeLockOwner.release("ring-pair")
            transport?.shutdown()
            transport = null
        }
    }

    /** The FFI half of [pair]: one session over a connected link, its frame pump, the key. */
    private suspend fun installKey(t: BleTransport, onStatus: (String) -> Unit): String? = coroutineScope {
        val session = RingSession(RingWriter(t, this))
        val pump = launch(Dispatchers.IO) {
            t.notifications().consumeEach { session.pushFrame(it) }
        }
        onStatus("giving the ring its key…")
        val key = RingKeyStore.forPairing(context)
        val result = runCatching { withContext(Dispatchers.IO) { session.pair(key) } }
        pump.cancelAndJoin() // stop feeding frames before the session goes away
        session.close()
        result.fold(
            onSuccess = { report ->
                RingKeyStore.paired(context, report.keyHex)
                log(
                    "pair",
                    "paired ${report.serial} minted=${report.minted} " +
                        "fp(sha256)=${secretFingerprint(report.keyHex)}"
                )
                onStatus(
                    "paired with ${report.serial}. The key is saved on this phone; turn on backup " +
                        "in Settings, since it can't be read off the ring."
                )
                report.keyHex
            },
            onFailure = { e ->
                log("pair", "FAILED: ${said(e)}")
                onStatus("pairing stopped: ${said(e)}. The key is kept, so it is safe to try again")
                null
            },
        )
    }

    @Volatile private var live: RingSession? = null

    /** End [pulse] early. The ring goes back to measuring by itself. */
    fun stopPulse() {
        live?.cancel("stopped")
    }

    /**
     * Measure the pulse now, for [seconds] or until [stopPulse]. [onChange] gets every step and
     * every beat. Holds the ring's one link while it lasts, so no sync runs beside it.
     */
    suspend fun pulse(seconds: Int = LivePulse.SECONDS, onChange: (LivePulse) -> Unit) {
        fun failed(why: String) = onChange(LivePulse(LivePulse.Phase.FAILED, problem = why))
        val key = RingKeyStore.load(context)?.trim()?.takeIf(::isValidRingKey)
            ?: return failed("Connect the ring first.")
        if (BlePermissions.missing(context).isNotEmpty()) return failed("The app may not use Bluetooth. Open Sync to allow it.")
        if (!runLock.tryLock()) return failed("The ring is busy syncing. Try again when it is done.")
        WakeLockOwner.acquire(context, "ring-pulse")
        val t = BleTransport(context, nameContains = "Oura")
        try {
            onChange(LivePulse(LivePulse.Phase.REACHING))
            try {
                t.connect()
            } catch (e: Throwable) {
                log("pulse", "BLE connect FAILED: $e")
                return failed("The ring did not answer. Hold the phone close to it and try again.")
            }
            coroutineScope {
                val writer = RingWriter(t, this)
                val session = RingSession(writer)
                live = session
                var now = LivePulse(LivePulse.Phase.WAITING)
                var lost = false
                val pump = launch(Dispatchers.IO) {
                    try {
                        t.notifications().consumeEach { session.pushFrame(it) }
                    } finally {
                        // The core only waits for the next beat; that none can come, it has to be told.
                        lost = true
                        session.cancel("the link is gone")
                    }
                }
                // What was measured before the link went is still good.
                fun gone() = onChange(now.copy(phase = LivePulse.Phase.FAILED, problem = "The connection to the ring was lost. Try again."))
                try {
                    onChange(now)
                    val beats = withContext(Dispatchers.IO) {
                        session.liveHeartRate(key, seconds.toUInt(), object : HeartbeatListener {
                            override fun onBeat(bpm: UShort, ibiMs: UShort) {
                                val at = System.currentTimeMillis() / 1000.0
                                now = LivePulse(
                                    LivePulse.Phase.MEASURING,
                                    now.beats + Sample(at, bpm.toDouble()),
                                    now.rhythm + Beat(at, ibiMs.toInt()),
                                )
                                onChange(now)
                            }
                        })
                    }
                    if (!lost) writer.flush() // the last word to the ring: measure by yourself again
                    log("pulse", "done, $beats beats, link lost: $lost")
                    if (lost) gone()
                    else if (beats == 0u) failed("No heartbeat came through. Is the ring on your finger?")
                    else onChange(now.copy(phase = LivePulse.Phase.DONE))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    log("pulse", "FAILED: ${said(e)}")
                    gone()
                } finally {
                    live = null
                    pump.cancelAndJoin()
                    session.close()
                }
            }
        } finally {
            WakeLockOwner.release("ring-pulse")
            t.shutdown()
            runLock.unlock()
        }
    }

    /** Bridges Rust sync-progress callbacks (arriving on a tokio thread) to [onStatus]. */
    private inner class ProgressBridge(private val onStatus: (String) -> Unit) : SyncProgressListener {
        override fun onProgress(stage: String, bytesLeft: ULong, eventsSynced: UInt) {
            showProgress(stage, bytesLeft, eventsSynced, onStatus)
        }
    }

    /** Render Rust-side progress into a status line. */
    private fun showProgress(stage: String, bytesLeft: ULong, events: UInt, onStatus: (String) -> Unit) {
        log("progress", "stage=$stage bytesLeft=$bytesLeft events=$events")
        // Real drain progress means data is mid-transfer: from here until the sync completes,
        // an interruption should resume eagerly on return to the app.
        if (events > 0u && !markedIncompleteThisRun) {
            markedIncompleteThisRun = true
            Prefs.of(context).edit().putBoolean(Prefs.SYNC_INCOMPLETE, true).apply()
        }
        when (stage) {
            "auth" -> onStatus("authenticating…")
            "setup" -> onStatus("configuring ring…")
            "rebase" -> {
                onStatus("ring clock reset detected. Recovering history…")
                log("sync", "saved cursor is absent on ring, rebasing to the new boot epoch")
            }
            else -> onStatus(drainStatus(bytesLeft, events))
        }
    }

    private fun drainStatus(bytesLeft: ULong, events: UInt): String {
        if (bytesLeft == 0uL) {
            drain = meter.at(bytesLeft, events.toLong(), null)
            return if (events > 0u) "syncing… $events events · finishing up" else "syncing…"
        }
        val now = System.currentTimeMillis()
        val previousBytes = lastProgressBytes
        val previousAt = lastProgressAtMs
        if (previousBytes != null && previousAt != null && previousBytes > bytesLeft) {
            val elapsed = (now - previousAt) / 1000.0
            if (elapsed > 0.05) {
                val instant = (previousBytes - bytesLeft).toDouble() / elapsed
                smoothedBytesPerSecond =
                    smoothedBytesPerSecond?.let { it * 0.65 + instant * 0.35 } ?: instant
            }
        } else if (previousBytes != null && bytesLeft > previousBytes) {
            smoothedBytesPerSecond = null // a rebase/new drain starts a new estimate
        }
        lastProgressBytes = bytesLeft
        lastProgressAtMs = now
        val seconds = smoothedBytesPerSecond?.takeIf { it > 0 }?.let { bytesLeft.toDouble() / it }
        val eta = seconds?.let(::fmtDuration)
        drain = meter.at(bytesLeft, events.toLong(), seconds?.roundToInt())
        return "syncing… ~${fmtBytes(bytesLeft)} left · $events events" +
            (eta?.let { " · about $it" } ?: "")
    }
}

/**
 * Bridges the Rust BleWriter callback onto BleTransport's suspending write. The callback is
 * synchronous (Rust's transact then waits for the response via push_frame), but a GATT
 * write-with-response must complete before the next one or the stack rejects it as busy. So
 * writes are chained into a FIFO: each awaits the previous one's completion, guaranteeing
 * strictly sequential, non-overlapping writes. Port of `RingWriter`.
 */
internal class RingWriter(
    private val transport: BleTransport,
    private val scope: CoroutineScope,
) : BleWriter {
    private val lock = Any()
    private var tail: Job = Job().apply { complete() }

    /** Until everything handed over so far has gone out, or [ms] have passed. */
    suspend fun flush(ms: Long = 2_000) {
        kotlinx.coroutines.withTimeoutOrNull(ms) { synchronized(lock) { tail }.join() }
    }

    override fun write(data: ByteArray) {
        synchronized(lock) {
            val prev = tail
            tail = scope.launch(Dispatchers.IO) {
                prev.join() // wait for the prior write to finish…
                try {
                    transport.write(data) // …then perform (and await) this one
                } catch (e: Throwable) {
                    // A failed write means the ring never got the frame — close the inbound
                    // stream so the Rust drain stops waiting and the sync fails loudly
                    // instead of proceeding as if the request was sent.
                    log("write", "FAILED ($e), aborting inbound stream so the sync errors out")
                    transport.abort()
                }
            }
        }
    }
}
