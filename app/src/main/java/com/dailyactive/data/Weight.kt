package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

/** One weigh-in. Stored in kilograms; [epochDay] is the local date of [at], derived by [WeightRepository.add]. */
@Entity(tableName = "weight_entry", indices = [Index("epochDay")])
data class WeightEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val epochDay: Long,
    val kg: Double,
)

@Dao
interface WeightDao {
    @Query("SELECT * FROM weight_entry ORDER BY at")
    fun observeAll(): Flow<List<WeightEntry>>

    @Upsert
    suspend fun upsert(entry: WeightEntry): Long

    @Query("DELETE FROM weight_entry WHERE id = :id")
    suspend fun delete(id: Long)
}

class WeightRepository(private val db: AppDatabase) {
    /** Oldest first. */
    val all: Flow<List<WeightEntry>> = db.weights().observeAll()

    suspend fun add(kg: Double, at: Long = System.currentTimeMillis()): Long {
        val day = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        return db.weights().upsert(WeightEntry(at = at, epochDay = day, kg = kg))
    }

    suspend fun restore(entry: WeightEntry) = db.weights().upsert(entry)
    suspend fun delete(id: Long) = db.weights().delete(id)
}
