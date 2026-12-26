package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import kotlin.math.roundToInt

/*
 * Experience points: active minutes weighted by effort, plus a bonus per unlocked badge.
 * Levels get a little further apart each time (see [xpForLevel]).
 */

/** Effort 1–10 maps to 0.8×–1.25×; 5 (or no rating) is 1×. */
fun effortMultiplier(effort: Int?): Double = if (effort == null) 1.0 else 0.75 + 0.05 * effort.coerceIn(1, 10)

/** XP for one session. Types that don't count as active (motorcycle) earn nothing. */
fun sessionXp(session: Session, type: ActivityType?): Int {
    if (type?.countsAsActive == false) return 0
    return (session.durationSec / 60 * effortMultiplier(session.effort)).roundToInt()
}

fun activityXp(sessions: List<Session>, types: Map<String, ActivityType>): Int =
    sessions.sumOf { sessionXp(it, types[it.typeId]) }

fun badgeBonusXp(tiers: Collection<Tier>): Int = tiers.sumOf { it.bonusXp }

/** Total XP needed to reach [level]: 0, 100, 250, 450, 700… (each step 50 XP longer than the last). */
fun xpForLevel(level: Int): Int {
    val n = (level - 1).coerceAtLeast(0)
    return 100 * n + 25 * n * (n - 1)
}

data class LevelInfo(val level: Int, val xp: Int, val levelStartXp: Int, val nextLevelXp: Int) {
    val xpIntoLevel get() = xp - levelStartXp
    val xpForNext get() = nextLevelXp - levelStartXp
    val toNext get() = nextLevelXp - xp
    val fraction get() = if (xpForNext <= 0) 1f else xpIntoLevel.toFloat() / xpForNext
    val title get() = levelTitle(level)
}

fun levelFor(xp: Int): LevelInfo {
    var level = 1
    while (xpForLevel(level + 1) <= xp) level++
    return LevelInfo(level, xp, xpForLevel(level), xpForLevel(level + 1))
}

fun levelTitle(level: Int): String = when {
    level < 3 -> "Rookie"
    level < 6 -> "Mover"
    level < 10 -> "Regular"
    level < 15 -> "Athlete"
    level < 20 -> "Trailblazer"
    level < 30 -> "Machine"
    else -> "Legend"
}
