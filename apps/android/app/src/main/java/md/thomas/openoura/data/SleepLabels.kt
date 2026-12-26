package md.thomas.openoura.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the wearer was doing when the ring took it for sleep. */
@Serializable
enum class Awake(val label: String) { FILM("Film or TV"), READING("Reading"), RESTING("Resting"), OTHER("Something else") }

/**
 * A stretch of time that looked like sleep and was not. [day], [start] and [end] are the wearer's
 * clock, to show; the core cuts by [from] and [to]. [guessedAsleepMin] is how wrong the guess was.
 */
@Serializable
data class AwakeLabel(
    val day: String,
    val start: String,
    val end: String,
    @SerialName("from_unix") val from: Double,
    @SerialName("to_unix") val to: Double,
    val doing: Awake,
    @SerialName("guessed_asleep_min") val guessedAsleepMin: Double? = null,
)

/** A sleep found from [from] to [to] that began or ended at another time. An end that was right stays null. */
@Serializable
data class SleepTimes(
    val day: String,
    val start: String,
    val end: String,
    @SerialName("from_unix") val from: Double,
    @SerialName("to_unix") val to: Double,
    @SerialName("start_unix") val saidStart: Double? = null,
    @SerialName("end_unix") val saidEnd: Double? = null,
) {
    internal fun isOf(sleep: NightRow): Boolean {
        val a = sleep.startUnix ?: return false
        val b = sleep.endUnix ?: return false
        return minOf(b, saidEnd ?: to) - maxOf(a, saidStart ?: from) > (b - a) / 2
    }
}

/** Every such answer: they correct the nights now, and are the examples to tune the guesses on. */
@Serializable
data class SleepBook(val labels: List<AwakeLabel> = emptyList(), val times: List<SleepTimes> = emptyList()) {
    fun on(day: String): List<AwakeLabel> = labels.filter { it.day == day }.sortedBy { it.from }

    fun timesOf(sleep: NightRow): SleepTimes? = times.lastOrNull { it.isOf(sleep) }

    /** Unchanged when the sleep has no known time. */
    fun say(day: String, sleep: NightRow, doing: Awake): SleepBook {
        val from = sleep.startUnix ?: return this
        val to = sleep.endUnix?.takeIf { it > from } ?: return this
        return copy(labels = labels + AwakeLabel(day, sleep.start.orEmpty(), sleep.end.orEmpty(), from, to, doing, sleep.metrics?.asleepMin))
    }

    fun takeBack(label: AwakeLabel) = copy(labels = labels - label)

    /** The new [start] or [end] of a sleep, HH:MM. What was first guessed is kept through every change of mind. */
    fun correct(day: String, sleep: NightRow, start: String? = null, end: String? = null): SleepBook {
        val from = sleep.startUnix ?: return this
        val to = sleep.endUnix ?: return this
        val before = timesOf(sleep)
        val now = (before ?: SleepTimes(day, sleep.start.orEmpty(), sleep.end.orEmpty(), from, to)).let {
            it.copy(saidStart = start?.let { t -> nearest(t, from, sleep.start.orEmpty()) } ?: it.saidStart, saidEnd = end?.let { t -> nearest(t, to, sleep.end.orEmpty()) } ?: it.saidEnd)
        }
        val long = (now.saidEnd ?: now.to) - (now.saidStart ?: now.from)
        if (long !in 1800.0..20 * 3600.0) return this
        return copy(times = times - setOfNotNull(before) + now)
    }

    fun takeBack(sleep: NightRow) = copy(times = times - setOfNotNull(timesOf(sleep)))

    private fun nearest(clock: String, unix: Double, was: String): Double = unix - unix % 60 + shift(was, clock) * 60.0
}

/** The one of [sleeps] that [picked] was: a correction may have moved its ends. */
fun sameSleep(sleeps: List<NightRow>, picked: NightRow?): NightRow? {
    val from = picked?.startUnix ?: return null
    val to = picked.endUnix ?: return null
    fun shared(n: NightRow) = minOf(n.endUnix ?: 0.0, to) - maxOf(n.startUnix ?: 0.0, from)
    return sleeps.maxByOrNull(::shared)?.takeIf { shared(it) > 0 }
}

/** Minutes from one HH:MM to the nearest other: 23:50 to 00:10 is 20, not a day less 20. */
internal fun shift(from: String, to: String): Int = Math.floorMod(minuteOf(to) - minuteOf(from) + 720, 1440) - 720

internal fun minuteOf(clock: String): Int = clock.split(":").let { it[0].toInt() * 60 + it[1].toInt() }
