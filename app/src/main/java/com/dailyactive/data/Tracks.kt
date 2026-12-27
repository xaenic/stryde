package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.dailyactive.domain.GeoLeg
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "track_point",
    foreignKeys = [ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class TrackPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    // The service stages one recording at a time, then attaches its points when it saves the session.
    val sessionId: Long? = null,
    val lat: Double,
    val lon: Double,
    val altitude: Double?,
    val accuracy: Double,
    val time: Long,
    val segmentMeters: Double,
    val segmentSeconds: Double,
    val smoothedAltitude: Double?,
) {
    val leg get() = GeoLeg(segmentMeters, segmentSeconds)
}

@Dao
interface TrackDao {
    @Insert
    suspend fun insert(points: List<TrackPoint>)

    @Query("SELECT * FROM track_point WHERE sessionId = :sessionId ORDER BY id")
    fun observe(sessionId: Long): Flow<List<TrackPoint>>

    @Query("SELECT * FROM track_point WHERE sessionId IS NULL ORDER BY id")
    fun observeStaged(): Flow<List<TrackPoint>>

    @Query("UPDATE track_point SET sessionId = :sessionId WHERE sessionId IS NULL")
    suspend fun attachStaged(sessionId: Long)

    @Query("DELETE FROM track_point WHERE sessionId IS NULL")
    suspend fun clearStaged()

    @Query("SELECT DISTINCT sessionId FROM track_point WHERE sessionId IS NOT NULL")
    suspend fun sessionIdsWithPoints(): List<Long>
}
