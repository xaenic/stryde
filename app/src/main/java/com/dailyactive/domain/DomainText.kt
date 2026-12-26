package com.dailyactive.domain

import java.util.zip.CRC32

/**
 * Domain code is pure Kotlin and writes its text in English. The UI translates that text by
 * looking up a resource keyed by the English wording with every number taken out, so
 * "Keep a 7-day streak going." and "Keep a 30-day streak going." share one translation and
 * the numbers are put back in order. Text with no translation stays in English.
 */
object DomainText {
    private val number = Regex("""\d+(?:[.,]\d+)*""")

    /** The resource name for [english], plus the numbers to format into it. */
    fun key(english: String): Pair<String, List<String>> {
        val numbers = number.findAll(english).map { it.value }.toList()
        return name(number.replace(english, "#")) to numbers
    }

    /** The resource name of an already-normalized template ("Keep a #-day streak going."). */
    fun name(template: String): String {
        val crc = CRC32().apply { update(template.toByteArray(Charsets.UTF_8)) }
        return "d_" + crc.value.toString(16).padStart(8, '0')
    }
}
