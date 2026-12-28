package com.dailyactive.data

import androidx.room.withTransaction
import com.dailyactive.domain.GpxFile
import com.dailyactive.domain.GpxOutPoint
import com.dailyactive.domain.legs
import com.dailyactive.domain.summary
import com.dailyactive.domain.trailRoute
import kotlinx.serialization.json.Json

/** GPS accuracy is unknown for imported points; this keeps them inside every accuracy filter. */
private const val IMPORTED_ACCURACY_M = 5.0

/** Saves [file] as a favourite trail. Returns the trail's distance in meters. */
suspend fun importGpxTrail(db: AppDatabase, file: GpxFile, name: String, typeId: String): Double {
    val summary = file.summary()
    db.trails().insert(
        SavedTrail(
            name = name.trim(),
            typeId = typeId,
            distanceM = summary.meters,
            elevationGainM = summary.elevationGainM,
            routeJson = Json.encodeToString(file.trailRoute()),
        ),
    )
    return summary.meters
}

/**
 * Logs [file] as a past session with its route. Session and points go in together, so a failure
 * never leaves a session without its track. Returns the new session's id.
 */
suspend fun importGpxSession(
    db: AppDatabase,
    sessions: SessionRepository,
    file: GpxFile,
    typeId: String,
    place: String,
    startAt: Long,
    durationSec: Int,
): Long {
    val summary = file.summary()
    val legs = file.legs()
    return db.withTransaction {
        val id = sessions.save(
            Session(
                typeId = typeId,
                startAt = startAt,
                epochDay = 0,
                durationSec = durationSec.coerceAtLeast(1),
                distanceM = summary.meters.takeIf { it > 0 },
                elevationGainM = summary.elevationGainM,
                place = place.trim(),
                source = "gpx",
            ),
            emptyList(),
        )
        legs.chunked(2_000).forEach { chunk ->
            db.tracks().insert(
                chunk.map { leg ->
                    TrackPoint(
                        sessionId = id,
                        lat = leg.point.lat,
                        lon = leg.point.lon,
                        altitude = leg.point.ele,
                        accuracy = IMPORTED_ACCURACY_M,
                        time = leg.point.timeMs ?: 0L,
                        segmentMeters = leg.meters,
                        segmentSeconds = leg.seconds,
                        smoothedAltitude = leg.point.ele,
                    )
                },
            )
        }
        // The file's waypoints become the session's map pins.
        if (file.waypoints.isNotEmpty()) db.pins().insertAll(file.waypoints.importedPins(id, startAt))
        id
    }
}

/** A stored track as GPX points: a zero leg starts a new segment, as the recorder writes it. */
fun List<TrackPoint>.gpxPoints(): List<GpxOutPoint> = map {
    GpxOutPoint(it.lat, it.lon, it.altitude ?: it.smoothedAltitude, it.time.takeIf { t -> t > 0 }, it.segmentMeters > 0)
}
