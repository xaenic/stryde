package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailyactive.domain.EffortTime
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.SegmentBox
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

/** A stretch of route the user repeats. Its bounding box lets matching skip far-away sessions in SQL. */
@Entity(tableName = "segments")
data class Segment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val typeId: String,
    val distanceM: Double,
    val elevationGainM: Double?,
    /** End altitude minus start altitude, for the average grade. */
    val elevationDeltaM: Double?,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    /** JSON list of RouteCoordinate, start to end. */
    val polylineJson: String,
    /** The session it was drawn from. Not a foreign key: deleting that session keeps the segment. */
    val sourceSessionId: Long?,
    val createdAt: Long,
) {
    fun polyline(): List<RouteCoordinate> = Json.decodeFromString(polylineJson)
    val box get() = SegmentBox(minLat, maxLat, minLon, maxLon)
}

@Entity(
    tableName = "segment_efforts",
    foreignKeys = [
        ForeignKey(Segment::class, ["id"], ["segmentId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("sessionId"), Index("segmentId")],
)
data class SegmentEffort(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val segmentId: Long,
    val sessionId: Long,
    /** Wall-clock time the effort crossed the start, in ms. */
    val startAt: Long,
    val elapsedSec: Double,
) {
    val time get() = EffortTime(id, elapsedSec, startAt)
}

data class SegmentSummary(val segmentId: Long, val efforts: Int, val bestSec: Double?)

/** Where a GPS session went, for the bounding-box prefilter. */
data class TrackedSessionBox(
    val sessionId: Long,
    val typeId: String,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
) {
    val box get() = SegmentBox(minLat, maxLat, minLon, maxLon)
}

@Dao
interface SegmentDao {
    @Query("SELECT * FROM segments ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<Segment>>

    @Query("SELECT * FROM segments")
    suspend fun all(): List<Segment>

    @Query("SELECT * FROM segments WHERE id = :id")
    fun observe(id: Long): Flow<Segment?>

    @Query("SELECT * FROM segments WHERE id = :id")
    suspend fun get(id: Long): Segment?

    @Insert
    suspend fun insert(segment: Segment): Long

    @Query("UPDATE segments SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM segments WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM segment_efforts WHERE segmentId = :segmentId")
    fun observeEfforts(segmentId: Long): Flow<List<SegmentEffort>>

    /** Every effort on the segments this session has efforts on, so its efforts can be ranked. */
    @Query("SELECT * FROM segment_efforts WHERE segmentId IN (SELECT segmentId FROM segment_efforts WHERE sessionId = :sessionId)")
    fun observeBoardsFor(sessionId: Long): Flow<List<SegmentEffort>>

    @Query("SELECT segmentId, COUNT(*) AS efforts, MIN(elapsedSec) AS bestSec FROM segment_efforts GROUP BY segmentId")
    fun observeSummaries(): Flow<List<SegmentSummary>>

    @Query("SELECT DISTINCT sessionId FROM track_point WHERE sessionId IS NOT NULL")
    fun observeTrackedSessionIds(): Flow<List<Long>>

    @Query("""
        SELECT track_point.sessionId AS sessionId, session.typeId AS typeId,
            MIN(track_point.lat) AS minLat, MAX(track_point.lat) AS maxLat,
            MIN(track_point.lon) AS minLon, MAX(track_point.lon) AS maxLon
        FROM track_point INNER JOIN session ON session.id = track_point.sessionId
        GROUP BY track_point.sessionId
    """)
    suspend fun trackedBoxes(): List<TrackedSessionBox>

    @Query("SELECT * FROM track_point WHERE sessionId = :sessionId ORDER BY id")
    suspend fun points(sessionId: Long): List<TrackPoint>

    @Insert
    suspend fun insertEfforts(efforts: List<SegmentEffort>)

    @Query("DELETE FROM segment_efforts WHERE segmentId = :segmentId")
    suspend fun clearSegment(segmentId: Long)

    @Query("DELETE FROM segment_efforts WHERE sessionId = :sessionId")
    suspend fun clearSession(sessionId: Long)

    /** Matching runs again from scratch, so the new efforts replace whatever was there. */
    @Transaction
    suspend fun replaceForSegment(segmentId: Long, efforts: List<SegmentEffort>) {
        clearSegment(segmentId)
        if (efforts.isNotEmpty()) insertEfforts(efforts)
    }

    @Transaction
    suspend fun replaceForSession(sessionId: Long, efforts: List<SegmentEffort>) {
        clearSession(sessionId)
        if (efforts.isNotEmpty()) insertEfforts(efforts)
    }
}

/** 6 -> 7: segments and their efforts. New tables only, nothing existing changes. */
val SegmentMigration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `segments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`typeId` TEXT NOT NULL, `distanceM` REAL NOT NULL, `elevationGainM` REAL, `elevationDeltaM` REAL, " +
                "`startLat` REAL NOT NULL, `startLon` REAL NOT NULL, `endLat` REAL NOT NULL, `endLon` REAL NOT NULL, " +
                "`minLat` REAL NOT NULL, `maxLat` REAL NOT NULL, `minLon` REAL NOT NULL, `maxLon` REAL NOT NULL, " +
                "`polylineJson` TEXT NOT NULL, `sourceSessionId` INTEGER, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `segment_efforts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`segmentId` INTEGER NOT NULL, `sessionId` INTEGER NOT NULL, `startAt` INTEGER NOT NULL, `elapsedSec` REAL NOT NULL, " +
                "FOREIGN KEY(`segmentId`) REFERENCES `segments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`sessionId`) REFERENCES `session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_segment_efforts_sessionId` ON `segment_efforts` (`sessionId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_segment_efforts_segmentId` ON `segment_efforts` (`segmentId`)")
    }
}
