package com.dailyactive.ui.achievements

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyactive.data.AchievementStatus
import com.dailyactive.domain.AchievementCategory
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.goals.GrowRing
import com.dailyactive.ui.goals.gameState
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AchievementsScreen(nav: Nav) {
    val game = gameState()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.ach_achievements), onBack = { nav.back() })
        LazyVerticalGrid(
            GridCells.Fixed(3),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("summary", span = { GridItemSpan(maxLineSpan) }) { Summary(game.unlockedCount, game.achievements.size, game.level.level, Modifier.scaleUp("ach-summary")) }
            for (category in AchievementCategory.entries) {
                val list = game.achievements.filter { it.achievement.category == category }
                if (list.isEmpty()) continue
                item("h-${category.name}", span = { GridItemSpan(maxLineSpan) }) {
                    SectionHeader(
                        tr(category.label), modifier = Modifier.padding(top = 8.dp).slideUp("ach-h-${category.name}"),
                        trailing = { Text("${list.count { it.unlocked }} / ${list.size}", style = MaterialTheme.typography.labelMedium, color = DA.muted) },
                    )
                }
                items(list, key = { it.achievement.id }) { status ->
                    BadgeCell(status, Modifier.scaleUp("ach-${status.achievement.id}")) { selected = status.achievement.id }
                }
            }
        }
    }

    selected?.let { id ->
        game.achievements.firstOrNull { it.achievement.id == id }?.let { AchievementSheet(it) { selected = null } }
    }
}

@Composable
private fun Summary(unlocked: Int, total: Int, level: Int, modifier: Modifier) {
    DACard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GrowRing(if (total == 0) 0f else unlocked / total.toFloat(), size = 84.dp, stroke = 9.dp) {
                Text("${if (total == 0) 0 else (unlocked * 100f / total).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ach_badges_eyebrow), style = Eyebrow)
                Text(stringResource(R.string.ach_of_unlocked, unlocked, total), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.ach_level_bonus, level), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
        }
    }
}

@Composable
private fun BadgeCell(status: AchievementStatus, modifier: Modifier, onClick: () -> Unit) {
    val a = status.achievement
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = tr(a.title), onClick = onClick)
            .background(if (status.unlocked) DA.surface else DA.bg2)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Medallion(badgeIcon(a.icon), MedalStyles.forTier(a.tier), size = 72.dp, locked = !status.unlocked, contentDescription = tr(a.title))
        Spacer(Modifier.height(8.dp))
        Text(
            tr(a.title), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = if (status.unlocked) DA.text else DA.text2,
            modifier = Modifier.height(34.dp),
        )
        if (status.unlocked) {
            Text(formatUnlockDate(status.unlockedAt!!), style = MaterialTheme.typography.labelSmall, color = DA.volt)
        } else {
            ProgressBar(status.progress.fraction, Modifier.padding(horizontal = 4.dp), color = DA.muted, height = 5.dp)
            Spacer(Modifier.height(4.dp))
            Text(progressLabel(status, short = true), style = MaterialTheme.typography.labelSmall, color = DA.muted, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AchievementSheet(status: AchievementStatus, onDismiss: () -> Unit) {
    val a = status.achievement
    val speed = LocalSpeed.current
    val shine = remember { Animatable(0f) }
    LaunchedEffect(status.unlocked, speed) {
        if (status.unlocked && speed > 0f) {
            shine.snapTo(0f)
            shine.animateTo(1f, tween(speed.ms(1100), delayMillis = speed.ms(250), easing = MoveEasing))
        }
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DA.surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Medallion(
                badgeIcon(a.icon), MedalStyles.forTier(a.tier), size = 148.dp, locked = !status.unlocked,
                shine = if (status.unlocked && speed > 0f) shine.value else -1f, contentDescription = tr(a.title),
            )
            Spacer(Modifier.height(16.dp))
            Text("${tr(a.tier.label)} · ${tr(a.category.label)}".uppercase(), style = Eyebrow)
            Spacer(Modifier.height(4.dp))
            Text(tr(a.title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(tr(a.description), style = MaterialTheme.typography.bodyLarge, color = DA.text2, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            if (status.unlocked) {
                Text(stringResource(R.string.ach_unlocked, formatUnlockDate(status.unlockedAt!!, long = true)), style = MaterialTheme.typography.titleSmall, color = DA.volt)
            } else {
                ProgressBar(status.progress.fraction, color = MedalStyles.forTier(a.tier).glow)
                Spacer(Modifier.height(8.dp))
                Text(progressLabel(status, short = false), style = MaterialTheme.typography.titleSmall, color = DA.text2)
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.clip(RoundedCornerShape(50)).background(DA.volt.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(stringResource(R.string.ach_xp, a.tier.bonusXp), style = MaterialTheme.typography.labelLarge, color = DA.volt)
            }
        }
    }
}

/** "3 / 7 days", "12.4 / 50 km", or "Not yet" for one-off badges. */
private fun progressLabel(status: AchievementStatus, short: Boolean): String {
    val a = status.achievement
    if (a.target <= 1.0 && a.unit.isEmpty()) return if (short) appString(R.string.ach_not_yet) else appString(R.string.ach_not_unlocked_yet)
    fun fmt(v: Double) = if (a.unit == "km" || a.unit == "h") String.format(Locale.getDefault(), if (v < 100) "%.1f" else "%.0f", v) else v.toInt().toString()
    val value = minOf(status.progress.value, a.target)
    return if (short) "${fmt(value)} / ${fmt(a.target)}" else appString(R.string.ach_progress, fmt(value), fmt(a.target), a.unit)
}

private fun formatUnlockDate(millis: Long, long: Boolean = false): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(com.dailyactive.ui.i18n.localDate(if (long) "d MMMM yyyy" else "d MMM yyyy"))
