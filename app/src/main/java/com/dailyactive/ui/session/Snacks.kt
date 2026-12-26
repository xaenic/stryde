package com.dailyactive.ui.session

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.AppGraph
import com.dailyactive.data.DeletedSession
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * App-wide snackbars that outlive the screen that raised them: a deleted session's screen is
 * already gone when its "Undo" shows. Work runs on [AppGraph.scope] for the same reason.
 */
object SessionSnacks {
    sealed interface Snack {
        data class Message(val text: String) : Snack
        data class Deleted(val item: DeletedSession, val label: String) : Snack
    }

    internal val queue = Channel<Snack>(Channel.UNLIMITED)

    fun message(text: String) { queue.trySend(Snack.Message(text)) }

    /**
     * Deletes the session now but keeps its photo files until the Undo snackbar is gone, so
     * [com.dailyactive.data.SessionRepository.untrash] can bring it back whole, links and all.
     */
    fun delete(graph: AppGraph, id: Long, label: String) {
        graph.scope.launch {
            val removed = graph.sessions.trash(id) ?: return@launch
            queue.trySend(Snack.Deleted(removed, label))
        }
    }
}

/** Shown above the floating bar on tabs, at the bottom elsewhere. Lives in AppNav, never leaves. */
@Composable
fun SessionSnackbarHost(aboveBar: Boolean, modifier: Modifier = Modifier) {
    val graph = appGraph()
    val host = remember { SnackbarHostState() }
    LaunchedEffect(host) {
        for (snack in SessionSnacks.queue) {
            when (snack) {
                is SessionSnacks.Snack.Message -> host.showSnackbar(snack.text, duration = SnackbarDuration.Short)
                is SessionSnacks.Snack.Deleted -> {
                    val result = try {
                        host.showSnackbar(
                            appString(R.string.session_deleted, snack.label), actionLabel = appString(R.string.action_undo), withDismissAction = true,
                            duration = SnackbarDuration.Long,
                        )
                    } catch (e: CancellationException) {
                        // The activity is being recreated (rotation): show it again in the next host.
                        SessionSnacks.queue.trySend(snack)
                        throw e
                    }
                    graph.scope.launch {
                        if (result == SnackbarResult.ActionPerformed) graph.sessions.untrash(snack.item)
                        // Undo has expired: only now can the photo files go.
                        else snack.item.item.photos.forEach { graph.photos.delete(it.path) }
                    }
                }
            }
        }
    }
    SnackbarHost(
        host,
        modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = if (aboveBar) 88.dp else 12.dp),
    ) { data ->
        Snackbar(
            data,
            shape = RoundedCornerShape(16.dp),
            containerColor = DA.surface3,
            contentColor = DA.text,
            actionColor = DA.volt,
            dismissActionContentColor = DA.muted,
            actionOnNewLine = false,
        )
    }
}
