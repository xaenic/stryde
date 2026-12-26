package com.dailyactive.ui.settings

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.data.Backup
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.ImportMode
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.share.shareSessionsCsv
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DataOperation(val busy: Boolean = false, val message: String? = null, val backup: BackupData? = null)

class DataSettingsViewModel(graph: AppGraph) : ViewModel() {
    private val backup = Backup(graph)
    private val operation = MutableStateFlow(DataOperation())
    val state = operation.asStateFlow()

    fun export(context: Context, uri: Uri) = runOperation(context.getString(R.string.data_couldnt_export_backup)) {
        backup.export(context, uri)
        DataOperation(message = context.getString(R.string.data_backup_exported))
    }

    fun open(context: Context, uri: Uri) = runOperation(context.getString(R.string.data_couldnt_read_backup)) {
        DataOperation(backup = backup.read(context, uri))
    }

    fun restore(context: Context, mode: ImportMode) {
        val selected = operation.value.backup ?: return
        runOperation(context.getString(R.string.data_couldnt_restore_backup), backupOnFailure = selected) {
            backup.restore(context, selected, mode)
            DataOperation(message = context.getString(R.string.data_backup_restored))
        }
    }

    fun shareCsv(context: Context) = runOperation(context.getString(R.string.data_couldnt_share_csv)) {
        shareSessionsCsv(context)
        DataOperation()
    }

    fun dismissImport() {
        operation.value = DataOperation()
    }

    private fun runOperation(errorMessage: String, backupOnFailure: BackupData? = null, block: suspend () -> DataOperation) {
        if (operation.value.busy) return
        operation.value = DataOperation(busy = true)
        viewModelScope.launch {
            operation.value = try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                DataOperation(message = errorMessage, backup = backupOnFailure)
            }
        }
    }
}

@Composable
fun DataSettings() {
    val context = LocalContext.current
    val vm = graphViewModel { DataSettingsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val export = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(context.applicationContext, uri)
    }
    val import = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) vm.open(context.applicationContext, uri)
    }

    Group(stringResource(R.string.data_data), Modifier.scaleUp("g-data")) {
        OutlinedButton(onClick = { export.launch("stryde-backup.json") }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.data_export_backup))
        }
        OutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.data_import_backup))
        }
        OutlinedButton(onClick = { vm.shareCsv(context) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.data_share_sessions_as_csv))
        }
        Text(state.message ?: if (state.busy) stringResource(R.string.data_working) else stringResource(R.string.data_backup_note),
            style = MaterialTheme.typography.bodySmall)
    }

    state.backup?.let { backup ->
        AlertDialog(
            onDismissRequest = vm::dismissImport,
            title = { Text(pluralStringResource(R.plurals.data_import_sessions, backup.sessions.size, backup.sessions.size)) },
            text = {
                Text(
                    stringResource(R.string.data_merge_explained) + " " +
                        stringResource(R.string.data_replace_explained) +
                        (state.message?.let { "\n\n$it" } ?: ""),
                )
            },
            confirmButton = { TextButton(onClick = { vm.restore(context.applicationContext, ImportMode.Merge) }) { Text(stringResource(R.string.data_merge)) } },
            dismissButton = {
                TextButton(onClick = vm::dismissImport) { Text(stringResource(R.string.action_cancel)) }
                TextButton(onClick = { vm.restore(context.applicationContext, ImportMode.Replace) }) { Text(stringResource(R.string.data_replace)) }
            },
        )
    }
}
