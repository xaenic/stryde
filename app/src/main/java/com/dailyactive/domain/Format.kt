package com.dailyactive.domain

import java.util.Locale

private const val METERS_PER_MILE = 1609.344

/** 45 min, 1 h 05 min. */
fun formatDuration(seconds: Int): String {
    val minutes = seconds / 60
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h ${"%02d".format(m)} min"
    }
}

/** 5.2 km or 3.2 mi. Under 10 units shows one decimal. */
fun formatDistance(meters: Double, miles: Boolean): String {
    val value = if (miles) meters / METERS_PER_MILE else meters / 1000.0
    val unit = if (miles) "mi" else "km"
    val text = if (value < 10) String.format(Locale.getDefault(), "%.1f", value) else String.format(Locale.getDefault(), "%.0f", value)
    return "$text $unit"
}

fun distanceUnit(miles: Boolean) = if (miles) "mi" else "km"

/** Converts a value typed in the user's unit to meters. */
fun toMeters(value: Double, miles: Boolean) = if (miles) value * METERS_PER_MILE else value * 1000.0

fun fromMeters(meters: Double, miles: Boolean) = if (miles) meters / METERS_PER_MILE else meters / 1000.0

/** Pace as m:ss per km/mi, or null without distance. */
fun formatPace(durationSec: Int, meters: Double?, miles: Boolean): String? {
    if (meters == null || meters <= 0) return null
    val perUnit = durationSec / fromMeters(meters, miles)
    val total = perUnit.toInt()
    return "${total / 60}:${"%02d".format(total % 60)} /${distanceUnit(miles)}"
}
