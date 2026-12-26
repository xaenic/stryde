package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session

/** Today's sessions in the order they happened, and how far they go toward an active day. */
data class TodaySummary(
    val sessions: List<Session>,
    /** Minutes from sessions whose type counts toward streaks. */
    val countedMinutes: Int,
    val thresholdMinutes: Int,
) {
    val fraction: Float get() = if (thresholdMinutes <= 0) 1f else (countedMinutes.toFloat() / thresholdMinutes).coerceIn(0f, 1f)
    val reached: Boolean get() = countedMinutes >= thresholdMinutes
    val remaining: Int get() = (thresholdMinutes - countedMinutes).coerceAtLeast(0)
}

fun todaySummary(sessions: List<Session>, typesById: Map<String, ActivityType>, todayEpochDay: Long, thresholdMinutes: Int): TodaySummary {
    val today = sessions.filter { it.epochDay == todayEpochDay }.sortedBy { it.startAt }
    val counted = today.filter { typesById[it.typeId]?.countsAsActive != false }.sumOf { it.durationSec } / 60
    return TodaySummary(today, counted, thresholdMinutes)
}

/**
 * How collapsed the Home header is, 0 (large title) to 1 (compact bar), from the list's scroll
 * position: the first item is the large title, and it collapses over its first [rangePx] pixels.
 */
fun headerCollapse(firstVisibleIndex: Int, firstVisibleOffsetPx: Int, rangePx: Float): Float =
    if (firstVisibleIndex > 0 || rangePx <= 0f) 1f else (firstVisibleOffsetPx / rangePx).coerceIn(0f, 1f)
