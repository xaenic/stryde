package com.dailyactive.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.max

/*
 * Garage logic: fuel consumption, maintenance due dates and gear wear. Pure Kotlin so it can be
 * unit-tested; distances are meters, durations seconds, days are epoch days (local dates).
 */

/** Activity types whose sessions can be assigned to a vehicle. Ids are stable (see BuiltInTypes). */
val VehicleActivityTypes = setOf("motorcycle", "cycling")

enum class VehicleKind(val id: String, val label: String) {
    Motorcycle("motorcycle", "Motorcycle"),
    Bicycle("bicycle", "Bicycle"),
    Car("car", "Car"),
    Other("other", "Other");

    /** Activity types this kind of vehicle is ridden in. */
    val activityTypes: Set<String>
        get() = when (this) {
            Motorcycle -> setOf("motorcycle")
            Bicycle -> setOf("cycling")
            Car, Other -> VehicleActivityTypes
        }

    /** Bicycles have no tank, so they get no fuel log. */
    val usesFuel get() = this != Bicycle

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: Other
    }
}

// ---- fuel -----------------------------------------------------------------------------------------

data class FuelFill(
    val id: Long,
    val epochDay: Long,
    val odometerM: Double,
    val litres: Double,
    /** Total paid for this fill-up, in the user's currency. */
    val cost: Double,
    val fullTank: Boolean,
)

/** The stretch between two full-tank fill-ups: the only span where consumption is exact. */
data class FuelSegment(
    val fromDay: Long,
    val toDay: Long,
    val distanceM: Double,
    val litres: Double,
    val cost: Double,
) {
    val kmPerLitre get() = distanceM / 1000.0 / litres
    val litresPer100Km get() = litres / (distanceM / 100_000.0)
}

data class FuelSummary(
    val segments: List<FuelSegment>,
    val totalLitres: Double,
    val totalCost: Double,
) {
    private val measuredM get() = segments.sumOf { it.distanceM }
    private val measuredL get() = segments.sumOf { it.litres }

    /** Distance-weighted average over every measured segment, or null before two full fills. */
    val kmPerLitre: Double? get() = if (measuredL > 0 && measuredM > 0) measuredM / 1000.0 / measuredL else null
    val litresPer100Km: Double? get() = if (measuredL > 0 && measuredM > 0) measuredL / (measuredM / 100_000.0) else null
    val costPerKm: Double? get() = if (measuredM > 0) segments.sumOf { it.cost } / (measuredM / 1000.0) else null
}

/**
 * Full-to-full method: the fuel burned between two full tanks is everything poured in after the
 * first one, partial top-ups included. Fills before the first full tank, readings that go
 * backwards and spans with no fuel are skipped rather than producing nonsense numbers.
 */
fun fuelSummary(fills: List<FuelFill>): FuelSummary {
    val ordered = fills.sortedWith(compareBy<FuelFill> { it.odometerM }.thenBy { it.epochDay }.thenBy { it.id })
    val segments = mutableListOf<FuelSegment>()
    var anchor: FuelFill? = null
    var litres = 0.0
    var cost = 0.0
    for (fill in ordered) {
        val start = anchor
        if (start != null) {
            litres += fill.litres
            cost += fill.cost
        }
        if (!fill.fullTank) continue
        if (start != null) {
            val distance = fill.odometerM - start.odometerM
            if (distance > 0 && litres > 0) segments += FuelSegment(start.epochDay, fill.epochDay, distance, litres, cost)
        }
        anchor = fill
        litres = 0.0
        cost = 0.0
    }
    return FuelSummary(segments, fills.sumOf { it.litres }, fills.sumOf { it.cost })
}

/** Money spent on fuel per calendar month, for the last [months] months ending at [today]'s month. */
fun monthlyFuelSpend(fills: List<FuelFill>, today: LocalDate, months: Int = 6): List<Pair<YearMonth, Double>> {
    val end = YearMonth.from(today)
    val byMonth = fills.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) }.mapValues { (_, v) -> v.sumOf { it.cost } }
    return (months - 1 downTo 0).map { back -> end.minusMonths(back.toLong()).let { it to (byMonth[it] ?: 0.0) } }
}

// ---- odometer --------------------------------------------------------------------------------------

data class OdometerReading(val epochDay: Long, val meters: Double)
data class Ride(val sessionId: Long, val vehicleId: Long, val epochDay: Long, val meters: Double, val durationSec: Int)

/**
 * The best guess at today's odometer: the latest reading (from the vehicle, a fill-up or a service),
 * plus rides logged on later days. Rides on the reading's own day are assumed to be included in it.
 */
