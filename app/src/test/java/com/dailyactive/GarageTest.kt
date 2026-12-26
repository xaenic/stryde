package com.dailyactive

import com.dailyactive.domain.DueState
import com.dailyactive.domain.FuelFill
import com.dailyactive.domain.GearUse
import com.dailyactive.domain.OdometerReading
import com.dailyactive.domain.Ride
import com.dailyactive.domain.ServiceInterval
import com.dailyactive.domain.VehicleKind
import com.dailyactive.domain.VehicleUse
import com.dailyactive.domain.defaultVehicle
import com.dailyactive.domain.estimateOdometer
import com.dailyactive.domain.fuelSummary
import com.dailyactive.domain.gearWear
import com.dailyactive.domain.monthlyFuelSpend
import com.dailyactive.domain.parseAmount
import com.dailyactive.domain.rideStats
import com.dailyactive.domain.serviceDue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class GarageTest {
    private val day0 = LocalDate.of(2027, 1, 10).toEpochDay()

    private fun fill(id: Long, day: Long, km: Double, litres: Double, cost: Double, full: Boolean = true) =
        FuelFill(id, day, km * 1000, litres, cost, full)

    @Test fun consumptionNeedsTwoFullTanks() {
        val summary = fuelSummary(listOf(fill(1, day0, 1000.0, 10.0, 600.0)))
        assertNull(summary.kmPerLitre)
        assertNull(summary.costPerKm)
        assertEquals(600.0, summary.totalCost, 0.0)
    }

    @Test fun fullToFullIncludesPartialTopUps() {
        val summary = fuelSummary(listOf(
            fill(1, day0, 1000.0, 9.0, 540.0),
            fill(2, day0 + 3, 1150.0, 4.0, 240.0, full = false),
            fill(3, day0 + 6, 1300.0, 6.0, 360.0),
        ))
        // 300 km on 10 L (the 4 L top-up plus the 6 L that filled it again).
        assertEquals(1, summary.segments.size)
        assertEquals(30.0, summary.kmPerLitre!!, 1e-9)
        assertEquals(3.333, summary.litresPer100Km!!, 1e-3)
        assertEquals(2.0, summary.costPerKm!!, 1e-9)
        assertEquals(19.0, summary.totalLitres, 1e-9)
    }

    @Test fun fillsAreOrderedByOdometerAndBadSpansSkipped() {
        val summary = fuelSummary(listOf(
            fill(3, day0 + 9, 1400.0, 5.0, 300.0),
            fill(1, day0, 1000.0, 9.0, 540.0),
            fill(2, day0 + 5, 1000.0, 3.0, 180.0), // same odometer: no distance, skipped
        ))
        assertEquals(1, summary.segments.size)
        assertEquals(400_000.0, summary.segments.single().distanceM, 1e-9)
        assertEquals(80.0, summary.kmPerLitre!!, 1e-9)
    }

    @Test fun monthlySpendFillsGapsWithZero() {
        val today = LocalDate.of(2027, 3, 15)
        val spend = monthlyFuelSpend(listOf(
            fill(1, LocalDate.of(2027, 1, 2).toEpochDay(), 1.0, 5.0, 300.0),
            fill(2, LocalDate.of(2027, 3, 1).toEpochDay(), 2.0, 5.0, 250.0),
            fill(3, LocalDate.of(2027, 3, 9).toEpochDay(), 3.0, 5.0, 50.0),
        ), today, months = 3)
        assertEquals(listOf(YearMonth.of(2027, 1) to 300.0, YearMonth.of(2027, 2) to 0.0, YearMonth.of(2027, 3) to 300.0), spend)
    }

    @Test fun odometerAddsRidesAfterTheLatestReading() {
        val readings = listOf(OdometerReading(day0, 5_000_000.0), OdometerReading(day0 + 5, 5_200_000.0))
        val rides = listOf(
            Ride(1, 1, day0 + 5, 30_000.0, 3600), // same day as the reading: already counted
            Ride(2, 1, day0 + 6, 40_000.0, 3600),
            Ride(3, 1, day0 + 7, 10_000.0, 1800),
        )
        assertEquals(5_250_000.0, estimateOdometer(readings, rides), 1e-9)
        assertEquals(80_000.0, estimateOdometer(emptyList(), rides), 1e-9)
    }

    @Test fun serviceByDistanceGoesSoonThenOverdue() {
        val interval = ServiceInterval(everyM = 4_000_000.0, everyMonths = null)
        val today = LocalDate.ofEpochDay(day0)
        assertEquals(DueState.Ok, serviceDue(interval, day0, 10_000_000.0, 12_000_000.0, today).state)
        val soon = serviceDue(interval, day0, 10_000_000.0, 13_700_000.0, today)
        assertEquals(DueState.DueSoon, soon.state)
        assertEquals(300_000.0, soon.remainingM!!, 1e-9)
        val over = serviceDue(interval, day0, 10_000_000.0, 14_100_000.0, today)
        assertEquals(DueState.Overdue, over.state)
        assertEquals(-100_000.0, over.remainingM!!, 1e-9)
    }

    @Test fun serviceByTimeUsesWhicheverComesFirst() {
        val interval = ServiceInterval(everyM = 4_000_000.0, everyMonths = 6)
        val last = LocalDate.of(2027, 1, 1)
        // Hardly ridden, but six months are nearly up.
        val soon = serviceDue(interval, last.toEpochDay(), 0.0, 100_000.0, LocalDate.of(2027, 6, 20))
        assertEquals(DueState.DueSoon, soon.state)
        assertEquals(LocalDate.of(2027, 7, 1), soon.dueDate)
        assertEquals(DueState.Overdue, serviceDue(interval, last.toEpochDay(), 0.0, 100_000.0, LocalDate.of(2027, 7, 1)).state)
        assertEquals(DueState.Ok, serviceDue(interval, last.toEpochDay(), 0.0, 100_000.0, LocalDate.of(2027, 3, 1)).state)
    }

    @Test fun serviceWithoutIntervalIsAlwaysOk() {
        val due = serviceDue(ServiceInterval(null, null), day0, 0.0, 99_000_000.0, LocalDate.ofEpochDay(day0 + 999))
        assertEquals(DueState.Ok, due.state)
        assertNull(due.remainingM)
        assertNull(due.dueDate)
    }

    @Test fun shoesRetireAt600Km() {
        val runs = List(55) { GearUse(10_000.0, 3000) }
        val soon = gearWear(runs, startM = 0.0, startSec = 0, retireAtM = 600_000.0, retireAtHours = null)
        assertEquals(DueState.DueSoon, soon.state)
        assertEquals(550_000.0, soon.meters, 1e-9)
        val retire = gearWear(runs, startM = 60_000.0, startSec = 0, retireAtM = 600_000.0, retireAtHours = null)
        assertEquals(DueState.Overdue, retire.state)
        assertEquals(55, retire.sessions)
    }

    @Test fun gearByHoursAndWithoutLimit() {
        val rides = List(10) { GearUse(0.0, 3600) }
        val helmet = gearWear(rides, 0.0, 0, retireAtM = null, retireAtHours = 10.0)
        assertEquals(DueState.Overdue, helmet.state)
        assertEquals(10.0, helmet.hours, 1e-9)
        val gloves = gearWear(rides, 0.0, 0, retireAtM = null, retireAtHours = null)
        assertNull(gloves.used)
        assertEquals(DueState.Ok, gloves.state)
    }

    @Test fun defaultVehicleIsLastUsedForThatType() {
        val garage = listOf(1L to VehicleKind.Motorcycle, 2L to VehicleKind.Motorcycle, 3L to VehicleKind.Bicycle)
        val history = listOf(VehicleUse(2, "motorcycle", 100), VehicleUse(1, "motorcycle", 50), VehicleUse(3, "cycling", 200))
        assertEquals(2L, defaultVehicle(history, "motorcycle", garage))
        assertEquals(3L, defaultVehicle(history, "cycling", garage))
        assertNull(defaultVehicle(history, "jogging", garage))
        // Last used vehicle was removed: fall back to the newest one that fits.
        assertEquals(1L, defaultVehicle(history, "motorcycle", garage.filter { it.first != 2L }))
        assertNull(defaultVehicle(emptyList(), "cycling", garage.take(2)))
    }

    @Test fun rideStatsPerVehicleAndMonth() {
        val today = LocalDate.of(2027, 2, 10)
        val rides = listOf(
            Ride(1, 1, LocalDate.of(2027, 1, 5).toEpochDay(), 50_000.0, 3600),
            Ride(2, 1, LocalDate.of(2027, 2, 5).toEpochDay(), 120_000.0, 7200),
            Ride(3, 2, LocalDate.of(2027, 2, 6).toEpochDay(), 20_000.0, 1200),
        )
        val stats = rideStats(rides, today, months = 2)
        assertEquals(170_000.0, stats.perVehicle.getValue(1).meters, 1e-9)
        assertEquals(2, stats.perVehicle.getValue(1).rides)
        assertEquals(2L, stats.longest!!.sessionId)
        assertEquals(listOf(YearMonth.of(2027, 1) to 1, YearMonth.of(2027, 2) to 2), stats.perMonth)
    }

    @Test fun amountsParseBothDecimalMarks() {
        assertEquals(4.5, parseAmount("4,5")!!, 0.0)
        assertEquals(4.5, parseAmount(" 4.5 ")!!, 0.0)
        assertNull(parseAmount(""))
        assertNull(parseAmount("-3"))
        assertNull(parseAmount("abc"))
    }
}

class GarageFormatTest {
    @Test fun economyAndOdometerRespectUnits() {
        assertEquals("30.0 km/L", com.dailyactive.domain.formatEconomy(30.0, miles = false))
        assertEquals("70.6 mpg", com.dailyactive.domain.formatEconomy(30.0, miles = true))
        assertEquals("3.3 L/100 km", com.dailyactive.domain.formatPer100(3.333))
        assertEquals("12,480 km", com.dailyactive.domain.formatOdometer(12_480_400.0, miles = false))
        assertEquals("10 mi", com.dailyactive.domain.formatOdometer(16_093.44, miles = true))
        assertEquals(1.609344, com.dailyactive.domain.costPerUnit(1.0, miles = true), 1e-9)
    }
}
