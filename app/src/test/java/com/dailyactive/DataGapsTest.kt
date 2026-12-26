package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.FuelFillEntity
import com.dailyactive.data.Session
import com.dailyactive.data.SessionVehicle
import com.dailyactive.data.Vehicle
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.SessionMergeStep
import com.dailyactive.domain.canImportSleep
import com.dailyactive.domain.coachVoiceTag
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.mergeRows
import com.dailyactive.domain.planSessionMerge
import com.dailyactive.domain.spokenCoachLanguage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure logic behind the 1.1.0 data fixes: backup merging, background sleep and the coach's voice. */
class DataGapsTest {
    private val session = Session(id = 1, typeId = "run", startAt = 10, epochDay = 0, durationSec = 60, createdAt = 10, updatedAt = 20)

    @Test fun versionOneBackupsStillImportWithoutTheNewSections() {
        val v1 = """{"schemaVersion":1,"sessions":[],"activityTypes":[{"id":"run","name":"Run","icon":"run","color":1}],"settings":{}}"""
        val backup = decodeBackup(v1)
        assertEquals(1, backup.schemaVersion)
        assertFalse(backup.hasExtras)
        assertTrue(backup.vehicles.isEmpty() && backup.water.isEmpty() && backup.trails.isEmpty())
    }

    @Test fun garageSectionsRoundTripAndBrokenParentsAreRejected() {
        val bike = Vehicle(id = 7, name = "Bike", createdAt = 5)
        val backup = BackupData(
            sessions = listOf(session),
            activityTypes = listOf(ActivityType(id = "run", name = "Run", icon = "run", color = 1L)),
            settings = AppSettings(),
            vehicles = listOf(bike),
            fuelFills = listOf(FuelFillEntity(id = 3, vehicleId = 7, epochDay = 1, odometerM = 10.0, litres = 4.0, cost = 9.0)),
            sessionVehicles = listOf(SessionVehicle(1, 7)),
        )
        val decoded = decodeBackup(encodeBackup(backup))
        assertEquals(backup, decoded)
        assertTrue(decoded.hasExtras)
        assertThrows(IllegalArgumentException::class.java) {
            decodeBackup(encodeBackup(backup.copy(fuelFills = backup.fuelFills.map { it.copy(vehicleId = 99) })))
        }
    }

    @Test fun sessionMergeSaysWhereEveryBackedUpSessionLands() {
        val localOther = session.copy(id = 2, createdAt = 12)
        val collision = localOther.copy(createdAt = 22, notes = "From the other phone")
        val sameContent = session.copy(id = 9)
        val older = session.copy(updatedAt = 5)
        assertEquals(
            listOf(
                SessionMergeStep(1, null, 1),                       // the same session, not newer: kept
                SessionMergeStep(2, collision.copy(id = 0), null),  // an id clash: written with a new id
                SessionMergeStep(9, null, 1),                       // a copy of a local session: links go to it
            ),
            planSessionMerge(listOf(session, localOther), listOf(older, collision, sameContent)),
        )
    }

    @Test fun mergeRowsMatchesEqualRowsAndInsertsTheRestOnce() = runBlocking {
        data class Drink(val id: Long, val at: Long, val ml: Int)
        val inserted = mutableListOf<Drink>()
        val ids = mergeRows(
            local = listOf(Drink(1, 100, 250)),
            incoming = listOf(Drink(5, 100, 250), Drink(6, 200, 500), Drink(7, 200, 500)),
            id = { it.id }, identity = { it.at to it.ml },
        ) { inserted += it; 40L + inserted.size }
        assertEquals(mapOf(5L to 1L, 6L to 41L, 7L to 41L), ids)
        assertEquals(listOf(Drink(6, 200, 500)), inserted)
    }

    @Test fun backgroundSleepNeedsTheBackgroundPermissionToo() {
        assertTrue(canImportSleep(setOf("sleep"), "sleep", "bg", background = false))
        assertFalse(canImportSleep(setOf("sleep"), "sleep", "bg", background = true))
        assertTrue(canImportSleep(setOf("sleep", "bg"), "sleep", "bg", background = true))
        assertFalse(canImportSleep(setOf("bg"), "sleep", "bg", background = true))
    }

    @Test fun coachFollowsTheAppLanguageUnlessOneIsChosen() {
        assertEquals("fil", coachVoiceTag("", "fil", "en-US"))
        assertEquals("es", coachVoiceTag("", "", "es-MX"))
        assertEquals("en", coachVoiceTag("", "", "de-DE"))
        assertEquals("en", coachVoiceTag("en", "es", "es"))
        assertEquals("es", coachVoiceTag("es", "fil", "en"))
    }

    @Test fun coachFallsBackToEnglishRatherThanSilence() {
        assertEquals("fil", spokenCoachLanguage("fil", setOf("en", "fil")))
        assertEquals("en", spokenCoachLanguage("fil", setOf("en", "es")))
        assertNull(spokenCoachLanguage("es", setOf("")))
    }
}
