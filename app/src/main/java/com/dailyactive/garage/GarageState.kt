package com.dailyactive.garage

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import com.dailyactive.data.FuelFillEntity
import com.dailyactive.data.GarageRepository
import com.dailyactive.data.Gear
import com.dailyactive.data.ServiceItem
import com.dailyactive.data.ServiceRecord
import com.dailyactive.data.Vehicle
import com.dailyactive.data.AssignedSession
import com.dailyactive.domain.DueState
import com.dailyactive.domain.FuelFill
import com.dailyactive.domain.FuelSummary
import com.dailyactive.domain.GearUse
import com.dailyactive.domain.GearWear
import com.dailyactive.domain.OdometerReading
import com.dailyactive.domain.Ride
import com.dailyactive.domain.RideStats
import com.dailyactive.domain.ServiceDue
import com.dailyactive.domain.ServiceInterval
import com.dailyactive.domain.VehicleKind
import com.dailyactive.domain.VehicleRideStats
import com.dailyactive.domain.estimateOdometer
import com.dailyactive.domain.fuelSummary
import com.dailyactive.domain.gearWear
import com.dailyactive.domain.rideStats
import com.dailyactive.domain.serviceDue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

data class ServiceView(val item: ServiceItem, val due: ServiceDue, val history: List<ServiceRecord>) {
    val last get() = history.firstOrNull()
}

data class VehicleView(
    val vehicle: Vehicle,
    val odometerM: Double,
    val fills: List<FuelFillEntity>,
    val fuel: FuelSummary,
    val services: List<ServiceView>,
    val rides: List<Ride>,
    val rideStats: VehicleRideStats?,
) {
    val kind get() = VehicleKind.of(vehicle.kind)
    val worst: DueState get() = services.maxOfOrNull { it.due.state } ?: DueState.Ok
}

data class GearView(val gear: Gear, val wear: GearWear)

/** Something due: shown on Home and sent as a notification once per [key]. */
data class GarageAlert(val key: String, val title: String, val body: String, val state: DueState, val vehicleId: Long?)

data class GarageSnapshot(
    val loaded: Boolean = false,
    val vehicles: List<VehicleView> = emptyList(),
    val gear: List<GearView> = emptyList(),
    val rides: RideStats = RideStats(emptyMap(), null, emptyList()),
) {
    val active get() = vehicles.filter { !it.vehicle.archived }
    val isEmpty get() = vehicles.isEmpty() && gear.isEmpty()

    val alerts: List<GarageAlert>
        get() = active.flatMap { v ->
            v.services.filter { it.due.state != DueState.Ok }.map { s ->
                val lastDay = s.last?.epochDay ?: s.item.baseDay
                GarageAlert(
                    key = "service:${s.item.id}:$lastDay:${s.due.state}",
                    title = "${s.item.name} ${if (s.due.state == DueState.Overdue) "overdue" else "due soon"}",
                    body = v.vehicle.name,
                    state = s.due.state,
                    vehicleId = v.vehicle.id,
                )
            }
        } + gear.filter { !it.gear.retired && it.wear.state != DueState.Ok }.map { g ->
            GarageAlert(
                key = "gear:${g.gear.id}:${g.wear.state}",
                title = if (g.wear.state == DueState.Overdue) appString(R.string.garage_time_to_retire, g.gear.name) else appString(R.string.garage_near_retirement, g.gear.name),
                body = appString(R.string.garage_gear),
                state = g.wear.state,
                vehicleId = null,
            )
        }.sortedByDescending { it.state }
}

fun garageSnapshot(
    vehicles: List<Vehicle>,
    fills: List<FuelFillEntity>,
    items: List<ServiceItem>,
    records: List<ServiceRecord>,
    gear: List<Gear>,
    vehicleSessions: List<AssignedSession>,
    gearSessions: List<AssignedSession>,
    today: LocalDate,
): GarageSnapshot {
    val ridesByVehicle = vehicleSessions.map { Ride(it.sessionId, it.ownerId, it.epochDay, it.distanceM ?: 0.0, it.durationSec) }
    val stats = rideStats(ridesByVehicle, today)
    val fillsBy = fills.groupBy { it.vehicleId }
    val itemsBy = items.groupBy { it.vehicleId }
    val recordsBy = records.groupBy { it.itemId }
    val ridesBy = ridesByVehicle.groupBy { it.vehicleId }
    val views = vehicles.map { v ->
        val vFills = fillsBy[v.id].orEmpty()
        val vItems = itemsBy[v.id].orEmpty()
        val readings = buildList {
            if (v.odometerM > 0) add(OdometerReading(v.odometerDay, v.odometerM))
            vFills.forEach { add(OdometerReading(it.epochDay, it.odometerM)) }
            vItems.flatMap { recordsBy[it.id].orEmpty() }.forEach { add(OdometerReading(it.epochDay, it.odometerM)) }
        }
        val rides = ridesBy[v.id].orEmpty()
        val odometer = estimateOdometer(readings, rides)
        val services = vItems.map { item ->
            val history = recordsBy[item.id].orEmpty().sortedWith(compareByDescending<ServiceRecord> { it.epochDay }.thenByDescending { it.odometerM })
            val last = history.firstOrNull()
            ServiceView(
                item,
                serviceDue(
                    ServiceInterval(item.intervalM, item.intervalMonths),
                    last?.epochDay ?: item.baseDay, last?.odometerM ?: item.baseOdometerM, odometer, today,
                ),
                history,
            )
        }.sortedByDescending { it.due.used }
        VehicleView(
            v, odometer, vFills,
            fuelSummary(vFills.map { FuelFill(it.id, it.epochDay, it.odometerM, it.litres, it.cost, it.fullTank) }),
            services, rides, stats.perVehicle[v.id],
        )
    }
    val usesBy = gearSessions.groupBy { it.ownerId }
    val gearViews = gear.map { g ->
        val uses = usesBy[g.id].orEmpty().map { GearUse(it.distanceM ?: 0.0, it.durationSec) }
        GearView(g, gearWear(uses, g.startM, g.startSec, g.retireAtM, g.retireAtHours))
    }
    return GarageSnapshot(true, views, gearViews, stats)
}

/** Everything in the garage, recomputed whenever any of it changes. */
fun GarageRepository.snapshot(today: () -> LocalDate = { LocalDate.now() }): Flow<GarageSnapshot> {
    val logs = combine(fills, serviceItems, serviceRecords) { f, i, r -> Triple(f, i, r) }
    val links = combine(vehicleSessions, gearSessions) { v, g -> v to g }
    return combine(vehicles, gear, logs, links) { v, g, (f, i, r), (vs, gs) ->
        garageSnapshot(v, f, i, r, g, vs, gs, today())
    }
}
