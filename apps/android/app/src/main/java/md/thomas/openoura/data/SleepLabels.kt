package md.thomas.openoura.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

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

/** A sleep the ring found nothing of, or only some of. */
@Serializable
data class AddedSleep(
    val day: String,
    val start: String,
    val end: String,
    @SerialName("from_unix") val from: Double,
    @SerialName("to_unix") val to: Double,
)

/** What came of adding something: the new book, or why not. */
data class Added<T>(val book: T? = null, val refused: String? = null)

/** Every such answer: they correct the nights now, and are the examples to tune the guesses on. */
@Serializable
data class SleepBook(val labels: List<AwakeLabel> = emptyList(), val times: List<SleepTimes> = emptyList(), val added: List<AddedSleep> = emptyList()) {
    fun on(day: String): List<AwakeLabel> = labels.filter { it.day == day }.sortedBy { it.from }

    fun timesOf(sleep: NightRow): SleepTimes? = times.lastOrNull { it.isOf(sleep) }

    /** Unchanged when the sleep has no known time. */
    fun say(day: String, sleep: NightRow, doing: Awake): SleepBook {
        val from = sleep.startUnix ?: return this
        val to = sleep.endUnix?.takeIf { it > from } ?: return this
        return copy(labels = labels + AwakeLabel(day, sleep.start.orEmpty(), sleep.end.orEmpty(), from, to, doing, sleep.metrics?.asleepMin))
    }

    /** The one that was told where [sleep] is, also when the ring has found some of it since. */
    fun addedOf(sleep: NightRow): AddedSleep? = added.firstOrNull {
        minOf(it.to, sleep.endUnix ?: 0.0) - maxOf(it.from, sleep.startUnix ?: 0.0) > (it.to - it.from) / 2
    }

    /**
     * A sleep from [start] to [end], HH:MM, that ended on [day]. [old] is the told one this replaces.
     * Refused where a sleep is already known: that one has its own times to correct.
     */
    fun add(day: String, start: String, end: String, known: List<NightRow>, now: Double, offsetAt: (Double) -> Double, old: AddedSleep? = null): Added<SleepBook> {
        val to = unixOf(day, minuteOf(end), offsetAt)
        val long = Math.floorMod(minuteOf(end) - minuteOf(start), 1440)
        val from = to - long * 60.0
        if (to > now) return Added(refused = "That has not happened yet.")
        if (long !in 10..1200) return Added(refused = "A sleep is from 10 minutes to 20 hours.")
        val inTheWay = known.firstOrNull { n ->
            val a = n.startUnix ?: return@firstOrNull false
            val b = n.endUnix ?: return@firstOrNull false
            a < to && b > from && (old == null || addedOf(n) != old)
        }
        if (inTheWay != null) return Added(refused = "You already have a sleep from ${inTheWay.start} to ${inTheWay.end}. Correct its times instead.")
        return Added(copy(added = added - setOfNotNull(old) + AddedSleep(day, start, end, from, to)))
    }

    fun takeBack(sleep: AddedSleep) = copy(added = added - sleep)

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

/** When it was [minute] past midnight on [day], on the wearer's clock, which was [offsetAt] seconds from UTC. */
internal fun unixOf(day: String, minute: Int, offsetAt: (Double) -> Double): Double {
    val local = LocalDate.parse(day).toEpochDay() * 86_400.0 + minute * 60.0
    return local - offsetAt(local - offsetAt(local))
}

internal fun minuteOf(clock: String): Int = clock.split(":").let { it[0].toInt() * 60 + it[1].toInt() }
