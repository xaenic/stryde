package com.dailyactive

import androidx.compose.ui.graphics.toArgb
import com.dailyactive.domain.Accent
import com.dailyactive.domain.AppLanguages
import com.dailyactive.domain.ResolvedTheme
import com.dailyactive.domain.ThemeMode
import com.dailyactive.domain.contrastRatio
import com.dailyactive.domain.darkenForContrast
import com.dailyactive.domain.resolve
import com.dailyactive.ui.theme.Palette
import com.dailyactive.ui.theme.Palettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    private fun argb(c: androidx.compose.ui.graphics.Color) = c.toArgb().toLong() and 0xFFFFFFFFL

    @Test fun unknownIdsFallBackToTheShippedLook() {
        assertEquals(ThemeMode.Dark, ThemeMode.of(null))
        assertEquals(ThemeMode.Dark, ThemeMode.of("sepia"))
        assertEquals(ThemeMode.Amoled, ThemeMode.of("amoled"))
        assertEquals(Accent.Volt, Accent.of(""))
        assertEquals(Accent.Rose, Accent.of("rose"))
    }

    @Test fun systemFollowsThePhone() {
        assertEquals(ResolvedTheme.Dark, ThemeMode.System.resolve(systemDark = true))
        assertEquals(ResolvedTheme.Light, ThemeMode.System.resolve(systemDark = false))
        assertEquals(ResolvedTheme.Light, ThemeMode.Light.resolve(systemDark = true))
        assertEquals(ResolvedTheme.Amoled, ThemeMode.Amoled.resolve(systemDark = false))
    }

    @Test fun lightThemeTextAndAccentsReadOnWhiteInSunlight() {
        val white = 0xFFFFFFFFL
        val p = Palettes.Light
        for ((name, c) in listOf("text" to p.text, "text2" to p.text2, "muted" to p.muted, "sunrise" to p.sunrise,
            "sky" to p.sky, "good" to p.good, "bad" to p.bad, "ember" to p.ember)) {
            assertTrue("$name is ${contrastRatio(argb(c), white)}:1", contrastRatio(argb(c), white) >= 4.5)
            assertTrue("$name on bg", contrastRatio(argb(c), argb(p.bg)) >= 4.5)
        }
        for (accent in Accent.entries) {
            val palette = Palettes.of(ResolvedTheme.Light, accent)
            assertTrue("$accent on white", contrastRatio(argb(palette.volt), white) >= 4.5)
            assertTrue("$accent ink", contrastRatio(argb(palette.volt), argb(palette.voltInk)) >= 4.5)
        }
    }

    @Test fun darkAccentsKeepTheirInkReadable() {
        for (theme in listOf(ResolvedTheme.Dark, ResolvedTheme.Amoled)) for (accent in Accent.entries) {
            val p: Palette = Palettes.of(theme, accent)
            assertTrue("$theme $accent on bg", contrastRatio(argb(p.volt), argb(p.bg)) >= 4.5)
            assertTrue("$theme $accent ink", contrastRatio(argb(p.volt), argb(p.voltInk)) >= 4.5)
        }
    }

    @Test fun voltDefaultIsTheBrandPalette() {
        assertEquals(Palettes.Dark, Palettes.of(ResolvedTheme.Dark, Accent.Volt))
        assertEquals(0xFF000000L, argb(Palettes.of(ResolvedTheme.Amoled, Accent.Volt).bg))
    }

    @Test fun storedColoursDeepenOnlyAsFarAsNeeded() {
        val white = 0xFFFFFFFFL
        val volt = 0xFFC4F24AL
        val deep = darkenForContrast(volt, white, 3.2)
        assertTrue(contrastRatio(deep, white) >= 3.2)
        assertTrue(contrastRatio(deep, white) < 4.5)
        // Already dark enough: untouched.
        assertEquals(0xFF123456L, darkenForContrast(0xFF123456L, white, 3.2))
    }

    @Test fun languageTagsNormalize() {
        assertEquals("fil", AppLanguages.normalize("fil-PH"))
        assertEquals("fil", AppLanguages.normalize("tl"))
        assertEquals("es", AppLanguages.normalize("es_MX"))
        assertEquals("en", AppLanguages.normalize("en-GB"))
        assertEquals("", AppLanguages.normalize("de"))
        assertEquals("", AppLanguages.normalize(""))
        assertEquals(listOf("", "en", "fil", "es"), AppLanguages.options.map { it.first })
    }
}
