package com.dailyactive.ui.home

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import com.dailyactive.ui.track.StartTrackingButton

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.ActivityType
import com.dailyactive.data.SessionWithPhotos
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.weekStart
import com.dailyactive.ui.Overview
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.ProgressRing
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.tabular
import com.dailyactive.domain.HomeCard
import com.dailyactive.domain.HomeGroup
import com.dailyactive.ui.wellness.rememberHaptics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dailyactive.ui.achievements.AchievementsEntryCard
import com.dailyactive.ui.challenges.ChallengesEntryCard
import com.dailyactive.ui.goals.FreezeBank
import com.dailyactive.ui.goals.IceBlue
import com.dailyactive.ui.goals.LevelCard
import com.dailyactive.ui.goals.PlanCard
import com.dailyactive.ui.goals.weeklyPlan
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.session.TemplatesRow
import com.dailyactive.ui.session.rememberTemplates
import com.dailyactive.ui.timer.TimerPill
import com.dailyactive.ui.timer.rememberStopwatch
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.RollingText
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.popIn
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.HapticOnIncrease
import com.dailyactive.ui.wellness.OnThisDayCard
import com.dailyactive.ui.wellness.StepsCard
import com.dailyactive.ui.wellness.TipCard
import com.dailyactive.ui.wellness.TodayTimelineCard
import com.dailyactive.ui.wellness.WeightCard
import com.dailyactive.ui.wellness.collapsingTitle
import com.dailyactive.ui.wellness.compactTitleBar
import com.dailyactive.ui.wellness.homeGreeting
import com.dailyactive.ui.wellness.rememberMemories
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Bottom padding so content clears the floating bottom bar. */
val BottomBarClearance = 120.dp

@Composable
fun HomeScreen(nav: Nav) {
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    val stopwatch = rememberStopwatch()
    val templates = rememberTemplates()
    val listState = rememberLazyListState()
    val memories = rememberMemories(state)
    val homeLayout = rememberHomeLayout()
    var customizing by rememberSaveable { mutableStateOf(false) }
    val haptics = rememberHaptics()
    HapticOnIncrease(state.freezes.streak, armed = state.loaded)
    val reviewYear = com.dailyactive.domain.homeReviewYear(state.today)?.takeIf { state.inYear(it).isNotEmpty() }

    // Cards that have something to show right now; a group with none left gets no header.
    fun available(card: HomeCard) = when (card) {
        HomeCard.YearReview -> reviewYear != null
        HomeCard.OnThisDay -> memories.isNotEmpty()
        HomeCard.Templates -> templates.isNotEmpty()
        else -> true
    }

    LazyColumn(
        Modifier.fillMaxSize().compactTitleBar(listState, homeGreeting(state.settings.name)).statusBarsPadding(),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("greeting") {
            Greeting(state, Modifier.fillMaxWidth().slideUp("greeting").collapsingTitle(listState))
        }
        if (stopwatch.active) item("timer-pill") { TimerPill(stopwatch, nav) }
        // The one hero card: streak and this week.
        item("streak") { StreakAndWeek(state, Modifier.scaleUp("streak")) }
        item("start-tracking") { StartActivityButton(nav) }

        HomeGroup.entries.forEach { group ->
            val cards = homeLayout.layout.visible(group).filter(::available)
            if (cards.isEmpty()) return@forEach
            // Shortcuts sit right under the start button, so they need no header of their own.
            if (group != HomeGroup.Shortcuts) item("group-${group.name}") { HomeGroupHeader(group) }
            cards.forEach { card ->
                item(card.id) {
                    val m = Modifier.scaleUp(card.id)
                    when (card) {
                        HomeCard.Intervals -> com.dailyactive.ui.intervals.IntervalEntry(nav)
                        HomeCard.Stretch -> com.dailyactive.ui.stretch.StretchEntry(nav)
                        HomeCard.Quick -> QuickLog(state.enabledTypes, onLog = { haptics.press(); nav.logSession(it.id) })
                        HomeCard.Templates -> TemplatesRow(templates, nav)
                        HomeCard.Timeline -> TodayTimelineCard(state, nav, m)
                        HomeCard.Steps -> StepsCard(state.settings.stepGoal, m)
                        HomeCard.Readiness -> com.dailyactive.ui.recovery.ReadinessCard(state, nav, m)
                        HomeCard.Water -> com.dailyactive.ui.recovery.HydrationCard(state, nav, m)
                        HomeCard.Sleep -> com.dailyactive.ui.recovery.SleepCard(state, nav, m)
                        HomeCard.Plan -> PlanCard(state, nav, m)
                        HomeCard.YearReview -> reviewYear?.let { com.dailyactive.ui.review.YearReviewHomeCard(it, nav, m) }
                        HomeCard.Year -> YearCard(state, m)
                        HomeCard.Level -> LevelCard(m)
                        HomeCard.Challenges -> ChallengesEntryCard(nav, m)
                        HomeCard.Achievements -> AchievementsEntryCard(nav, m)
                        HomeCard.OnThisDay -> OnThisDayCard(memories, state, nav, m)
                        HomeCard.Weight -> WeightCard(state.settings.useMiles, state.today, nav, m)
                        HomeCard.Garage -> com.dailyactive.ui.garage.GarageHomeCard(nav, m)
                        HomeCard.Tip -> TipCard(state.today, m)
                    }
                }
            }
        }

        item("recent-h") { SectionHeader(stringResource(R.string.home_recent), modifier = Modifier.padding(top = 12.dp).slideUp("recent-h")) }
        if (state.sessions.isNotEmpty()) {
            items(state.sessions.take(3), key = { it.session.id }) {
                SessionRow(it, state.typesById[it.session.typeId], state.settings.useMiles, Modifier.scaleUp(it.session.id)) {
                    nav.sessionDetail(it.session.id)
                }
            }
        } else if (state.loaded) {
            item("empty") {
                DACard(Modifier.fillMaxWidth().scaleUp("empty"), tone = CardTone.Quiet, padding = 0.dp) {
                    EmptyState(
                        Icons.AutoMirrored.Rounded.DirectionsRun,
                        stringResource(R.string.home_empty_title),
                        stringResource(R.string.home_empty_body),
                    ) {
                        Button(
                            { haptics.press(); nav.logSession() },
                            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.home_empty_action)) }
                    }
                }
            }
        }
        item("customize") { CustomizeHomeButton({ haptics.press(); customizing = true }) }
    }
    if (customizing) CustomizeHomeSheet(homeLayout) { customizing = false }
}

