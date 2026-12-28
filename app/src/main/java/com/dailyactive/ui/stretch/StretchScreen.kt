package com.dailyactive.ui.stretch

import android.view.View
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.HoldLength
import com.dailyactive.domain.Stretch
import com.dailyactive.domain.StretchRoutine
import com.dailyactive.domain.StretchRoutines
import com.dailyactive.domain.StretchRun
import com.dailyactive.domain.StretchSide
import com.dailyactive.domain.formatClock
import com.dailyactive.domain.planSeconds
import com.dailyactive.domain.stretchPlan
import com.dailyactive.domain.stretchPosition
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.timer.rememberNow
import com.dailyactive.ui.wellness.rememberHaptics
import java.time.Instant
import java.time.ZoneId

/** Today's shortcut into the stretching routines. */
@Composable
fun StretchEntry(nav: Nav) {
    DACard(Modifier.fillMaxWidth().scaleUp("stretch-entry"), onClick = { nav.stretch() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SelfImprovement, null, tint = DA.sky)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.stretch_entry), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.stretch_entry_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}

private val RunSaver = listSaver<StretchRun?, Long>(
    save = { run -> run?.let { listOf(it.startedAt, it.activeMs, it.offsetMs, it.runningSince ?: -1L) } ?: emptyList() },
    restore = { v -> if (v.size < 4) null else StretchRun(v[0], v[1], v[2], v[3].takeIf { it >= 0 }) },
)

@Composable
fun StretchScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    // Suggest from today's latest session: legs after a run or hike, a reset after a ride.
    val zone = ZoneId.systemDefault()
    val lastToday = overview.sessions.map { it.session }
        .filter { Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalDate() == overview.today }
        .maxByOrNull { it.startAt }?.typeId
    val suggested = StretchRoutines.suggestedAfter(lastToday)

    var routineId by rememberSaveable { mutableStateOf<String?>(null) }
    var lengthId by rememberSaveable { mutableStateOf(HoldLength.Standard.id) }
    var run by rememberSaveable(stateSaver = RunSaver) { mutableStateOf<StretchRun?>(null) }
    // Seconds actually spent, once the routine ends; -1 while choosing or stretching.
    var finishedSec by rememberSaveable { mutableStateOf(-1) }
    var finishedStart by rememberSaveable { mutableStateOf(0L) }

    val routine = routineId?.let(StretchRoutines::of) ?: suggested
    val length = HoldLength.of(lengthId)
    val plan = remember(routine, length) { stretchPlan(routine, length) }

    fun finish(now: Long) {
        val r = run ?: return
        finishedStart = r.startedAt
        finishedSec = r.loggedSeconds(now)
        run = null
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.stretch_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (run != null) TextButton({ finish(System.currentTimeMillis()) }) { Text(stringResource(R.string.stretch_end), color = DA.muted) }
        }
        val current = run
        when {
            current != null -> Player(routine, plan, current, onChange = { run = it }, onFinish = ::finish)
            finishedSec >= 0 -> Finished(
                finishedSec,
                onLog = { nav.finishTimer(finishedStart, finishedSec.coerceAtLeast(60)) },
                onDone = { nav.back() },
            )
            else -> Chooser(
                routine, suggested, length, plan,
                onRoutine = { routineId = it.id },
                onLength = { lengthId = it.id },
                onStart = { run = StretchRun(startedAt = System.currentTimeMillis()) },
            )
        }
    }
}

