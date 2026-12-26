package com.dailyactive.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Settings → Appearance. Ids are stored in DataStore, so never rename one. */
enum class ThemeMode(val id: String) {
    Dark("dark"), Amoled("amoled"), Light("light"), System("system");

    companion object {
        /** Unknown or missing ids fall back to Dark, the look 1.0.0 shipped with. */
        fun of(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: Dark
    }
}

/** What the screen actually shows once System has been resolved. */
enum class ResolvedTheme { Dark, Amoled, Light }

fun ThemeMode.resolve(systemDark: Boolean): ResolvedTheme = when (this) {
    ThemeMode.Dark -> ResolvedTheme.Dark
    ThemeMode.Amoled -> ResolvedTheme.Amoled
    ThemeMode.Light -> ResolvedTheme.Light
    ThemeMode.System -> if (systemDark) ResolvedTheme.Dark else ResolvedTheme.Light
}

/**
 * The primary colour. [dark] is the bright tone used on dark surfaces; [light] is a deeper tone of
 * the same hue that reads on white in direct sun (at least 4.5:1, see AppearanceTest).
 */
enum class Accent(val id: String, val dark: Long, val light: Long) {
    Volt("volt", 0xFFC4F24A, 0xFF4A7300),
    Sky("sky", 0xFF4AC8F2, 0xFF00739E),
    Sunrise("sunrise", 0xFFFF8A3D, 0xFFB34700),
    Rose("rose", 0xFFFF6B9A, 0xFFC2185B),
    Violet("violet", 0xFFB39DFF, 0xFF6A45D9),
    Mint("mint", 0xFF5CE6B8, 0xFF00775A);

    companion object {
        fun of(id: String?): Accent = entries.firstOrNull { it.id == id } ?: Volt
    }
}

// ---- contrast (WCAG 2) ----------------------------------------------------------------------------

private fun channel(c: Int): Double {
    val s = c / 255.0
    return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
}

/** Relative luminance of an opaque 0xAARRGGBB colour. */
fun luminance(argb: Long): Double {
    val r = ((argb shr 16) and 0xFF).toInt()
    val g = ((argb shr 8) and 0xFF).toInt()
    val b = (argb and 0xFF).toInt()
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
}

fun contrastRatio(a: Long, b: Long): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

/**
 * Darkens [argb] toward black until it reaches [minRatio] against [background], keeping its hue.
 * Activity types store bright colours made for the dark theme; on white they need this.
 */
fun darkenForContrast(argb: Long, background: Long, minRatio: Double): Long {
    if (contrastRatio(argb, background) >= minRatio) return argb
    val alpha = argb and 0xFF000000
    var factor = 1.0
    var out = argb
    while (factor > 0.0 && contrastRatio(out, background) < minRatio) {
        factor -= 0.04
        val f = factor.coerceAtLeast(0.0)
        val r = (((argb shr 16) and 0xFF) * f).toLong()
        val g = (((argb shr 8) and 0xFF) * f).toLong()
        val b = ((argb and 0xFF) * f).toLong()
        out = alpha or (r shl 16) or (g shl 8) or b
    }
    return out
}

/** The user's Appearance choice as stored in AppSettings. */
data class AppearanceChoice(val mode: ThemeMode = ThemeMode.Dark, val accent: Accent = Accent.Volt)

/** Languages Stryde ships translations for (res/values-fil, res/values-es). */
object AppLanguages {
    /** "" follows the phone's language. Names are shown in their own language, never translated. */
    val options: List<Pair<String, String>> = listOf("" to "", "en" to "English", "fil" to "Filipino", "es" to "Español")

    /**
     * Maps a stored or system tag to one of [options]: "fil-PH" and the legacy "tl" become "fil",
     * "es-MX" becomes "es", and anything unsupported follows the system ("").
     */
    fun normalize(tag: String): String {
        val language = tag.trim().replace('_', '-').substringBefore('-').lowercase()
        return when (language) {
            "" -> ""
            "tl", "fil" -> "fil"
            "en" -> "en"
            "es" -> "es"
            else -> ""
        }
    }
}
