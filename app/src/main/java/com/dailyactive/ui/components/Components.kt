package com.dailyactive.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.GolfCourse
import androidx.compose.material.icons.rounded.IceSkating
import androidx.compose.material.icons.rounded.Kayaking
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.NordicWalking
import androidx.compose.material.icons.rounded.Paragliding
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.RollerSkating
import androidx.compose.material.icons.rounded.Rowing
import androidx.compose.material.icons.rounded.Sailing
import androidx.compose.material.icons.rounded.ScubaDiving
import androidx.compose.material.icons.rounded.Skateboarding
import androidx.compose.material.icons.rounded.Snowboarding
import androidx.compose.material.icons.rounded.Snowshoeing
import androidx.compose.material.icons.rounded.Sports
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.SportsGymnastics
import androidx.compose.material.icons.rounded.SportsMartialArts
import androidx.compose.material.icons.rounded.SportsMma
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.SportsTennis
import androidx.compose.material.icons.rounded.SportsVolleyball
import androidx.compose.material.icons.rounded.Surfing
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.dailyactive.data.ActivityType
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms

// ---- activity icons -------------------------------------------------------------------------------

/** Icon keys stored in [ActivityType.icon]. Add new keys here; unknown keys fall back to a bolt. */
val ActivityIcons: Map<String, ImageVector> = mapOf(
    "hiking" to Icons.Rounded.Hiking,
    "jogging" to Icons.AutoMirrored.Rounded.DirectionsRun,
    "motorcycle" to Icons.Rounded.SportsMotorsports,
    "walking" to Icons.AutoMirrored.Rounded.DirectionsWalk,
    "cycling" to Icons.AutoMirrored.Rounded.DirectionsBike,
    "gym" to Icons.Rounded.FitnessCenter,
    "swimming" to Icons.Rounded.Pool,
    "yoga" to Icons.Rounded.SelfImprovement,
    "bolt" to Icons.Rounded.Bolt,
    "climbing" to Icons.Rounded.Terrain,
    "kayaking" to Icons.Rounded.Kayaking,
    "rowing" to Icons.Rounded.Rowing,
    "skiing" to Icons.Rounded.DownhillSkiing,
    "snowboarding" to Icons.Rounded.Snowboarding,
    "skating" to Icons.Rounded.IceSkating,
    "rollerskating" to Icons.Rounded.RollerSkating,
    "skateboarding" to Icons.Rounded.Skateboarding,
    "tennis" to Icons.Rounded.SportsTennis,
    "badminton" to Icons.Rounded.Sports,
    "basketball" to Icons.Rounded.SportsBasketball,
    "football" to Icons.Rounded.SportsSoccer,
    "volleyball" to Icons.Rounded.SportsVolleyball,
    "dance" to Icons.Rounded.Nightlife,
    "pilates" to Icons.Rounded.AccessibilityNew,
    "boxing" to Icons.Rounded.SportsMma,
    "martial-arts" to Icons.Rounded.SportsMartialArts,
    "golf" to Icons.Rounded.GolfCourse,
    "surfing" to Icons.Rounded.Surfing,
    "horse-riding" to Icons.Rounded.Pets,
    "stretching" to Icons.Rounded.SportsGymnastics,
    "sailing" to Icons.Rounded.Sailing,
    "diving" to Icons.Rounded.ScubaDiving,
    "nordic-walking" to Icons.Rounded.NordicWalking,
    "snowshoeing" to Icons.Rounded.Snowshoeing,
    "paragliding" to Icons.Rounded.Paragliding,
    "trail" to Icons.Rounded.Landscape,
    "park" to Icons.Rounded.Park,
)

fun iconFor(key: String): ImageVector = ActivityIcons[key] ?: Icons.Rounded.Bolt
val ActivityType.tint get() = DA.readable(Color(color))