fun estimateOdometer(readings: List<OdometerReading>, rides: List<Ride>): Double {
    val latest = readings.maxWithOrNull(compareBy<OdometerReading> { it.epochDay }.thenBy { it.meters }) ?: return rides.sumOf { it.meters }
    // A later reading can't be lower than an earlier one; trust the highest value on or before the latest day.
    val base = readings.maxOf { it.meters }
    return base + rides.filter { it.epochDay > latest.epochDay }.sumOf { it.meters }
}

// ---- maintenance -----------------------------------------------------------------------------------

enum class DueState { Ok, DueSoon, Overdue }

data class ServiceInterval(
    /** Every this many meters, or null when only time matters. */
    val everyM: Double?,
    /** Every this many months, or null when only distance matters. */
    val everyMonths: Int?,
)

data class ServiceDue(
    val state: DueState,
    /** Meters left until the next service (negative when overdue), or null without a distance interval. */
    val remainingM: Double?,
    /** The date the next service is due, or null without a time interval. */
    val dueDate: LocalDate?,
    /** How much of the interval is used, 0..1+ (the larger of distance and time). */
    val used: Double,
)

/** Within this share of an interval counts as due soon. */
const val DUE_SOON_FRACTION = 0.1

/** And always at least this close to the due date. */
const val DUE_SOON_DAYS = 14L

/**
 * Status of one service item. [lastDay]/[lastOdometerM] is when it was last done (or when tracking
 * started, for an item never serviced in the app). Whichever of distance and time runs out first
 * decides the state.
 */
fun serviceDue(interval: ServiceInterval, lastDay: Long, lastOdometerM: Double, odometerM: Double, today: LocalDate): ServiceDue {
    val everyM = interval.everyM?.takeIf { it > 0 }
    val everyMonths = interval.everyMonths?.takeIf { it > 0 }
    val remaining = everyM?.let { it - (odometerM - lastOdometerM) }
    val dueDate = everyMonths?.let { LocalDate.ofEpochDay(lastDay).plusMonths(it.toLong()) }

    val kmState = when {
        remaining == null -> DueState.Ok
        remaining <= 0 -> DueState.Overdue
        remaining <= everyM * DUE_SOON_FRACTION -> DueState.DueSoon
        else -> DueState.Ok
    }
    val dateState = when {
        dueDate == null -> DueState.Ok
        !today.isBefore(dueDate) -> DueState.Overdue
        else -> {
            val spanDays = ChronoUnit.DAYS.between(LocalDate.ofEpochDay(lastDay), dueDate)
            val leftDays = ChronoUnit.DAYS.between(today, dueDate)
            if (leftDays <= max(DUE_SOON_DAYS, (spanDays * DUE_SOON_FRACTION).toLong())) DueState.DueSoon else DueState.Ok
        }
    }
    val usedKm = if (remaining != null) (everyM - remaining) / everyM else 0.0
    val usedDate = if (dueDate != null) {
        val span = ChronoUnit.DAYS.between(LocalDate.ofEpochDay(lastDay), dueDate).coerceAtLeast(1)
        ChronoUnit.DAYS.between(LocalDate.ofEpochDay(lastDay), today).toDouble() / span
    } else 0.0
    return ServiceDue(maxOf(kmState, dateState), remaining, dueDate, max(usedKm, usedDate).coerceAtLeast(0.0))
}

/** Built-in service presets: a sensible interval for a motorcycle; a bicycle's chain is the exception. */
enum class ServicePreset(val id: String, val label: String, val everyKm: Int?, val everyMonths: Int?) {
    OilChange("oil", "Oil change", 4_000, 6),
    ChainLube("chain", "Chain lube", 500, null),
    Tyres("tyres", "Tyres", 15_000, 48),
    Brakes("brakes", "Brake pads", 10_000, 24),
    AirFilter("air-filter", "Air filter", 12_000, 24),
    Custom("custom", "Custom", null, null);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: Custom
    }
}

// ---- gear ------------------------------------------------------------------------------------------

enum class GearKind(val id: String, val label: String, val retireKm: Int?, val retireHours: Int?) {
    Shoes("shoes", "Shoes", 600, null),
    Helmet("helmet", "Helmet", null, null),
    Jacket("jacket", "Jacket", null, null),
    Gloves("gloves", "Gloves", null, null),
    Boots("boots", "Boots", null, null),
    Other("other", "Other", null, null);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: Other
    }
}

data class GearUse(val meters: Double, val durationSec: Int)