@Composable
private fun Greeting(state: Overview, modifier: Modifier) {
    val hour = LocalTime.now().hour
    val hello = when (hour) { in 4..11 -> stringResource(R.string.home_good_morning); in 12..17 -> stringResource(R.string.home_good_afternoon); else -> stringResource(R.string.home_good_evening) }
    val name = state.settings.name.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""
    Column(modifier) {
        Text(state.today.format(com.dailyactive.ui.i18n.localDate("EEEE, d MMMM")).uppercase(), style = com.dailyactive.ui.theme.Eyebrow)
        Text("$hello$name", style = MaterialTheme.typography.headlineMedium)
        val line = when {
            state.todayActive -> stringResource(R.string.home_today_counts_nice_work)
            state.streak > 0 -> stringResource(R.string.home_keep_streak_alive, state.streak)
            else -> stringResource(R.string.home_one_session_starts_streak)
        }
        Text(line, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
    }
}

@Composable
private fun StreakAndWeek(state: Overview, modifier: Modifier) {
    DACard(modifier.fillMaxWidth(), padding = 20.dp, tone = CardTone.Hero) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.LocalFireDepartment, null,
                        tint = if (state.freezes.streak > 0) DA.sunrise else DA.muted,
                        modifier = Modifier.size(30.dp).pop(state.freezes.streak),
                    )
                    Spacer(Modifier.width(6.dp))
                    RollingText("${state.freezes.streak}", MaterialTheme.typography.displaySmall.tabular(), value = state.freezes.streak)
                }
                Text(stringResource(R.string.home_day_streak), style = MaterialTheme.typography.labelLarge, color = DA.text2)
                Spacer(Modifier.height(4.dp))
                Text(pluralStringResource(R.plurals.home_best_days, state.bestStreak, state.bestStreak), style = MaterialTheme.typography.labelMedium, color = DA.muted)
            }
            ProgressRing(state.week.dayFraction, size = 112.dp, stroke = 11.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${state.week.activeDays}/${state.week.goalDays}", style = MaterialTheme.typography.titleLarge.tabular())
                    Text(stringResource(R.string.home_days_label), style = MaterialTheme.typography.labelSmall, color = DA.muted)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        WeekDots(state)
    }
}

