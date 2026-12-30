package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** A preset challenge (domain/Challenges.kt) the user joined. Progress is always derived from history. */
@Entity(tableName = "joined_challenge")
data class JoinedChallenge(
    @PrimaryKey val id: String,
    val joinedAt: Long = System.currentTimeMillis(),
)

/**
 * A challenge the user set for themselves (domain/CustomChallenges.kt). It's always "joined";
 * progress comes from history like the presets'. [metric] is a ChallengeMetric name, so never
 * rename those; [target] is in the metric's unit (km for distance).
 */
@Serializable
@Entity(tableName = "custom_challenge")
data class CustomChallenge(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val metric: String,
    val target: Double,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val typeId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** 8 -> 9 adds custom challenges. A new table only; nothing already stored changes. */
val CustomChallengeMigration = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `custom_challenge` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, `metric` TEXT NOT NULL, `target` REAL NOT NULL, `startEpochDay` INTEGER NOT NULL, " +
                "`endEpochDay` INTEGER NOT NULL, `typeId` TEXT, `createdAt` INTEGER NOT NULL)",
        )
    }
}

@Dao
interface ChallengeDao {
    @Query("SELECT * FROM joined_challenge")
    fun observeAll(): Flow<List<JoinedChallenge>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun join(challenge: JoinedChallenge)

    @Query("DELETE FROM joined_challenge WHERE id = :id")
    suspend fun leave(id: String)

    @Query("SELECT * FROM custom_challenge ORDER BY createdAt DESC, id DESC")
    fun observeCustom(): Flow<List<CustomChallenge>>

    @Query("SELECT * FROM custom_challenge")
    suspend fun allCustom(): List<CustomChallenge>

    @Insert
    suspend fun insertCustom(challenge: CustomChallenge): Long

    @Query("DELETE FROM custom_challenge WHERE id = :id")
    suspend fun deleteCustom(id: Long)

    @Query("DELETE FROM custom_challenge")
    suspend fun clearCustom()
}
