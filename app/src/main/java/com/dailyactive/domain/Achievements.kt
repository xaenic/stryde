package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * Badges are pure rules: each reads one number from [AchievementStats] and unlocks once it
 * reaches its target. The unlock date is stored by data/Achievements.kt, so a badge stays earned
 * even if the session that earned it is deleted later.
 */

enum class Tier(val label: String, val bonusXp: Int) {
    Bronze("Bronze", 50),
    Silver("Silver", 100),
    Gold("Gold", 250),
    Platinum("Platinum", 500),
}

enum class AchievementCategory(val label: String) {
    Firsts("Firsts"),
    Streaks("Streaks"),
    Distance("Distance"),
    Time("Time"),
    Habits("Habits"),
    Milestones("Milestones"),
}

/**
 * One badge. [id] is stored in the database, so never rename one. [icon] is a key the UI maps to
 * an image. [measure] reads progress toward [target]; [unit] labels it ("km", "days").
 */
class Achievement(
    val id: String,
    val title: String,
    val description: String,
    val category: AchievementCategory,
    val tier: Tier,
    val icon: String,
    val target: Double = 1.0,
    val unit: String = "",
    val measure: (AchievementStats) -> Double,
) {
    fun progress(stats: AchievementStats) = AchievementProgress(this, measure(stats))
}

data class AchievementProgress(val achievement: Achievement, val value: Double) {
    val met get() = value >= achievement.target
    val fraction get() = (value / achievement.target).coerceIn(0.0, 1.0).toFloat()
}

/** Everything the badge rules look at, computed once from history. */
data class AchievementStats(
    val sessions: Int = 0,
    val sessionsByType: Map<String, Int> = emptyMap(),
    val bestStreak: Int = 0,
    val activeDays: Int = 0,
    val activeKm: Double = 0.0,
    val activeHours: Double = 0.0,
    val rideKm: Double = 0.0,
    val maxDayKm: Double = 0.0,
    val longestSessionMin: Int = 0,
    val longestJogKm: Double = 0.0,
    val earlyStarts: Int = 0,
    val lateStarts: Int = 0,
    val fullWeekends: Int = 0,
    val newYearDay: Boolean = false,
    val goalWeeks: Int = 0,
    val goalWeekRun: Int = 0,
    val photos: Int = 0,
    val notes: Int = 0,
    val allOut: Int = 0,
    val happy: Int = 0,
) {
    val typesUsed get() = sessionsByType.keys.size
}

/** Streak lengths worth a celebration (and a badge each). */
val STREAK_MILESTONES = listOf(3, 7, 14, 30, 60, 100, 365)

/** The highest milestone passed going from [previous] to [current], or null. */
fun crossedMilestone(previous: Int, current: Int): Int? =
    STREAK_MILESTONES.lastOrNull { it > previous && it <= current }

private const val EARLY_BEFORE_HOUR = 7
private const val LATE_FROM_HOUR = 21

fun achievementStats(
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    activeDays: Set<LocalDate>,
    bestStreak: Int,
    goalYear: Int,
    weeklyGoalDays: Int,
    photoCounts: Map<Long, Int> = emptyMap(),
    zone: ZoneId = ZoneId.systemDefault(),
): AchievementStats {
    val active = sessions.filter { types[it.typeId]?.countsAsActive ?: true }
    val activeHoursOfDay = active.map { Instant.ofEpochMilli(it.startAt).atZone(zone).hour }
    val goalWeekStarts = activeDays.groupingBy { weekStart(it) }.eachCount()
        .filterValues { it >= weeklyGoalDays.coerceAtLeast(1) }.keys
    return AchievementStats(
        sessions = sessions.size,
        sessionsByType = sessions.groupingBy { it.typeId }.eachCount(),
        bestStreak = bestStreak,
        activeDays = activeDays.size,
        activeKm = active.sumOf { it.distanceM ?: 0.0 } / 1000.0,
        activeHours = active.sumOf { it.durationSec } / 3600.0,
        rideKm = sessions.filter { it.typeId == BuiltInTypes.motorcycle.id }.sumOf { it.distanceM ?: 0.0 } / 1000.0,
        maxDayKm = active.groupBy { it.epochDay }.values.maxOfOrNull { day -> day.sumOf { it.distanceM ?: 0.0 } }?.div(1000.0) ?: 0.0,
        longestSessionMin = active.maxOfOrNull { it.durationSec / 60 } ?: 0,
        longestJogKm = sessions.filter { it.typeId == BuiltInTypes.jogging.id }.maxOfOrNull { it.distanceM ?: 0.0 }?.div(1000.0) ?: 0.0,
        earlyStarts = activeHoursOfDay.count { it < EARLY_BEFORE_HOUR },
        lateStarts = activeHoursOfDay.count { it >= LATE_FROM_HOUR },
        fullWeekends = activeDays.count { it.dayOfWeek == DayOfWeek.SATURDAY && it.plusDays(1) in activeDays },
        newYearDay = active.any { it.epochDay == LocalDate.of(goalYear, 1, 1).toEpochDay() },
        goalWeeks = goalWeekStarts.size,
        goalWeekRun = longestWeekRun(goalWeekStarts),
        photos = sessions.sumOf { photoCounts[it.id] ?: 0 },
        notes = sessions.count { it.notes.isNotBlank() },
        allOut = sessions.count { it.effort == 10 },
        happy = sessions.count { it.mood == 5 },
    )
}

