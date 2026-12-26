package com.dailyactive.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.dailyactive.domain.Accent
import com.dailyactive.domain.ResolvedTheme

/** Every colour `DA` hands out. One instance per theme × accent. */
@Immutable
data class Palette(
    val isLight: Boolean,
    val bg: Color,
    val bg2: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val line: Color,
    val text: Color,
    val text2: Color,
    val muted: Color,
    val volt: Color,
    val voltInk: Color,
    val sunrise: Color,
    val ember: Color,
    val sky: Color,
    /** The brightest highlight against bg: near-white on dark themes, near-black on light. */
    val ivory: Color,
    val good: Color,
    val bad: Color,
)

object Palettes {
    /** The 1.0.0 look. The splash and shared images always use this one. */
    val Dark = Palette(
        isLight = false,
        bg = Color(0xFF0A0D0C),
        bg2 = Color(0xFF0F1412),
        surface = Color(0xFF141A17),
        surface2 = Color(0xFF1B231F),
        surface3 = Color(0xFF26302B),
        line = Color(0x14FFFFFF),
        text = Color(0xFFF4F6EC),
        text2 = Color(0xFFB8C0B6),
        muted = Color(0xFF7D877F),
        volt = Color(0xFFC4F24A),
        voltInk = Color(0xFF14200A),
        sunrise = Color(0xFFFF8A3D),
        ember = Color(0xFFFF5A36),
        sky = Color(0xFF4AC8F2),
        ivory = Color(0xFFF4F6EC),
        good = Color(0xFF7BD88F),
        bad = Color(0xFFFF6B6B),
    )

    /** True black for OLED screens: off pixels, with surfaces kept just above black so cards still separate. */
    val Amoled = Dark.copy(
        bg = Color(0xFF000000),
        bg2 = Color(0xFF040605),
        surface = Color(0xFF0C100E),
        surface2 = Color(0xFF151B18),
        surface3 = Color(0xFF212A25),
    )

    /**
     * Daylight: warm off-white, near-black ink and deeper accents, all at least 4.5:1 on white so
     * it reads outdoors in direct sun (checked in AppearanceTest).
     */
    val Light = Palette(
        isLight = true,
        bg = Color(0xFFF5F6F0),
        bg2 = Color(0xFFECEEE5),
        surface = Color(0xFFFFFFFF),
        surface2 = Color(0xFFF0F2EA),
        surface3 = Color(0xFFDDE2D6),
        line = Color(0x1F0A0D0C),
        text = Color(0xFF101612),
        text2 = Color(0xFF3A453E),
        muted = Color(0xFF5E6962),
        volt = Color(0xFF4A7300),
        voltInk = Color(0xFFFFFFFF),
        sunrise = Color(0xFFB34700),
        ember = Color(0xFFC23A12),
        sky = Color(0xFF00739E),
        ivory = Color(0xFF101612),
        good = Color(0xFF237A3B),
        bad = Color(0xFFC62828),
    )

    fun of(theme: ResolvedTheme, accent: Accent): Palette {
        val base = when (theme) {
            ResolvedTheme.Dark -> Dark
            ResolvedTheme.Amoled -> Amoled
            ResolvedTheme.Light -> Light
        }
        if (accent == Accent.Volt) return base
        return if (base.isLight) base.copy(volt = Color(accent.light), voltInk = Color.White)
        else base.copy(volt = Color(accent.dark), voltInk = Color(0xFF0B0F0D))
    }
}

fun com.dailyactive.data.AppSettings.appearanceChoice() =
    com.dailyactive.domain.AppearanceChoice(com.dailyactive.domain.ThemeMode.of(theme), Accent.of(accent))

/**
 * The palette on screen. `DA` reads it through getters, so every `DA.bg` in composition or in a
 * draw block is tracked by the snapshot system and updates when the theme changes.
 */
object ThemeState {
    var palette: Palette by mutableStateOf(Palettes.Dark)
}

/** Fixed dark palette for surfaces that stay branded in every theme (splash, share images). */
object DADark {
    private val p get() = Palettes.Dark
    val bg get() = p.bg
    val bg2 get() = p.bg2
    val surface get() = p.surface
    val surface2 get() = p.surface2
    val surface3 get() = p.surface3
    val line get() = p.line
    val text get() = p.text
    val text2 get() = p.text2
    val muted get() = p.muted
    val volt get() = p.volt
    val voltInk get() = p.voltInk
    val sunrise get() = p.sunrise
    val ember get() = p.ember
    val sky get() = p.sky
    val ivory get() = p.ivory
    val good get() = p.good
    val bad get() = p.bad
}
