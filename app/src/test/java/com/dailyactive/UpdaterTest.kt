package com.dailyactive

import com.dailyactive.update.Releases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private val json = """
        {"versionCode": 3, "versionName": "1.2.0", "apk": "https://example.com/a.apk",
         "sha256": "abc", "size": 123, "notes": "Faster stats", "extra": "ignored"}
    """.trimIndent()

    @Test fun parsesLatestJsonAndIgnoresUnknownFields() {
        val r = Releases.parse(json)
        assertEquals(3, r.versionCode)
        assertEquals("1.2.0", r.versionName)
        assertEquals("Faster stats", r.notes)
    }

    @Test fun onlyAHigherVersionCodeIsAnUpdate() {
        val r = Releases.parse(json)
        assertTrue(Releases.isNewer(r, installedCode = 2))
        assertFalse(Releases.isNewer(r, installedCode = 3))
        assertFalse(Releases.isNewer(r, installedCode = 4))
    }
}
