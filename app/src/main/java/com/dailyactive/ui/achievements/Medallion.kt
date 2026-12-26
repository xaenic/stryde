package com.dailyactive.ui.achievements

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.Tier
import com.dailyactive.ui.components.ActivityIcons
import com.dailyactive.ui.theme.DADark
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Icon keys used by domain/Achievements.kt and domain/Challenges.kt. Activity type keys come from ActivityIcons. */
private val BadgeIcons: Map<String, ImageVector> = mapOf(
    "steps" to Icons.AutoMirrored.Rounded.DirectionsWalk,
    "camera" to Icons.Rounded.PhotoCamera,
    "flame" to Icons.Rounded.LocalFireDepartment,
    "route" to Icons.Rounded.Route,
    "terrain" to Icons.Rounded.Terrain,
    "timer" to Icons.Rounded.Timer,
    "hourglass" to Icons.Rounded.HourglassBottom,
    "sunrise" to Icons.Rounded.WbTwilight,
    "moon" to Icons.Rounded.DarkMode,
    "weekend" to Icons.Rounded.Weekend,
    "explore" to Icons.Rounded.Explore,
    "party" to Icons.Rounded.Celebration,
    "notes" to Icons.Rounded.EditNote,
    "bolt" to Icons.Rounded.Bolt,
    "mood" to Icons.Rounded.Mood,
    "photos" to Icons.Rounded.PhotoLibrary,
    "flag" to Icons.Rounded.Flag,
    "trophy" to Icons.Rounded.EmojiEvents,
    "calendar" to Icons.Rounded.CalendarMonth,
    "star" to Icons.Rounded.Star,
)

fun badgeIcon(key: String): ImageVector = BadgeIcons[key] ?: ActivityIcons[key] ?: Icons.Rounded.EmojiEvents

/** Colours of one medal: a bright face, a deep edge and the glow behind it. */
data class MedalStyle(val light: Color, val dark: Color, val glow: Color)

object MedalStyles {
    private fun of(base: Color, lift: Float = 0.25f) = MedalStyle(lerp(base, DADark.ivory, lift), lerp(base, DADark.bg, 0.5f), base)

    val bronze = of(DADark.sunrise)
    val silver = MedalStyle(DADark.ivory, lerp(DADark.text2, DADark.bg, 0.5f), DADark.text2)
    val gold = of(lerp(DADark.volt, DADark.sunrise, 0.45f), 0.1f)
    val platinum = of(DADark.sky, 0.45f)
    val volt = of(DADark.volt, 0.1f)
    val ember = of(DADark.ember, 0.2f)
    val locked = MedalStyle(DADark.muted, DADark.surface3, Color.Transparent)

    fun forTier(tier: Tier) = when (tier) {
        Tier.Bronze -> bronze
        Tier.Silver -> silver
        Tier.Gold -> gold
        Tier.Platinum -> platinum
    }
}

/**
 * A badge medallion drawn on Canvas: soft glow, an 18-point rosette, a metallic rim and a dark
 * inner disc carrying the icon (or [content], e.g. a level number). Locked medals are grey with a
 * lock. [shine] in 0..1 sweeps a highlight across the face; outside that range nothing is drawn.
 */
@Composable
fun Medallion(
    icon: ImageVector?,
    style: MedalStyle,
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    locked: Boolean = false,
    shine: Float = -1f,
    contentDescription: String? = null,
    content: @Composable () -> Unit = {},
) {
    val s = if (locked) MedalStyles.locked else style
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            val c = center
            val rosette = rosettePath(c, r * 0.96f, r * 0.86f, points = 18)

            if (!locked) drawCircle(Brush.radialGradient(listOf(s.glow.copy(alpha = 0.35f), Color.Transparent), c, r * 1.0f), r)
            drawPath(rosette, Brush.linearGradient(listOf(s.light, s.dark), Offset.Zero, Offset(this.size.width, this.size.height)))
            drawCircle(Brush.linearGradient(listOf(s.dark, s.light, s.dark), Offset.Zero, Offset(this.size.width, this.size.height)), r * 0.78f)
            drawCircle(
                Brush.radialGradient(listOf(lerp(s.dark, DADark.bg, 0.25f), lerp(s.dark, DADark.bg, 0.7f)), c - Offset(r * 0.25f, r * 0.25f), r * 0.95f),
                r * 0.66f,
            )
            drawCircle(s.light.copy(alpha = if (locked) 0.25f else 0.55f), r * 0.66f, style = Stroke(r * 0.035f))
            // Tiny studs on the rim, like a minted edge.
            for (i in 0 until 24) {
                val a = 2 * PI * i / 24
                drawCircle(s.light.copy(alpha = 0.35f), r * 0.022f, Offset(c.x + (r * 0.72f * cos(a)).toFloat(), c.y + (r * 0.72f * sin(a)).toFloat()))
            }

            if (shine in 0f..1f && !locked) clipPath(rosette) {
                rotate(-28f, c) {
                    val w = this.size.width
                    val x = -w * 0.6f + shine * w * 2.2f
                    drawRect(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, DADark.ivory.copy(alpha = 0.6f), Color.Transparent),
                            startX = x - w * 0.18f, endX = x + w * 0.18f,
                        ),
                        topLeft = Offset(-w, -w), size = Size(w * 3, w * 3),
                    )
                }
            }
        }
        when {
            locked -> Icon(icon ?: Icons.Rounded.Lock, contentDescription, tint = DADark.muted.copy(alpha = 0.7f), modifier = Modifier.size(size * 0.34f))
            icon != null -> Icon(icon, contentDescription, tint = s.light, modifier = Modifier.size(size * 0.38f))
            else -> content()
        }
    }
}

private fun rosettePath(c: Offset, outer: Float, inner: Float, points: Int) = Path().apply {
    val steps = points * 2
    for (i in 0..steps) {
        val a = PI * i / points - PI / 2
        val rr = if (i % 2 == 0) outer else inner
        val p = Offset(c.x + (rr * cos(a)).toFloat(), c.y + (rr * sin(a)).toFloat())
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}
