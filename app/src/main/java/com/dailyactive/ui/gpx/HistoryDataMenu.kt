package com.dailyactive.ui.gpx

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.ImportExport
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.data.Session
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.i18n.appString
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.share.shareSessionsCsv
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * History's export/import menu: CSV of everything or of the filtered list ([filtered], null when
 * no filter is on), and GPX import through the system file picker, which needs no permission.
 */
@Composable
fun HistoryDataMenu(nav: Nav, filtered: List<Session>?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val vm = graphViewModel(key = "gpx-import") { GpxImportModel(it) }
    val importState by vm.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var opened by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.read(context.contentResolver, uri)
    }

    fun export(only: List<Session>?) {
        open = false
        if ((only ?: overview.sessions).isEmpty()) {
            SessionSnacks.message(appString(R.string.gpx_nothing_to_export))
            return
        }
        exporting = true
        scope.launch {
            try {
                shareSessionsCsv(context, only)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                SessionSnacks.message(appString(R.string.gpx_export_failed))
            } finally {
                exporting = false
            }
        }
    }

    Box(modifier) {
        IconButton({ open = true; opened++ }, enabled = !exporting, modifier = Modifier.pop(opened, opened > 0)) {
            Icon(Icons.Rounded.ImportExport, stringResource(R.string.gpx_menu), tint = DA.text2)
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { androidx.compose.material3.Text(stringResource(R.string.gpx_export_csv_all)) },
                leadingIcon = { Icon(Icons.Rounded.TableChart, null, tint = DA.volt) },
                onClick = { export(null) },
            )
            if (filtered != null) {
                DropdownMenuItem(
                    text = { androidx.compose.material3.Text(stringResource(R.string.gpx_export_csv_filtered, filtered.size)) },
                    leadingIcon = { Icon(Icons.Rounded.FilterList, null, tint = DA.sky) },
                    enabled = filtered.isNotEmpty(),
                    onClick = { export(filtered) },
                )
            }
            DropdownMenuItem(
                text = { androidx.compose.material3.Text(stringResource(R.string.gpx_import_gpx)) },
                leadingIcon = { Icon(Icons.Rounded.FileUpload, null, tint = DA.sunrise) },
                onClick = {
                    open = false
                    try {
                        // GPX has no MIME type every file manager agrees on, so any file can be picked; the parser checks it.
                        picker.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        vm.fail(appString(R.string.gpx_error_unreadable))
                    }
                },
            )
        }
    }

    val counts = remember(overview.sessions) { overview.sessions.groupingBy { it.session.typeId }.eachCount() }
    GpxImportDialog(
        state = importState,
        types = overview.types,
        defaultType = remember(overview.types, counts) { defaultImportType(overview.types, counts) },
        miles = overview.settings.useMiles,
        onDismiss = vm::dismiss,
        onSave = { asTrail, name, typeId, start, duration ->
            vm.save(asTrail, name, typeId, start, duration) { done ->
                when (done) {
                    is GpxImported.Session -> nav.sessionDetail(done.id)
                    GpxImported.Trail -> nav.to(Routes.Trails)
                }
            }
        },
    )
}
