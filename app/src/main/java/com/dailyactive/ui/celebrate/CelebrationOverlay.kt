package com.dailyactive.ui.celebrate

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.Celebration
import com.dailyactive.domain.levelTitle
import com.dailyactive.ui.achievements.MedalStyle
import com.dailyactive.ui.achievements.MedalStyles
import com.dailyactive.ui.achievements.Medallion
import com.dailyactive.ui.achievements.badgeIcon
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.overshoot
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle

/** What one celebration says and shows. */
private data class Moment(
    val eyebrow: String,
    val title: String,
    val body: String,
    val style: MedalStyle,
    val icon: androidx.compose.ui.graphics.vector.ImageVector?,
    val chip: String? = null,
    val centerText: String? = null,
)

private fun Celebration.moment(): Moment = when (this) {
    is Celebration.Badge -> Moment(
        appString(R.string.celebrate_badge_unlocked), tr(achievement.title), tr(achievement.description),
        MedalStyles.forTier(achievement.tier), badgeIcon(achievement.icon),
        chip = appString(R.string.celebrate_tier_xp, com.dailyactive.ui.i18n.tr(achievement.tier.label), achievement.tier.bonusXp),
    )
    is Celebration.WeekGoal -> Moment(
        appString(R.string.celebrate_weekly_goal), appString(R.string.celebrate_goal_reached), appPlural(R.plurals.celebrate_week_days, days, days),
        MedalStyles.volt, Icons.Rounded.Flag,
    )
    is Celebration.Streak -> Moment(
        appString(R.string.celebrate_streak), appString(R.string.celebrate_day_streak, days), appPlural(R.plurals.celebrate_days_running, days, days),
        MedalStyles.ember, Icons.Rounded.LocalFireDepartment,
    )
    is Celebration.LevelUp -> Moment(
        appString(R.string.celebrate_level_up), appString(R.string.celebrate_level, level), appString(R.string.celebrate_level_title, tr(levelTitle(level))),
        MedalStyles.gold, null, centerText = "$level",
    )
    is Celebration.NewRecords -> com.dailyactive.ui.records.recordCelebrationText(this).let {
        Moment(it.eyebrow, it.title, it.body, MedalStyles.gold, Icons.Rounded.EmojiEvents, chip = it.chip)
    }
}

/**
 * Shows queued celebrations from the gamification engine one after another, over everything.
 * Tap (or Back) dismisses the current one. With motion off it's a plain card instead.
 */
@Composable
fun CelebrationHost() {
    val engine = appGraph().gamification
    val queue by engine.celebrations.collectAsStateWithLifecycle()
    val current = queue.firstOrNull() ?: return
    val speed = LocalSpeed.current
    val dismiss = { engine.dismiss(current.key) }
    BackHandler(onBack = dismiss)
    key(current.key) {
        if (speed == 0f) CelebrationCard(current.moment(), queue.size - 1, dismiss)
        else CelebrationFull(current.moment(), queue.size - 1, current.key.hashCode(), speed, dismiss)
    }
}

@Composable
private fun CelebrationFull(m: Moment, more: Int, seed: Int, speed: Float, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val scrim = remember { Animatable(0f) }
    val medal = remember { Animatable(0f) }
    val shine = remember { Animatable(0f) }
    val text = remember { Animatable(0f) }
    var leaving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        launch { scrim.animateTo(1f, tween(speed.ms(380), easing = EnterEasing)) }
        launch { medal.animateTo(1f, tween(speed.ms(720), delayMillis = speed.ms(80), easing = overshoot(2.2f))) }
        launch { text.animateTo(1f, tween(speed.ms(480), delayMillis = speed.ms(320), easing = EnterEasing)) }
        shine.animateTo(1f, tween(speed.ms(950), delayMillis = speed.ms(650), easing = MoveEasing))
    }

    fun leave() {
        if (leaving) return
        leaving = true
        scope.launch {
            val a = async { scrim.animateTo(0f, tween(speed.ms(280), easing = MoveEasing)) }
            text.animateTo(0f, tween(speed.ms(160)))
            a.await()
            onDone()
        }
    }

    // The whole moment rises from the bottom as one panel and drops back down when dismissed.
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { translationY = (1f - scrim.value) * size.height }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = stringResource(R.string.action_continue)) { leave() },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().background(DA.bg.copy(alpha = 0.92f)))
        Confetti(Modifier.fillMaxSize(), seed = seed, speed = speed)
        Column(
            Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Medallion(
                m.icon, m.style, size = 176.dp, shine = if (shine.value in 0.001f..0.999f) shine.value else -1f,
                modifier = Modifier.graphicsLayer {
                    val s = medal.value.coerceAtLeast(0f)
                    scaleX = s
                    scaleY = s
                    rotationZ = (1f - medal.value) * -24f
                },
            ) { m.centerText?.let { CenterNumber(it, m.style) } }
            Spacer(Modifier.height(28.dp))
            // Text rises from behind its own edge (a mask, not a fade).
            Column(
                Modifier.clipToBounds().graphicsLayer {
                    translationY = (1f - text.value) * size.height
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { MomentText(m) }
        }
        Text(
            if (more > 0) stringResource(R.string.celebrate_tap_more, more) else stringResource(R.string.celebrate_tap_to_continue),
            style = MaterialTheme.typography.labelLarge, color = DA.text2,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 40.dp)
                .clipToBounds().graphicsLayer { translationY = (1f - text.value) * size.height },
        )
    }
}

/** Motion off: a still card with a button, like a dialog. */
@Composable
private fun CelebrationCard(m: Moment, more: Int, onDone: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(DA.bg.copy(alpha = 0.8f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        DACard(Modifier.width(320.dp).padding(8.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Medallion(m.icon, m.style, size = 120.dp) { m.centerText?.let { CenterNumber(it, m.style) } }
                Spacer(Modifier.height(18.dp))
                MomentText(m)
                Spacer(Modifier.height(20.dp))
                Button(
                    onDone, colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (more > 0) stringResource(R.string.celebrate_next_more, more) else stringResource(R.string.action_continue), style = MaterialTheme.typography.titleSmall) }
            }
        }
    }
}

@Composable
private fun MomentText(m: Moment) {
    Text(m.eyebrow.uppercase(), style = Eyebrow)
    Spacer(Modifier.height(6.dp))
    Text(m.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(6.dp))
    Text(m.body, style = MaterialTheme.typography.bodyLarge, color = DA.text2, textAlign = TextAlign.Center)
    m.chip?.let {
        Spacer(Modifier.height(14.dp))
        Box(Modifier.clip(RoundedCornerShape(50)).background(m.style.glow.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(it, style = MaterialTheme.typography.labelLarge, color = m.style.light)
        }
    }
}

@Composable
private fun CenterNumber(text: String, style: MedalStyle) {
    Text(text, style = TextStyle(fontFamily = DAFonts.display, fontWeight = FontWeight.ExtraBold, fontSize = 52.sp), color = style.light)
}
