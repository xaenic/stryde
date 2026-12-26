package com.dailyactive.ui.recovery

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.formatWater
import com.dailyactive.domain.hydrationProgress
import com.dailyactive.ui.Overview
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.HapticOnIncrease
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

/** Home card: a bottle filling toward today's water goal, with glass / bottle / custom quick-adds. */
@Composable
fun HydrationCard(overview: Overview, nav: Nav, modifier: Modifier = Modifier) {
    val data = rememberHydration(overview) ?: return
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val speed = LocalSpeed.current
    var custom by rememberSaveable { mutableStateOf(false) }
    val reached = data.todayMl >= data.goalMl
    val shown by animateIntAsState(data.todayMl, tween(speed.ms(900).coerceAtLeast(1), easing = EnterEasing), label = "water-ml")
    HapticOnIncrease(if (reached) 1 else 0, armed = true)

    fun add(ml: Int) {
        haptics.confirm()
        scope.launch { graph.hydration.add(ml) }
    }

    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Hydration) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WaterBottle(
                hydrationProgress(data.todayMl, data.goalMl),
                Modifier.size(width = 70.dp, height = 116.dp),
                reached = reached,
                description = stringResource(R.string.rec_bottle_a11y, formatWater(data.todayMl), formatWater(data.goalMl)),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.rec_water_eyebrow), style = Eyebrow)
                Text(
                    formatWater(shown), style = MaterialTheme.typography.displaySmall,
                    color = if (reached) DA.volt else DA.text, modifier = Modifier.pop(data.todayMl),
                )
                Text(stringResource(R.string.rec_of_goal_today, formatWater(data.goalMl)), style = MaterialTheme.typography.labelLarge, color = DA.text2)
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        reached -> stringResource(R.string.rec_water_goal_reached)
                        data.activeBonus -> stringResource(R.string.rec_includes_extra, formatWater(data.settings.activeExtraMl))
                        else -> stringResource(R.string.well_to_go, formatWater(data.goalMl - data.todayMl))
                    },
                    style = MaterialTheme.typography.labelMedium, color = DA.muted,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickAdd(Icons.Rounded.LocalDrink, stringResource(R.string.rec_glass), data.settings.glassMl, Modifier.weight(1f)) { add(data.settings.glassMl) }
            QuickAdd(Icons.Rounded.WaterDrop, stringResource(R.string.rec_bottle), data.settings.bottleMl, Modifier.weight(1f)) { add(data.settings.bottleMl) }
            FilledTonalButton(
                { custom = true },
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = DA.surface2, contentColor = DA.text),
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.rec_custom))
            }
        }
    }
    if (custom) WaterAmountSheet(data.settings.glassMl, onDismiss = { custom = false }) { ml ->
        custom = false
        add(ml)
    }
}

@Composable
private fun QuickAdd(icon: ImageVector, label: String, ml: Int, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(
        onClick, modifier,
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = DA.sky.copy(alpha = 0.16f), contentColor = DA.sky),
    ) {
        Icon(icon, label, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("+${formatWater(ml)}", style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(end = 2.dp))
    }
}
