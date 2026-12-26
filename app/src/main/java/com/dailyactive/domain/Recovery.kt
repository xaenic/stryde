package com.dailyactive.domain

import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/*
 * Readiness: a 0–100 daily score from recent training load (acute:chronic ratio), sleep, days in a
 * row and mood, plus a recommendation that protects the streak. Pure logic, no Android.
 *
 * Load is effort × minutes ("session RPE"), the standard way to compare a long easy walk with a
 * short hard run. Unrated sessions count as effort 5.
 */

/** One countable session as the load model sees it. */
data class LoadSession(val epochDay: Long, val minutes: Int, val effort: Int?, val mood: Int?)

object RecoveryDefaults {
    const val DEFAULT_EFFORT = 5
    const val ACUTE_DAYS = 7
    const val CHRONIC_DAYS = 28
    /** Below this much history the ratio is noise: the load factor sits out. */
    const val MIN_HISTORY_DAYS = 14
    const val SWEET_LOW = 0.8
    const val SWEET_HIGH = 1.3
    const val RISK = 1.5
    const val MOOD_DAYS = 3
}

fun sessionLoad(minutes: Int, effort: Int?): Double = minutes.coerceAtLeast(0) * (effort ?: RecoveryDefaults.DEFAULT_EFFORT).coerceIn(1, 10).toDouble()

/** Load per local day. */
fun dailyLoad(sessions: List<LoadSession>): Map<Long, Double> =
    sessions.groupingBy { it.epochDay }.fold(0.0) { acc, s -> acc + sessionLoad(s.minutes, s.effort) }

private fun sumDays(byDay: Map<Long, Double>, endDay: Long, days: Int): Double =
    (0 until days).sumOf { byDay[endDay - it] ?: 0.0 }

/** Acute = load in the 7 days ending [day]; chronic = average weekly load over the 28 days ending [day]. */
data class LoadPoint(val day: LocalDate, val acute: Double, val chronic: Double) {
    /** Null when there's no chronic base to compare with. */
    val ratio: Double? get() = if (chronic > 0.0) acute / chronic else null
}

/**
 * With under four weeks of history the 28-day sum covers fewer weeks; dividing by the weeks that
 * actually exist keeps new users from looking like they suddenly tripled their training.
 */
fun loadAt(byDay: Map<Long, Double>, day: LocalDate, firstDay: Long?): LoadPoint {
    val end = day.toEpochDay()
    val acute = sumDays(byDay, end, RecoveryDefaults.ACUTE_DAYS)
    val historyDays = firstDay?.let { (end - it + 1).coerceAtLeast(0) } ?: 0
    val weeks = (historyDays.coerceAtMost(RecoveryDefaults.CHRONIC_DAYS.toLong()) / 7.0).coerceAtLeast(1.0)
    val chronic = sumDays(byDay, end, RecoveryDefaults.CHRONIC_DAYS) / weeks
    return LoadPoint(day, acute, chronic)
}

/** Daily acute and chronic load for the [weeks] weeks ending [today], oldest first: the training load chart. */
fun loadSeries(sessions: List<LoadSession>, today: LocalDate, weeks: Int = 6): List<LoadPoint> {
    val byDay = dailyLoad(sessions)
    val first = byDay.filterValues { it > 0 }.keys.minOrNull()
    return (weeks * 7 - 1 downTo 0).map { loadAt(byDay, today.minusDays(it.toLong()), first) }
}

enum class LoadZone(val label: String) {
    Fresh("Fresher than usual"),
    Optimal("In the sweet spot"),
    Elevated("Ramping up fast"),
    High("Injury risk"),
}

fun loadZone(ratio: Double): LoadZone = when {
    ratio < RecoveryDefaults.SWEET_LOW -> LoadZone.Fresh
    ratio <= RecoveryDefaults.SWEET_HIGH -> LoadZone.Optimal
    ratio <= RecoveryDefaults.RISK -> LoadZone.Elevated
    else -> LoadZone.High
}

