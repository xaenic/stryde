package com.dailyactive

import com.dailyactive.domain.EmergencyInfo
import com.dailyactive.domain.MAX_SAFETY_CONTACTS
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.SafetyContact
import com.dailyactive.domain.SafetyWords
import com.dailyactive.domain.addSafetyContact
import com.dailyactive.domain.checkInAlertAt
import com.dailyactive.domain.checkInDelay
import com.dailyactive.domain.decodeSafetyContacts
import com.dailyactive.domain.encodeSafetyContacts
import com.dailyactive.domain.formatCoordinate
import com.dailyactive.domain.minuteOfDay
import com.dailyactive.domain.normalizePhone
import com.dailyactive.domain.osmLink
import com.dailyactive.domain.safetyMessage
import com.dailyactive.domain.shouldCheckIn
import com.dailyactive.domain.smsRecipients
import com.dailyactive.domain.timeOfMinute
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyTest {
    private val zone = ZoneId.of("Asia/Manila")
    private fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private val day = LocalDate.of(2027, 3, 14)

    @Test fun coordinatesUseDotsAndFivePlacesInEveryLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("14.59951", formatCoordinate(14.599512))
            assertEquals("-0.12346", formatCoordinate(-0.123456))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun osmLinkDropsAMarkerAndCentresTheMap() {
        assertEquals(
            "https://www.openstreetmap.org/?mlat=14.59951&mlon=120.98422#map=16/14.59951/120.98422",
            osmLink(RouteCoordinate(14.599512, 120.984222)),
        )
    }

    @Test fun messageNamesTheActivityStartAndPosition() {
        val words = SafetyWords("I'm out for %1\$s with Stryde, started %2\$s.", "Last position: %1\$s", "No GPS fix yet.")
        assertEquals(
            "I'm out for jogging with Stryde, started 06:12. Last position: https://www.openstreetmap.org/?mlat=1.00000&mlon=2.00000#map=16/1.00000/2.00000",
            safetyMessage(words, "jogging", "06:12", RouteCoordinate(1.0, 2.0)),
        )
        assertEquals("I'm out for hiking with Stryde, started 05:00. No GPS fix yet.", safetyMessage(words, "hiking", "05:00", null))
    }

    @Test fun phonesKeepDigitsAndALeadingPlus() {
        assertEquals("+639171234567", normalizePhone(" +63 (917) 123-4567 "))
        assertEquals("09171234567", normalizePhone("0917.123.4567"))
        assertEquals("911", normalizePhone("911"))
        assertNull(normalizePhone("12"))
        assertNull(normalizePhone("call me"))
    }

    @Test fun contactsCapAtThreeAndSkipDuplicates() {
        var list = emptyList<SafetyContact>()
        list = addSafetyContact(list, SafetyContact("Mum", "+63 917 000 0001"))
        list = addSafetyContact(list, SafetyContact("Mum again", "+639170000001"))
        assertEquals(1, list.size)
        assertEquals("+639170000001", list[0].phone)
        list = addSafetyContact(list, SafetyContact("", "0917 000 0002"))
        assertEquals("09170000002", list[1].name)
        list = addSafetyContact(list, SafetyContact("C", "0917 000 0003"))
        list = addSafetyContact(list, SafetyContact("D", "0917 000 0004"))
        assertEquals(MAX_SAFETY_CONTACTS, list.size)
        assertEquals(list, addSafetyContact(list, SafetyContact("Bad", "x")))
    }

    @Test fun contactsRoundTripAndSurviveGarbage() {
        val contacts = listOf(SafetyContact("Ana", "+63917"), SafetyContact("Ben \"B\"", "555-0100"))
        assertEquals(contacts, decodeSafetyContacts(encodeSafetyContacts(contacts)))
        assertEquals(emptyList<SafetyContact>(), decodeSafetyContacts(null))
        assertEquals(emptyList<SafetyContact>(), decodeSafetyContacts("{not json"))
    }

    @Test fun smsRecipientsJoinNormalisedNumbers() {
        assertEquals("+63917;5550100", smsRecipients(listOf(SafetyContact("A", "+63 917"), SafetyContact("B", "555-0100"), SafetyContact("C", "555 0100"))))
        assertEquals("", smsRecipients(emptyList()))
    }

    @Test fun checkInIsFifteenMinutesAfterBackBySameDay() {
        assertEquals(at(day, 8, 15), checkInAlertAt(at(day, 6, 12), LocalTime.of(8, 0), zone))
    }

    @Test fun backByEarlierThanTheStartMeansTomorrow() {
        assertEquals(at(day.plusDays(1), 1, 15), checkInAlertAt(at(day, 22, 30), LocalTime.of(1, 0), zone))
    }

    @Test fun backByTheCurrentMinuteStaysToday() {
        val start = at(day, 6, 12) + 40_000
        assertEquals(at(day, 6, 27), checkInAlertAt(start, LocalTime.of(6, 12), zone))
    }

    @Test fun checkInOnlyWhileStillRecordingAndOnTime() {
        val alert = at(day, 8, 15)
        assertTrue(shouldCheckIn(alert, alert, recordingInProgress = true))
        assertTrue(shouldCheckIn(alert - 2_000, alert, recordingInProgress = true))
        assertFalse(shouldCheckIn(alert - 60_000, alert, recordingInProgress = true))
        assertFalse(shouldCheckIn(alert + 60_000, alert, recordingInProgress = false))
        assertFalse(shouldCheckIn(alert, 0, recordingInProgress = true))
        assertEquals(0, checkInDelay(alert + 1, alert))
        assertEquals(60_000, checkInDelay(alert - 60_000, alert))
    }

    @Test fun minuteOfDayRoundTrips() {
        assertEquals(18 * 60 + 30, minuteOfDay(LocalTime.of(18, 30)))
        assertEquals(LocalTime.of(18, 30), timeOfMinute(18 * 60 + 30))
        assertEquals(LocalTime.of(23, 59), timeOfMinute(-1))
    }

    @Test fun emergencyInfoIsEmptyUntilSomethingIsFilledIn() {
        assertTrue(EmergencyInfo().isEmpty)
        assertTrue(EmergencyInfo(name = "  ").isEmpty)
        assertFalse(EmergencyInfo(bloodType = "O+").isEmpty)
    }
}
