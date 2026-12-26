package com.dailyactive.ui.goals

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.Overview
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.iconFor
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.slideIn

/** Level chip and XP bar for Home. */
@Composable
fun LevelCard(modifier: Modifier = Modifier) {
    val level = gameState().level
    DACard(modifier.fillMaxWidth(), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)).background(DA.volt).pop(level.level),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.goals_level_badge), style = MaterialTheme.typography.labelSmall, color = DA.voltInk, fontWeight = FontWeight.ExtraBold)
                Text("${level.level}", style = MaterialTheme.typography.titleLarge, color = DA.voltInk)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(com.dailyactive.ui.i18n.tr(level.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.goals_xp, level.xp), style = MaterialTheme.typography.labelMedium, color = DA.muted)
                }
                Spacer(Modifier.height(6.dp))
                ProgressBar(level.fraction, color = DA.volt)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.goals_xp_to_level, level.toNext, level.level + 1), style = MaterialTheme.typography.labelSmall, color = DA.muted)
            }
        }
    }
}

/**
 * Today's plan line ("Planned today: Hiking" or "Rest day 🌿") and a small ring per activity goal.
 * Taps open the Goals screen. With nothing set up it invites you to plan.
 */
@Composable
fun PlanCard(state: Overview, nav: Nav, modifier: Modifier = Modifier) {
    val game = gameState()
    val plan = game.plan
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Goals) }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val entry = plan.entryFor(state.today)
            val (icon, tint) = when {
                plan.isEmpty -> Icons.Rounded.EventAvailable to DA.muted
                entry == null -> Icons.Rounded.Spa to DA.good
                else -> Icons.Rounded.EventAvailable to DA.volt
            }
            Box(Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.goals_this_weeks_plan), style = Eyebrow)
                val line = when {
                    plan.isEmpty -> stringResource(R.string.goals_plan_your_week)
                    entry == null -> stringResource(R.string.goals_rest_day)
                    else -> stringResource(R.string.goals_planned_today) + (entry.typeId?.let { state.typesById[it]?.name } ?: stringResource(R.string.goals_any_activity))
                }
                Text(line, style = MaterialTheme.typography.titleMedium, modifier = Modifier.pop(line))
                val sub = when {
                    plan.isEmpty -> stringResource(R.string.goals_plan_empty)
                    entry != null && state.todayActive -> stringResource(R.string.goals_done_for_today)
                    else -> pluralStringResource(R.plurals.goals_planned_days, plan.days.size, plan.days.size)
                }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
        if (game.typeGoals.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).slideIn("type-rings"),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                game.typeGoals.forEach { goal ->
                    val type = state.typesById[goal.typeId]
                    val color = type?.tint ?: DA.volt
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GrowRing(goal.fraction, size = 54.dp, stroke = 5.dp, color = color, modifier = Modifier.pop(goal.met, goal.met)) {
                            Icon(iconFor(type?.icon ?: "bolt"), type?.name, tint = color, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${goal.done}/${goal.perWeek}", style = MaterialTheme.typography.labelMedium,
                            color = if (goal.met) color else DA.text2, modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
            }
        }
    }
}
