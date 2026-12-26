package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import java.time.LocalDate
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val BACKUP_SCHEMA = 1

@Serializable
data class BackupData(
    @Required val schemaVersion: Int = BACKUP_SCHEMA,
    val sessions: List<Session>,
    val activityTypes: List<ActivityType>,
    val settings: AppSettings,
)

enum class ImportMode { Merge, Replace }

private val backupJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

fun encodeBackup(backup: BackupData): String = backupJson.encodeToString(backup)

fun decodeBackup(json: String): BackupData =
    backupJson.decodeFromString<BackupData>(json.removePrefix("\uFEFF")).also { backup ->
        require(backup.schemaVersion == BACKUP_SCHEMA) { "This backup version isn’t supported." }
        require(backup.activityTypes.distinctBy { it.id }.size == backup.activityTypes.size &&
            backup.activityTypes.all { it.id.isNotBlank() && it.name.isNotBlank() }) { "Invalid activity types." }
        require(backup.sessions.distinctBy { it.id }.size == backup.sessions.size) { "Duplicate session IDs." }
        require(backup.sessions.all {
            it.id in 1 until Long.MAX_VALUE && it.typeId.isNotBlank() && it.durationSec > 0 &&
                it.epochDay in LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay() &&
                (it.distanceM == null || it.distanceM.isFinite() && it.distanceM >= 0)
        }) { "Invalid session data." }
        require(backup.settings.dailyReminderMinute in 0..1439 && backup.settings.streakReminderMinute in 0..1439 &&
            backup.settings.animationSpeed in 0f..1.5f && backup.settings.activeDayMinutes > 0 &&
            backup.settings.weeklyGoalDays in 1..7 && backup.settings.weeklyGoalMinutes > 0 &&
            backup.settings.yearGoalDays in 1..366 && backup.settings.yearGoalKm > 0 &&
            backup.settings.goalYear in LocalDate.MIN.year..LocalDate.MAX.year
        ) { "Invalid settings." }
    }

/** Preserve unrelated local sessions when two devices allocated the same numeric ID. */
fun sessionsToMerge(local: List<Session>, incoming: List<Session>): List<Session> {
    val byId = local.associateBy { it.id }
    val content = local.mapTo(mutableSetOf()) { it.copy(id = 0, updatedAt = 0) }
    return incoming.mapNotNull { session ->
        val existing = byId[session.id]
        when {
            existing == null && content.add(session.copy(id = 0, updatedAt = 0)) -> session
            existing == null -> null
            existing.createdAt == session.createdAt -> session.takeIf { it.updatedAt > existing.updatedAt }
            content.add(session.copy(id = 0, updatedAt = 0)) -> session.copy(id = 0)
            else -> null
        }
    }.sortedBy { it.id == 0L }
}
