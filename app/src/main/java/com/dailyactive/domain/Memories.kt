package com.dailyactive.domain

import java.time.LocalDate

/** Sessions from one earlier date that shares today's calendar day. */
data class Memory<T>(val date: LocalDate, val label: String, val items: List<T>)

/**
 * "On this day": items whose date has today's month and day in an earlier year, then items from the
 * same day of the month 1–11 months ago. Clamped dates don't count (31 March is not "a month ago" on
 * 30 April's neighbour), so a memory is always an exact calendar match. Years come first, most recent
 * first, then months.
 */
fun <T> onThisDay(items: List<T>, today: LocalDate, epochDay: (T) -> Long): List<Memory<T>> {
    val byDate = items.groupBy { LocalDate.ofEpochDay(epochDay(it)) }
    val years = byDate.keys
        .filter { it.year < today.year && it.monthValue == today.monthValue && it.dayOfMonth == today.dayOfMonth }
        .sortedDescending()
        .map { d ->
            val n = today.year - d.year
            Memory(d, if (n == 1) "1 year ago" else "$n years ago", byDate.getValue(d))
        }
    val months = (1L..11L).mapNotNull { n ->
        val d = today.minusMonths(n)
        if (d.dayOfMonth != today.dayOfMonth) return@mapNotNull null
        val list = byDate[d] ?: return@mapNotNull null
        Memory(d, if (n == 1L) "1 month ago" else "$n months ago", list)
    }
    return years + months
}
