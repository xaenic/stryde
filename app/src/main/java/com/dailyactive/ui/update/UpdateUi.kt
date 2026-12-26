package com.dailyactive.ui.update

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.BuildConfig
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.update.Updater
import com.dailyactive.update.Updater.State
import kotlinx.coroutines.launch

/**
 * Checks for a new release on launch and, when there is one, slides up a card above the bottom
 * bar: notes, Update / Later, then download progress and Install. Lives at the root (MainActivity).
 */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsStateWithLifecycle()
    val dismissed by Updater.dismissed.collectAsStateWithLifecycle()
    val speed = LocalSpeed.current
    LaunchedEffect(Unit) { Updater.check(context) }

    val visible = !dismissed && (state is State.Available || state is State.Downloading || state is State.Ready ||
        (state is State.Failed && (state as State.Failed).release != null))

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible,
            enter = fadeIn(tween(speed.ms(220))) + slideInVertically(tween(speed.ms(380), easing = MoveEasing)) { it },
            exit = fadeOut(tween(speed.ms(180))) + slideOutVertically(tween(speed.ms(280), easing = MoveEasing)) { it },
        ) {
            DACard(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
                UpdateBody(
                    state,
                    onUpdate = { r -> scope.launch { Updater.download(context, r) } },
                    onInstall = { f -> Updater.install(context, f) },
                    onLater = { Updater.dismissed.value = true },
                )
            }
        }
    }
}

@Composable
private fun UpdateBody(
    state: State,
    onUpdate: (com.dailyactive.update.Release) -> Unit,
    onInstall: (java.io.File) -> Unit,
    onLater: () -> Unit,
) {
    val release = when (state) {
        is State.Available -> state.release
        is State.Downloading -> state.release
        is State.Ready -> state.release
        is State.Failed -> state.release
        else -> null
    } ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.SystemUpdate, null, tint = DA.volt, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.update_available), style = Eyebrow)
            Text(stringResource(R.string.update_title, release.versionName), style = MaterialTheme.typography.titleLarge)
        }
    }
    release.notes?.takeIf { it.isNotBlank() }?.let {
        Spacer(Modifier.height(8.dp))
        Text(it.take(400), style = MaterialTheme.typography.bodyMedium, color = DA.text2, maxLines = 6)
    }
    Spacer(Modifier.height(12.dp))
    when (state) {
        is State.Downloading -> {
            ProgressBar(state.progress, color = DA.volt)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.update_downloading_percent, (state.progress * 100).toInt()), style = MaterialTheme.typography.labelMedium, color = DA.muted)
        }
        is State.Ready -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            TextButton(onLater) { Text(stringResource(R.string.action_later), color = DA.text2) }
            Button({ onInstall(state.file) }, colors = volt()) { Text(stringResource(R.string.update_install)) }
        }
        is State.Failed -> {
            Text(state.message, style = MaterialTheme.typography.bodySmall, color = DA.bad)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.weight(1f))
                TextButton(onLater) { Text(stringResource(R.string.action_later), color = DA.text2) }
                Button({ onUpdate(release) }, colors = volt()) { Text(stringResource(R.string.action_retry)) }
            }
        }
        else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            TextButton(onLater) { Text(stringResource(R.string.action_later), color = DA.text2) }
            Button({ onUpdate(release) }, colors = volt()) { Text(stringResource(R.string.update_update)) }
        }
    }
}

@Composable
private fun volt() = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk)

/** Settings → About: version, manual check and the result. */
@Composable
fun AboutUpdatesContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.update_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleSmall)
            Text(
                when (val s = state) {
                    State.Checking -> stringResource(R.string.update_checking)
                    State.UpToDate -> stringResource(R.string.update_latest)
                    is State.Available -> stringResource(R.string.update_is_available, s.release.versionName)
                    is State.Downloading -> stringResource(R.string.update_downloading, s.release.versionName)
                    is State.Ready -> stringResource(R.string.update_ready, s.release.versionName)
                    is State.Failed -> s.message
                    State.Idle -> stringResource(R.string.update_auto_note)
                },
                style = MaterialTheme.typography.bodySmall, color = DA.muted,
            )
        }
        when (val s = state) {
            is State.Ready -> Button({ Updater.install(context, s.file) }, colors = volt()) { Text(stringResource(R.string.update_install)) }
            is State.Available -> Button({ Updater.dismissed.value = false; scope.launch { Updater.download(context, s.release) } }, colors = volt()) { Text(stringResource(R.string.update_update)) }
            else -> TextButton({ Updater.dismissed.value = false; scope.launch { Updater.check(context, force = true) } }, enabled = state !is State.Checking && state !is State.Downloading) {
                Text(stringResource(R.string.update_check_now), color = DA.volt)
            }
        }
    }
}
