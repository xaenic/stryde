package com.dailyactive.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.weekStart
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.time.LocalDate

@Composable
fun StatsScreen(nav: Nav) {
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    val year = state.settings.goalYear
    val sessions = state.inYear(year)
    val hours = sessions.sumOf { it.session.durationSec } / 3600
    val meters = sessions.sumOf { it.session.distanceM ?: 0.0 }
    val activeDays = state.activeDays.count { it.year == year }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Your $year", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.slideUp("stats-title")) }
        item {
            TileRow {
                StatTile("$activeDays", "active days", Modifier.weight(1f).scaleUp("t1"), accent = DA.volt)
                StatTile("${sessions.size}", "sessions", Modifier.weight(1f).scaleUp("t2"))
            }
        }
        item {
            TileRow {
                StatTile("$hours h", "moving", Modifier.weight(1f).scaleUp("t3"))
                StatTile(formatDistance(meters, state.settings.useMiles), "distance", Modifier.weight(1f).scaleUp("t4"), accent = DA.sunrise)
            }
        }
        item {
            DACard(Modifier.fillMaxWidth().scaleUp("weeks")) {
                SectionHeader("Last 12 weeks", "Active minutes")
                Spacer(Modifier.height(12.dp))
                WeeklyBars(state.minutesByDay, state.today)
            }
        }
    }
}

/** Minutes per week for the last 12 weeks; bars grow in on first show. */
@Composable
private fun WeeklyBars(minutesByDay: Map<LocalDate, Int>, today: LocalDate) {
    val speed = LocalSpeed.current
    val grow = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(speed.ms(700).coerceAtLeast(1), easing = EnterEasing)) }
    val thisWeek = weekStart(today)
    val weeks = (11 downTo 0).map { back ->
        val start = thisWeek.minusWeeks(back.toLong())
        (0L..6L).sumOf { minutesByDay[start.plusDays(it)] ?: 0 }
    }
    val max = (weeks.maxOrNull() ?: 0).coerceAtLeast(60)
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val gap = 6.dp.toPx()
        val w = (size.width - gap * (weeks.size - 1)) / weeks.size
        weeks.forEachIndexed { i, m ->
            val h = (m / max.toFloat()) * size.height * grow.value
            val x = i * (w + gap)
            drawRoundRect(DA.surface3, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 3))
            if (h > 0f) drawRoundRect(
                if (i == weeks.lastIndex) DA.volt else DA.volt.copy(alpha = 0.55f),
                Offset(x, size.height - h), Size(w, h), CornerRadius(w / 3),
            )
        }
    }
}