/** Round tinted badge with the activity's icon. */
@Composable
fun ActivityBadge(type: ActivityType?, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val tint = type?.tint ?: DA.muted
    Box(
        modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(iconFor(type?.icon ?: "bolt"), contentDescription = type?.name, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

// ---- surfaces ---------------------------------------------------------------------------------------

/**
 * How loud a card is. One [Hero] per screen carries the main number; [Normal] is the default;
 * [Quiet] is for secondary entries that shouldn't compete (no border, a step closer to the page).
 */
enum class CardTone { Hero, Normal, Quiet }

/** The app's card: rounded surface with a hairline border; shrinks slightly while pressed. */
@Composable
fun DACard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    tone: CardTone = CardTone.Normal,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val speed = LocalSpeed.current
    val scale by animateFloatAsState(
        if (pressed && speed > 0f) 0.97f else 1f,
        tween(speed.ms(if (pressed) 90 else 220).coerceAtLeast(1), easing = MoveEasing),
        label = "press",
    )
    val shape = RoundedCornerShape(if (tone == CardTone.Hero) 28.dp else 22.dp)
    Column(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .then(
                when (tone) {
                    // A faint volt wash from the top corner marks the one card that matters most.
                    CardTone.Hero -> Modifier
                        .background(DA.surface)
                        .background(Brush.linearGradient(listOf(DA.volt.copy(alpha = 0.10f), Color.Transparent), end = Offset(900f, 900f)))
                        .border(1.dp, DA.volt.copy(alpha = 0.28f), shape)
                    CardTone.Normal -> Modifier.background(DA.surface).border(1.dp, DA.line, shape)
                    CardTone.Quiet -> Modifier.background(DA.surface.copy(alpha = 0.55f))
                },
            )
            .then(if (onClick != null) Modifier.clickable(interaction, indication = null, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun SectionHeader(eyebrow: String, title: String? = null, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(eyebrow.uppercase(), style = Eyebrow)
            if (title != null) Text(title, style = MaterialTheme.typography.titleLarge)
        }
        trailing?.invoke()
    }
}

/** Digits of equal width, so counters and totals don't jiggle as they change. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Big number with a small label under it. */
@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier, accent: Color = DA.text) {
    DACard(modifier, padding = 16.dp) {
        Text(value, style = MaterialTheme.typography.headlineSmall.tabular(), color = accent, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = DA.muted)
    }
}

/** Icon, title, a line of help and an optional [action] (usually a button), centred. */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(DA.volt.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = DA.volt, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

// ---- progress ---------------------------------------------------------------------------------------

/**
 * Activity ring: a track plus an arc that animates from 0 to [progress] on first show and eases
 * between values after. [content] sits in the middle.
 */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    stroke: Dp = 12.dp,
    color: Color = DA.volt,
    track: Color = DA.surface3,
    content: @Composable () -> Unit = {},
) {
    val speed = LocalSpeed.current
    val animated by animateFloatAsState(
        progress.coerceIn(0f, 1f),
        tween(speed.ms(900).coerceAtLeast(1), easing = EnterEasing),
        label = "ring",
    )
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arcSize = Size(this.size.width - w, this.size.height - w)
            drawArc(track, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
            if (animated > 0f) drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.75f), color, color)),
                -90f, 360f * animated, false, Offset(inset, inset), arcSize,
                style = Stroke(w, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** Thin horizontal progress bar. */
@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier, color: Color = DA.volt, height: Dp = 8.dp) {
    val speed = LocalSpeed.current
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(speed.ms(800).coerceAtLeast(1), easing = EnterEasing), label = "bar")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = androidx.compose.ui.geometry.CornerRadius(this.size.height / 2)
        drawRoundRect(DA.surface3, cornerRadius = r)
        if (animated > 0f) drawRoundRect(color, size = Size(this.size.width * animated, this.size.height), cornerRadius = r)
    }
}

/** Row of equally weighted children with a gap. */
@Composable
fun TileRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
