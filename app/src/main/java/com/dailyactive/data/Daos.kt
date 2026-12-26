package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityTypeDao {
    @Query("SELECT * FROM activity_type ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<ActivityType>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(types: List<ActivityType>)

    @Upsert
    suspend fun upsert(type: ActivityType)

    @Delete
    suspend fun delete(type: ActivityType)
}

@Dao
interface SessionDao {
    @Transaction
    @Query("SELECT * FROM session ORDER BY startAt DESC")
    fun observeAll(): Flow<List<SessionWithPhotos>>

    @Transaction
    @Query("SELECT * FROM session WHERE epochDay BETWEEN :fromDay AND :toDay ORDER BY startAt DESC")
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<SessionWithPhotos>>

    @Transaction
    @Query("SELECT * FROM session WHERE id = :id")
    fun observe(id: Long): Flow<SessionWithPhotos?>

    @Transaction
    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun get(id: Long): SessionWithPhotos?

    @Upsert
    suspend fun upsert(session: Session): Long

    @Query("DELETE FROM session WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PhotoDao {
    @Insert
    suspend fun insert(photos: List<Photo>)

    @Query("DELETE FROM photo WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: Long)
}