@Composable
private fun Chooser(
    routine: StretchRoutine,
    suggested: StretchRoutine,
    length: HoldLength,
    plan: List<com.dailyactive.domain.StretchStep>,
    onRoutine: (StretchRoutine) -> Unit,
    onLength: (HoldLength) -> Unit,
    onStart: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("hero") {
            DACard(Modifier.fillMaxWidth().scaleUp("stretch-hero"), tone = CardTone.Hero, padding = 20.dp) {
                if (routine == suggested) Text(stringResource(R.string.stretch_suggested).uppercase(), style = Eyebrow.copy(color = DA.volt))
                Text(stringResource(routine.title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.pop(routine.id))
                Spacer(Modifier.height(4.dp))
                Text(stringResource(routine.body), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.stretch_summary, minutesLabel(planSeconds(plan)), routine.stretches.size),
                    style = MaterialTheme.typography.titleMedium.tabular(), color = DA.volt,
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.stretch_hold).uppercase(), style = Eyebrow)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk)
                    HoldLength.entries.forEach { option ->
                        FilterChip(
                            option == length, { onLength(option) },
                            { Text(stringResource(option.label)) },
                            Modifier.pop(option == length), colors = colors,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onStart,
                    colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.stretch_start), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item("routines-header") {
            Text(stringResource(R.string.stretch_routines).uppercase(), style = Eyebrow, modifier = Modifier.padding(top = 12.dp).slideUp("stretch-routines"))
        }
        itemsIndexed(StretchRoutines.all.filter { it != routine }, key = { _, r -> "routine-${r.id}" }) { i, r ->
            val minutes = minutesLabel(planSeconds(stretchPlan(r, length)))
            DACard(Modifier.fillMaxWidth().scaleUp("routine-${r.id}", i), onClick = { onRoutine(r) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(r.title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(r.body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(minutes, style = MaterialTheme.typography.labelLarge.tabular(), color = DA.text2)
                }
            }
        }
        item("steps-header") {
            Text(stringResource(R.string.stretch_in_this_routine).uppercase(), style = Eyebrow, modifier = Modifier.padding(top = 12.dp).slideUp("stretch-steps"))
        }
        itemsIndexed(routine.stretches, key = { _, s -> "step-${routine.id}-${s.id}" }) { i, s ->
            val hold = plan.first { it.stretch == s }.holdSec
            DACard(Modifier.fillMaxWidth().scaleUp("step-${routine.id}-${s.id}", i), tone = CardTone.Quiet, padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium.tabular(), color = DA.sky, modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(s.title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(s.cue), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (s.bothSides) stringResource(R.string.stretch_seconds_each_side, hold) else stringResource(R.string.stretch_seconds, hold),
                        style = MaterialTheme.typography.labelMedium.tabular(), color = DA.text2,
                    )
                }
            }
        }
        item("note") {
            Text(
                stringResource(R.string.stretch_note), style = MaterialTheme.typography.bodySmall, color = DA.muted,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).slideUp("stretch-note"),
            )
        }
    }
}

