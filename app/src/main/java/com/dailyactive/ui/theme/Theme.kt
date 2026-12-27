package com.dailyactive.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.dailyactive.domain.AppearanceChoice
import com.dailyactive.domain.darkenForContrast
import com.dailyactive.domain.resolve
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.dailyactive.R

/**
 * Stryde palette. Each colour is a getter on the current theme (ThemeState, Palette.kt), so call
 * sites stay `DA.bg`, `DA.volt` and update live when Settings → Appearance changes.
 * `volt` is the primary accent: the user's accent choice, deepened on the light theme.
 */
object DA {
    private val p get() = ThemeState.palette
    val isLight: Boolean get() = p.isLight
    val bg: Color get() = p.bg
    val bg2: Color get() = p.bg2
    val surface: Color get() = p.surface
    val surface2: Color get() = p.surface2
    val surface3: Color get() = p.surface3
    val line: Color get() = p.line
    val text: Color get() = p.text
    val text2: Color get() = p.text2
    val muted: Color get() = p.muted

    /** Brand colours (the dark-theme values are also in res/values/colors.xml). */
    val volt: Color get() = p.volt
    val voltInk: Color get() = p.voltInk
    val sunrise: Color get() = p.sunrise
    val ember: Color get() = p.ember
    val sky: Color get() = p.sky
    val ivory: Color get() = p.ivory

    val good: Color get() = p.good
    val bad: Color get() = p.bad

    /**
     * A stored colour (activity types, swatches) made for dark surfaces, deepened on the light
     * theme until it reads on white. Unchanged on dark themes.
     */
    fun readable(color: Color): Color =
        if (!p.isLight) color
        else Color(darkenForContrast(color.toArgb().toLong() and 0xFFFFFFFFL, 0xFFFFFFFFL, 3.2).toInt())
}

object DAFonts {
    val display = FontFamily(
        Font(R.font.bricolage_600, FontWeight.SemiBold),
        Font(R.font.bricolage_700, FontWeight.Bold),
        Font(R.font.bricolage_800, FontWeight.ExtraBold),
    )
    val body = FontFamily(
        Font(R.font.jakarta_400, FontWeight.Normal),
        Font(R.font.jakarta_500, FontWeight.Medium),
        Font(R.font.jakarta_600, FontWeight.SemiBold),
        Font(R.font.jakarta_700, FontWeight.Bold),
        Font(R.font.jakarta_800, FontWeight.ExtraBold),
    )
}

private fun colorScheme(p: Palette) = if (p.isLight) lightColorScheme(
    primary = p.volt,
    onPrimary = p.voltInk,
    secondary = p.sunrise,
    onSecondary = Color.White,
    tertiary = p.sky,
    background = p.bg,
    onBackground = p.text,
    surface = p.bg,
    onSurface = p.text,
    surfaceVariant = p.surface2,
    onSurfaceVariant = p.text2,
    surfaceContainerLowest = p.surface,
    surfaceContainerLow = p.surface,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface2,
    surfaceContainerHighest = p.surface3,
    outline = p.muted,
    outlineVariant = p.line,
    error = p.bad,
    // Material's light defaults are purple; tint selected chips and buttons with the accent instead.
    primaryContainer = lerp(p.surface, p.volt, 0.18f),
    onPrimaryContainer = p.text,
    secondaryContainer = lerp(p.surface, p.volt, 0.16f),
    onSecondaryContainer = p.text,
    tertiaryContainer = lerp(p.surface, p.sky, 0.16f),
    onTertiaryContainer = p.text,
    inverseSurface = p.text,
    inverseOnSurface = p.bg,
    surfaceTint = p.volt,
) else darkColorScheme(
    primary = p.volt,
    onPrimary = p.voltInk,
    secondary = p.sunrise,
    onSecondary = p.bg,
    tertiary = p.sky,
    background = p.bg,
    onBackground = p.text,
    surface = p.bg,
    onSurface = p.text,
    surfaceVariant = p.surface,
    onSurfaceVariant = p.text2,
    surfaceContainerLowest = p.bg,
    surfaceContainerLow = p.bg2,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface2,
    surfaceContainerHighest = p.surface3,
    outline = p.surface3,
    outlineVariant = p.line,
    error = p.bad,
)

