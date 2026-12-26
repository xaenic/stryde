package com.dailyactive.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.dailyactive.domain.HydrationDefaults
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId

/** One drink. [epochDay] is the local date of [at], derived by [HydrationRepository.add]. */
@kotlinx.serialization.Serializable
@Entity(tableName = "water_entry", indices = [Index("epochDay")])
data class WaterEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val epochDay: Long,
    val ml: Int,
)

@Dao
interface WaterDao {
    @Query("SELECT * FROM water_entry ORDER BY at")
    fun observeAll(): Flow<List<WaterEntry>>

    @Query("SELECT COALESCE(SUM(ml), 0) FROM water_entry WHERE epochDay = :day")
    suspend fun totalOn(day: Long): Int

    @Upsert
    suspend fun upsert(entry: WaterEntry): Long

    @Query("DELETE FROM water_entry WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * Hydration preferences. They live in their own DataStore so they never touch [AppSettings]; every
 * key falls back to a safe default for people upgrading from an older version.
 */
data class HydrationSettings(
    /** 0 = use the weight-based default. */
    val goalOverrideMl: Int = 0,
    val activeExtraMl: Int = HydrationDefaults.ACTIVE_EXTRA_ML,
    val glassMl: Int = HydrationDefaults.GLASS_ML,
    val bottleMl: Int = HydrationDefaults.BOTTLE_ML,
    val remindersEnabled: Boolean = false,
    val startMinute: Int = HydrationDefaults.WAKE_START_MINUTE,
    val endMinute: Int = HydrationDefaults.WAKE_END_MINUTE,
    val intervalMinutes: Int = HydrationDefaults.REMINDER_INTERVAL_MINUTES,
)

private val Context.hydrationStore by preferencesDataStore("hydration")

class HydrationRepository(private val context: Context, private val db: AppDatabase) {
    private object K {
        val goal = intPreferencesKey("goal_override_ml")
        val extra = intPreferencesKey("active_extra_ml")
        val glass = intPreferencesKey("glass_ml")
        val bottle = intPreferencesKey("bottle_ml")
        val reminders = booleanPreferencesKey("reminders_enabled")
        val start = intPreferencesKey("start_minute")
        val end = intPreferencesKey("end_minute")
        val interval = intPreferencesKey("interval_minutes")
    }

    /** Oldest first. */
    val all: Flow<List<WaterEntry>> = db.water().observeAll()

    val settings: Flow<HydrationSettings> = context.hydrationStore.data.map { p ->
        val d = HydrationSettings()
        HydrationSettings(
            goalOverrideMl = p[K.goal] ?: d.goalOverrideMl,
            activeExtraMl = p[K.extra] ?: d.activeExtraMl,
            glassMl = p[K.glass] ?: d.glassMl,
            bottleMl = p[K.bottle] ?: d.bottleMl,
            remindersEnabled = p[K.reminders] ?: d.remindersEnabled,
            startMinute = p[K.start] ?: d.startMinute,
            endMinute = p[K.end] ?: d.endMinute,
            intervalMinutes = p[K.interval] ?: d.intervalMinutes,
        )
    }

    suspend fun update(transform: (HydrationSettings) -> HydrationSettings) {
        context.hydrationStore.edit { p ->
            val current = HydrationSettings(
                goalOverrideMl = p[K.goal] ?: 0,
                activeExtraMl = p[K.extra] ?: HydrationDefaults.ACTIVE_EXTRA_ML,
                glassMl = p[K.glass] ?: HydrationDefaults.GLASS_ML,
                bottleMl = p[K.bottle] ?: HydrationDefaults.BOTTLE_ML,
                remindersEnabled = p[K.reminders] ?: false,
                startMinute = p[K.start] ?: HydrationDefaults.WAKE_START_MINUTE,
                endMinute = p[K.end] ?: HydrationDefaults.WAKE_END_MINUTE,
                intervalMinutes = p[K.interval] ?: HydrationDefaults.REMINDER_INTERVAL_MINUTES,
            )
            val s = transform(current)
            p[K.goal] = s.goalOverrideMl
            p[K.extra] = s.activeExtraMl
            p[K.glass] = s.glassMl
            p[K.bottle] = s.bottleMl
            p[K.reminders] = s.remindersEnabled
            p[K.start] = s.startMinute
            p[K.end] = s.endMinute
            p[K.interval] = s.intervalMinutes
        }
    }

    suspend fun add(ml: Int, at: Long = System.currentTimeMillis()): Long {
        val day = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        return db.water().upsert(WaterEntry(at = at, epochDay = day, ml = ml.coerceIn(1, 5_000)))
    }

    suspend fun totalOn(epochDay: Long): Int = db.water().totalOn(epochDay)
    suspend fun restore(entry: WaterEntry) = db.water().upsert(entry)
    suspend fun delete(id: Long) = db.water().delete(id)
}