@Composable
private fun WeekDots(state: Overview) {
    val start = weekStart(state.today)
    val plan = weeklyPlan()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (i in 0L..6L) {
            val day = start.plusDays(i)
            val active = day in state.activeDays
            val minutes = state.minutesByDay[day] ?: 0
            val isToday = day == state.today
            val frozen = day in state.freezes.frozenDays
            val planned = plan.isPlanned(day)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    day.dayOfWeek.name.take(1), style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) DA.text else DA.muted,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.size(30.dp).popIn(day.toEpochDay(), i.toInt()).pop(active, active).clip(CircleShape).background(
                        when {
                            active -> DA.volt
                            frozen -> IceBlue
                            minutes > 0 -> DA.volt.copy(alpha = 0.3f)
                            isToday -> DA.surface3
                            else -> DA.surface2
                        },
                    ).then(if (planned && !active && !frozen) Modifier.border(2.dp, DA.volt.copy(alpha = 0.75f), CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) { if (frozen) Icon(Icons.Rounded.AcUnit, stringResource(R.string.home_streak_freeze), tint = DA.bg, modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

@Composable
private fun YearCard(state: Overview, modifier: Modifier) {
    val year = state.settings.goalYear
    val today = state.today
    DACard(modifier.fillMaxWidth()) {
        if (today.year < year) {
            val days = ChronoUnit.DAYS.between(today, LocalDate.of(year, 1, 1))
            SectionHeader(stringResource(R.string.home_countdown), pluralStringResource(R.plurals.home_days_to_year, days.toInt(), days, year))
            Text(
                stringResource(R.string.home_warm_up_note, year),
                style = MaterialTheme.typography.bodyMedium, color = DA.text2,
            )
        } else {
            val sessions = state.inYear(year)
            val activeDays = state.activeDays.count { it.year == year }
            val km = sessions.sumOf { it.session.distanceM ?: 0.0 } / 1000.0
            SectionHeader(stringResource(R.string.home_goal, year), pluralStringResource(R.plurals.home_of_active_days, state.settings.yearGoalDays, activeDays, state.settings.yearGoalDays))
            Spacer(Modifier.height(10.dp))
            ProgressBar(activeDays / state.settings.yearGoalDays.coerceAtLeast(1).toFloat())
            Spacer(Modifier.height(12.dp))
            Row {
                Text(stringResource(R.string.home_distance), style = MaterialTheme.typography.labelMedium, color = DA.muted, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.home_km_of_goal, km.toInt(), state.settings.yearGoalKm), style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(6.dp))
            ProgressBar((km / state.settings.yearGoalKm.coerceAtLeast(1)).toFloat(), color = DA.sunrise)
        }
    }
}

@Composable
private fun QuickLog(types: List<ActivityType>, onLog: (ActivityType) -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.home_quick_log), modifier = Modifier.slideUp("quick-h"))
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("quick-row")) {
            items(types, key = { it.id }) { type ->
                DACard(Modifier.heightIn(min = 56.dp), onClick = { onLog(type) }, padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ActivityBadge(type, size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(type.name, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable
fun SessionRow(item: SessionWithPhotos, type: ActivityType?, miles: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val s = item.session
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActivityBadge(type, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(com.dailyactive.ui.titles.activityTitleText(s, type), style = MaterialTheme.typography.titleMedium)
                val date = LocalDate.ofEpochDay(s.epochDay).format(com.dailyactive.ui.i18n.localDate("EEE d MMM"))
                val extra = listOfNotNull(s.place.takeIf { it.isNotBlank() }, if (item.photos.isNotEmpty()) pluralStringResource(R.plurals.home_photos, item.photos.size, item.photos.size) else null)
                Text((listOf(date) + extra).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatDuration(s.durationSec), style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold)
                s.distanceM?.let { Text(formatDistance(it, miles), style = MaterialTheme.typography.bodySmall.tabular(), color = type?.tint ?: DA.text2) }
            }
            com.dailyactive.ui.map.RouteThumbnail(s.id, s.startAt, Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun Modifier.breathe(idle: Boolean): Modifier {
    val duration = LocalSpeed.current.ms(1800)
    if (!idle || duration == 0) return this
    val scale by rememberInfiniteTransition(label = "Idle start button").animateFloat(
        1f, 1.015f,
        infiniteRepeatable(tween(duration, easing = MoveEasing), RepeatMode.Reverse),
        label = "Breath",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Today's one big action: start recording, or go back to the recording in progress. */
@Composable
private fun StartActivityButton(nav: Nav) {
    val live by com.dailyactive.platform.tracking.Tracking.live.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    Button(
        { haptics.press(); nav.track(null) },
        colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
        modifier = Modifier.fillMaxWidth().height(60.dp).scaleUp("start-tracking").breathe(live == null),
    ) {
        Icon(if (live != null) Icons.Rounded.MyLocation else Icons.Rounded.PlayArrow, null)
        Spacer(Modifier.width(10.dp))
        Text(
            if (live != null) stringResource(R.string.track_view_tracking) else stringResource(R.string.home_start_activity),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
