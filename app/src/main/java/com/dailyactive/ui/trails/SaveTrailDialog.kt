package com.dailyactive.ui.trails

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.savedTrail
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.session.SessionSnacks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SaveTrailDialog(session: Session, points: List<TrackPoint>, dismiss: () -> Unit) {
    val dao = appGraph().db.trails()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(session.id) { mutableStateOf(session.place.take(80)) }
    var writing by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!writing) dismiss() },
        title = { Text(stringResource(R.string.trails_save_favourite_trail)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(80) },
                label = { Text(stringResource(R.string.trails_trail_name)) },
                singleLine = true,
                enabled = !writing,
                isError = error,
                supportingText = if (error) ({ Text(stringResource(R.string.trails_couldnt_save)) }) else null,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !writing,
                onClick = {
                    val trailName = name
                    writing = true
                    error = false
                    scope.launch {
                        try {
                            dao.insert(withContext(Dispatchers.Default) { savedTrail(trailName, session, points) })
                            dismiss()
                            SessionSnacks.message(appString(R.string.trails_saved_trail, trailName.trim()))
                        } catch (exception: Exception) {
                            if (exception is CancellationException) throw exception
                            error = true
                        } finally {
                            writing = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(dismiss, enabled = !writing) { Text(stringResource(R.string.action_cancel)) } },
    )
}
