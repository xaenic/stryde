package com.dailyactive.domain

import com.dailyactive.data.Session
import java.time.LocalDate

/** Date ranges History can filter by. Weeks start on Monday ([weekStart]). */
sealed interface DateRange {
    data object All : DateRange
    data object ThisWeek : DateRange
    data object ThisMonth : DateRange
    data object ThisYear : DateRange
    data class Custom(val from: LocalDate, val to: LocalDate) : DateRange

    /** Inclusive local dates, or null for no limit. */
    fun bounds(today: LocalDate): ClosedRange<LocalDate>? = when (this) {
        All -> null
        ThisWeek -> weekStart(today).let { it..it.plusDays(6) }
        ThisMonth -> today.withDayOfMonth(1).let { it..it.plusMonths(1).minusDays(1) }
        ThisYear -> today.withDayOfYear(1).let { it..it.plusYears(1).minusDays(1) }
        is Custom -> if (from <= to) from..to else to..from
    }
}

/** Everything History filters on at once. Empty fields mean "don't filter". */
data class SessionQuery(
    val text: String = "",
    val typeId: String? = null,
    val tag: String? = null,
    val range: DateRange = DateRange.All,
) {
    val isEmpty get() = text.isBlank() && typeId == null && tag == null && range == DateRange.All
}

/** Case-insensitive match of every word in [text] against notes, place and tags. */
fun Session.matchesText(text: String): Boolean {
    val words = text.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val haystack = listOf(notes, place, tags.replace(',', ' ')).joinToString(" ").lowercase()
    return words.all { it in haystack }
}

fun Session.matches(query: SessionQuery, today: LocalDate): Boolean {
    if (query.typeId != null && typeId != query.typeId) return false
    if (query.tag != null && query.tag !in parseTags(tags)) return false
    val bounds = query.range.bounds(today)
    if (bounds != null && LocalDate.ofEpochDay(epochDay) !in bounds) return false
    return matchesText(query.text)
}

fun <T> List<T>.filterSessions(query: SessionQuery, today: LocalDate, session: (T) -> Session): List<T> =
    if (query.isEmpty) this else filter { session(it).matches(query, today) }
