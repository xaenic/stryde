package com.dailyactive.ui.wellness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.ui.appGraph
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Subtle haptics that follow Settings → Haptics. Each call names what happened, so the feel stays
 * consistent: a tick for steppers, toggle on/off for switches and tiles, confirm for saves.
 */
class Haptics internal constructor(private val feedback: HapticFeedback, private val enabled: () -> Boolean) {
    private fun play(type: HapticFeedbackType) {
        if (enabled()) feedback.performHapticFeedback(type)
    }

    fun tick() = play(HapticFeedbackType.SegmentTick)
    fun toggle(on: Boolean) = play(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    fun confirm() = play(HapticFeedbackType.Confirm)
    fun press() = play(HapticFeedbackType.ContextClick)

    /** Ignores the setting: for the haptics switch itself, so turning it on can be felt. */
    fun forceToggle(on: Boolean) = feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
}

@Composable
fun rememberHaptics(): Haptics {
    val graph = appGraph()
    val flow = remember(graph) { graph.settings.settings.map { it.hapticsEnabled }.distinctUntilChanged() }
    val enabled by flow.collectAsStateWithLifecycle(true)
    val current by rememberUpdatedState(enabled)
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { Haptics(feedback) { current } }
}

/**
 * A confirm buzz when [value] grows: the streak going up, a goal reached. Changes while [armed] is
 * false (data still loading) are taken silently, so opening the app never buzzes.
 */
@Composable
fun HapticOnIncrease(value: Int, armed: Boolean = true) {
    val haptics = rememberHaptics()
    // Saveable, so coming back to a screen after the value grew elsewhere still buzzes.
    var previous by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(value, armed) {
        if (!armed) {
            previous = null
            return@LaunchedEffect
        }
        val before = previous
        if (before != null && value > before) haptics.confirm()
        previous = value
    }
}
