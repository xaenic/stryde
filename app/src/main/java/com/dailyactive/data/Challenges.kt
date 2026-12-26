package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** A preset challenge (domain/Challenges.kt) the user joined. Progress is always derived from history. */
@Entity(tableName = "joined_challenge")
data class JoinedChallenge(
    @PrimaryKey val id: String,
    val joinedAt: Long = System.currentTimeMillis(),
)

@Dao
interface ChallengeDao {
    @Query("SELECT * FROM joined_challenge")
    fun observeAll(): Flow<List<JoinedChallenge>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun join(challenge: JoinedChallenge)

    @Query("DELETE FROM joined_challenge WHERE id = :id")
    suspend fun leave(id: String)
}
