package md.thomas.openoura.store

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import uniffi.oura_core.ClockChange
import java.time.Instant
import java.time.ZoneId

/**
 * Which time zone the phone has been in, and since when, so a night is read on the clock the
 * wearer had that night: not an hour off after the clocks change, and not moved to Istanbul's
 * time the day the phone lands there. The first zone seen counts for everything before it.
 */
object ZoneLog {
    private const val ENTRIES = "clock.zones"

    /** How far back a zone's own clock changes are listed. Older nights take the oldest offset. */
    private const val REACH_S = 5L * 366 * 86_400

    data class Entry(val fromUnix: Long, val zone: String)

    /** Remember the zone the phone is in now, if it is a new one. */
    fun note(context: Context, nowUnix: Long = System.currentTimeMillis() / 1000) {
        val log = load(context)
        val zone = ZoneId.systemDefault().id
        if (log.lastOrNull()?.zone == zone) return
        save(context, log + Entry(if (log.isEmpty()) 0 else nowUnix, zone))
    }

    fun load(context: Context): List<Entry> =
        parse(Prefs.of(context).getString(ENTRIES, null).orEmpty())

    fun save(context: Context, log: List<Entry>) =
        Prefs.of(context).edit().putString(ENTRIES, format(log)).apply()

    fun format(log: List<Entry>): String = log.joinToString(";") { "${it.fromUnix}|${it.zone}" }

    fun parse(text: String): List<Entry> = text.split(";").mapNotNull { part ->
        val (from, zone) = part.split("|").takeIf { it.size == 2 } ?: return@mapNotNull null
        val at = from.toLongOrNull() ?: return@mapNotNull null
        Entry(at, zone).takeIf { runCatching { ZoneId.of(zone) }.isSuccess }
    }.sortedBy { it.fromUnix }

    /** Seconds the wearer's clock was from UTC at a moment. */
    fun clock(context: Context): (Double) -> Double {
        val all = offsets(load(context), System.currentTimeMillis() / 1000).ifEmpty { listOf(0L to 0.0) }
        return { at -> (all.lastOrNull { it.first <= at } ?: all.first()).second * 3600 }
    }

    fun changes(context: Context): List<ClockChange> =
        offsets(load(context), System.currentTimeMillis() / 1000)
            .map { (from, hours) -> ClockChange(from.toDouble(), hours) }

    /** Every offset the wearer's clock had, each from its moment: moves and clock changes both. */
    fun offsets(log: List<Entry>, nowUnix: Long): List<Pair<Long, Double>> {
        val entries = log.ifEmpty { listOf(Entry(0, ZoneId.systemDefault().id)) }
        val floor = nowUnix - REACH_S
        val out = ArrayList<Pair<Long, Double>>()
        entries.forEachIndexed { i, entry ->
            val end = entries.getOrNull(i + 1)?.fromUnix ?: Long.MAX_VALUE
            val start = maxOf(entry.fromUnix, floor)
            if (end <= start) return@forEachIndexed
            val rules = ZoneId.of(entry.zone).rules
            fun hours(at: Instant) = rules.getOffset(at).totalSeconds / 3600.0
            var at = Instant.ofEpochSecond(start)
            out.add(start to hours(at))
            while (true) {
                val next = rules.nextTransition(at) ?: break
                val moment = next.instant.epochSecond
                if (moment >= end || moment > nowUnix) break
                out.add(moment to hours(next.instant))
                at = next.instant
            }
        }
        return out
    }
}

/** The phone moved to another time zone: note when, even if the app is not open. */
class ZoneChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) ZoneLog.note(context)
    }
}
