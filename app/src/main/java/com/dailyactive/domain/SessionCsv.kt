package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

fun sessionsCsv(sessions: List<Session>, types: Map<String, ActivityType>): String = buildString {
    append("Date,Type,Duration (min),Distance (km),Place,Effort,Mood,Tags,Notes\r\n")
    for (session in sessions) {
        val cells = listOf(
            LocalDate.ofEpochDay(session.epochDay).toString(),
            types[session.typeId]?.name ?: session.typeId,
            BigDecimal.valueOf(session.durationSec.toLong()).divide(BigDecimal.valueOf(60), 4, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString(),
            session.distanceM?.let { BigDecimal.valueOf(it).movePointLeft(3).stripTrailingZeros().toPlainString() }.orEmpty(),
            session.place,
            session.effort?.toString().orEmpty(),
            session.mood?.toString().orEmpty(),
            session.tags,
            session.notes,
        )
        append(cells.joinToString(",", transform = ::csvCell))
        append("\r\n")
    }
}

private fun csvCell(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
        "\"${value.replace("\"", "\"\"")}\""
    } else {
        value
    }
