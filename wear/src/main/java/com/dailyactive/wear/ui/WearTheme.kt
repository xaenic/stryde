package com.dailyactive.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import com.dailyactive.wear.R

/** The phone's DA palette (app/.../ui/theme/Theme.kt). Watch screens use these, never raw hex. */
object DA {
    val bg = Color(0xFF000000) // true black on OLED watches, unlike the phone's near-black
    val surface = Color(0xFF141A17)
    val surface2 = Color(0xFF1B231F)
    val surface3 = Color(0xFF26302B)
    val text = Color(0xFFF4F6EC)
    val text2 = Color(0xFFB8C0B6)
    val muted = Color(0xFF7D877F)
    val volt = Color(0xFFC4F24A)
    val voltInk = Color(0xFF14200A)
    val sunrise = Color(0xFFFF8A3D)
    val ember = Color(0xFFFF5A36)
    val sky = Color(0xFF4AC8F2)
    val ivory = Color(0xFFF4F6EC)
    val bad = Color(0xFFFF6B6B)

    /** A synced activity colour (0xRRGGBB). */
    fun type(rgb: Long): Color = Color(0xFF000000 or (rgb and 0xFFFFFF))
}

object DAFonts {
    val display = FontFamily(Font(R.font.bricolage_700, FontWeight.Bold), Font(R.font.bricolage_800, FontWeight.ExtraBold))
    val body = FontFamily(
        Font(R.font.jakarta_500, FontWeight.Medium),
        Font(R.font.jakarta_600, FontWeight.SemiBold),
        Font(R.font.jakarta_700, FontWeight.Bold),
    )
}

/** Text styles for the small screen: one display face for numbers, Jakarta for the rest. */
object WearText {
    val hero = TextStyle(fontFamily = DAFonts.display, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 42.sp)
    val big = TextStyle(fontFamily = DAFonts.display, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 30.sp)
    val title = TextStyle(fontFamily = DAFonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 18.sp)
    val body = TextStyle(fontFamily = DAFonts.body, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp)
    val eyebrow = TextStyle(fontFamily = DAFonts.body, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 1.2.sp)
}

private val scheme = ColorScheme(
    primary = DA.volt,
    onPrimary = DA.voltInk,
    primaryContainer = DA.surface2,
    onPrimaryContainer = DA.volt,
    secondary = DA.sunrise,
    onSecondary = DA.bg,
    tertiary = DA.sky,
    surfaceContainerLow = DA.surface,
    surfaceContainer = DA.surface2,
    surfaceContainerHigh = DA.surface3,
    onSurface = DA.text,
    onSurfaceVariant = DA.text2,
    outline = DA.muted,
    outlineVariant = DA.surface3,
    background = DA.bg,
    onBackground = DA.text,
    error = DA.bad,
)

@Composable
fun StrydeWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
