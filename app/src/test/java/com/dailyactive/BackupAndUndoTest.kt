package com.dailyactive

import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Backup
import com.dailyactive.data.FuelFillEntity
import com.dailyactive.data.Gear
import com.dailyactive.data.SavedTrail
import com.dailyactive.data.ServiceItem
import com.dailyactive.data.ServiceRecord
import com.dailyactive.data.Session
import com.dailyactive.data.SessionGear
import com.dailyactive.data.SessionVehicle
import com.dailyactive.data.SleepEntry
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.Vehicle
import com.dailyactive.data.WaterEntry
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.ImportMode
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.health.HealthLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupAndUndoTest {
    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    /** Robolectric doesn't run androidx.startup; saving a session refreshes widgets through WorkManager. */
    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    private fun ride(createdAt: Long, notes: String = "") = Session(
        typeId = "motorcycle", startAt = createdAt, epochDay = 0, durationSec = 3600, distanceM = 50_000.0,
        notes = notes, createdAt = createdAt, updatedAt = createdAt,
    )

    /** One of everything the backup now carries, linked to session [sessionId]. */
    private suspend fun seedGarageAndWellness(sessionId: Long) {
        val garage = graph.db.garage()
        val bike = garage.upsertVehicle(Vehicle(name = "Scrambler", createdAt = 1))
        garage.upsertFill(FuelFillEntity(vehicleId = bike, epochDay = 3, odometerM = 1000.0, litres = 9.0, cost = 500.0))
        val oil = garage.upsertServiceItem(ServiceItem(vehicleId = bike, kind = "oil", name = "Oil", baseDay = 0, baseOdometerM = 0.0))
        garage.insertServiceRecord(ServiceRecord(itemId = oil, epochDay = 4, odometerM = 2000.0, notes = "Synthetic"))
        val helmet = garage.upsertGear(Gear(name = "Helmet", kind = "helmet", createdAt = 2))
        garage.assign(sessionId, bike, setOf(helmet))
        graph.db.water().upsert(WaterEntry(at = 5_000, epochDay = 0, ml = 330))
        graph.db.sleep().upsert(SleepEntry(bedAt = 0, wakeAt = 8 * 3_600_000L, wakeDay = 0, quality = 4))
        graph.db.trails().insert(SavedTrail(name = "Ridge", typeId = "hiking", distanceM = 1200.0, elevationGainM = 80.0, routeJson = "[]"))
    }

    private fun BackupData.withoutRowIds() = listOf(
        vehicles.map { it.copy(id = 0) }, fuelFills.map { it.copy(id = 0, vehicleId = 0) },
        serviceItems.map { it.copy(id = 0, vehicleId = 0) }, serviceRecords.map { it.copy(id = 0, itemId = 0) },
        gear.map { it.copy(id = 0) }, water.map { it.copy(id = 0) }, sleep.map { it.copy(id = 0) }, trails.map { it.copy(id = 0) },
    )

    @Test fun replaceRestoresTheGarageAndWellnessExactly() = runBlocking {
        val backup = Backup(graph)
        val id = graph.db.sessions().upsert(ride(100, "Coast road"))
        seedGarageAndWellness(id)
        val file = decodeBackup(encodeBackup(backup.snapshot()))
        assertEquals(1, file.vehicles.size)
        assertEquals(listOf(SessionVehicle(id, file.vehicles.single().id)), file.sessionVehicles)

        // Wipe-and-replace on a phone that has drifted since the backup.
        graph.db.garage().deleteVehicle(file.vehicles.single().id)
        graph.db.water().upsert(WaterEntry(at = 9_000, epochDay = 0, ml = 100))
        backup.restoreData(file, ImportMode.Replace)

        val after = backup.snapshot()
        assertEquals(file.withoutRowIds(), after.withoutRowIds())
        val session = after.sessions.single { it.notes == "Coast road" }.id
        assertEquals(listOf(SessionVehicle(session, after.vehicles.single().id)), after.sessionVehicles)
        assertEquals(listOf(SessionGear(session, after.gear.single().id)), after.sessionGear)
        assertEquals(after.vehicles.single().id, after.fuelFills.single().vehicleId)
        assertEquals(after.serviceItems.single().id, after.serviceRecords.single().itemId)
    }

    @Test fun mergeRemapsLinksToTheImportedSessionAndSkipsDuplicates() = runBlocking {
        val backup = Backup(graph)
        val id = graph.db.sessions().upsert(ride(100, "From the old phone"))
        seedGarageAndWellness(id)
        val file = backup.snapshot()

        // A fresh phone where id [id] already belongs to an unrelated ride.
        graph.db.garage().vehicles().first().forEach { graph.db.garage().deleteVehicle(it.id) }
        graph.db.garage().gear().first().forEach { graph.db.garage().deleteGear(it.id) }
        graph.db.sessions().delete(id)
        val local = graph.db.sessions().upsert(ride(500, "Local ride").copy(id = id))
        backup.restoreData(file, ImportMode.Merge)
        backup.restoreData(file, ImportMode.Merge) // importing twice adds nothing

        val after = backup.snapshot()
        val imported = after.sessions.single { it.notes == "From the old phone" }.id
        assertTrue(imported != local)
        assertEquals(listOf(SessionVehicle(imported, after.vehicles.single().id)), after.sessionVehicles)
        assertEquals(listOf(SessionGear(imported, after.gear.single().id)), after.sessionGear)
        assertNull(graph.db.garage().vehicleFor(local))
        assertEquals(1, after.water.size)
        assertEquals(1, after.sleep.size)
        assertEquals(1, after.trails.size)
        assertEquals(1, after.fuelFills.size)
        assertEquals(1, after.serviceRecords.size)
    }

    @Test fun oldBackupReplaceKeepsTheGarage() = runBlocking {
        val backup = Backup(graph)
        val id = graph.db.sessions().upsert(ride(100))
        seedGarageAndWellness(id)
        val v1 = backup.snapshot().let { BackupData(1, it.sessions, it.activityTypes, it.settings) }
        backup.restoreData(decodeBackup(encodeBackup(v1)), ImportMode.Replace)
        val after = backup.snapshot()
        assertEquals(1, after.vehicles.size)
        assertEquals(1, after.water.size)
        // The ride came back as itself, so its garage links do too.
        assertEquals(listOf(id), after.sessionVehicles.map { it.sessionId })
        assertEquals(listOf(id), after.sessionGear.map { it.sessionId })
    }

    @Test fun undoBringsBackTheSessionWithItsIdTrackAndLinks() = runBlocking {
        val sessions = graph.sessions
        val id = sessions.save(ride(100, "Undo me"), listOf("/photos/a.jpg"))
        graph.db.tracks().insert(listOf(1.0, 2.0).map {
            TrackPoint(sessionId = id, lat = it, lon = it, altitude = null, accuracy = 5.0, time = it.toLong(),
                segmentMeters = 10.0, segmentSeconds = 1.0, smoothedAltitude = null)
        })
        seedGarageAndWellness(id)
        graph.db.healthLinks().put(HealthLink(recordId = "hc-1", sessionId = id, kind = "export", sourcePackage = "com.dailyactive", version = 1))
        val photos = sessions.get(id)!!.photos.map { it.path }
        val vehicle = graph.db.garage().vehicleFor(id)
        val gear = graph.db.garage().gearFor(id)

        val trashed = sessions.trash(id)!!
        assertNull(sessions.get(id))
        assertNull(graph.db.garage().vehicleFor(id))
        assertNull(graph.db.healthLinks().byRecord("hc-1")!!.sessionId)

        assertEquals(id, sessions.untrash(trashed))
        assertEquals("Undo me", sessions.get(id)!!.session.notes)
        assertEquals(photos, sessions.get(id)!!.photos.map { it.path })
        assertEquals(listOf(1.0, 2.0), graph.db.sessionTrash().points(id).map { it.lat })
        assertEquals(vehicle, graph.db.garage().vehicleFor(id))
        assertEquals(gear, graph.db.garage().gearFor(id))
        assertEquals(id, graph.db.healthLinks().byRecord("hc-1")!!.sessionId)
    }

    @Test fun undoSkipsGearDeletedInTheMeantime() = runBlocking {
        val id = graph.db.sessions().upsert(ride(100))
        seedGarageAndWellness(id)
        val trashed = graph.sessions.trash(id)!!
        graph.db.garage().gear().first().forEach { graph.db.garage().deleteGear(it.id) }
        graph.sessions.untrash(trashed)
        assertTrue(graph.db.garage().gearFor(id).isEmpty())
        assertEquals(trashed.vehicleId, graph.db.garage().vehicleFor(id))
    }
}
