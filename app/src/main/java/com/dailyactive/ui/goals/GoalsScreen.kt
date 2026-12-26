package com.dailyactive.ui.goals

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.settings.Stepper
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** Plan and per-activity goals on one screen, opened from Home's plan card. */
@Composable
fun GoalsScreen(nav: Nav) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.goals_title), onBack = { nav.back() })
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("plan") { WeeklyPlanGroup(Modifier.scaleUp("goals-plan")) }
            item("type-goals") { TypeGoalsGroup(Modifier.scaleUp("goals-types")) }
        }
    }
}

/** Settings → Goals per activity: "Jog 3× per week". 0 turns a goal off. */
@Composable
fun TypeGoalsGroup(modifier: Modifier = Modifier) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val goals = gameState().typeGoalSettings
    val engine = appGraph().gamification
    val scope = rememberCoroutineScope()
    val types = overview.enabledTypes.filter { it.countsAsActive }
    Group(stringResource(R.string.goals_goals_per_activity), modifier) {
        Text(stringResource(R.string.goals_per_activity_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
        Spacer(Modifier.height(6.dp))
        if (types.isEmpty()) Text(stringResource(R.string.goals_per_activity_empty), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
        types.forEach { type ->
            val n = goals[type.id] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActivityBadge(type, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f).pop(n)) {
                    Stepper(
                        type.name, if (n == 0) stringResource(R.string.settings_off) else stringResource(R.string.goals_times_per_week, n),
                        onMinus = { scope.launch { engine.setTypeGoal(type.id, (n - 1).coerceAtLeast(0)) } },
                        onPlus = { scope.launch { engine.setTypeGoal(type.id, (n + 1).coerceAtMost(14)) } },
                    )
                }
            }
        }
    }
}

/** Settings → Weekly plan: the days you mean to be active, each with an optional activity. Repeats weekly. */
@Composable
fun WeeklyPlanGroup(modifier: Modifier = Modifier) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val plan = gameState().plan
    val engine = appGraph().gamification
    val scope = rememberCoroutineScope()
    val types = overview.enabledTypes.filter { it.countsAsActive }
    Group(stringResource(R.string.goals_weekly_plan), modifier) {
        Text(stringResource(R.string.goals_weekly_plan_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DayOfWeek.entries.forEach { day ->
                val planned = day in plan.days
                Box(
                    Modifier.size(40.dp).pop(planned).clip(CircleShape)
                        .background(if (planned) DA.volt else DA.surface2)
                        .border(1.dp, if (planned) DA.volt else DA.line, CircleShape)
                        .clickable(onClickLabel = day.getDisplayName(TextStyle.FULL, Locale.getDefault())) {
                            scope.launch { engine.setPlanned(day, !planned, plan.days[day]) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.titleSmall,
                        color = if (planned) DA.voltInk else DA.text2,
                    )
                }
            }
        }
        if (plan.days.isNotEmpty()) Spacer(Modifier.height(12.dp))
        plan.days.keys.sorted().forEach { day ->
            val chosen = plan.days[day]
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(day.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("plan-${day.name}")) {
                    item("any") { PlanChip(stringResource(R.string.goals_any), chosen == null, DA.volt) { scope.launch { engine.setPlanned(day, true, null) } } }
                    items(types, key = { it.id }) { t ->
                        PlanChip(t.name, chosen == t.id, t.tint) { scope.launch { engine.setPlanned(day, true, t.id) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanChip(label: String, selected: Boolean, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.pop(selected, selected).clip(shape)
            .background(if (selected) color.copy(alpha = 0.2f) else DA.surface2)
            .border(1.dp, if (selected) color else DA.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) DA.text else DA.text2) }
}
