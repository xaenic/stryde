package com.dailyactive.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.dailyactive.AppGraph
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.ImportMode
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.isValid
import com.dailyactive.domain.sameAs
import com.dailyactive.domain.mergeRows
import com.dailyactive.domain.planSessionMerge
import com.dailyactive.platform.refreshPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

class Backup(private val graph: AppGraph) {
    suspend fun export(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val snapshot = snapshot()
        val resolver = context.contentResolver
        checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(encodeBackup(snapshot)) }
    }

    internal suspend fun snapshot(): BackupData {
        val settings = graph.settings.settings.first()
        val db = graph.db
        return db.withTransaction {
            val garage = db.garage()
            BackupData(
                sessions = graph.sessions.all.first().map { it.session },
                activityTypes = graph.types.stored.first(),
                settings = settings,
                vehicles = garage.vehicles().first(),
                fuelFills = garage.fills().first(),
                serviceItems = garage.serviceItems().first(),
                serviceRecords = garage.serviceRecords().first(),
                gear = garage.gear().first(),
                sessionVehicles = garage.vehicleSessions().first().map { SessionVehicle(it.sessionId, it.ownerId) },
                sessionGear = garage.gearSessions().first().map { SessionGear(it.sessionId, it.ownerId) },
                water = db.water().observeAll().first(),
                sleep = db.sleep().observeAll().first(),
                trails = db.trails().observeAll().first(),
                pins = db.pins().all(),
                customChallenges = db.challenges().allCustom(),
            )
        }
    }

    suspend fun read(context: Context, uri: Uri): BackupData = withContext(Dispatchers.IO) {
        checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { decodeBackup(it.readText()) }
    }

    suspend fun restore(context: Context, backup: BackupData, mode: ImportMode) = withContext(Dispatchers.IO + NonCancellable) {
        val oldPhotos = restoreData(backup, mode)
        oldPhotos.distinct().forEach(graph.photos::delete)
        refreshPlatform(context)
    }

    /** Writes [backup] into the database. Returns photo files no row uses any more. */
    internal suspend fun restoreData(backup: BackupData, mode: ImportMode): List<String> {
        val replace = mode == ImportMode.Replace
        val previousSettings = if (replace) graph.settings.settings.first() else null
        var settingsWritten = false
        try {
            return graph.db.withTransaction {
                val existing = graph.sessions.all.first()
                val oldVehicles = graph.db.garage().vehicles().first()
                // A version 1 file keeps the garage, so its links must outlive the sessions' cascade.
                val keptLinks = if (replace && !backup.hasExtras) linksOf(existing.map { it.session }) else null
                if (replace) {
                    existing.forEach { graph.db.sessions().delete(it.session.id) }
                    graph.types.all.first().forEach { graph.types.delete(it) }
                    // An old (version 1) file has no garage or wellness: keep what's here.
                    if (backup.hasExtras) clearExtras()
                }
                val types = graph.db.activityTypes()
                types.insertIgnore(backup.activityTypes)
                graph.types.ensureBuiltIns()
                val sessionIds = if (replace) {
                    backup.sessions.forEach { graph.db.sessions().upsert(it) }
                    backup.sessions.associate { it.id to it.id }
                } else restoreSessions(existing.map { it.session }, backup.sessions)
                if (keptLinks != null) relink(keptLinks, backup.sessions) else restoreExtras(backup, sessionIds)
                restoreCustomChallenges(backup, replace)

                if (replace) {
                    graph.settings.update { backup.settings }
                    settingsWritten = true
                }
                val vehiclePhotos = graph.db.garage().vehicles().first().mapNotNullTo(mutableSetOf()) { it.photoPath }
                val unusedVehiclePhotos = oldVehicles.mapNotNull { it.photoPath }.filter { it !in vehiclePhotos }
                (if (replace) existing.flatMap { it.photos }.map { it.path } else emptyList()) + unusedVehiclePhotos
            }
        } catch (error: Exception) {
            if (settingsWritten && previousSettings != null) {
                try {
                    graph.settings.update { previousSettings }
                } catch (restoreError: Exception) {
                    error.addSuppressed(restoreError)
                }
            }
            throw error
        }
    }

    /** Backup session id → local id, for every session that is now in the database. */
    private suspend fun restoreSessions(local: List<Session>, incoming: List<Session>): Map<Long, Long> {
        val dao = graph.db.sessions()
        val ids = mutableMapOf<Long, Long>()
        // Rows that keep their id go first, so a new id can't take one of theirs.
        for (step in planSessionMerge(local, incoming).sortedBy { it.write?.id == 0L }) {
            val write = step.write
            val id = if (write == null) step.localId else dao.upsert(write).let { if (it == -1L) write.id else it }
            if (id != null) ids[step.backupId] = id
        }
        return ids
    }

    private class Links(val sessions: List<Session>, val vehicles: List<SessionVehicle>, val gear: List<SessionGear>)

    private suspend fun linksOf(sessions: List<Session>): Links {
        val garage = graph.db.garage()
        return Links(
            sessions,
            garage.vehicleSessions().first().map { SessionVehicle(it.sessionId, it.ownerId) },
            garage.gearSessions().first().map { SessionGear(it.sessionId, it.ownerId) },
        )
    }

    /** Re-links sessions that came back as themselves (same id, same creation time). */
    private suspend fun relink(links: Links, restored: List<Session>) {
        val before = links.sessions.associate { it.id to it.createdAt }
        val same = restored.filter { before[it.id] == it.createdAt }.mapTo(mutableSetOf()) { it.id }
        val garage = graph.db.garage()
        links.vehicles.filter { it.sessionId in same }.forEach { garage.linkVehicle(it) }
        garage.linkGear(links.gear.filter { it.sessionId in same })
    }

    private suspend fun clearExtras() {
        val db = graph.db
        val garage = db.garage()
        // Cascades take fuel, services and session links with them.
        garage.vehicles().first().forEach { garage.deleteVehicle(it.id) }
        garage.gear().first().forEach { garage.deleteGear(it.id) }
        db.water().observeAll().first().forEach { db.water().delete(it.id) }
        db.sleep().observeAll().first().forEach { db.sleep().delete(it.id) }
        db.trails().observeAll().first().forEach { db.trails().delete(it.id) }
    }

    private suspend fun restoreExtras(backup: BackupData, sessionIds: Map<Long, Long>) {
        val db = graph.db
        val garage = db.garage()
        val vehicleIds = mergeRows(garage.vehicles().first(), backup.vehicles, { it.id }, { it.createdAt to it.name }) {
            // A photo from another phone isn't in this one's files.
            garage.upsertVehicle(it.copy(id = 0, photoPath = it.photoPath?.takeIf { path -> File(path).isFile }))
        }
        val gearIds = mergeRows(garage.gear().first(), backup.gear, { it.id }, { it.createdAt to it.name }) {
            garage.upsertGear(it.copy(id = 0))
        }
        mergeRows(
            garage.fills().first(),
            backup.fuelFills.mapNotNull { fill -> vehicleIds[fill.vehicleId]?.let { fill.copy(vehicleId = it) } },
            { it.id }, { it.copy(id = 0) },
        ) { garage.upsertFill(it.copy(id = 0)) }
        val itemIds = mergeRows(
            garage.serviceItems().first(),
            backup.serviceItems.mapNotNull { item -> vehicleIds[item.vehicleId]?.let { item.copy(vehicleId = it) } },
            { it.id }, { Triple(it.vehicleId, it.kind, it.name) },
        ) { garage.upsertServiceItem(it.copy(id = 0)) }
        mergeRows(
            garage.serviceRecords().first(),
            backup.serviceRecords.mapNotNull { record -> itemIds[record.itemId]?.let { record.copy(itemId = it) } },
            { it.id }, { it.copy(id = 0) },
        ) { garage.insertServiceRecord(it.copy(id = 0)) }

        for (link in backup.sessionVehicles) {
            val session = sessionIds[link.sessionId] ?: continue
            val vehicle = vehicleIds[link.vehicleId] ?: continue
            // A ride already linked here keeps its local vehicle.
            if (garage.vehicleFor(session) == null) garage.linkVehicle(SessionVehicle(session, vehicle))
        }
        garage.linkGear(backup.sessionGear.mapNotNull { link ->
            val session = sessionIds[link.sessionId] ?: return@mapNotNull null
            gearIds[link.gearId]?.let { SessionGear(session, it) }
        }.distinct())

        mergeRows(db.water().observeAll().first(), backup.water, { it.id }, { it.at to it.ml }) {
            db.water().upsert(it.copy(id = 0))
        }
        mergeRows(db.sleep().observeAll().first(), backup.sleep, { it.id }, { it.externalId ?: (it.bedAt to it.wakeAt) }) {
            db.sleep().upsert(it.copy(id = 0))
        }
        mergeRows(db.trails().observeAll().first(), backup.trails, { it.id }, { it.name to it.routeJson }) {
            db.trails().insert(it.copy(id = 0))
            0L
        }
        restorePins(backup, sessionIds)
    }

    private suspend fun restoreCustomChallenges(backup: BackupData, replace: Boolean) {
        val incoming = backup.customChallenges ?: return
        val dao = graph.db.challenges()
        if (replace) dao.clearCustom()
        val known = dao.allCustom().toMutableList()
        for (row in incoming.filter { it.isValid() }) {
            if (known.any { it.sameAs(row) }) continue
            val fresh = row.copy(id = 0)
            dao.insertCustom(fresh)
            known += fresh
        }
    }

    /** Pins follow their session; one already there (same session, time and kind) isn't doubled. */
    private suspend fun restorePins(backup: BackupData, sessionIds: Map<Long, Long>) {
        val dao = graph.db.pins()
        val incoming = backup.pins.filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }.mapNotNull { pin -> pin.sessionId?.let(sessionIds::get)?.let { pin.copy(id = 0, sessionId = it) } }
        val known = incoming.mapTo(mutableSetOf()) { it.sessionId }.flatMap { dao.forSession(it!!) }
            .mapTo(mutableSetOf()) { Triple(it.sessionId, it.atMillis, it.kind) }
        dao.insertAll(incoming.filter { known.add(Triple(it.sessionId, it.atMillis, it.kind)) })
    }
}
