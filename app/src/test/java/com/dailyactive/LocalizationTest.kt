package com.dailyactive

import com.dailyactive.domain.AchievementCategory
import com.dailyactive.domain.DomainText
import com.dailyactive.domain.GearKind
import com.dailyactive.domain.ServicePreset
import com.dailyactive.domain.Tier
import com.dailyactive.domain.TipKind
import com.dailyactive.domain.Tips
import com.dailyactive.domain.VehicleKind
import com.dailyactive.domain.achievements
import com.dailyactive.domain.dateSkeleton
import com.dailyactive.domain.keepsDesignedPattern
import com.dailyactive.domain.levelTitle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizationTest {
    private val res = File("src/main/res")
    private val languages = listOf("es", "fil")

    private data class Entry(val kind: String, val text: String)

    /** name -> entry for every string and plural item in one values folder. */
    private fun entries(folder: String): Map<String, Entry> {
        val out = mutableMapOf<String, Entry>()
        File(res, folder).listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty().forEach { file ->
            val xml = file.readText()
            Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach {
                if ("translatable=\"false\"" in it.value.substringBefore('>')) return@forEach
                assertTrue("${file.name}: ${it.groupValues[1]} is defined twice", out.put(it.groupValues[1], Entry("string", it.groupValues[2])) == null)
            }
            Regex("""<plurals name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach {
                val other = Regex("""<item quantity="other">(.*?)</item>""").find(it.groupValues[2])?.groupValues?.get(1)
                assertTrue("${file.name}: ${it.groupValues[1]} needs an 'other' item", other != null)
                assertTrue("${file.name}: ${it.groupValues[1]} is defined twice", out.put(it.groupValues[1], Entry("plurals", other!!)) == null)
            }
        }
        return out
    }

    private val placeholder = Regex("""%(\d+)\$[sd]""")
    private fun args(text: String) = placeholder.findAll(text).map { it.groupValues[1] }.toSortedSet()

    @Test fun translationsOnlyUseKnownNamesWithTheSameArguments() {
        val base = entries("values")
        assertTrue("default strings are missing", base.size > 1000)
        for (lang in languages) {
            val translated = entries("values-$lang")
            for ((name, entry) in translated) {
                val english = base[name]
                assertTrue("values-$lang has $name, which English doesn't", english != null)
                assertEquals("values-$lang/$name kind", english!!.kind, entry.kind)
                // Plurals may drop the number in the singular, so only "other" is compared.
                assertEquals("values-$lang/$name arguments", args(english.text), args(entry.text))
            }
        }
    }

    @Test fun everyScreenStringIsTranslated() {
        val base = entries("values").keys.filterNot { it.startsWith("d_") }
        for (lang in languages) {
            val missing = base - entries("values-$lang").keys
            assertTrue("values-$lang is missing ${missing.size}: ${missing.take(20)}", missing.isEmpty())
        }
    }

    @Test fun domainTextKeysMatchTheGeneratedResources() {
        val names = entries("values").keys
        val texts = buildList {
            achievements(2027).forEach { add(it.title); add(it.description) }
            Tier.entries.forEach { add(it.label) }
            AchievementCategory.entries.forEach { add(it.label) }
            Tips.all.forEach { add(it.text) }
            TipKind.entries.forEach { add(it.label) }
            VehicleKind.entries.forEach { add(it.label) }
            ServicePreset.entries.forEach { add(it.label) }
            GearKind.entries.forEach { add(it.label) }
            (1..40).forEach { add(levelTitle(it)) }
        }
        val missing = texts.filter { DomainText.key(it).first !in names }
        assertTrue("no resource for: ${missing.take(10)}", missing.isEmpty())
    }

    @Test fun numbersBecomeArgumentsSoOneTranslationFitsEveryCount() {
        val (week, weekArgs) = DomainText.key("Keep a 7-day streak going.")
        val (month, monthArgs) = DomainText.key("Keep a 30-day streak going.")
        assertEquals(week, month)
        assertEquals(listOf("7"), weekArgs)
        assertEquals(listOf("30"), monthArgs)
        assertEquals(listOf("21.1"), DomainText.key("Jog 21.1 km in one session.").second)
        assertEquals(listOf("1,000"), DomainText.key("Ride 1,000 km.").second)
        assertNotEquals(DomainText.key("Gold").first, DomainText.key("Silver").first)
        assertTrue(DomainText.key("Gold").first.matches(Regex("d_[0-9a-f]{8}")))
    }

    @Test fun datePatternsReduceToSkeletons() {
        assertEquals("EEEEdMMMM", dateSkeleton("EEEE, d MMMM"))
        assertEquals("dMMMyyyy", dateSkeleton("d MMM yyyy"))
        assertEquals("Hmm", dateSkeleton("H:mm"))
        assertEquals("MMMd", dateSkeleton("MMM d 'at'"))
        assertTrue(keepsDesignedPattern("en"))
        assertTrue(keepsDesignedPattern(""))
        assertFalse(keepsDesignedPattern("fil"))
        assertFalse(keepsDesignedPattern("es"))
    }
}
