package com.dailyactive.wear.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * The Wearable Data Layer contract between the watch and the phone app.
 *
 *   phone -> watch  DataItem  /stryde/summary          {"json": WatchSummary}
 *   watch -> phone  DataItem  /stryde/workout/<id>     {"json": WearWorkout}  (the phone deletes it once saved)
 *   watch -> phone  Message   /stryde/refresh          ask for a fresh summary
 *
 * The phone side mirrors this in app/src/main/java/com/dailyactive/domain/WearProtocol.kt and builds
 * the summary with ZeppBridgeProtocol.summary. Both modules decode the same fixture in their
 * WearProtocolContractTest, so a field renamed on one side fails a build.
 */

@Serializable
data class WatchToday(val minutes: Int, val goalMinutes: Int)

/** Monday-first, like the phone: [days] has 7 entries and [todayIndex] is 0 for Monday. */
@Serializable
data class WatchWeek(val days: List<Boolean>, val todayIndex: Int)

/** [color] is 0xRRGGBB without alpha. */
@Serializable
data class WatchType(val id: String, val name: String, val color: Long, val tracksDistance: Boolean, val countsAsActive: Boolean)

@Serializable
data class WatchSummary(
    val v: Int = 1,
    val app: String = "Stryde",
    val generatedAt: Long,
    val today: WatchToday,
    val streak: Int,
    val week: WatchWeek,
    val useMiles: Boolean,
    val types: List<WatchType>,
)

/** A finished watch workout. [id] is random, so a retried send never doubles a session. */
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

object WearPaths {
    const val SUMMARY = "/stryde/summary"
    const val WORKOUT_PREFIX = "/stryde/workout/"
    const val REFRESH = "/stryde/refresh"
    const val KEY_JSON = "json"
    /** Declared by the phone app in res/values/wear.xml. */
    const val PHONE_CAPABILITY = "stryde_phone"

    fun workout(id: String) = WORKOUT_PREFIX + id
    fun workoutId(path: String?): String? = path?.takeIf { it.startsWith(WORKOUT_PREFIX) }?.removePrefix(WORKOUT_PREFIX)?.ifEmpty { null }
}

object WearCodec {
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val workouts = ListSerializer(WearWorkout.serializer())

    fun encode(summary: WatchSummary): String = json.encodeToString(WatchSummary.serializer(), summary)
    fun encode(workout: WearWorkout): String = json.encodeToString(WearWorkout.serializer(), workout)
    fun encodeList(list: List<WearWorkout>): String = json.encodeToString(workouts, list)

    /** Null for anything unreadable: a newer phone app, or a half-written value. */
    fun summary(text: String?): WatchSummary? =
        text?.let { runCatching { json.decodeFromString(WatchSummary.serializer(), it) }.getOrNull() }

    fun workout(text: String?): WearWorkout? =
        text?.let { runCatching { json.decodeFromString(WearWorkout.serializer(), it) }.getOrNull() }

    fun workoutList(text: String?): List<WearWorkout> =
        text?.let { runCatching { json.decodeFromString(workouts, it) }.getOrNull() }.orEmpty()
}
