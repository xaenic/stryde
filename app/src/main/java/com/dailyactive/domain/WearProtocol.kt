package com.dailyactive.domain

import com.dailyactive.data.Session
import kotlinx.serialization.Serializable

/*
 * The Wearable Data Layer contract with the Wear OS app (:wear, wear/.../data/Protocol.kt mirrors it).
 *
 *   phone -> watch  DataItem  /stryde/summary          {"json": WatchSummary}   (ZeppBridgeProtocol.summary)
 *   watch -> phone  DataItem  /stryde/workout/<id>     {"json": WearWorkout}    deleted here once saved
 *   watch -> phone  Message   /stryde/refresh          asks for a fresh summary
 *
 * WearProtocolContractTest in both modules decodes the same fixture, so the two can't drift apart.
 */

@Serializable
data class WearWorkout(
    val id: String,
    val typeId: String,
    val startAt: Long,
    val endAt: Long,
    val durationSec: Int,
    val distanceM: Double? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val calories: Int? = null,
)

object WearProtocol {
    /** Session.source for workouts recorded on a Wear OS watch. */
    const val SOURCE = "wear"
    const val SUMMARY_PATH = "/stryde/summary"
    const val WORKOUT_PREFIX = "/stryde/workout/"
    const val REFRESH_PATH = "/stryde/refresh"
    const val KEY_JSON = "json"

    private const val MAX_DURATION_SEC = 24 * 3600
    private const val MAX_DISTANCE_M = 1_000_000.0

    private val json get() = ZeppBridgeProtocol.json

    fun isWorkoutPath(path: String?) = path != null && path.startsWith(WORKOUT_PREFIX) && path.length > WORKOUT_PREFIX.length

    /** Null for unreadable or implausible records, which are dropped rather than retried forever. */
    fun parseWorkout(text: String?, now: Long = System.currentTimeMillis()): WearWorkout? {
        val w = text?.let { runCatching { json.decodeFromString(WearWorkout.serializer(), it) }.getOrNull() } ?: return null
        val plausible = w.id.isNotBlank() && w.id.length <= 64 &&
            w.typeId.isNotBlank() &&
            w.durationSec in 1..MAX_DURATION_SEC &&
            w.startAt in 1..(now + 10 * 60_000) &&
            w.endAt >= w.startAt &&
            (w.distanceM == null || w.distanceM in 0.0..MAX_DISTANCE_M)
        return w.takeIf { plausible }
    }

    fun encode(w: WearWorkout): String = json.encodeToString(WearWorkout.serializer(), w)

    /** An unknown type (deleted on the phone since the last sync) falls back to [fallbackTypeId], so the minutes still count. */
    fun toSession(w: WearWorkout, knownTypeIds: Set<String>, fallbackTypeId: String): Session {
        val hr = when {
            w.avgHr != null && w.maxHr != null -> "Avg ${w.avgHr} bpm, max ${w.maxHr} bpm"
            w.avgHr != null -> "Avg ${w.avgHr} bpm"
            else -> null
        }
        return Session(
            typeId = if (w.typeId in knownTypeIds) w.typeId else fallbackTypeId,
            startAt = w.startAt,
            epochDay = 0, // SessionRepository.save derives it
            durationSec = w.durationSec,
            distanceM = w.distanceM?.takeIf { it > 0 },
            notes = listOfNotNull("Recorded on Wear OS watch", hr).joinToString(". "),
            calories = w.calories?.takeIf { it > 0 },
            source = SOURCE,
        )
    }

    /** The same watch workout delivered twice (the Data Layer redelivers after a crash) is saved once. */
    fun isDuplicate(saved: Session, existing: List<Session>): Boolean =
        existing.any { it.source == SOURCE && it.startAt == saved.startAt && it.typeId == saved.typeId }
}
