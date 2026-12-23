package md.thomas.openoura

import android.app.Application
import md.thomas.openoura.ble.SyncScheduler
import md.thomas.openoura.ble.Companion
import md.thomas.openoura.diag.Diagnostics
import md.thomas.openoura.store.ZoneLog

class OpenOuraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.bootstrap(this)
        ZoneLog.note(this)
        // The recurring background sync (idempotent), and Android's own watch for the ring. The
        // app-start and manual syncs are enqueued on demand elsewhere.
        SyncScheduler.schedulePeriodic(this)
        Companion.observe(this)
    }
}
