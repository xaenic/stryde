package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Everything that goes when a session is deleted, so Undo can bring it back whole: cascades drop
 * its track, photos and garage links, and Health Connect links lose their session id.
 */
data class DeletedSession(
    val item: SessionWithPhotos,
    val points: List<TrackPoint> = emptyList(),
    val vehicleId: Long? = null,
    val gearIds: List<Long> = emptyList(),
    /** health_link rows that pointed at the session. */
    val healthLinkIds: List<Long> = emptyList(),
    /** Map pins dropped during it. */
    val pins: List<Pin> = emptyList(),
)

@Dao
interface SessionTrashDao {
    @Query("SELECT * FROM track_point WHERE sessionId = :sessionId ORDER BY id")
    suspend fun points(sessionId: Long): List<TrackPoint>

    @Query("SELECT id FROM health_link WHERE sessionId = :sessionId")
    suspend fun healthLinks(sessionId: Long): List<Long>

    /** Returns -1 when the id is taken. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: Session): Long

    @Insert
    suspend fun insertPoints(points: List<TrackPoint>)

    @Insert
    suspend fun insertPhotos(photos: List<Photo>)

    @Query("SELECT id FROM vehicle WHERE id = :id")
    suspend fun vehicleExists(id: Long): Long?

    @Query("SELECT id FROM gear WHERE id IN (:ids)")
    suspend fun existingGear(ids: List<Long>): List<Long>

    /**
     * Only links still waiting for a session: a sync in between may have deleted an export's record
     * and its link, and then the restored session must be exported again.
     */
    @Query("UPDATE health_link SET sessionId = :sessionId WHERE id IN (:ids) AND sessionId IS NULL")
    suspend fun relinkHealth(ids: List<Long>, sessionId: Long)
}
