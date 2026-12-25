package md.thomas.openoura.ble

import md.thomas.openoura.data.Beat
import md.thomas.openoura.data.Sample

/** A pulse being measured while someone watches. */
data class LivePulse(
    val phase: Phase,
    /** Every heartbeat so far, as beats a minute. */
    val beats: List<Sample> = emptyList(),
    /** The same heartbeats with the exact time between them: what HRV is made of. */
    val rhythm: List<Beat> = emptyList(),
    /** Why it did not work, in plain words. */
    val problem: String? = null,
) {
    enum class Phase { REACHING, WAITING, MEASURING, DONE, FAILED }

    val busy: Boolean get() = phase == Phase.REACHING || phase == Phase.WAITING || phase == Phase.MEASURING

    /** The middle of the last seven beats: one missed beat halves a number that stands alone. */
    val bpm: Int?
        get() = beats.takeLast(7).map { it.value }.sorted().let { if (it.size < 3) null else it[it.size / 2].toInt() }

    companion object {
        const val SECONDS = 60
    }
}
