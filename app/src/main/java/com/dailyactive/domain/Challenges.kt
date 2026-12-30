package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/*
 * Preset challenges: a target over a date range. Joining only stores the id (data/Challenges.kt);
 * progress always comes from history, so sessions logged before joining count too.
 */

enum class ChallengeMetric(val unit: String) {
    ActiveDays("days"),
    DistanceKm("km"),
    Sessions("sessions"),
    ActiveMinutes("min"),
}

/** [typeId] narrows the metric to one activity type; null means every type that counts as active. */
data class Challenge(
    val id: String,
    val title: String,
    val description: String,
    val icon: String,
    val metric: ChallengeMetric,
    val target: Double,
    val start: LocalDate,
    val end: LocalDate,
    val typeId: String? = null,
    /** Set for one the user made themselves (domain/CustomChallenges.kt): its row id. */
    val customId: Long? = null,
) {
    val custom get() = customId != null
}

enum class ChallengeStatus { Upcoming, Live, Completed, Ended }

/** The presets for [year], plus a December warm-up in the year before. Ids carry the year. */
fun presetChallenges(year: Int): List<Challenge> {
    fun d(month: Int, day: Int, y: Int = year) = LocalDate.of(y, month, day)
    val prev = year - 1
    return listOf(
        Challenge("dec-warmup-$prev", "December warm-up", "Be active 10 days in December $prev.", "flame",
            ChallengeMetric.ActiveDays, 10.0, d(12, 1, prev), d(12, 31, prev)),
        Challenge("jan-active-20-$year", "January kickoff", "Be active 20 days in January $year.", "calendar",
            ChallengeMetric.ActiveDays, 20.0, d(1, 1), d(1, 31)),
        Challenge("feb-jogs-10-$year", "February jogs", "Go for 10 jogs in February $year.", "jogging",
            ChallengeMetric.Sessions, 10.0, d(2, 1), YearMonth.of(year, 2).atEndOfMonth(), BuiltInTypes.jogging.id),
        Challenge("q1-hike-50-$year", "Q1 trail blazer", "Hike 50 km between January and March $year.", "hiking",
            ChallengeMetric.DistanceKm, 50.0, d(1, 1), d(3, 31), BuiltInTypes.hiking.id),
        Challenge("spring-100-$year", "Spring hundred", "Cover 100 km between March and May $year.", "route",
            ChallengeMetric.DistanceKm, 100.0, d(3, 1), d(5, 31)),
        Challenge("summer-1000-$year", "Summer 1000", "Spend 1000 active minutes between June and August $year.", "sunrise",
            ChallengeMetric.ActiveMinutes, 1000.0, d(6, 1), d(8, 31)),
        Challenge("ride-500-$year", "Open road", "Ride 500 km on the motorcycle in $year.", "motorcycle",
            ChallengeMetric.DistanceKm, 500.0, d(1, 1), d(12, 31), BuiltInTypes.motorcycle.id),
        Challenge("year-200-$year", "Year of motion", "Be active on 200 days in $year.", "trophy",
            ChallengeMetric.ActiveDays, 200.0, d(1, 1), d(12, 31)),
    )
}

/** Progress toward [challenge] in its own unit, from sessions and active days inside its range. */
fun challengeProgress(
    challenge: Challenge,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    activeDays: Set<LocalDate>,
): Double {
    val from = challenge.start.toEpochDay()
    val to = challenge.end.toEpochDay()
    val inRange = sessions.filter { it.epochDay in from..to }
    val matching = if (challenge.typeId != null) inRange.filter { it.typeId == challenge.typeId }
    else inRange.filter { types[it.typeId]?.countsAsActive ?: true }
    return when (challenge.metric) {
        ChallengeMetric.ActiveDays -> activeDays.count { it.toEpochDay() in from..to }.toDouble()
        ChallengeMetric.DistanceKm -> matching.sumOf { it.distanceM ?: 0.0 } / 1000.0
        ChallengeMetric.Sessions -> matching.size.toDouble()
        ChallengeMetric.ActiveMinutes -> (matching.sumOf { it.durationSec } / 60).toDouble()
    }
}

fun challengeStatus(challenge: Challenge, progress: Double, today: LocalDate): ChallengeStatus = when {
    progress >= challenge.target -> ChallengeStatus.Completed
    today.isBefore(challenge.start) -> ChallengeStatus.Upcoming
    today.isAfter(challenge.end) -> ChallengeStatus.Ended
    else -> ChallengeStatus.Live
}

/** Days left including today while live; days until it starts when upcoming; 0 once over. */
fun challengeDaysLeft(challenge: Challenge, today: LocalDate): Int = when {
    today.isBefore(challenge.start) -> ChronoUnit.DAYS.between(today, challenge.start).toInt()
    today.isAfter(challenge.end) -> 0
    else -> ChronoUnit.DAYS.between(today, challenge.end).toInt() + 1
}
