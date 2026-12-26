package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** When a badge (domain/Achievements.kt) was first earned. Rows are never removed: badges stay earned. */
@Entity(tableName = "achievement_unlock")
data class AchievementUnlock(
    @PrimaryKey val id: String,
    val unlockedAt: Long,
)

@Dao
interface AchievementDao {
    @Query("SELECT * FROM achievement_unlock")
    fun observeAll(): Flow<List<AchievementUnlock>>

    @Query("SELECT * FROM achievement_unlock")
    suspend fun getAll(): List<AchievementUnlock>

    /** Returns -1 when the badge was already unlocked. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(unlock: AchievementUnlock): Long
}
