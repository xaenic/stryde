package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.DayPart
import com.dailyactive.domain.TitleNoun
import com.dailyactive.domain.TitleSubject
import com.dailyactive.domain.activityTitle
import com.dailyactive.domain.dayPart
import com.dailyactive.domain.render
import com.dailyactive.domain.titleSubject
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityTitleTest {
    private val zone = ZoneId.of("Asia/Manila")
    private fun at(hour: Int, minute: Int = 0) = LocalDate.of(2027, 3, 1).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val english = mapOf(
        DayPart.Morning to "Morning %1\$s", DayPart.Lunch to "Lunch %1\$s", DayPart.Afternoon to "Afternoon %1\$s",
        DayPart.Evening to "Evening %1\$s", DayPart.Night to "Night %1\$s",
    )
    private val spanish = mapOf(
        DayPart.Morning to "%1\$s por la mañana", DayPart.Lunch to "%1\$s al mediodía", DayPart.Afternoon to "%1\$s por la tarde",
        DayPart.Evening to "%1\$s al atardecer", DayPart.Night to "%1\$s por la noche",
    )
    private fun title(hour: Int, type: ActivityType?, templates: Map<DayPart, String> = english, localized: String? = null) =
        activityTitle(at(hour), type, zone, localized).render({ templates.getValue(it) }, { it.name })

    @Test fun partsOfDayFollowTheHourBoundaries() {
        val expected = mapOf(
            0 to DayPart.Night, 4 to DayPart.Night, 5 to DayPart.Morning, 10 to DayPart.Morning,
            11 to DayPart.Lunch, 13 to DayPart.Lunch, 14 to DayPart.Afternoon, 16 to DayPart.Afternoon,
            17 to DayPart.Evening, 20 to DayPart.Evening, 21 to DayPart.Night, 23 to DayPart.Night,
        )
        expected.forEach { (hour, part) -> assertEquals("hour $hour", part, dayPart(hour)) }
    }

    @Test fun builtInTypesUseTheirShortNoun() {
        assertEquals("Morning Run", title(7, BuiltInTypes.jogging))
        assertEquals("Lunch Walk", title(12, BuiltInTypes.walking))
        assertEquals("Evening Ride", title(18, BuiltInTypes.cycling))
        assertEquals("Evening Ride", title(19, BuiltInTypes.motorcycle))
        assertEquals("Night Hike", title(22, BuiltInTypes.hiking))
        assertEquals("Afternoon Workout", title(15, BuiltInTypes.gym))
        assertEquals("Morning Swim", title(6, BuiltInTypes.swimming))
    }

    @Test fun customAndRenamedTypesKeepTheirName() {
        val yoga = ActivityType("yoga-1", "Yoga", icon = "bolt", color = 0)
        assertEquals("Morning Yoga", title(8, yoga))
        assertEquals(TitleSubject.Named("Trail running"), titleSubject(BuiltInTypes.jogging.copy(name = "Trail running")))
        // A custom type that happens to reuse a built-in id stays as named.
        assertEquals("Morning Jogging", title(8, BuiltInTypes.jogging.copy(builtIn = false)))
    }

    @Test fun translatedBuiltInNamesStillCountAsUnrenamed() {
        val translated = BuiltInTypes.walking.copy(name = "Paglalakad")
        assertEquals(TitleSubject.Noun(TitleNoun.Walk), titleSubject(translated, localizedDefault = "Paglalakad"))
        assertEquals(TitleSubject.Named("Paglalakad"), titleSubject(translated, localizedDefault = null))
    }

    @Test fun missingTypeIsAnActivity() {
        assertEquals("Night Activity", title(2, null))
        assertEquals(TitleSubject.Noun(TitleNoun.Activity), titleSubject(BuiltInTypes.jogging.copy(name = " ")))
    }

    @Test fun templatesPutTheNounWhereTheLanguageWantsIt() {
        assertEquals("Run por la mañana", title(7, BuiltInTypes.jogging, spanish))
        assertEquals("Yoga por la noche", title(23, ActivityType("y", "Yoga", "bolt", 0), spanish))
    }

    @Test fun theStartIsReadInTheGivenZone() {
        // 23:30 UTC on the 1st is 07:30 the next morning in Manila.
        val start = LocalDate.of(2027, 3, 1).atTime(23, 30).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(DayPart.Morning, activityTitle(start, BuiltInTypes.jogging, zone).part)
        assertEquals(DayPart.Night, activityTitle(start, BuiltInTypes.jogging, ZoneId.of("UTC")).part)
    }
}