@Composable
private fun Player(
    routine: StretchRoutine,
    plan: List<com.dailyactive.domain.StretchStep>,
    run: StretchRun,
    onChange: (StretchRun) -> Unit,
    onFinish: (Long) -> Unit,
) {
    val haptics = rememberHaptics()
    val now = rememberNow(run.running)
    val position = stretchPosition(plan, run.position(now))
    KeepScreenOn(LocalView.current)

    // A tick when a hold starts or a new stretch begins, so you can stretch without watching.
    LaunchedEffect(position.index, position.preparing) { if (run.running && run.position(System.currentTimeMillis()) > 500) haptics.tick() }
    LaunchedEffect(position.done) { if (position.done) { haptics.confirm(); onFinish(System.currentTimeMillis()) } }
    if (position.done) return

    val step = plan[position.index]
    val next = plan.getOrNull(position.index + 1)
    val phase = when {
        !run.running -> stringResource(R.string.stretch_paused)
        !position.preparing -> stringResource(R.string.stretch_holding)
        step.side == StretchSide.Right -> stringResource(R.string.stretch_switch_sides)
        else -> stringResource(R.string.stretch_get_ready)
    }
    val accent = when {
        !run.running -> DA.sunrise
        position.preparing -> DA.sky
        else -> DA.volt
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${stringResource(routine.title)} · ${stringResource(R.string.stretch_step_of, position.index + 1, plan.size)}".uppercase(),
            style = Eyebrow, modifier = Modifier.padding(top = 8.dp).slideUp("stretch-play-head"),
        )
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(phase.uppercase(), style = Eyebrow.copy(color = accent))
            Spacer(Modifier.height(16.dp))
            PhaseRing(position.phaseFraction, accent, Modifier.scaleUp("stretch-ring").pop(position.index)) {
                Text(
                    formatClock(position.remainingMs + 999),
                    style = MaterialTheme.typography.displayLarge.tabular(),
                    color = if (position.preparing) DA.text2 else DA.text,
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(stringResource(step.stretch.title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            step.side?.let {
                Text(
                    stringResource(if (it == StretchSide.Left) R.string.stretch_left else R.string.stretch_right),
                    style = MaterialTheme.typography.titleSmall, color = DA.sky,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(step.stretch.cue), style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                next?.let { n ->
                    val name = stringResource(n.stretch.title)
                    stringResource(R.string.stretch_next, if (n.stretch == step.stretch) stringResource(R.string.stretch_right) else name)
                } ?: stringResource(R.string.stretch_last),
                style = MaterialTheme.typography.labelLarge, color = DA.muted,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 20.dp).slideUp("stretch-controls"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(Icons.Rounded.SkipPrevious, R.string.stretch_previous) {
                haptics.press(); onChange(run.previous(plan, System.currentTimeMillis()))
            }
            Button(
                {
                    val t = System.currentTimeMillis()
                    haptics.toggle(!run.running)
                    onChange(if (run.running) run.pause(t) else run.resume(t))
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (run.running) DA.surface2 else DA.volt,
                    contentColor = if (run.running) DA.text else DA.voltInk,
                ),
                modifier = Modifier.weight(1f).height(60.dp).pop(run.running),
            ) {
                Icon(if (run.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(if (run.running) R.string.action_pause else R.string.action_resume),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            ControlButton(Icons.Rounded.SkipNext, R.string.stretch_skip) {
                haptics.press(); onChange(run.next(plan, System.currentTimeMillis()))
            }
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, @StringRes label: Int, onClick: () -> Unit) {
    Button(
        onClick,
        colors = ButtonDefaults.buttonColors(containerColor = DA.surface2, contentColor = DA.text),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(60.dp),
    ) { Icon(icon, stringResource(label)) }
}

/** Counts down the current phase. Drawn straight from the clock so it never lags behind the numbers. */
@Composable
private fun PhaseRing(fraction: Float, color: androidx.compose.ui.graphics.Color, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(260.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(260.dp)) {
            val w = 16.dp.toPx()
            val inset = w / 2
            val arc = Size(size.width - w, size.height - w)
            drawArc(DA.surface3, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            val left = (1f - fraction).coerceIn(0f, 1f)
            if (left > 0f) drawArc(color, -90f, 360f * left, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
private fun Finished(seconds: Int, onLog: () -> Unit, onDone: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DACard(Modifier.fillMaxWidth().scaleUp("stretch-done"), tone = CardTone.Hero, padding = 24.dp) {
            Icon(Icons.Rounded.SelfImprovement, null, tint = DA.volt, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.stretch_done_title), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
            Text(formatClock(seconds * 1000L), style = MaterialTheme.typography.displayMedium.tabular(), color = DA.volt)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.stretch_done_body, formatClock(seconds * 1000L)), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
            Spacer(Modifier.height(20.dp))
            Button(
                onLog,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.stretch_log_it), style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(8.dp))
            TextButton(onDone, Modifier.fillMaxWidth()) { Text(stringResource(R.string.stretch_done), color = DA.text2) }
        }
    }
}

/** The routine is followed from across the room, so the screen stays awake while it plays. */
@Composable
private fun KeepScreenOn(view: View) {
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun minutesLabel(seconds: Int): String = stringResource(R.string.stretch_minutes, (seconds + 59) / 60)

private val StretchRoutine.title: Int @StringRes get() = when (id) {
    "morning" -> R.string.stretch_routine_morning
    "hips-back" -> R.string.stretch_routine_hips_back
    "after-ride" -> R.string.stretch_routine_after_ride
    else -> R.string.stretch_routine_after_run
}

private val StretchRoutine.body: Int @StringRes get() = when (id) {
    "morning" -> R.string.stretch_routine_morning_body
    "hips-back" -> R.string.stretch_routine_hips_back_body
    "after-ride" -> R.string.stretch_routine_after_ride_body
    else -> R.string.stretch_routine_after_run_body
}

private val HoldLength.label: Int @StringRes get() = when (this) {
    HoldLength.Quick -> R.string.stretch_hold_quick
    HoldLength.Standard -> R.string.stretch_hold_standard
    HoldLength.Long -> R.string.stretch_hold_long
}

private val Stretch.title: Int @StringRes get() = names[id]?.first ?: R.string.stretch_title
private val Stretch.cue: Int @StringRes get() = names[id]?.second ?: R.string.stretch_note

private val names = mapOf(
    "calf" to (R.string.stretch_calf to R.string.stretch_calf_cue),
    "quad" to (R.string.stretch_quad to R.string.stretch_quad_cue),
    "hamstring" to (R.string.stretch_hamstring to R.string.stretch_hamstring_cue),
    "hip-flexor" to (R.string.stretch_hip_flexor to R.string.stretch_hip_flexor_cue),
    "figure-four" to (R.string.stretch_figure_four to R.string.stretch_figure_four_cue),
    "childs-pose" to (R.string.stretch_childs_pose to R.string.stretch_childs_pose_cue),
    "neck" to (R.string.stretch_neck to R.string.stretch_neck_cue),
    "shoulders" to (R.string.stretch_shoulders to R.string.stretch_shoulders_cue),
    "cat-cow" to (R.string.stretch_cat_cow to R.string.stretch_cat_cow_cue),
    "worlds-greatest" to (R.string.stretch_worlds_greatest to R.string.stretch_worlds_greatest_cue),
    "hip-circles" to (R.string.stretch_hip_circles to R.string.stretch_hip_circles_cue),
    "forward-fold" to (R.string.stretch_forward_fold to R.string.stretch_forward_fold_cue),
    "spinal-twist" to (R.string.stretch_spinal_twist to R.string.stretch_spinal_twist_cue),
    "butterfly" to (R.string.stretch_butterfly to R.string.stretch_butterfly_cue),
    "chest-opener" to (R.string.stretch_chest_opener to R.string.stretch_chest_opener_cue),
)
