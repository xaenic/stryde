package com.dailyactive.data

import android.media.ExifInterface
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailyactive.domain.GpxWaypoint
import com.dailyactive.domain.PhotoExif
import com.dailyactive.domain.PinKind
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TRAIL_PIN_RADIUS_M
import com.dailyactive.domain.TimedCoordinate
import com.dailyactive.domain.cleanPinNote
import com.dailyactive.domain.gpxSym
import com.dailyactive.domain.paddedBox
import com.dailyactive.domain.parseExifTime
import com.dailyactive.domain.pinKind
import com.dailyactive.domain.pinNote
import com.dailyactive.domain.pinsNearRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * A spot marked on a route: a viewpoint, water, a hazard... [sessionId] is null while the
 * recording it was dropped in is still going, the way its track points are staged.
 */
@Serializable
@Entity(
    tableName = "pins",
    foreignKeys = [ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class Pin(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long? = null,
    val lat: Double,
    val lon: Double,
    /** A [PinKind.id]: stable, never renamed. */
    val kind: String,
    val note: String = "",
    /** Wall-clock time it was dropped. */
    val atMillis: Long,
    val altitude: Double? = null,
) {
    val pinKind get() = PinKind.of(kind)
    val coordinate get() = RouteCoordinate(lat, lon)
}

@Dao
interface PinDao {
    @Insert
    suspend fun insert(pin: Pin): Long

    @Insert
    suspend fun insertAll(pins: List<Pin>)

    @Update
    suspend fun update(pin: Pin)

    @Query("DELETE FROM pins WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM pins WHERE sessionId = :sessionId ORDER BY atMillis, id")
    fun observeForSession(sessionId: Long): Flow<List<Pin>>

    @Query("SELECT * FROM pins WHERE sessionId = :sessionId ORDER BY atMillis, id")
    suspend fun forSession(sessionId: Long): List<Pin>

    @Query("SELECT * FROM pins WHERE sessionId IS NULL ORDER BY atMillis, id")
    fun observeStaged(): Flow<List<Pin>>

    @Query("UPDATE pins SET sessionId = :sessionId WHERE sessionId IS NULL")
    suspend fun attachStaged(sessionId: Long)

    @Query("DELETE FROM pins WHERE sessionId IS NULL")
    suspend fun clearStaged()

    /** Saved pins inside a box: the prefilter before the exact distance to a trail. */
    @Query(
        "SELECT * FROM pins WHERE sessionId IS NOT NULL AND lat BETWEEN :minLat AND :maxLat " +
            "AND lon BETWEEN :minLon AND :maxLon ORDER BY atMillis DESC LIMIT 500",
    )
    fun observeInBox(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): Flow<List<Pin>>

    @Query("SELECT * FROM pins WHERE sessionId IS NOT NULL ORDER BY id")
    suspend fun all(): List<Pin>

    /** The altitude of the newest fix of the recording in progress, for a pin dropped now. */
    @Query("SELECT COALESCE(smoothedAltitude, altitude) FROM track_point WHERE sessionId IS NULL ORDER BY id DESC LIMIT 1")
    suspend fun lastStagedAltitude(): Double?
}

/** 7 -> 8: map pins. A new table only, nothing existing changes. */
val PinMigration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pins` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER, " +
                "`lat` REAL NOT NULL, `lon` REAL NOT NULL, `kind` TEXT NOT NULL, `note` TEXT NOT NULL, " +
                "`atMillis` INTEGER NOT NULL, `altitude` REAL, " +
                "FOREIGN KEY(`sessionId`) REFERENCES `session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pins_sessionId` ON `pins` (`sessionId`)")
    }
}

class PinRepository(private val db: AppDatabase) {
    private val dao get() = db.pins()

    fun observe(sessionId: Long): Flow<List<Pin>> = dao.observeForSession(sessionId)

    fun observeStaged(): Flow<List<Pin>> = dao.observeStaged()

    /** Drops a pin into the recording in progress; it joins the session when that's saved. */
    suspend fun drop(kind: PinKind, note: String, at: RouteCoordinate, altitude: Double?, atMillis: Long = System.currentTimeMillis()): Long =
        dao.insert(Pin(lat = at.lat, lon = at.lon, kind = kind.id, note = cleanPinNote(note), atMillis = atMillis, altitude = altitude))

    suspend fun edit(pin: Pin, kind: PinKind, note: String) = dao.update(pin.copy(kind = kind.id, note = cleanPinNote(note)))

    suspend fun delete(id: Long) = dao.delete(id)

    /** Pins from every past session that lie along [route], so a trail shows what earlier hikes marked. */
    fun observeNear(route: List<RouteVertex>): Flow<List<Pin>> {
        val box = paddedBox(route.map { it.coordinate }, TRAIL_PIN_RADIUS_M) ?: return flowOf(emptyList())
        return dao.observeInBox(box.minLat, box.maxLat, box.minLon, box.maxLon).map { pins ->
            withContext(Dispatchers.Default) { pinsNearRoute(route, pins) { it.coordinate } }
        }
    }
}

/** Pins as GPX waypoints. [label] names each kind, since other apps show the name. */
fun List<Pin>.gpxWaypoints(label: (PinKind) -> String): List<GpxWaypoint> = map {
    GpxWaypoint(
        lat = it.lat, lon = it.lon, ele = it.altitude, timeMs = it.atMillis,
        name = label(it.pinKind), desc = it.note.ifBlank { null }, sym = it.pinKind.gpxSym(), type = it.pinKind.id,
    )
}

/** Waypoints of an imported file as pins of [sessionId]; one without a time is placed at [fallbackMs]. */
fun List<GpxWaypoint>.importedPins(sessionId: Long, fallbackMs: Long): List<Pin> = map {
    Pin(
        sessionId = sessionId, lat = it.lat, lon = it.lon, kind = it.pinKind().id, note = it.pinNote(),
        atMillis = it.timeMs ?: fallbackMs, altitude = it.ele,
    )
}

fun List<TrackPoint>.timedCoordinates(): List<TimedCoordinate> = map { TimedCoordinate(it.time, RouteCoordinate(it.lat, it.lon)) }

/**
 * Reads where and when a photo was taken. Session photos are private copies that never change, so
 * one read per file is enough.
 */
object PhotoLocations {
    private val cache = ConcurrentHashMap<String, PhotoExif>()

    suspend fun read(path: String): PhotoExif = cache[path] ?: withContext(Dispatchers.IO) {
        val exif = runCatching {
            if (!File(path).isFile) return@runCatching PhotoExif()
            val tags = ExifInterface(path)
            val latLong = FloatArray(2)
            @Suppress("DEPRECATION")
            val located = tags.getLatLong(latLong)
            PhotoExif(
                lat = latLong[0].toDouble().takeIf { located },
                lon = latLong[1].toDouble().takeIf { located },
                takenAtMs = parseExifTime(
                    tags.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: tags.getAttribute(ExifInterface.TAG_DATETIME),
                    tags.getAttribute("OffsetTimeOriginal"),
                    ZoneId.systemDefault(),
                ),
            )
        }.getOrDefault(PhotoExif())
        exif.also { cache[path] = it }
    }
}