/** 0–100 from the acute:chronic ratio: high when fresh, falling fast past 1.3 and steeply past 1.5. */
fun loadScore(ratio: Double): Int {
    val r = ratio.coerceAtLeast(0.0)
    val score = when {
        r < RecoveryDefaults.SWEET_LOW -> 95.0
        r <= RecoveryDefaults.SWEET_HIGH -> 90.0 - (r - 0.8) / 0.5 * 15.0
        r <= RecoveryDefaults.RISK -> 75.0 - (r - 1.3) / 0.2 * 30.0
        else -> 45.0 - (r - 1.5) / 0.5 * 35.0
    }
    return score.roundToInt().coerceIn(10, 100)
}

/** Days in a row with any load, ending today (or yesterday, when today has nothing yet). */
fun consecutiveLoadDays(byDay: Map<Long, Double>, today: LocalDate): Int {
    var day = today.toEpochDay()
    if ((byDay[day] ?: 0.0) <= 0.0) day -= 1
    var count = 0
    while ((byDay[day] ?: 0.0) > 0.0) {
        count++
        day--
    }
    return count
}

/**
 * 0–100 for days in a row. Up to two is free; after that each day costs more, but a run of light
 * days (low average effort) costs half, because daily walks are what the streak is for.
 */
fun consecutiveScore(days: Int, averageEffort: Double): Int {
    val penalty = when {
        days <= 2 -> 0.0
        else -> (days - 2) * 12.0
    }
    val scaled = penalty * (averageEffort / RecoveryDefaults.DEFAULT_EFFORT).coerceIn(0.5, 1.6)
    return (100 - scaled).roundToInt().coerceIn(30, 100)
}

/** Mood 1–5 mapped to 20–100. */
fun moodScore(averageMood: Double): Int = (20 + (averageMood.coerceIn(1.0, 5.0) - 1) / 4 * 80).roundToInt()

enum class FactorKind { Load, Sleep, Consecutive, Mood }

/** One input to the score, as shown on the detail screen. A null [score] sat out (no data). */
data class ReadinessFactor(val kind: FactorKind, val label: String, val score: Int?, val weight: Double, val detail: String)

enum class Advice { Push, Easy, Rest }

data class Recommendation(val advice: Advice, val title: String, val body: String)

data class Readiness(
    val score: Int,
    val factors: List<ReadinessFactor>,
    val recommendation: Recommendation,
    val load: LoadPoint,
    /** True when fewer than two factors had data, so the score is mostly a guess. */
    val lowConfidence: Boolean,
)

private const val W_LOAD = 0.40
private const val W_SLEEP = 0.30
private const val W_CONSECUTIVE = 0.15
private const val W_MOOD = 0.15

private fun fmt(v: Double) = String.format(Locale.US, "%,.0f", v)

/**
 * Today's readiness. [lastNight] is the night that ended today (null when not logged), [streak] the
 * current streak (freezes included) and [todayActive] whether today already counts, so a low score
 * can suggest a light session instead of breaking the streak.
 */
