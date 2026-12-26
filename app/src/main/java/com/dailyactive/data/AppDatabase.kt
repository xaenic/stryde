package com.dailyactive.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/*
 * Version 1 shipped publicly in 1.0.0: people's activity history lives here. Every schema change
 * from now on must bump the version and add a Migration (or an AutoMigration) — upgrades never
 * drop data. Only a downgrade (installing an older APK) may wipe the database.
 */
@Database(
    entities = [ActivityType::class, Session::class, Photo::class, Template::class, AchievementUnlock::class, JoinedChallenge::class, TypeWeeklyGoal::class, PlannedDay::class, GameMark::class, TrackPoint::class, WeightEntry::class, com.dailyactive.health.HealthLink::class],
    version = 2,
    exportSchema = true,
    // 2: health_link (Health Connect sync). New table only, so Room can migrate automatically.
    autoMigrations = [androidx.room.AutoMigration(from = 1, to = 2)],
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
    abstract fun healthLinks(): com.dailyactive.health.HealthLinkDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "daily-active.db")
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