data class GearWear(
    val meters: Double,
    val seconds: Long,
    val sessions: Int,
    /** Share of the retirement limit used (the larger of distance and time), or null without a limit. */
    val used: Double?,
    val state: DueState,
) {
    val hours get() = seconds / 3600.0
}

/** Share at which gear starts showing "retire soon". */
const val GEAR_SOON_FRACTION = 0.9

/**
 * Wear of one piece of gear: what it had before it was added ([startM], [startSec]) plus every
 * assigned session. A limit of null or ≤ 0 means "no limit".
 */
fun gearWear(uses: List<GearUse>, startM: Double, startSec: Long, retireAtM: Double?, retireAtHours: Double?): GearWear {
    val meters = startM + uses.sumOf { it.meters }
    val seconds = startSec + uses.sumOf { it.durationSec.toLong() }
    val shares = listOfNotNull(
        retireAtM?.takeIf { it > 0 }?.let { meters / it },
        retireAtHours?.takeIf { it > 0 }?.let { seconds / 3600.0 / it },
    )
    val used = shares.maxOrNull()
    val state = when {
        used == null -> DueState.Ok
        used >= 1.0 -> DueState.Overdue
        used >= GEAR_SOON_FRACTION -> DueState.DueSoon
        else -> DueState.Ok
    }
    return GearWear(meters, seconds, uses.size, used, state)
}

// ---- defaults and ride stats -----------------------------------------------------------------------

/** A past assignment, for picking defaults. */
data class VehicleUse(val vehicleId: Long, val typeId: String, val startAt: Long)

/** The vehicle last ridden for [typeId], if it's still in the garage; else the newest one that fits. */
fun defaultVehicle(history: List<VehicleUse>, typeId: String, available: List<Pair<Long, VehicleKind>>): Long? {
    if (typeId !in VehicleActivityTypes) return null
    val fits = available.filter { typeId in it.second.activityTypes }.map { it.first }
    if (fits.isEmpty()) return null
    val ids = fits.toSet()
    return history.filter { it.typeId == typeId && it.vehicleId in ids }.maxByOrNull { it.startAt }?.vehicleId
        ?: fits.max()
}

data class VehicleRideStats(val vehicleId: Long, val rides: Int, val meters: Double, val seconds: Long, val longest: Ride?)

data class RideStats(
    val perVehicle: Map<Long, VehicleRideStats>,
    val longest: Ride?,
    /** Rides per month for the last N months, oldest first. */
    val perMonth: List<Pair<YearMonth, Int>>,
)

fun rideStats(rides: List<Ride>, today: LocalDate, months: Int = 12): RideStats {
    val perVehicle = rides.groupBy { it.vehicleId }.mapValues { (id, list) ->
        VehicleRideStats(id, list.size, list.sumOf { it.meters }, list.sumOf { it.durationSec.toLong() }, list.maxByOrNull { it.meters }?.takeIf { it.meters > 0 })
    }
    val end = YearMonth.from(today)
    val byMonth = rides.groupingBy { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) }.eachCount()
    val perMonth = (months - 1 downTo 0).map { back -> end.minusMonths(back.toLong()).let { it to (byMonth[it] ?: 0) } }
    return RideStats(perVehicle, rides.maxByOrNull { it.meters }?.takeIf { it.meters > 0 }, perMonth)
}

/** Parses a user-typed decimal ("4,5" or "4.5"); null when blank, invalid or negative. */
fun parseAmount(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }

// ---- display ---------------------------------------------------------------------------------------

private const val MPG_US_PER_KM_PER_L = 2.352145833

/** "32.4 km/L", or US "76.2 mpg" when the user reads miles. */
fun formatEconomy(kmPerLitre: Double, miles: Boolean): String =
    if (miles) String.format(java.util.Locale.getDefault(), "%.1f mpg", kmPerLitre * MPG_US_PER_KM_PER_L)
    else String.format(java.util.Locale.getDefault(), "%.1f km/L", kmPerLitre)

fun formatPer100(litresPer100Km: Double): String = String.format(java.util.Locale.getDefault(), "%.1f L/100 km", litresPer100Km)

/** A whole-number odometer, "12,480 km". */
fun formatOdometer(meters: Double, miles: Boolean): String =
    String.format(java.util.Locale.getDefault(), "%,d %s", fromMeters(meters, miles).toLong(), distanceUnit(miles))

/** Cost per km (or mi) from cost per km. */
fun costPerUnit(costPerKm: Double, miles: Boolean) = if (miles) costPerKm * 1.609344 else costPerKm
