package com.dailyactive

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.FuelFillEntity
import com.dailyactive.data.Gear
import com.dailyactive.data.GarageRepository
import com.dailyactive.data.ServiceItem
import com.dailyactive.data.ServiceRecord
import com.dailyactive.data.Session
import com.dailyactive.data.SessionRepository
import com.dailyactive.data.PhotoStore
import com.dailyactive.data.Vehicle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class GarageMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** 4 → 5 (the previous update) and 1 → 5 (people still on 1.0.0) both keep history. */
    @Test fun version4UpgradesKeepingHistoryAndGarageWorks() = runBlocking {
        upgradeFrom(4)
    }

    @Test fun version1UpgradesThroughEveryMigration() = runBlocking {
        upgradeFrom(1)
    }

    private suspend fun upgradeFrom(version: Int) {
        context.deleteDatabase("daily-active.db")
        seedVersion(context, version)
        val db = AppDatabase.build(context)
        try {
            assertEquals("Preserved ride", db.sessions().observe(1).first()!!.session.notes)
            if (version >= 3) assertEquals("Ridge", db.trails().observeAll().first().single().name)

            val garage = GarageRepository(db)
            val bike = garage.saveVehicle(Vehicle(name = "Scrambler", make = "Ducati", model = "Icon", year = 2022, odometerM = 1_000_000.0))
            garage.saveFill(FuelFillEntity(vehicleId = bike, epochDay = 10, odometerM = 1_000_000.0, litres = 10.0, cost = 600.0))
            val oil = garage.saveServiceItem(ServiceItem(vehicleId = bike, kind = "oil", name = "Oil change", intervalM = 4_000_000.0, baseDay = 0, baseOdometerM = 0.0))
            garage.logService(ServiceRecord(itemId = oil, epochDay = 10, odometerM = 1_000_000.0))
            val helmet = garage.saveGear(Gear(name = "Helmet", kind = "helmet", defaultTypes = "motorcycle"))

            // The old ride gets defaults only when the user commits them from the log form.
            garage.prepare(0, "motorcycle", freshGps = false)
            assertEquals(bike, garage.pick.value!!.vehicleId)
            assertEquals(setOf(helmet), garage.pick.value!!.gearIds)
            garage.commit(0, 1, "motorcycle")
            assertEquals(1L, garage.vehicleSessions.first().single().sessionId)
            assertEquals(1L, garage.gearSessions.first().single().sessionId)

            // Removing the vehicle drops its logs and links, never the session.
            garage.deleteVehicle(bike)
            assertTrue(garage.fills.first().isEmpty())
            assertTrue(garage.serviceRecords.first().isEmpty())
            assertTrue(garage.vehicleSessions.first().isEmpty())
            assertNotNull(db.sessions().observe(1).first())
        } finally {
            db.close()
        }
    }

    @Test fun picksFollowTypeChangesAndTrackChoiceAppliesToGpsSession() = runBlocking {
        context.deleteDatabase("daily-active.db")
        val db = AppDatabase.build(context)
        try {
            val garage = GarageRepository(db)
            val sessions = SessionRepository(db, PhotoStore(context))
            val moto = garage.saveVehicle(Vehicle(name = "Moto"))
            val bicycle = garage.saveVehicle(Vehicle(name = "Gravel", kind = "bicycle"))
            val shoes = garage.saveGear(Gear(name = "Trail shoes", kind = "shoes", defaultTypes = "jogging,hiking", retireAtM = 600_000.0))

            garage.prepare(0, "jogging", freshGps = false)
            assertNull(garage.pick.value!!.vehicleId)
            assertEquals(setOf(shoes), garage.pick.value!!.gearIds)
            garage.prepare(0, "cycling", freshGps = false)
            assertEquals(bicycle, garage.pick.value!!.vehicleId)
            assertTrue(garage.pick.value!!.gearIds.isEmpty())

            // A user's choice survives a type change, minus a vehicle the new type can't use.
            garage.choose(bicycle, setOf(shoes))
            garage.prepare(0, "hiking", freshGps = false)
            assertNull(garage.pick.value!!.vehicleId)
            assertEquals(setOf(shoes), garage.pick.value!!.gearIds)
            garage.discard(0)

            garage.prepareTrack("motorcycle")
            garage.chooseTrack(moto, emptySet())
            val id = sessions.save(Session(typeId = "motorcycle", startAt = 0, epochDay = 0, durationSec = 600, distanceM = 9000.0, source = "gps"), emptyList())
            garage.prepare(id, "motorcycle", freshGps = true)
            assertEquals(moto, garage.vehicleSessions.first().single().ownerId)
            assertNull(garage.trackPick.value)

            // Editing a session keeps its links rather than re-applying defaults.
            garage.discard(id)
            garage.prepare(id, "motorcycle", freshGps = true)
            assertEquals(moto, garage.pick.value!!.vehicleId)
        } finally {
            db.close()
        }
    }

    private fun seedVersion(context: Context, version: Int) {
        val relative = "schemas/com.dailyactive.data.AppDatabase/$version.json"
        val file = listOf(File(relative), File("app/$relative")).first { it.isFile }
        val schema = Json.parseToJsonElement(file.readText()).jsonObject.getValue("database").jsonObject
        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                schema.getValue("entities").jsonArray.forEach { item ->
                    val entity = item.jsonObject
                    val table = entity.getValue("tableName").jsonPrimitive.content
                    db.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                    entity["indices"]?.jsonArray?.forEach { index ->
                        db.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                    }
                }
                schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
                db.execSQL("""INSERT INTO session (id, typeId, startAt, epochDay, durationSec, distanceM,
                    notes, effort, mood, tags, place, calories, elevationGainM, source, createdAt, updatedAt) VALUES
                    (1, 'motorcycle', 0, 0, 3600, 80000, 'Preserved ride', NULL, NULL, '', '', NULL, NULL, 'manual', 0, 0)""")
                if (version >= 3) db.execSQL("INSERT INTO saved_trail (name, typeId, distanceM, elevationGainM, routeJson) VALUES ('Ridge', 'hiking', 100, NULL, '[]')")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("daily-active.db").callback(callback).build(),
        ).use { it.writableDatabase }
    }
}
