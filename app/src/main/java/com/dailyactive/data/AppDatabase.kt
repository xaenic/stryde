package com.dailyactive.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/*
 * Before the first release the schema stays at version 1 and destructive migration is allowed:
 * add entities and columns freely. After 1.0, bump the version and write a Migration instead.
 */
@Database(
    entities = [ActivityType::class, Session::class, Photo::class, Template::class, AchievementUnlock::class, JoinedChallenge::class, TypeWeeklyGoal::class, PlannedDay::class, GameMark::class, TrackPoint::class, WeightEntry::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun activityTypes(): ActivityTypeDao
    abstract fun sessions(): SessionDao
    abstract fun photos(): PhotoDao
    abstract fun templates(): TemplateDao
    abstract fun achievements(): AchievementDao
    abstract fun challenges(): ChallengeDao
    abstract fun goals(): GoalsDao
    abstract fun tracks(): TrackDao
    abstract fun weights(): WeightDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "daily-active.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
