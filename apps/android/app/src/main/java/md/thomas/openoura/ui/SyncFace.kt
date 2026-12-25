package md.thomas.openoura.ui

import md.thomas.openoura.ble.Drain
import md.thomas.openoura.ble.Trouble

/** What the sync screen says at a glance. */
data class SyncFace(val title: String, val line: String, val mood: Mood) {
    enum class Mood { WORKING, GOOD, QUIET, PROBLEM }
}

private const val DAY_MS = 24 * 3_600_000L

/** The state of the ring in plain words. The engine's own lines are under technical details. */
fun syncFace(
    busy: Boolean,
    linked: Boolean,
    drain: Drain?,
    trouble: Trouble?,
    lastSyncAtMs: Long?,
    hasNights: Boolean,
    nowMs: Long,
): SyncFace {
    if (busy) return when {
        !linked -> SyncFace("Looking for the ring", "Keep it near the phone. On its charger it answers soonest.", SyncFace.Mood.WORKING)
        drain == null -> SyncFace("Connected", "Saying hello to the ring.", SyncFace.Mood.WORKING)
        else -> SyncFace("Fetching your data", drainLine(drain), SyncFace.Mood.WORKING)
    }
    val ago = lastSyncAtMs?.let { fmtAgo(nowMs - it) }
    val last = ago?.let { "Last synced $it. " } ?: ""
    return when (trouble) {
        Trouble.OUT_OF_REACH -> if (ago == null) {
            SyncFace("Can't find the ring", "Put it on its charger next to the phone, and sync again.", SyncFace.Mood.PROBLEM)
        } else {
            val old = nowMs - lastSyncAtMs > DAY_MS
            SyncFace(
                "Waiting for the ring",
                last + if (old) "Put it on its charger next to the phone, and sync again."
                else "It did not answer just now, which is normal while you wear it. The app tries again by itself.",
                if (old) SyncFace.Mood.PROBLEM else SyncFace.Mood.QUIET,
            )
        }
        Trouble.INTERRUPTED -> SyncFace(
            "Stopped halfway",
            "What came in is kept, and the next sync goes on from there. Keep the ring near the phone.",
            SyncFace.Mood.PROBLEM,
        )
        Trouble.OTHER_APP -> SyncFace(
            "Another app has the ring", last + "Force-stop or uninstall the Oura app, and sync again.", SyncFace.Mood.PROBLEM,
        )
        Trouble.STRANGER -> SyncFace(
            "The ring doesn't know this phone",
            last + "It has to be reset and paired again, under technical details. It keeps the key it has.",
            SyncFace.Mood.PROBLEM,
        )
        Trouble.WRONG_KEY -> SyncFace(
            "The ring refused the key", "Another key is needed, or the ring reset and paired again, under technical details.", SyncFace.Mood.PROBLEM,
        )
        Trouble.NO_PERMISSION -> SyncFace(
            "Bluetooth is not allowed yet", "Tap sync, and say yes when Android asks.", SyncFace.Mood.PROBLEM,
        )
        null -> when {
            ago == null -> SyncFace("Connected", "Nothing fetched yet. Sync to get what is on the ring.", SyncFace.Mood.QUIET)
            nowMs - lastSyncAtMs > DAY_MS -> SyncFace("Time for a sync", last.trim(), SyncFace.Mood.QUIET)
            !hasNights -> SyncFace("Connected and synced", "Synced $ago. No night yet.", SyncFace.Mood.GOOD)
            else -> SyncFace("Up to date", "Synced $ago.", SyncFace.Mood.GOOD)
        }
    }
}

private fun drainLine(d: Drain): String {
    val left = d.secondsLeft?.let {
        when {
            it < 60 -> "Less than a minute left"
            it < 90 * 60 -> "About ${(it + 30) / 60} min left"
            else -> "About ${(it + 1800) / 3600} hours left"
        }
    }
    val got = if (d.events > 0) "${grouped(d.events)} readings so far" else null
    return listOfNotNull(left, got).joinToString(" · ").ifEmpty { "Just started." } +
        if ((d.secondsLeft ?: 0) > 300) "\nYou can leave the app; it goes on by itself." else ""
}

/** 12345 as "12,345", the same on every phone. */
internal fun grouped(n: Long): String = "%,d".format(java.util.Locale.UK, n)