/** Longest run of consecutive Monday-dated weeks. */
private fun longestWeekRun(weekStarts: Set<LocalDate>): Int {
    var best = 0
    for (start in weekStarts) {
        if (start.minusWeeks(1) in weekStarts) continue
        var length = 0
        var w = start
        while (w in weekStarts) {
            length++
            w = w.plusWeeks(1)
        }
        best = maxOf(best, length)
    }
    return best
}

private fun Boolean.toCount() = if (this) 1.0 else 0.0

/** Every badge, in display order. [goalYear] only changes wording, never ids. */
fun achievements(goalYear: Int = 2027): List<Achievement> = buildList {
    val firsts = AchievementCategory.Firsts
    add(Achievement("first_session", "First step", "Log your first session.", firsts, Tier.Bronze, "steps") { it.sessions.toDouble() })
    val typeFirsts = listOf(
        Triple(BuiltInTypes.hiking, "Trailhead", "Log your first hike."),
        Triple(BuiltInTypes.jogging, "Off and running", "Log your first jog."),
        Triple(BuiltInTypes.motorcycle, "Kickstand up", "Log your first motorcycle ride."),
        Triple(BuiltInTypes.walking, "Stroll on", "Log your first walk."),
        Triple(BuiltInTypes.cycling, "Two wheels", "Log your first bike ride."),
        Triple(BuiltInTypes.gym, "Iron in", "Log your first gym session."),
        Triple(BuiltInTypes.swimming, "Making waves", "Log your first swim."),
    )
    for ((type, title, text) in typeFirsts) {
        add(Achievement("first_${type.id}", title, text, firsts, Tier.Bronze, type.icon) { (it.sessionsByType[type.id] ?: 0).toDouble() })
    }
    add(Achievement("first_photo", "Snapshot", "Add a photo to a session.", firsts, Tier.Bronze, "camera") { it.photos.toDouble() })

    val streaks = listOf(
        Triple(3, "Warming up", Tier.Bronze), Triple(7, "Week strong", Tier.Bronze), Triple(14, "Fortnight", Tier.Silver),
        Triple(30, "Monthly mover", Tier.Silver), Triple(60, "Unstoppable", Tier.Gold), Triple(100, "Century streak", Tier.Gold),
        Triple(365, "Year of motion", Tier.Platinum),
    )
    for ((days, title, tier) in streaks) {
        add(Achievement("streak_$days", title, "Keep a $days-day streak going.", AchievementCategory.Streaks, tier, "flame", days.toDouble(), "days") { it.bestStreak.toDouble() })
    }

    val distance = AchievementCategory.Distance
    val kms = listOf(
        Triple(10, "First ten", Tier.Bronze), Triple(50, "Fifty out", Tier.Bronze), Triple(100, "Triple digits", Tier.Silver),
        Triple(500, "Long road", Tier.Gold), Triple(1000, "Thousand club", Tier.Platinum),
    )
    for ((km, title, tier) in kms) {
        add(Achievement("km_$km", title, "Cover $km km in total under your own power.", distance, tier, "route", km.toDouble(), "km") { it.activeKm })
    }
    add(Achievement("day_20km", "Big day", "Cover 20 km in a single day.", distance, Tier.Silver, "terrain", 20.0, "km") { it.maxDayKm })
    add(Achievement("half_marathon", "Half marathon", "Jog 21.1 km in one session.", distance, Tier.Gold, "jogging", 21.1, "km") { it.longestJogKm })
    add(Achievement("ride_1000", "Road tripper", "Ride 1000 km on the motorcycle.", distance, Tier.Silver, "motorcycle", 1000.0, "km") { it.rideKm })

    val time = AchievementCategory.Time
    for ((hours, title, tier) in listOf(Triple(10, "Ten hours", Tier.Bronze), Triple(50, "Fifty hours", Tier.Silver), Triple(100, "Hundred hours", Tier.Gold))) {
        add(Achievement("hours_$hours", title, "Spend $hours hours being active.", time, tier, "timer", hours.toDouble(), "h") { it.activeHours })
    }
    add(Achievement("long_haul", "Long haul", "Stay active for 3 hours in one session.", time, Tier.Silver, "hourglass", 180.0, "min") { it.longestSessionMin.toDouble() })

    val habits = AchievementCategory.Habits
    add(Achievement("early_bird", "Early bird", "Start a session before 7:00.", habits, Tier.Bronze, "sunrise") { it.earlyStarts.toDouble() })
    add(Achievement("night_owl", "Night owl", "Start a session at 21:00 or later.", habits, Tier.Bronze, "moon") { it.lateStarts.toDouble() })
    add(Achievement("weekend_warrior", "Weekend warrior", "Be active on a Saturday and the Sunday after it.", habits, Tier.Bronze, "weekend") { it.fullWeekends.toDouble() })
    add(Achievement("variety_5", "Explorer", "Log 5 different activity types.", habits, Tier.Silver, "explore", 5.0, "types") { it.typesUsed.toDouble() })
    add(Achievement("new_year_day", "New year, new moves", "Be active on 1 January $goalYear.", habits, Tier.Gold, "party") { it.newYearDay.toCount() })
    add(Achievement("storyteller", "Storyteller", "Write notes on 10 sessions.", habits, Tier.Bronze, "notes", 10.0, "sessions") { it.notes.toDouble() })
    add(Achievement("all_out", "All out", "Rate a session's effort 10 out of 10.", habits, Tier.Bronze, "bolt") { it.allOut.toDouble() })
    add(Achievement("good_vibes", "Good vibes", "Finish 10 sessions in a top mood.", habits, Tier.Silver, "mood", 10.0, "sessions") { it.happy.toDouble() })
    add(Achievement("photographer", "Photographer", "Add 25 photos to your sessions.", habits, Tier.Silver, "photos", 25.0, "photos") { it.photos.toDouble() })

    val milestones = AchievementCategory.Milestones
    add(Achievement("goal_week_1", "Goal getter", "Reach your weekly goal.", milestones, Tier.Bronze, "flag") { it.goalWeeks.toDouble() })
    add(Achievement("goal_week_4", "Four in a row", "Reach your weekly goal 4 weeks in a row.", milestones, Tier.Silver, "flag", 4.0, "weeks") { it.goalWeekRun.toDouble() })
    add(Achievement("goal_week_12", "Quarter strong", "Reach your weekly goal 12 weeks in a row.", milestones, Tier.Gold, "flag", 12.0, "weeks") { it.goalWeekRun.toDouble() })
    for ((n, title, tier) in listOf(Triple(10, "Regular", Tier.Bronze), Triple(50, "Committed", Tier.Silver), Triple(100, "Centurion", Tier.Gold))) {
        add(Achievement("sessions_$n", title, "Log $n sessions.", milestones, tier, "trophy", n.toDouble(), "sessions") { it.sessions.toDouble() })
    }
    for ((n, tier) in listOf(50 to Tier.Silver, 100 to Tier.Gold, 200 to Tier.Platinum)) {
        add(Achievement("days_$n", "$n active days", "Be active on $n different days.", milestones, tier, "calendar", n.toDouble(), "days") { it.activeDays.toDouble() })
    }
}
