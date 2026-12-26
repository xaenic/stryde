package com.dailyactive.ui.settings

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

    fun export(context: Context, uri: Uri) = runOperation("Couldn’t export backup.") {
        backup.export(context, uri)
        DataOperation(message = "Backup exported.")
    }

    fun open(context: Context, uri: Uri) = runOperation("Couldn’t read this Daily Active backup.") {
        DataOperation(backup = backup.read(context, uri))
    }

    fun restore(context: Context, mode: ImportMode) {
        val selected = operation.value.backup ?: return
        runOperation("Couldn’t restore backup.", backupOnFailure = selected) {
            backup.restore(context, selected, mode)
            DataOperation(message = "Backup restored.")
        }
    }

    fun shareCsv(context: Context) = runOperation("Couldn’t share CSV.") {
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

    Group("Data", Modifier.scaleUp("g-data")) {
        OutlinedButton(onClick = { export.launch("daily-active-backup.json") }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("Export backup")
        }
        OutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("Import backup")
        }
        OutlinedButton(onClick = { vm.shareCsv(context) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("Share sessions as CSV")
        }
        Text(state.message ?: if (state.busy) "Working…" else "JSON backups include sessions, activity types and settings. Photos aren’t included.",
            style = MaterialTheme.typography.bodySmall)
    }

    state.backup?.let { backup ->
        AlertDialog(
            onDismissRequest = vm::dismissImport,
            title = { Text("Import ${backup.sessions.size} sessions?") },
            text = {
                Text(
                    "Merge keeps your settings and photos, adds activity types, and imports new or updated sessions. " +
                        "Replace removes your current sessions and photos and restores the backup’s activity types and settings." +
                        (state.message?.let { "\n\n$it" } ?: ""),
                )
            },
            confirmButton = { TextButton(onClick = { vm.restore(context.applicationContext, ImportMode.Merge) }) { Text("Merge") } },
            dismissButton = {
                TextButton(onClick = vm::dismissImport) { Text("Cancel") }
                TextButton(onClick = { vm.restore(context.applicationContext, ImportMode.Replace) }) { Text("Replace") }
            },
        )
    }
}