private val type = Typography().let { base ->
    fun TextStyle.body() = copy(fontFamily = DAFonts.body)
    fun TextStyle.display(weight: FontWeight, spacing: Float) =
        copy(fontFamily = DAFonts.display, fontWeight = weight, letterSpacing = spacing.sp)
    base.copy(
        displayLarge = base.displayLarge.display(FontWeight.ExtraBold, -1.5f),
        displayMedium = base.displayMedium.display(FontWeight.ExtraBold, -1.2f),
        displaySmall = base.displaySmall.display(FontWeight.ExtraBold, -1f),
        headlineLarge = base.headlineLarge.display(FontWeight.ExtraBold, -0.8f),
        headlineMedium = base.headlineMedium.display(FontWeight.ExtraBold, -0.6f),
        headlineSmall = base.headlineSmall.display(FontWeight.Bold, -0.4f),
        titleLarge = base.titleLarge.display(FontWeight.Bold, -0.3f),
        titleMedium = base.titleMedium.body().copy(fontWeight = FontWeight.Bold),
        titleSmall = base.titleSmall.body().copy(fontWeight = FontWeight.Bold),
        bodyLarge = base.bodyLarge.body(),
        bodyMedium = base.bodyMedium.body(),
        bodySmall = base.bodySmall.body(),
        labelLarge = base.labelLarge.body().copy(fontWeight = FontWeight.Bold),
        labelMedium = base.labelMedium.body().copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.body().copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Small uppercase label above a section ("THIS WEEK"). */
val Eyebrow: TextStyle get() = TextStyle(
    fontFamily = DAFonts.body, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp,
    letterSpacing = 1.4.sp, color = DA.volt,
)

/**
 * [speed] is the animation multiplier from Settings (0 = off); see Motion.kt. [appearance] is the
 * user's theme and accent, or null until settings have loaded (the current palette stays).
 */
@Composable
fun DailyActiveTheme(speed: Float = 1f, appearance: AppearanceChoice? = null, content: @Composable () -> Unit) {
    val effective = if (systemMotionEnabled()) speed else 0f
    val systemDark = isSystemInDarkTheme()
    val target = appearance?.let { Palettes.of(it.mode.resolve(systemDark), it.accent) }
    ThemeCrossfade(target, effective) {
        val palette = ThemeState.palette
        MaterialTheme(colorScheme = colorScheme(palette), typography = type) {
            CompositionLocalProvider(LocalSpeed provides effective, LocalContentColor provides palette.text, content = content)
        }
    }
}

/** App background: ink at the top, easing into a faint volt glow at the bottom. */
fun Modifier.appBackground(): Modifier = drawBehind {
    drawRect(
        Brush.verticalGradient(
            0f to DA.bg,
            0.45f to DA.bg,
            0.8f to lerp(DA.bg, DA.volt, 0.035f),
            1f to lerp(DA.bg2, DA.volt, 0.08f),
        ),
    )
}

/**
 * Every switch in the app. Off shows a grey knob and an outline on a dark track, so it still reads
 * as a switch: Material's default draws the off knob in the outline colour, which in this dark
 * palette matches the track and left an empty pill.
 */
@androidx.compose.runtime.Composable
fun daSwitchColors() = androidx.compose.material3.SwitchDefaults.colors(
    checkedThumbColor = DA.voltInk,
    checkedTrackColor = DA.volt,
    checkedBorderColor = DA.volt,
    uncheckedThumbColor = DA.text2,
    uncheckedTrackColor = DA.surface2,
    uncheckedBorderColor = DA.muted,
)
