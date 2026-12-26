package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** "Jog 3× per week": sessions of [typeId] wanted each Monday–Sunday week. */
@Entity(tableName = "type_weekly_goal")
data class TypeWeeklyGoal(
    @PrimaryKey val typeId: String,
    val perWeek: Int,
)

/** A day of the repeating weekly plan. [dayOfWeek] is ISO (1 = Monday); [typeId] null means any activity. */
@Entity(tableName = "planned_day")
data class PlannedDay(
    @PrimaryKey val dayOfWeek: Int,
    val typeId: String? = null,
)

/** Small persistent markers for the gamification engine, e.g. the last week whose goal was celebrated. */
@Entity(tableName = "game_mark")
data class GameMark(
    @PrimaryKey val key: String,
    val value: Long,
)

@Dao
interface GoalsDao {
    @Query("SELECT * FROM type_weekly_goal")
    fun observeTypeGoals(): Flow<List<TypeWeeklyGoal>>

    @Upsert
    suspend fun upsertTypeGoal(goal: TypeWeeklyGoal)

    @Query("DELETE FROM type_weekly_goal WHERE typeId = :typeId")
    suspend fun deleteTypeGoal(typeId: String)

    @Query("SELECT * FROM planned_day ORDER BY dayOfWeek")
    fun observePlan(): Flow<List<PlannedDay>>

    @Upsert
    suspend fun upsertPlannedDay(day: PlannedDay)

    @Query("DELETE FROM planned_day WHERE dayOfWeek = :dayOfWeek")
    suspend fun deletePlannedDay(dayOfWeek: Int)

    @Query("SELECT value FROM game_mark WHERE `key` = :key")
    suspend fun mark(key: String): Long?

    @Upsert
    suspend fun setMark(mark: GameMark)
}
