package com.dailyactive.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.Serializable

/** One kind of activity (hiking, jogging…). Built-ins are seeded by [ActivityTypeRepository.ensureBuiltIns]. */
@Entity(tableName = "activity_type")
@Serializable
data class ActivityType(
    @PrimaryKey val id: String,
    val name: String,
    /** Key into ui/components/ActivityIcons.kt. */
    val icon: String,
    val color: Long,
    val tracksDistance: Boolean = true,
    /** False for e.g. motorcycle rides: logged, but they don't make a day "active". */
    val countsAsActive: Boolean = true,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val sortOrder: Int = 0,
)

/** One logged session. Times are stored as epoch millis; [epochDay] is the local date it started on. */
@Entity(
    tableName = "session",
    indices = [Index("epochDay"), Index("typeId")],
)
@Serializable
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val typeId: String,
    val startAt: Long,
    val epochDay: Long,
    val durationSec: Int,
    val distanceM: Double? = null,
    val notes: String = "",
    /** Perceived effort 1–10, null when not rated. */
    val effort: Int? = null,
    /** Mood after the session 1–5, null when not rated. */
    val mood: Int? = null,
    /** Comma-separated, lowercase. */
    val tags: String = "",
    val place: String = "",
    val calories: Int? = null,
    val elevationGainM: Double? = null,
    /** "manual" or "gps". */
    val source: String = "manual",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "photo",
    foreignKeys = [ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class Photo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** Absolute path of the copy in filesDir/photos (see PhotoStore). */
    val path: String,
    val sortOrder: Int = 0,
)

data class SessionWithPhotos(
    @Embedded val session: Session,
    @Relation(parentColumn = "id", entityColumn = "sessionId") val photos: List<Photo>,
)
