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
    entities = [ActivityType::class, Session::class, Photo::class, Template::class, AchievementUnlock::class, JoinedChallenge::class, TypeWeeklyGoal::class, PlannedDay::class, GameMark::class, TrackPoint::class, WeightEntry::class, com.dailyactive.cloud.CloudRevision::class, SavedTrail::class, com.dailyactive.health.HealthLink::class, Vehicle::class, FuelFillEntity::class, ServiceItem::class, ServiceRecord::class, Gear::class, SessionVehicle::class, SessionGear::class, WaterEntry::class, SleepEntry::class, Segment::class, SegmentEffort::class, Pin::class, CustomChallenge::class],
    version = 9,
    exportSchema = true,
    // 4: health_link (Health Connect sync). New table only, so Room migrates 3 -> 4 automatically;
    // 1 -> 2 (cloud) and 2 -> 3 (trails) are the manual migrations added in build().
    autoMigrations = [androidx.room.AutoMigration(from = 3, to = 4)],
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
    abstract fun cloudLedger(): com.dailyactive.cloud.CloudLedger

    abstract fun trails(): TrailDao
    abstract fun healthLinks(): com.dailyactive.health.HealthLinkDao

    abstract fun garage(): GarageDao
    abstract fun water(): WaterDao
    abstract fun sleep(): SleepDao
    abstract fun sessionTrash(): SessionTrashDao
    abstract fun segments(): SegmentDao
    abstract fun pins(): PinDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "daily-active.db")
                .addMigrations(com.dailyactive.cloud.CloudMigration)
                .addMigrations(TrailMigration)
                .addMigrations(GarageMigration)
                .addMigrations(RecoveryMigration)
                .addMigrations(SegmentMigration)
                .addMigrations(PinMigration)
                .addMigrations(CustomChallengeMigration)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
