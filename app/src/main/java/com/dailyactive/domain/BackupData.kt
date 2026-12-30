package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.FuelFillEntity
import com.dailyactive.data.Gear
import com.dailyactive.data.SavedTrail
import com.dailyactive.data.ServiceItem
import com.dailyactive.data.ServiceRecord
import com.dailyactive.data.Session
import com.dailyactive.data.SessionGear
import com.dailyactive.data.SessionVehicle
import com.dailyactive.data.SleepEntry
import com.dailyactive.data.Vehicle
import com.dailyactive.data.WaterEntry
import java.time.LocalDate
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 2 added the garage, water, sleep and saved trails. Version 1 files (1.0.x) still import. */
const val BACKUP_SCHEMA = 2

@Serializable
data class BackupData(
    @Required val schemaVersion: Int = BACKUP_SCHEMA,
    val sessions: List<Session>,
    val activityTypes: List<ActivityType>,
    val settings: AppSettings,
    val vehicles: List<Vehicle> = emptyList(),
    val fuelFills: List<FuelFillEntity> = emptyList(),
    val serviceItems: List<ServiceItem> = emptyList(),
    val serviceRecords: List<ServiceRecord> = emptyList(),
    val gear: List<Gear> = emptyList(),
    val sessionVehicles: List<SessionVehicle> = emptyList(),
    val sessionGear: List<SessionGear> = emptyList(),
    val water: List<WaterEntry> = emptyList(),
    val sleep: List<SleepEntry> = emptyList(),
    val trails: List<SavedTrail> = emptyList(),
    /** Map pins of the sessions above. Added without a schema bump: older files simply have none. */
    val pins: List<com.dailyactive.data.Pin> = emptyList(),
    /**
     * Challenges the user set. Null in files from before they existed, so replacing from one of
     * those keeps the ones here. Rows this version can't read are skipped on import.
     */
    val customChallenges: List<com.dailyactive.data.CustomChallenge>? = null,
) {
    /**
     * A version 1 file has no garage or wellness sections, so they are absent rather than empty:
     * replacing from it must leave those tables alone.
     */
    val hasExtras get() = schemaVersion >= 2
}

enum class ImportMode { Merge, Replace }

private val backupJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

fun encodeBackup(backup: BackupData): String = backupJson.encodeToString(backup)

fun decodeBackup(json: String): BackupData =
    backupJson.decodeFromString<BackupData>(json.removePrefix("\uFEFF")).also { backup ->
        require(backup.schemaVersion in 1..BACKUP_SCHEMA) { "This backup version isn’t supported." }
        require(backup.activityTypes.distinctBy { it.id }.size == backup.activityTypes.size &&
            backup.activityTypes.all { it.id.isNotBlank() && it.name.isNotBlank() }) { "Invalid activity types." }
        require(backup.sessions.distinctBy { it.id }.size == backup.sessions.size) { "Duplicate session IDs." }
        require(backup.sessions.all {
            it.id in 1 until Long.MAX_VALUE && it.typeId.isNotBlank() && it.durationSec > 0 &&
                it.epochDay in LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay() &&
                (it.distanceM == null || it.distanceM.isFinite() && it.distanceM >= 0)
        }) { "Invalid session data." }
        require(backup.settings.dailyReminderMinute in 0..1439 && backup.settings.streakReminderMinute in 0..1439 &&
            backup.settings.weeklySummaryMinute in 0..1439 &&
            backup.settings.animationSpeed in 0f..1.5f && backup.settings.activeDayMinutes > 0 &&
            backup.settings.weeklyGoalDays in 1..7 && backup.settings.weeklyGoalMinutes > 0 &&
            backup.settings.yearGoalDays in 1..366 && backup.settings.yearGoalKm > 0 &&
            backup.settings.goalYear in LocalDate.MIN.year..LocalDate.MAX.year
        ) { "Invalid settings." }
        requireValidExtras(backup)
    }

private fun requireValidExtras(backup: BackupData) {
    fun <T> unique(rows: List<T>, id: (T) -> Long) = rows.map(id).let { ids -> ids.all { it > 0 } && ids.toSet().size == ids.size }
    require(unique(backup.vehicles) { it.id } && unique(backup.fuelFills) { it.id } && unique(backup.serviceItems) { it.id } &&
        unique(backup.serviceRecords) { it.id } && unique(backup.gear) { it.id } && unique(backup.water) { it.id } &&
        unique(backup.sleep) { it.id } && unique(backup.trails) { it.id }) { "Duplicate garage or wellness IDs." }
    val vehicles = backup.vehicles.mapTo(mutableSetOf()) { it.id }
    val items = backup.serviceItems.mapTo(mutableSetOf()) { it.id }
    require(backup.vehicles.all { it.name.isNotBlank() && it.odometerM.isFinite() && it.odometerM >= 0 } &&
        backup.gear.all { it.name.isNotBlank() } &&
        backup.fuelFills.all { it.vehicleId in vehicles && it.litres.isFinite() && it.litres >= 0 && it.odometerM.isFinite() } &&
        backup.serviceItems.all { it.vehicleId in vehicles } &&
        backup.serviceRecords.all { it.itemId in items }) { "Invalid garage data." }
    // A link to a session or vehicle that isn't in the file is dropped on import, not an error.
    require(backup.sessionVehicles.distinctBy { it.sessionId }.size == backup.sessionVehicles.size) { "Invalid garage links." }
    require(backup.water.all { it.ml > 0 } && backup.sleep.all { it.wakeAt > it.bedAt } &&
        backup.trails.all { it.name.isNotBlank() && it.distanceM.isFinite() }) { "Invalid wellness data." }
}

/** Preserve unrelated local sessions when two devices allocated the same numeric ID. */
fun sessionsToMerge(local: List<Session>, incoming: List<Session>): List<Session> =
    planSessionMerge(local, incoming).mapNotNull { it.write }.sortedBy { it.id == 0L }
