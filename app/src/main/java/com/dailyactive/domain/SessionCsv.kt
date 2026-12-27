package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Column titles, so the UI can pass them in the app language. */
data class CsvHeaders(
    val date: String = "Date",
    val type: String = "Type",
    val duration: String = "Duration (min)",
    val distance: String = "Distance (%s)",
    val elevation: String = "Elevation gain (%s)",
    val calories: String = "Calories",
    val effort: String = "Effort",
    val mood: String = "Mood",
    val tags: String = "Tags",
    val notes: String = "Notes",
    val place: String = "Place",
    val source: String = "Source",
)

private val csvDate = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private const val FEET_PER_METER = 3.28084

/**
 * Sessions as a CSV that opens cleanly in Excel: a UTF-8 BOM so accents survive, every field
 * quoted, CRLF rows, and text that a spreadsheet would run as a formula defused (see [csvCell]).
 * Distance and elevation are in the user's units, named in the header.
 */
fun sessionsCsv(
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    miles: Boolean = false,
    headers: CsvHeaders = CsvHeaders(),
    zone: ZoneId = ZoneId.systemDefault(),
): String = buildString {
    append('﻿')
    val distanceUnit = if (miles) "mi" else "km"
    val heightUnit = if (miles) "ft" else "m"
    val titles = with(headers) {
        listOf(date, type, duration, distance.format(distanceUnit), elevation.format(heightUnit), calories, effort, mood, tags, notes, place, source)
    }
    appendRow(titles)
    for (session in sessions) {
        appendRow(
            listOf(
                Instant.ofEpochMilli(session.startAt).atZone(zone).format(csvDate),
                types[session.typeId]?.name ?: session.typeId,
                plain(BigDecimal.valueOf(session.durationSec.toLong()).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP)),
                session.distanceM?.let { plain(BigDecimal.valueOf(fromMeters(it, miles)).setScale(3, RoundingMode.HALF_UP)) }.orEmpty(),
                session.elevationGainM?.let { plain(BigDecimal.valueOf(if (miles) it * FEET_PER_METER else it).setScale(0, RoundingMode.HALF_UP)) }.orEmpty(),
                session.calories?.toString().orEmpty(),
                session.effort?.toString().orEmpty(),
                session.mood?.toString().orEmpty(),
                session.tags,
                session.notes,
                session.place,
                session.source,
            ),
        )
    }
}

private fun StringBuilder.appendRow(cells: List<String>) {
    cells.joinTo(this, ",", transform = ::csvCell)
    append("\r\n")
}

private fun plain(value: BigDecimal) = value.stripTrailingZeros().toPlainString()

/**
 * Quotes one field. Text starting with = + - @ (or a tab or CR, which Excel strips first) gets a
 * leading apostrophe so a shared file can't run a formula when it's opened.
 */
fun csvCell(value: String): String {
    val safe = if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
    return "\"${safe.replace("\"", "\"\"")}\""
}
