package com.dailyactive.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.dailyactive.R

/** Daily Active palette. Dark only: the app is used outdoors, early and late. */
object DA {
    val bg = Color(0xFF0A0D0C)
    val bg2 = Color(0xFF0F1412)
    val surface = Color(0xFF141A17)
    val surface2 = Color(0xFF1B231F)
    val surface3 = Color(0xFF26302B)
    val line = Color(0x14FFFFFF)
    val text = Color(0xFFF4F6EC)
    val text2 = Color(0xFFB8C0B6)
    val muted = Color(0xFF7D877F)

    /** Brand colours (also in res/values/colors.xml). */
    val volt = Color(0xFFC4F24A)
    val voltInk = Color(0xFF14200A)
    val sunrise = Color(0xFFFF8A3D)
    val ember = Color(0xFFFF5A36)
    val sky = Color(0xFF4AC8F2)
    val ivory = Color(0xFFF4F6EC)

    val good = Color(0xFF7BD88F)
    val bad = Color(0xFFFF6B6B)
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

private val scheme = darkColorScheme(
    primary = DA.volt,
    onPrimary = DA.voltInk,
    secondary = DA.sunrise,
    onSecondary = DA.bg,
    tertiary = DA.sky,
    background = DA.bg,
    onBackground = DA.text,
    surface = DA.bg,
    onSurface = DA.text,
    surfaceVariant = DA.surface,
    onSurfaceVariant = DA.text2,
    surfaceContainerLowest = DA.bg,
    surfaceContainerLow = DA.bg2,
    surfaceContainer = DA.surface,
    surfaceContainerHigh = DA.surface2,
    surfaceContainerHighest = DA.surface3,
    outline = DA.surface3,
    outlineVariant = DA.line,
    error = DA.bad,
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
val Eyebrow = TextStyle(
    fontFamily = DAFonts.body, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp,
    letterSpacing = 1.4.sp, color = DA.volt,
)

/** [speed] is the animation multiplier from Settings (0 = off); see Motion.kt. */
@Composable
fun DailyActiveTheme(speed: Float = 1f, content: @Composable () -> Unit) {
    val effective = if (systemMotionEnabled()) speed else 0f
    MaterialTheme(colorScheme = scheme, typography = type) {
        CompositionLocalProvider(LocalSpeed provides effective, LocalContentColor provides DA.text, content = content)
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