fun readiness(
    sessions: List<LoadSession>,
    today: LocalDate,
    lastNight: SleepNight?,
    streak: Int,
    todayActive: Boolean,
    activeDayMinutes: Int,
): Readiness {
    val byDay = dailyLoad(sessions)
    val first = byDay.filterValues { it > 0 }.keys.minOrNull()
    val load = loadAt(byDay, today, first)
    val history = first?.let { today.toEpochDay() - it + 1 } ?: 0
    val ratio = load.ratio

    val loadFactor = when {
        first == null -> ReadinessFactor(FactorKind.Load, "Training load", null, W_LOAD, "Log a few sessions to see how this week compares with your usual.")
        history < RecoveryDefaults.MIN_HISTORY_DAYS || ratio == null -> ReadinessFactor(
            FactorKind.Load, "Training load", null, W_LOAD,
            "Still learning your usual load: it needs two weeks of history (${history.coerceAtLeast(0)} so far).",
        )
        else -> {
            val zone = loadZone(ratio)
            ReadinessFactor(
                FactorKind.Load, "Training load", loadScore(ratio), W_LOAD,
                "Last 7 days ${fmt(load.acute)} vs your usual ${fmt(load.chronic)} a week " +
                    "(ratio ${String.format(Locale.US, "%.2f", ratio)}): ${zone.label.lowercase()}.",
            )
        }
    }

    val sleepFactor = if (lastNight == null) {
        ReadinessFactor(FactorKind.Sleep, "Sleep", null, W_SLEEP, "No sleep logged for last night.")
    } else {
        val q = lastNight.quality?.let { ", quality ${String.format(Locale.US, "%.0f", it)}/5" } ?: ""
        ReadinessFactor(FactorKind.Sleep, "Sleep", nightScore(lastNight), W_SLEEP, "Last night ${formatSleep(lastNight.minutes)}$q. 7–9 h is the target.")
    }

    val run = consecutiveLoadDays(byDay, today)
    val runEnd = if ((byDay[today.toEpochDay()] ?: 0.0) > 0.0) today.toEpochDay() else today.toEpochDay() - 1
    val runSessions = sessions.filter { it.epochDay in (runEnd - run + 1)..runEnd }
    val avgEffort = runSessions.mapNotNull { it.effort }.takeIf { it.isNotEmpty() }?.average() ?: RecoveryDefaults.DEFAULT_EFFORT.toDouble()
    val consecutiveFactor = ReadinessFactor(
        FactorKind.Consecutive, "Days in a row", consecutiveScore(run, avgEffort), W_CONSECUTIVE,
        when {
            run == 0 -> "No sessions yesterday or today: you're rested."
            run <= 2 -> "$run ${if (run == 1) "day" else "days"} in a row. Plenty of recovery between sessions."
            else -> "$run days in a row. Fitness is built while you recover, so ease off on some of them."
        },
    )

    val moods = sessions.filter { today.toEpochDay() - it.epochDay in 0 until RecoveryDefaults.MOOD_DAYS }.mapNotNull { it.mood }
    val moodFactor = if (moods.isEmpty()) {
        ReadinessFactor(FactorKind.Mood, "Mood", null, W_MOOD, "Rate your mood after sessions to include it.")
    } else {
        val avg = moods.average()
        ReadinessFactor(FactorKind.Mood, "Mood", moodScore(avg), W_MOOD, "Average ${String.format(Locale.US, "%.1f", avg)}/5 over the last ${RecoveryDefaults.MOOD_DAYS} days.")
    }

    val factors = listOf(loadFactor, sleepFactor, consecutiveFactor, moodFactor)
    val scored = factors.filter { it.score != null }
    val score = (scored.sumOf { it.score!! * it.weight } / scored.sumOf { it.weight }).roundToInt().coerceIn(0, 100)
    return Readiness(
        score = score,
        factors = factors,
        recommendation = recommend(score, streak, todayActive, activeDayMinutes),
        load = load,
        lowConfidence = scored.size < 2,
    )
}

/**
 * The advice for a score. A rest day never costs the streak: when one is due and today doesn't
 * count yet, it suggests the smallest session that keeps the streak alive.
 */
fun recommend(score: Int, streak: Int, todayActive: Boolean, activeDayMinutes: Int): Recommendation {
    val minutes = activeDayMinutes.coerceAtLeast(5)
    return when {
        score >= 70 -> Recommendation(Advice.Push, "Go hard today", "You're well recovered. A longer or harder session will build fitness.")
        score >= 45 -> Recommendation(
            Advice.Easy, "Easy day",
            if (todayActive) "Today already counts. If you go again, keep it relaxed."
            else "Keep it moderate: a steady pace you could chat at, effort around 4 out of 10.",
        )
        todayActive -> Recommendation(Advice.Rest, "Rest day suggested", "Today already counts, so rest for the rest of the day.")
        streak > 0 -> Recommendation(
            Advice.Rest, "Rest day suggested",
            "Your body needs recovery. A gentle $minutes-minute walk or stretch keeps your $streak-day streak alive without adding load.",
        )
        else -> Recommendation(Advice.Rest, "Rest day suggested", "Take it easy today. A short walk is plenty if you feel like moving.")
    }
}
