package com.dailyactive.domain

import com.dailyactive.data.Session

/*
 * Difficulty and expected time for a saved trail. Climbing is folded into an "effort distance"
 * (Naismith: 600 m of ascent costs about as much as 5 km on the flat), so one pace number covers
 * both flat and hilly trails, and a person's own pace can be learned from their past sessions.
 */

enum class TrailDifficulty { Easy, Moderate, Hard, Strenuous }

/** [personalSessions] is how many past sessions set the pace; 0 means a typical pace was used. */
data class TrailEstimate(val difficulty: TrailDifficulty, val seconds: Int, val personalSessions: Int)

/** Sessions shorter than this say more about warm-ups and GPS noise than about pace. */
private const val MIN_PACE_METERS = 500.0
private const val MIN_PACE_SECONDS = 300
private const val PACE_SAMPLE = 10
private const val STEEP_GRADE = 0.08

/** Effort meters added per meter of ascent. */
internal fun climbFactor(typeId: String): Double = when (typeId) {
    BuiltInTypes.cycling.id -> 4.0
    BuiltInTypes.motorcycle.id, BuiltInTypes.swimming.id -> 0.0
    else -> 25.0 / 3.0
}

/** Typical effort speed in m/s, used until someone has logged enough of this type. */
internal fun typicalSpeed(typeId: String): Double = when (typeId) {
    BuiltInTypes.jogging.id -> 9.0 / 3.6
    BuiltInTypes.cycling.id -> 18.0 / 3.6
    BuiltInTypes.motorcycle.id -> 50.0 / 3.6
    BuiltInTypes.swimming.id -> 2.0 / 3.6
    else -> 5.0 / 3.6
}

fun effortMeters(distanceM: Double, gainM: Double?, typeId: String): Double =
    distanceM.coerceAtLeast(0.0) + (gainM ?: 0.0).coerceAtLeast(0.0) * climbFactor(typeId)

/**
 * Hours at a typical pace decide the level, so a long ride and a long hike rank alike.
 * A steep average grade (8 % or more) bumps it one level: steep ground is harder than its time says.
 */
fun trailDifficulty(distanceM: Double, gainM: Double?, typeId: String): TrailDifficulty {
    val hours = effortMeters(distanceM, gainM, typeId) / typicalSpeed(typeId) / 3600.0
    val base = when {
        hours < 1.25 -> 0
        hours < 3.0 -> 1
        hours < 5.0 -> 2
        else -> 3
    }
    val steep = distanceM > 0 && (gainM ?: 0.0) / distanceM >= STEEP_GRADE && climbFactor(typeId) > 0
    return TrailDifficulty.entries[(base + if (steep) 1 else 0).coerceAtMost(3)]
}

/**
 * Expected time from the person's last [PACE_SAMPLE] sessions of the trail's type that are long
 * enough to trust, or a typical pace when there are none.
 */
fun estimateTrail(distanceM: Double, gainM: Double?, typeId: String, history: List<Session>): TrailEstimate {
    val recent = history
        .filter { it.typeId == typeId && (it.distanceM ?: 0.0) >= MIN_PACE_METERS && it.durationSec >= MIN_PACE_SECONDS }
        .sortedByDescending { it.startAt }
        .take(PACE_SAMPLE)
    val personal = if (recent.isEmpty()) null else
        recent.sumOf { effortMeters(it.distanceM ?: 0.0, it.elevationGainM, typeId) } / recent.sumOf { it.durationSec }
    // A mistyped duration could claim a 1 km/h hike or a 200 km/h jog: ignore paces that far off.
    val typical = typicalSpeed(typeId)
    val trusted = personal?.takeIf { it in typical / 4..typical * 4 }
    val speed = trusted ?: typical
    val seconds = roundEstimate(effortMeters(distanceM, gainM, typeId) / speed)
    return TrailEstimate(trailDifficulty(distanceM, gainM, typeId), seconds, if (trusted != null) recent.size else 0)
}

/** An estimate is not a stopwatch: whole minutes under an hour, five-minute steps above. */
internal fun roundEstimate(seconds: Double): Int {
    val step = if (seconds >= 3600) 300 else 60
    return (Math.round(seconds / step) * step).toInt().coerceAtLeast(60)
}
