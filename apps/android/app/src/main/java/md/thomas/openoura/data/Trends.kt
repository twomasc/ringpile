package md.thomas.openoura.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.sqrt

/** One night's number on the day it was woken from. */
data class Night(val day: LocalDate, val value: Double)

/** Two stretches of nights beside each other, each with the average of its own nights. */
data class Versus(val title: String, val now: Double, val before: Double, val nowNights: Int, val beforeNights: Int) {
    val change: Double get() = now - before
    val percent: Double? get() = if (before == 0.0) null else change / before * 100
}

data class MonthOf(val month: YearMonth, val average: Double, val nights: Int)

/**
 * A nightly number over time. Everything counts from the newest night, not from today, so a ring
 * that has not synced for a week is still read right; and a missing night is missing, never
 * filled in and never counted as nothing.
 */
class Trends(series: List<DatedVital>) {
    val nights: List<Night> = series.mapNotNull { v ->
        runCatching { Night(LocalDate.parse(v.date), v.value) }.getOrNull()
    }.sortedBy { it.day }

    val latest: Night? get() = nights.lastOrNull()

    /** The nights of the [days] days that end on [end], both ends counted. */
    fun window(days: Int, end: LocalDate? = latest?.day): List<Night> {
        if (end == null) return emptyList()
        val from = end.minusDays(days - 1L)
        return nights.filter { it.day in from..end }
    }

    /** The average of the week up to each night: the line that shows where it is going. */
    fun weekly(shown: List<Night>): List<Night> = shown.mapNotNull { n ->
        val week = window(7, n.day)
        if (week.size < MIN_WEEK) null else Night(n.day, week.map { it.value }.average())
    }

    /** How far a night usually lies from the average: the spread of the 60 days before the newest. */
    val spread: Double?
        get() {
            val end = latest?.day ?: return null
            val values = window(60, end.minusDays(1)).map { it.value }
            if (values.size < MIN_SPREAD) return null
            val mean = values.average()
            return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
        }

    /** The comparisons there are nights enough for. */
    val versus: List<Versus>
        get() {
            val end = latest?.day ?: return emptyList()
            return listOfNotNull(
                pair("7 days against the 7 before", 7, end, end.minusDays(7), MIN_WEEK),
                pair("30 days against the 30 before", 30, end, end.minusDays(30), MIN_MONTH),
                pair("30 days against a year ago", 30, end, end.minusYears(1), MIN_MONTH),
            )
        }

    private fun pair(title: String, days: Int, end: LocalDate, otherEnd: LocalDate, least: Int): Versus? {
        val now = window(days, end)
        val before = window(days, otherEnd)
        if (now.size < least || before.size < least) return null
        return Versus(title, now.map { it.value }.average(), before.map { it.value }.average(), now.size, before.size)
    }

    /** Newest month first. */
    val months: List<MonthOf>
        get() = nights.groupBy { YearMonth.from(it.day) }
            .map { (month, of) -> MonthOf(month, of.map { it.value }.average(), of.size) }
            .sortedByDescending { it.month }

    /** The average by the weekday woken on, Monday first. Null until every weekday has three nights. */
    val weekdays: List<Pair<DayOfWeek, Double>>?
        get() {
            val by = window(182).groupBy { it.day.dayOfWeek }
            if (DayOfWeek.entries.any { (by[it]?.size ?: 0) < 3 }) return null
            return DayOfWeek.entries.map { d -> d to by.getValue(d).map { it.value }.average() }
        }

    /** Days from the first night to the newest, both counted. */
    val reach: Long
        get() = if (nights.isEmpty()) 0 else ChronoUnit.DAYS.between(nights.first().day, nights.last().day) + 1

    companion object {
        const val MIN_WEEK = 4
        const val MIN_MONTH = 12
        const val MIN_SPREAD = 10
    }
}
