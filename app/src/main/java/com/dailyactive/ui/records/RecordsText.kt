package com.dailyactive.ui.records

import com.dailyactive.R
import com.dailyactive.data.Celebration
import com.dailyactive.domain.PersonalRecord
import com.dailyactive.domain.PrKind
import com.dailyactive.domain.bestEffortPace
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.formatClock
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatElevation
import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import kotlin.math.roundToLong

fun PrKind.labelRes(): Int = when (this) {
    PrKind.Fastest1k -> R.string.record_fastest_1k
    PrKind.FastestMile -> R.string.record_fastest_mile
    PrKind.Fastest5k -> R.string.record_fastest_5k
    PrKind.Fastest10k -> R.string.record_fastest_10k
    PrKind.FastestHalf -> R.string.record_fastest_half
    PrKind.FastestMarathon -> R.string.record_fastest_marathon
    PrKind.LongestDistance -> R.string.record_longest_distance
    PrKind.LongestDuration -> R.string.record_longest_duration
    PrKind.MostElevation -> R.string.record_most_elevation
}

/** The record's headline value: a race time, a distance, a duration or a climb. */
fun recordValue(record: PersonalRecord, miles: Boolean): String = when (record.kind) {
    PrKind.LongestDistance -> formatDistance(record.value, miles)
    PrKind.LongestDuration -> formatDuration(record.value.toInt())
    PrKind.MostElevation -> formatElevation(record.value, miles)
    else -> formatClock((record.value * 1000).roundToLong())
}

/** "5:12 /mi" for a best effort, in the user's unit, so miles users get their mile splits. */
fun recordPace(record: PersonalRecord, miles: Boolean): String? =
    bestEffortPace(record, miles)?.let { "${formatClock((it * 1000).roundToLong())} /${distanceUnit(miles)}" }

data class RecordCelebrationText(val eyebrow: String, val title: String, val body: String, val chip: String?)

/** What the celebration overlay says for a new personal record (data/Gamification.kt). */
fun recordCelebrationText(c: Celebration.NewRecords): RecordCelebrationText {
    // Headline the biggest effort: a marathon PR says more than the 1 km inside it.
    val first = c.records.sortedWith(compareByDescending<PersonalRecord> { it.kind.meters ?: 0.0 }.thenBy { it.kind.ordinal }).first()
    val more = c.records.size - 1
    return RecordCelebrationText(
        eyebrow = appString(R.string.record_new_pr),
        title = appString(first.kind.labelRes()),
        body = appString(R.string.record_celebrate_body, recordValue(first, c.miles), c.typeName),
        chip = if (more > 0) appPlural(R.plurals.record_celebrate_more, more, more) else null,
    )
}
