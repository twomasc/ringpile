package md.thomas.openoura.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import md.thomas.openoura.store.Prefs

/**
 * Which of the rings this phone knows is this app's. A phone can have two: one for the app and one
 * for its beta, or a new one and an old one. Android only says that both are Oura rings, so what is
 * learnt is kept: the one that took our key, and those that are somebody else's.
 */
object OwnRing {
    private const val OTHERS = "ring.not-mine"

    /** The paired ring to talk to: ours if we know it, else one that nothing speaks against. */
    fun pick(paired: List<String>, mine: String?, others: Set<String>): String? =
        mine?.takeIf { it in paired } ?: paired.firstOrNull { it !in others }

    /** Whether a refused key can mean "wrong ring" and not "wrong key": it was a guess, and there is another. */
    fun wasAGuess(refusedBy: String, paired: List<String>, mine: String?, others: Set<String>): Boolean =
        !(mine == refusedBy && mine in paired) && pick(paired, mine, others + refusedBy) != null

    /**
     * Whether to leave a ring in the air alone. Ours is asleep far more often than a ring on its
     * charger, so the one that answers first is easily the other one. While ours is paired with the
     * phone, no other paired ring is worth trying, and neither is any of them while looking for a new one.
     */
    fun passBy(ring: String, bonded: Boolean, paired: List<String>, mine: String?, others: Set<String>, fresh: Boolean): Boolean =
        ring != mine && (ring in others || (bonded && (fresh || mine in paired)))

    /** The one ring [bond] added to the list, by the name Android keeps it under. */
    fun added(before: List<String>, after: List<String>, connected: String?): String? =
        (after - before.toSet()).singleOrNull() ?: connected

    fun mine(context: Context): String? = Prefs.of(context).getString(Prefs.BONDED_RING, null)

    /** What our ring calls itself in Bluetooth: "Oura Ring 4". */
    @SuppressLint("MissingPermission")
    fun name(context: Context): String? = mine(context)?.let { ring ->
        runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(ring)?.name }.getOrNull()
    }?.takeIf { it.startsWith("Oura Ring") } // fresh from a reset it goes by its serial number

    fun others(context: Context): Set<String> = Prefs.of(context).getStringSet(OTHERS, null).orEmpty().toSet()

    /** [ring] is ours, for certain. Every other one on the phone is then not. */
    fun keep(context: Context, ring: String, paired: List<String>) {
        Prefs.of(context).edit().putString(Prefs.BONDED_RING, ring).putStringSet(OTHERS, paired.toSet() - ring).commit()
    }

    fun notThis(context: Context, ring: String) {
        Prefs.of(context).edit().putStringSet(OTHERS, others(context) + ring).commit()
    }

    /** Another key may belong to another ring. */
    fun forget(context: Context) {
        Prefs.of(context).edit().remove(Prefs.BONDED_RING).remove(OTHERS).commit()
    }
}
