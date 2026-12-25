package md.thomas.openoura.ble

/** Why a sync ended without the data, for a screen that has to say what to do about it. */
enum class Trouble {
    /** Not heard, or the link never came up. Ordinary for a ring being worn. */
    OUT_OF_REACH,

    /** The link broke with data on the way. What came in is kept. */
    INTERRUPTED,

    /** The key is right, and something else is talking to the ring. */
    OTHER_APP,

    /** The ring does not know this phone (any more). */
    STRANGER,

    /** The ring has never taken this key. */
    WRONG_KEY,

    /** Android has not let the app use Bluetooth. */
    NO_PERMISSION,
}

/** How far a sync has come: [fraction] is null until the ring has said how much there is. */
data class Drain(val fraction: Float?, val events: Long, val secondsLeft: Int?)

/** Turns "this many bytes left" into a share of the whole, which the ring never states itself. */
class DrainMeter {
    private var total = 0uL
    private var before = 0uL

    fun at(bytesLeft: ULong, events: Long, secondsLeft: Int?): Drain {
        // More left than before: another round of history, measured from its own start.
        if (bytesLeft > before) total = bytesLeft
        before = bytesLeft
        val share = if (total == 0uL) null else 1f - bytesLeft.toFloat() / total.toFloat()
        return Drain(share, events, secondsLeft)
    }
}
