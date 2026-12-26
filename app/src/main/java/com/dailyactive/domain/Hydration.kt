package com.dailyactive.domain

import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/*
 * Hydration: a daily water goal, progress toward it, and when to nudge. Volumes are millilitres.
 */
object HydrationDefaults {
    /** Common guidance is 30–35 ml per kg of body weight; 33 sits in the middle. */
    const val ML_PER_KG = 33.0
    const val FALLBACK_GOAL_ML = 2_000
    const val MIN_GOAL_ML = 1_000
    const val MAX_GOAL_ML = 5_000
    const val GOAL_STEP_ML = 50
    const val ACTIVE_EXTRA_ML = 500
    const val GLASS_ML = 250
    const val BOTTLE_ML = 500
    const val WAKE_START_MINUTE = 8 * 60
    const val WAKE_END_MINUTE = 21 * 60
    const val REMINDER_INTERVAL_MINUTES = 120
}

/** Rounds to the nearest [HydrationDefaults.GOAL_STEP_ML] and keeps the goal sensible. */
fun clampWaterGoal(ml: Int): Int {
    val step = HydrationDefaults.GOAL_STEP_ML
    val rounded = ((ml + step / 2) / step) * step
    return rounded.coerceIn(HydrationDefaults.MIN_GOAL_ML, HydrationDefaults.MAX_GOAL_ML)
}

/** The suggested goal from body weight, or a plain 2 litres when no weight is logged. */
fun defaultWaterGoalMl(weightKg: Double?): Int {
    if (weightKg == null || weightKg <= 0.0 || weightKg.isNaN()) return HydrationDefaults.FALLBACK_GOAL_ML
    return clampWaterGoal((weightKg * HydrationDefaults.ML_PER_KG).roundToInt())
}

/**
 * Today's goal: the user's own goal if they set one (override > 0), else the weight-based default,
 * plus [activeExtraMl] on a day with activity, because sweat needs replacing.
 */
fun waterGoalMl(weightKg: Double?, overrideMl: Int, activeToday: Boolean, activeExtraMl: Int): Int {
    val base = if (overrideMl > 0) clampWaterGoal(overrideMl) else defaultWaterGoalMl(weightKg)
    return base + if (activeToday) activeExtraMl.coerceAtLeast(0) else 0
}

fun hydrationProgress(ml: Int, goalMl: Int): Float = if (goalMl <= 0) 0f else (ml.toFloat() / goalMl).coerceIn(0f, 1f)

/** Total millilitres per local day from (epochDay, ml) pairs. */
fun waterByDay(entries: List<Pair<Long, Int>>): Map<Long, Int> =
    entries.groupingBy { it.first }.fold(0) { acc, e -> acc + e.second }

/** The last [days] days ending [today], oldest first, with 0 for days without water logged. */
fun waterHistory(byDay: Map<Long, Int>, today: LocalDate, days: Int): List<Pair<LocalDate, Int>> =
    (days - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { it to (byDay[it.toEpochDay()] ?: 0) } }

/** Days in [history] that reached their goal. [goalFor] gives each day's goal. */
fun daysOnTarget(history: List<Pair<LocalDate, Int>>, goalFor: (LocalDate) -> Int): Int =
    history.count { (day, ml) -> ml > 0 && ml >= goalFor(day) }

/** "1.25 L" or "750 ml". */
fun formatWater(ml: Int): String =
    if (ml >= 1_000) {
        val litres = ml / 1000.0
        val text = String.format(java.util.Locale.getDefault(), if (ml % 100 == 0) "%.1f" else "%.2f", litres)
        "$text L"
    } else "$ml ml"

/** How far through the waking window [minute] is, 0..1. */
fun wakingFraction(minute: Int, startMinute: Int, endMinute: Int): Float {
    if (endMinute <= startMinute) return 1f
    return ((minute - startMinute).toFloat() / (endMinute - startMinute)).coerceIn(0f, 1f)
}

/**
 * A reminder is worth sending only inside waking hours and only when the user is behind the pace
 * that would reach the goal by the end of the window. Someone already on track isn't nagged.
 */
fun shouldRemindWater(drankMl: Int, goalMl: Int, minute: Int, startMinute: Int, endMinute: Int): Boolean {
    if (goalMl <= 0 || drankMl >= goalMl) return false
    if (minute < startMinute || minute >= endMinute) return false
    val expected = goalMl * wakingFraction(minute, startMinute, endMinute)
    return drankMl < expected
}

/**
 * The next reminder slot after [now]: start + k × interval within [startMinute, endMinute), or the
 * first slot of the next day once today's window has passed.
 */
fun nextWaterReminder(now: ZonedDateTime, startMinute: Int, endMinute: Int, intervalMinutes: Int): ZonedDateTime {
    val interval = intervalMinutes.coerceAtLeast(15)
    val end = if (endMinute > startMinute) endMinute else startMinute + interval
    val today = now.toLocalDate().atStartOfDay(now.zone)
    var slot = startMinute
    while (slot < end) {
        val at = today.plusMinutes(slot.toLong())
        if (at.isAfter(now)) return at
        slot += interval
    }
    return now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusMinutes(startMinute.toLong())
}
