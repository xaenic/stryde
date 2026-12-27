package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

@kotlinx.serialization.Serializable
@Entity(tableName = "saved_trail")
data class SavedTrail(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val typeId: String,
    val distanceM: Double,
    val elevationGainM: Double?,
    val routeJson: String,
) {
    fun route(): List<RouteVertex> = Json.decodeFromString(routeJson)
}

data class HeatmapVertex(
    val sessionId: Long,
    val epochDay: Long,
    val typeId: String,
    val lat: Double,
    val lon: Double,
    val segmentMeters: Double,
)

@Dao
interface TrailDao {
    @Query("SELECT * FROM saved_trail ORDER BY id DESC")
    fun observeAll(): Flow<List<SavedTrail>>

    @Query("SELECT * FROM saved_trail WHERE id = :id")
    fun observe(id: Long): Flow<SavedTrail?>

    /** Returns the new trail's id, so a discovered trail can be followed straight away. */
    @Insert
    suspend fun insert(trail: SavedTrail): Long

    @Query("DELETE FROM saved_trail WHERE id = :id")
    suspend fun delete(id: Long)

    /** Saves an edited planned route over the trail it was opened from (ui/routes/). */
    @androidx.room.Update
    suspend fun update(trail: SavedTrail)

    @Query("""
        SELECT track_point.sessionId, session.epochDay, session.typeId,
            track_point.lat, track_point.lon, track_point.segmentMeters
        FROM track_point INNER JOIN session ON session.id = track_point.sessionId
        ORDER BY track_point.sessionId, track_point.id
    """)
    fun observeHeatmap(): Flow<List<HeatmapVertex>>
}

fun TrackPoint.routeVertex() = RouteVertex(RouteCoordinate(lat, lon), segmentMeters > 0)

fun savedTrail(name: String, session: Session, points: List<TrackPoint>) = SavedTrail(
    name = name.trim(),
    typeId = session.typeId,
    distanceM = points.sumOf { it.segmentMeters },
    elevationGainM = session.elevationGainM,
    routeJson = Json.encodeToString(points.map(TrackPoint::routeVertex)),
)

val TrailMigration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS saved_trail (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                name TEXT NOT NULL,
                typeId TEXT NOT NULL,
                distanceM REAL NOT NULL,
                elevationGainM REAL,
                routeJson TEXT NOT NULL
            )""".trimIndent(),
        )
    }
}
