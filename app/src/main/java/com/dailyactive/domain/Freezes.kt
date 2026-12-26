package com.dailyactive.domain

import java.time.LocalDate

/** A freeze is earned for every this many consecutive active days. */
const val DAYS_PER_FREEZE = 7

/** At most this many freezes can be banked at once. */
const val MAX_BANKED_FREEZES = 2

/**
 * The streak once freezes are applied.
 *
 * [streak] and [best] count active days only: a frozen day bridges the gap but adds nothing.
 * [frozenDays] are the missed days a freeze covered, so the UI can draw them as ice.
 */
data class FreezeStreak(
    val streak: Int = 0,
    val best: Int = 0,
    val banked: Int = 0,
    val frozenDays: Set<LocalDate> = emptySet(),
)

/**
 * Replays history day by day from the first active day to [today].
 *
 *  - Every [DAYS_PER_FREEZE] consecutive active days bank one freeze (up to [MAX_BANKED_FREEZES]).
 *    A frozen day is not active, so it restarts that count.
 *  - A single missed day is covered automatically when a freeze is banked and a streak is running.
 *  - Two missed days in a row break the streak. The freeze spent on the first of them covered
 *    nothing, so it is given back.
 *  - [today] not being active yet is not a miss: the day isn't over.
 */
fun currentStreakWithFreezes(active: Set<LocalDate>, today: LocalDate): FreezeStreak {
    val first = active.filter { !it.isAfter(today) }.minOrNull() ?: return FreezeStreak()
    var streak = 0
    var best = 0
    var run = 0
    var banked = 0
    val frozen = mutableSetOf<LocalDate>()
    // The latest frozen day, until an active day after it confirms the bridge.
    var pending: LocalDate? = null

    var day = first
    while (!day.isAfter(today)) {
        when {
            day in active -> {
                streak++
                run++
                pending = null
                if (run % DAYS_PER_FREEZE == 0) banked = (banked + 1).coerceAtMost(MAX_BANKED_FREEZES)
                best = maxOf(best, streak)
            }
            day == today -> Unit
            pending == null && streak > 0 && banked > 0 -> {
                banked--
                frozen += day
                pending = day
                run = 0
            }
            else -> {
                pending?.let {
                    frozen -= it
                    banked++
                }
                pending = null
                streak = 0
                run = 0
            }
        }
        day = day.plusDays(1)
    }
    return FreezeStreak(streak, best, banked, frozen)
}
