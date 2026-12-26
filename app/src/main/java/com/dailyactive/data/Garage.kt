package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailyactive.domain.VehicleActivityTypes
import com.dailyactive.domain.VehicleKind
import com.dailyactive.domain.VehicleUse
import com.dailyactive.domain.defaultVehicle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/*
 * Garage: vehicles with fuel and service logs, plus gear (shoes, helmets…) that wears with use.
 * Sessions link to a vehicle and gear through their own tables, so the shipped session table is
 * untouched. Distances are meters, days are epoch days.
 */

@kotlinx.serialization.Serializable
@Entity(tableName = "vehicle")
data class Vehicle(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** [VehicleKind.id]. */
    val kind: String = VehicleKind.Motorcycle.id,
    val make: String = "",
    val model: String = "",
    val year: Int? = null,
    /** Copy in filesDir/photos (PhotoStore), or null. */
    val photoPath: String? = null,
    /** The odometer as typed by the user, on [odometerDay]. */
    val odometerM: Double = 0.0,
    val odometerDay: Long = 0,
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@kotlinx.serialization.Serializable
@Entity(
    tableName = "fuel_fill",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class FuelFillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val epochDay: Long,
    val odometerM: Double,
    val litres: Double,
    /** Total paid, in the user's currency. */
    val cost: Double,
    val fullTank: Boolean = true,
)

@kotlinx.serialization.Serializable
@Entity(
    tableName = "service_item",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class ServiceItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    /** [com.dailyactive.domain.ServicePreset.id]. */
    val kind: String,
    val name: String,
    val intervalM: Double? = null,
    val intervalMonths: Int? = null,
    /** When tracking started: the "last service" until one is logged. */
    val baseDay: Long,
    val baseOdometerM: Double,
)

@kotlinx.serialization.Serializable
@Entity(
    tableName = "service_record",
    foreignKeys = [ForeignKey(ServiceItem::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("itemId")],
)
data class ServiceRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val epochDay: Long,
    val odometerM: Double,
    val cost: Double? = null,
    val notes: String = "",
)

@kotlinx.serialization.Serializable
@Entity(tableName = "gear")
data class Gear(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** [com.dailyactive.domain.GearKind.id]. */
    val kind: String,
    /** Comma-separated activity type ids this gear is picked for by default. */
    val defaultTypes: String = "",
    val retireAtM: Double? = null,
    val retireAtHours: Double? = null,
    /** Use before it was added to Stryde. */
    val startM: Double = 0.0,
    val startSec: Long = 0,
    val retired: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val defaultTypeIds: Set<String> get() = defaultTypes.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

@kotlinx.serialization.Serializable
@Entity(
    tableName = "session_vehicle",
    foreignKeys = [
        ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("vehicleId")],
)
data class SessionVehicle(@PrimaryKey val sessionId: Long, val vehicleId: Long)

@kotlinx.serialization.Serializable
@Entity(
    tableName = "session_gear",
    primaryKeys = ["sessionId", "gearId"],
    foreignKeys = [
        ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Gear::class, ["id"], ["gearId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("gearId")],
)
data class SessionGear(val sessionId: Long, val gearId: Long)

/** A session as the garage sees it: enough to total distance and time. */
data class AssignedSession(
    val sessionId: Long,
    val ownerId: Long,
    val typeId: String,
    val startAt: Long,
    val epochDay: Long,
    val durationSec: Int,
    val distanceM: Double?,
)

@Dao
interface GarageDao {
    @Query("SELECT * FROM vehicle ORDER BY archived, createdAt")
    fun vehicles(): Flow<List<Vehicle>>

    @Query("SELECT * FROM vehicle WHERE id = :id")
    fun vehicle(id: Long): Flow<Vehicle?>

    @Upsert suspend fun upsertVehicle(vehicle: Vehicle): Long

    @Query("DELETE FROM vehicle WHERE id = :id")
    suspend fun deleteVehicle(id: Long)

    @Query("SELECT * FROM fuel_fill ORDER BY epochDay DESC, odometerM DESC")
    fun fills(): Flow<List<FuelFillEntity>>

    @Upsert suspend fun upsertFill(fill: FuelFillEntity): Long

    @Query("DELETE FROM fuel_fill WHERE id = :id")
    suspend fun deleteFill(id: Long)

    @Query("SELECT * FROM service_item ORDER BY id")
    fun serviceItems(): Flow<List<ServiceItem>>

    @Upsert suspend fun upsertServiceItem(item: ServiceItem): Long

    @Query("DELETE FROM service_item WHERE id = :id")
    suspend fun deleteServiceItem(id: Long)

    @Query("SELECT * FROM service_record ORDER BY epochDay DESC, odometerM DESC, id DESC")
    fun serviceRecords(): Flow<List<ServiceRecord>>

    @Insert suspend fun insertServiceRecord(record: ServiceRecord): Long

    @Query("DELETE FROM service_record WHERE id = :id")
    suspend fun deleteServiceRecord(id: Long)

    @Query("SELECT * FROM gear ORDER BY retired, createdAt")
    fun gear(): Flow<List<Gear>>

    @Upsert suspend fun upsertGear(gear: Gear): Long

    @Query("DELETE FROM gear WHERE id = :id")
    suspend fun deleteGear(id: Long)

    @Query("""
        SELECT session.id AS sessionId, session_vehicle.vehicleId AS ownerId, session.typeId, session.startAt,
            session.epochDay, session.durationSec, session.distanceM
        FROM session_vehicle INNER JOIN session ON session.id = session_vehicle.sessionId
        ORDER BY session.startAt DESC
    """)
    fun vehicleSessions(): Flow<List<AssignedSession>>

    @Query("""
        SELECT session.id AS sessionId, session_gear.gearId AS ownerId, session.typeId, session.startAt,
            session.epochDay, session.durationSec, session.distanceM
        FROM session_gear INNER JOIN session ON session.id = session_gear.sessionId
        ORDER BY session.startAt DESC
    """)
    fun gearSessions(): Flow<List<AssignedSession>>

    @Query("SELECT vehicleId FROM session_vehicle WHERE sessionId = :sessionId")
    suspend fun vehicleFor(sessionId: Long): Long?

    @Query("SELECT gearId FROM session_gear WHERE sessionId = :sessionId")
    suspend fun gearFor(sessionId: Long): List<Long>

    @Query("SELECT COUNT(*) FROM session_vehicle WHERE sessionId = :sessionId")
    suspend fun vehicleLinks(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM session_gear WHERE sessionId = :sessionId")
    suspend fun gearLinks(sessionId: Long): Int

    @Upsert suspend fun linkVehicle(link: SessionVehicle)

    @Query("DELETE FROM session_vehicle WHERE sessionId = :sessionId")
    suspend fun unlinkVehicle(sessionId: Long)

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun linkGear(links: List<SessionGear>)

    @Query("DELETE FROM session_gear WHERE sessionId = :sessionId")
    suspend fun unlinkGear(sessionId: Long)

    @Transaction
    suspend fun assign(sessionId: Long, vehicleId: Long?, gearIds: Set<Long>) {
        unlinkVehicle(sessionId)
        if (vehicleId != null) linkVehicle(SessionVehicle(sessionId, vehicleId))
        unlinkGear(sessionId)
        linkGear(gearIds.map { SessionGear(sessionId, it) })
    }
}

/** The vehicle and gear chosen on the log or track screen, before the session is saved. */
data class GaragePick(
    /** The form's session id when it opened (0 for a new session). */
    val sessionId: Long,
    val typeId: String?,
    val vehicleId: Long?,
    val gearIds: Set<Long>,
    /** The user changed the pick: don't overwrite it with defaults when the type changes. */
    val touched: Boolean = false,
)

class GarageRepository(private val db: AppDatabase) {
    private val dao get() = db.garage()

    val vehicles: Flow<List<Vehicle>> get() = dao.vehicles()
    val fills get() = dao.fills()
    val serviceItems get() = dao.serviceItems()
    val serviceRecords get() = dao.serviceRecords()
    val gear get() = dao.gear()
    val vehicleSessions get() = dao.vehicleSessions()
    val gearSessions get() = dao.gearSessions()
    fun vehicle(id: Long) = dao.vehicle(id)

    suspend fun saveVehicle(vehicle: Vehicle): Long = dao.upsertVehicle(vehicle).let { if (it == -1L) vehicle.id else it }
    suspend fun deleteVehicle(id: Long) = dao.deleteVehicle(id)
    suspend fun saveFill(fill: FuelFillEntity) = dao.upsertFill(fill)
    suspend fun deleteFill(id: Long) = dao.deleteFill(id)
    suspend fun saveServiceItem(item: ServiceItem) = dao.upsertServiceItem(item)
    suspend fun deleteServiceItem(id: Long) = dao.deleteServiceItem(id)
    suspend fun logService(record: ServiceRecord) = dao.insertServiceRecord(record)
    suspend fun deleteServiceRecord(id: Long) = dao.deleteServiceRecord(id)
    suspend fun saveGear(gear: Gear) = dao.upsertGear(gear)
    suspend fun deleteGear(id: Long) = dao.deleteGear(id)

    // ---- picks for the log and track screens ----

    private val draft = MutableStateFlow<GaragePick?>(null)
    val pick = draft.asStateFlow()

    /** What the track screen chose; applied to the GPS session it produces. */
    private val trackChoice = MutableStateFlow<GaragePick?>(null)
    val trackPick = trackChoice.asStateFlow()

    /** Defaults for a new [typeId] session: the vehicle last ridden for it and its default gear. */
    suspend fun defaults(sessionId: Long, typeId: String?): GaragePick {
        if (typeId == null) return GaragePick(sessionId, null, null, emptySet())
        val vehicles = dao.vehicles().first().filter { !it.archived }
        val history = dao.vehicleSessions().first().map { VehicleUse(it.ownerId, it.typeId, it.startAt) }
        val vehicle = defaultVehicle(history, typeId, vehicles.map { it.id to VehicleKind.of(it.kind) })
        val gear = dao.gear().first().filter { !it.retired && typeId in it.defaultTypeIds }.map { it.id }.toSet()
        return GaragePick(sessionId, typeId, vehicle, gear)
    }

    /**
     * Called when the log form shows or its type changes. An existing session shows what it's
     * linked to; a new one gets defaults; a GPS session just recorded gets the track screen's pick
     * (saved straight away, since the user may leave without pressing Save).
     */
    suspend fun prepare(sessionId: Long, typeId: String?, freshGps: Boolean) {
        val current = draft.value
        if (current != null && current.sessionId == sessionId && current.typeId == typeId) return
        if (current != null && current.sessionId == sessionId && current.touched) {
            draft.value = current.copy(typeId = typeId, vehicleId = current.vehicleId.takeIf { typeId in VehicleActivityTypes })
            return
        }
        if (sessionId != 0L) {
            val linked = dao.vehicleLinks(sessionId) > 0 || dao.gearLinks(sessionId) > 0
            if (linked || !freshGps) {
                draft.value = GaragePick(sessionId, typeId, dao.vehicleFor(sessionId), dao.gearFor(sessionId).toSet())
                return
            }
            val chosen = trackChoice.value?.takeIf { it.typeId == typeId }?.copy(sessionId = sessionId) ?: defaults(sessionId, typeId)
            trackChoice.value = null
            dao.assign(sessionId, chosen.vehicleId.takeIf { typeId in VehicleActivityTypes }, chosen.gearIds)
            draft.value = chosen
            return
        }
        draft.value = defaults(0, typeId)
    }

    fun choose(vehicleId: Long?, gearIds: Set<Long>) {
        draft.value = draft.value?.copy(vehicleId = vehicleId, gearIds = gearIds, touched = true)
    }

    suspend fun prepareTrack(typeId: String?) {
        val current = trackChoice.value
        if (current != null && current.typeId == typeId) return
        trackChoice.value = if (current != null && current.touched) {
            current.copy(typeId = typeId, vehicleId = current.vehicleId.takeIf { typeId in VehicleActivityTypes })
        } else defaults(0, typeId)
    }

    fun chooseTrack(vehicleId: Long?, gearIds: Set<Long>) {
        trackChoice.value = trackChoice.value?.copy(vehicleId = vehicleId, gearIds = gearIds, touched = true)
    }

    /** Saves the log form's pick for the session it just saved as [savedId]. */
    suspend fun commit(formSessionId: Long, savedId: Long, typeId: String) {
        val chosen = draft.value?.takeIf { it.sessionId == formSessionId } ?: return
        db.withTransaction {
            val vehicle = chosen.vehicleId?.takeIf { typeId in VehicleActivityTypes }
            dao.assign(savedId, vehicle, chosen.gearIds)
        }
        draft.value = null
    }

    fun discard(formSessionId: Long) {
        if (draft.value?.sessionId == formSessionId) draft.value = null
    }
}

/** Adds the garage tables (version 4 → 5). */
val GarageMigration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        GarageSql.forEach(db::execSQL)
    }
}

/** The garage tables, exactly as Room generates them (schemas/…/5.json). */
internal val GarageSql = listOf(
    "CREATE TABLE IF NOT EXISTS `vehicle` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `make` TEXT NOT NULL, `model` TEXT NOT NULL, `year` INTEGER, `photoPath` TEXT, `odometerM` REAL NOT NULL, `odometerDay` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `fuel_fill` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `vehicleId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `odometerM` REAL NOT NULL, `litres` REAL NOT NULL, `cost` REAL NOT NULL, `fullTank` INTEGER NOT NULL, FOREIGN KEY(`vehicleId`) REFERENCES `vehicle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_fuel_fill_vehicleId` ON `fuel_fill` (`vehicleId`)",
    "CREATE TABLE IF NOT EXISTS `service_item` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `vehicleId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `name` TEXT NOT NULL, `intervalM` REAL, `intervalMonths` INTEGER, `baseDay` INTEGER NOT NULL, `baseOdometerM` REAL NOT NULL, FOREIGN KEY(`vehicleId`) REFERENCES `vehicle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_service_item_vehicleId` ON `service_item` (`vehicleId`)",
    "CREATE TABLE IF NOT EXISTS `service_record` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `odometerM` REAL NOT NULL, `cost` REAL, `notes` TEXT NOT NULL, FOREIGN KEY(`itemId`) REFERENCES `service_item`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_service_record_itemId` ON `service_record` (`itemId`)",
    "CREATE TABLE IF NOT EXISTS `gear` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `defaultTypes` TEXT NOT NULL, `retireAtM` REAL, `retireAtHours` REAL, `startM` REAL NOT NULL, `startSec` INTEGER NOT NULL, `retired` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `session_vehicle` (`sessionId` INTEGER NOT NULL, `vehicleId` INTEGER NOT NULL, PRIMARY KEY(`sessionId`), FOREIGN KEY(`sessionId`) REFERENCES `session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`vehicleId`) REFERENCES `vehicle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_session_vehicle_vehicleId` ON `session_vehicle` (`vehicleId`)",
    "CREATE TABLE IF NOT EXISTS `session_gear` (`sessionId` INTEGER NOT NULL, `gearId` INTEGER NOT NULL, PRIMARY KEY(`sessionId`, `gearId`), FOREIGN KEY(`sessionId`) REFERENCES `session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`gearId`) REFERENCES `gear`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_session_gear_gearId` ON `session_gear` (`gearId`)",
)
