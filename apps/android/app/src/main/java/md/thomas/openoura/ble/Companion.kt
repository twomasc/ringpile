package md.thomas.openoura.ble

import android.annotation.SuppressLint
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.ParcelUuid
import androidx.annotation.RequiresApi
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.Prefs

/**
 * Tells Android that this app belongs to the ring, the way a watch's app belongs to the watch.
 * Two things follow that a background sync cannot have otherwise: it may show its notification
 * and run to its end though the app is closed, and Android itself wakes the app when the ring
 * comes near ([RingPresenceService]), instead of the app searching on a schedule.
 *
 * Android 13 and up; below it the schedule is all there is.
 */
object Companion {
    fun offered(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && manager(context) != null

    fun on(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && associations(context).isNotEmpty()

    /**
     * Ask Android for it. It looks for the ring and shows its own question; [ask] has to open
     * that. [done] gets null when it is on, else what went wrong.
     */
    @SuppressLint("MissingPermission")
    fun request(context: Context, ask: (IntentSender) -> Unit, done: (String?) -> Unit) {
        val manager = manager(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || manager == null) {
            return done("this needs Android 13 or newer")
        }
        val ring = ScanFilter.Builder().setServiceUuid(ParcelUuid(RingUuid.service)).apply {
            Prefs.of(context).getString(Prefs.BONDED_RING, null)?.let { setDeviceAddress(it) }
        }.build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothLeDeviceFilter.Builder().setScanFilter(ring).build())
            .setSingleDevice(true)
            .build()
        manager.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(sender: IntentSender) = ask(sender)

            override fun onAssociationCreated(info: AssociationInfo) {
                log("companion", "associated ${info.id}")
                observe(context)
                done(null)
            }

            override fun onFailure(error: CharSequence?) {
                log("companion", "association FAILED: $error")
                done(error?.toString() ?: "Android did not find the ring")
            }
        })
    }

    /** Ask to be woken when the ring is near. Asked again at every start: it is not kept for ever. */
    fun observe(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        for (ring in associations(context)) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    manager(context)?.startObservingDevicePresence(
                        ObservingDevicePresenceRequest.Builder().setAssociationId(ring.id).build()
                    )
                } else {
                    @Suppress("DEPRECATION")
                    ring.deviceMacAddress?.let {
                        manager(context)?.startObservingDevicePresence(it.toString().uppercase())
                    }
                }
            }.onFailure { log("companion", "observing FAILED: $it") }
        }
    }

    fun turnOff(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        for (ring in associations(context)) runCatching { manager(context)?.disassociate(ring.id) }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun associations(context: Context): List<AssociationInfo> =
        runCatching { manager(context)?.myAssociations }.getOrNull().orEmpty()

    private fun manager(context: Context): CompanionDeviceManager? =
        context.getSystemService(CompanionDeviceManager::class.java)
}

/** Android calls this when the ring comes near, app open or not. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class RingPresenceService : CompanionDeviceService() {

    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (event.event == DevicePresenceEvent.EVENT_BLE_APPEARED) syncIfWorthIt()
    }

    @Deprecated("Android 13 to 15 call this one")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) syncIfWorthIt()
    }

    private fun syncIfWorthIt() {
        val last = Prefs.of(this).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L)
        if (System.currentTimeMillis() - last < SyncEngine.NEARBY_COOLDOWN_MS) return
        log("companion", "the ring is near — syncing")
        SyncScheduler.syncNow(this, RingSyncWorker.SOURCE_NEARBY)
    }
}
