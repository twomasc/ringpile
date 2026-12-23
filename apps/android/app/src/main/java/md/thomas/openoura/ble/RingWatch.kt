package md.thomas.openoura.ble

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.ParcelUuid
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.Prefs
import md.thomas.openoura.store.RingKeyStore
import java.util.concurrent.TimeUnit

/**
 * Waits for the ring without the app running. Android searches for the ring's own service, at its
 * most frugal, screen off or on, and starts the app when it hears it. The search ends with the
 * first sighting, or a ring on a finger beside the phone would wake the app all day; the sync
 * that follows sets the next one up.
 *
 * [Companion]'s own watch is by address alone, and did not hear a ring with a random one.
 */
object RingWatch {
    private const val WORK = "ring-watch"

    /** Look again once the last sync is no longer fresh; sooner when it did not succeed. */
    fun after(context: Context, synced: Boolean) {
        val wait = if (synced) SyncEngine.NEARBY_COOLDOWN_MS else 20 * 60_000L
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RingWatchWorker>().setInitialDelay(wait, TimeUnit.MILLISECONDS).build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (!BlePermissions.granted(context) || RingKeyStore.load(context) == null) return
        val scanner = scanner(context) ?: return
        val service = ScanFilter.Builder().setServiceUuid(ParcelUuid(RingUuid.service)).build()
        val frugal = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
        runCatching {
            scanner.stopScan(sighted(context))
            scanner.startScan(listOf(service), frugal, sighted(context))
        }.onSuccess { log("watch", "waiting for the ring (result $it)") }
            .onFailure { log("watch", "FAILED: $it") }
    }

    @SuppressLint("MissingPermission")
    fun stop(context: Context) {
        runCatching { scanner(context)?.stopScan(sighted(context)) }
    }

    /** Null while Bluetooth is off; the next scheduled sync sets the watch up again. */
    private fun scanner(context: Context) =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner

    // Mutable: Android puts what it heard into it.
    private fun sighted(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, RingSightedReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )
}

class RingWatchWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        RingWatch.start(applicationContext)
        return Result.success()
    }
}

/** The ring was heard. */
class RingSightedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        RingWatch.stop(context)
        val last = Prefs.of(context).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L)
        if (System.currentTimeMillis() - last < SyncEngine.NEARBY_COOLDOWN_MS) return
        log("watch", "the ring is near — syncing")
        SyncScheduler.syncNow(context, RingSyncWorker.SOURCE_NEARBY)
    }
}
