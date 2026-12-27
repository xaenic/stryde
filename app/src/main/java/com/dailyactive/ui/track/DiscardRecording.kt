package com.dailyactive.ui.track

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.i18n.appString
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

/** The quiet "Discard" button on the recording screens: it only asks, the sheet decides. */
@Composable
internal fun DiscardRecordingButton(track: LiveTrack, modifier: Modifier = Modifier) {
    val asked by Tracking.discardAsked.collectAsStateWithLifecycle()
    TextButton(
        { Tracking.askDiscard() }, modifier.fillMaxWidth().pop(asked),
        enabled = !track.saving,
        colors = ButtonDefaults.textButtonColors(contentColor = DA.sunrise),
    ) {
        Icon(Icons.Rounded.DeleteOutline, null)
        Spacer(Modifier.padding(start = 6.dp))
        Text(stringResource(R.string.trk_discard))
    }
}

/**
 * Shows the confirmation whenever [Tracking.discardAsked] is set (a button, or the notification's
 * Discard action), and steps back to where the user came from once the recording is gone.
 */
@Composable
internal fun DiscardRecordingHost(nav: Nav, track: LiveTrack?) {
    val context = LocalContext.current
    val asked by Tracking.discardAsked.collectAsStateWithLifecycle()
    LaunchedEffect(asked, track == null) {
        // Nothing left to discard (it finished or the service is gone): drop a stale request.
        if (asked && track == null) Tracking.askDiscard(false)
    }
    if (!asked || track == null || track.saving) return
    DiscardSheet(
        title = stringResource(R.string.trk_discard_title),
        body = stringResource(R.string.trk_discard_body),
        keep = stringResource(R.string.trk_keep_recording),
        onKeep = { Tracking.askDiscard(false) },
        onDiscard = {
            Tracking.discard(context)
            SessionSnacks.message(appString(R.string.trk_discarded))
            nav.back()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscardSheet(title: String, body: String, keep: String, onKeep: () -> Unit, onDiscard: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    ModalBottomSheet(onKeep, sheetState = sheet, containerColor = DA.surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.trk_discard).uppercase(), style = Eyebrow, color = DA.sunrise)
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
            Spacer(Modifier.height(8.dp))
            Button(
                {
                    haptics.confirm()
                    onDiscard()
                },
                Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DA.sunrise, contentColor = DA.bg),
            ) { Text(stringResource(R.string.trk_discard), style = MaterialTheme.typography.titleMedium) }
            TextButton({ scope.launch { sheet.hide(); onKeep() } }, Modifier.fillMaxWidth().height(52.dp)) {
                Text(keep, color = DA.text)
            }
        }
    }
}

/** Where the notification's Discard lands: the recording, with the confirmation already up. */
@Composable
fun TrackDiscardEntry(nav: Nav) {
    LaunchedEffect(Unit) { Tracking.askDiscard() }
    TrackScreen(nav, com.dailyactive.ui.nav.Routes.Track())
}

/** On the edit screen right after a recording saved: a change of mind before moving on. */
@Composable
internal fun DiscardFinishedButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick, modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = DA.sunrise)) {
        Icon(Icons.Rounded.DeleteOutline, null)
        Spacer(Modifier.padding(start = 6.dp))
        Text(stringResource(R.string.trk_discard_recording))
    }
}

@Composable
internal fun DiscardFinishedSheet(sessionId: Long, onKeep: () -> Unit, onDiscarded: () -> Unit) {
    val graph = appGraph()
    DiscardSheet(
        title = stringResource(R.string.trk_discard_title),
        body = stringResource(R.string.trk_discard_saved_body),
        keep = stringResource(R.string.trk_keep_session),
        onKeep = onKeep,
        onDiscard = {
            onKeep()
            discardFinished(graph, sessionId)
            onDiscarded()
        },
    )
}

/** Deletes the just-saved recording for good: its track points go with it, and so do its photos. */
internal fun discardFinished(graph: AppGraph, sessionId: Long) = graph.scope.launch {
    val removed = graph.sessions.trash(sessionId) ?: return@launch
    removed.item.photos.forEach { graph.photos.delete(it.path) }
    Tracking.forgetFinished(sessionId)
    SessionSnacks.message(appString(R.string.trk_discarded))
}
