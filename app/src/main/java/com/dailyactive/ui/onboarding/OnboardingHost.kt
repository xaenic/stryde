package com.dailyactive.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.onboardingEnabled
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import kotlinx.coroutines.launch

/**
 * Shows onboarding over the app while `AppSettings.onboardingDone` is false (first launch, or
 * "Show the welcome tour again" in Settings), then fades it away into Home once finished.
 * Sits between AppNav and the splash in MainActivity.
 */
@Composable
fun OnboardingHost(introPlaying: Boolean) {
    val graph = appGraph()
    // Null until DataStore has answered, so returning users never see a frame of onboarding.
    val settings by graph.settings.settings.collectAsStateWithLifecycle<AppSettings?>(null)
    val types by graph.types.all.collectAsStateWithLifecycle(null)
    var visible by rememberSaveable { mutableStateOf(false) }
    val done = settings?.onboardingDone
    LaunchedEffect(done) { if (done == false) visible = true }

    val current = settings
    if (!visible || current == null) return

    // Whether the splash was still up when onboarding appeared, so the mark continues from it.
    val fromSplash = remember { introPlaying }
    val speed = LocalSpeed.current
    val scope = rememberCoroutineScope()
    val exit = remember { Animatable(0f) }
    val builtIns = builtInTypes(types)
    val draft = remember {
        OnboardingDraft(
            name = current.name,
            picked = builtIns.filter { it.enabled }.map { it.id }.toSet(),
            activeDayMinutes = current.activeDayMinutes,
            weeklyDays = current.weeklyGoalDays,
            yearDays = current.yearGoalDays,
        )
    }

    OnboardingScreen(
        draft = draft,
        types = builtIns,
        goalYear = current.goalYear,
        introPlaying = introPlaying,
        fromSplash = fromSplash,
        onFinish = {
            scope.launch {
                finish(graph, draft, builtIns)
                if (speed > 0f) exit.animateTo(1f, tween(speed.ms(420), easing = MoveEasing))
                visible = false
            }
        },
        modifier = Modifier.graphicsLayer {
            val t = exit.value
            alpha = 1f - t
            val s = 1f + 0.06f * t
            scaleX = s
            scaleY = s
        },
    )
}

/** The built-in types as stored (they keep user edits), falling back to the defaults before the seed lands. */
private fun builtInTypes(stored: List<ActivityType>?): List<ActivityType> {
    val byId = stored.orEmpty().associateBy { it.id }
    return BuiltInTypes.all.map { byId[it.id] ?: it }
}

private suspend fun finish(graph: AppGraph, draft: OnboardingDraft, builtIns: List<ActivityType>) {
    val enabled = onboardingEnabled(builtIns.map { it.id }, draft.picked)
    builtIns.forEach { type ->
        val on = enabled.getValue(type.id)
        if (type.enabled != on) graph.types.save(type.copy(enabled = on))
    }
    graph.settings.update {
        it.copy(
            name = draft.name.trim(),
            activeDayMinutes = draft.activeDayMinutes,
            weeklyGoalDays = draft.weeklyDays,
            yearGoalDays = draft.yearDays,
            onboardingDone = true,
        )
    }
}
