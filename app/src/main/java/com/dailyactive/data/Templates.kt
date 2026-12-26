package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A favourite session shape for one-tap logging: everything except the date and the ratings. */
@Entity(tableName = "template")
data class Template(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val typeId: String,
    val durationSec: Int,
    val distanceM: Double? = null,
    val place: String = "",
    /** Comma-separated, lowercase, like Session.tags. */
    val tags: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface TemplateDao {
    @Query("SELECT * FROM template ORDER BY createdAt")
    fun observeAll(): Flow<List<Template>>

    @Query("SELECT * FROM template WHERE id = :id")
    suspend fun get(id: Long): Template?

    @Upsert
    suspend fun upsert(template: Template): Long

    @Query("DELETE FROM template WHERE id = :id")
    suspend fun delete(id: Long)
}

class TemplateRepository(private val db: AppDatabase) {
    val all: Flow<List<Template>> = db.templates().observeAll()

    suspend fun get(id: Long) = db.templates().get(id)
    suspend fun save(template: Template): Long = db.templates().upsert(template).let { if (it == -1L) template.id else it }
    suspend fun rename(template: Template, name: String) = db.templates().upsert(template.copy(name = name.trim()))
    suspend fun delete(id: Long) = db.templates().delete(id)

    /** The template for [session], named after its type and place ("Hiking · Mt. Pulag"). */
    fun from(session: Session, typeName: String) = Template(
        name = listOf(typeName, session.place).filter { it.isNotBlank() }.joinToString(" · "),
        typeId = session.typeId,
        durationSec = session.durationSec,
        distanceM = session.distanceM,
        place = session.place,
        tags = session.tags,
    )
}
