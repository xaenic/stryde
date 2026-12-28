package com.dailyactive.ui.gpx

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.data.gpxPoints
import com.dailyactive.data.gpxWaypoints
import com.dailyactive.domain.exportFileName
import com.dailyactive.domain.writeGpx
import com.dailyactive.ui.i18n.appString
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.share.shareFile
import com.dailyactive.ui.share.sharedFile
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** False when the session has no route to export (manual logs, or a single fix). */
suspend fun shareSessionGpx(context: Context, sessionId: Long): Boolean {
    val graph = (context.applicationContext as DailyActiveApp).graph
    val file = withContext(Dispatchers.IO) {
        val session = graph.sessions.get(sessionId)?.session ?: return@withContext null
        val points = graph.db.tracks().observe(sessionId).first()
        if (points.none { it.segmentMeters > 0 }) return@withContext null
        val type = graph.types.all.first().firstOrNull { it.id == session.typeId }?.name
        val date = Instant.ofEpochMilli(session.startAt).atZone(ZoneId.systemDefault()).toLocalDate()
        val title = session.place.ifBlank { listOfNotNull(type, date.toString()).joinToString(" ") }
        val pins = graph.db.pins().forSession(sessionId).gpxWaypoints { appString(com.dailyactive.ui.pins.pinLabelRes(it)) }
        sharedFile(context, exportFileName("stryde ${type.orEmpty()} $date", "gpx")).apply {
            bufferedWriter(Charsets.UTF_8).use { writeGpx(it, title, type, session.startAt, points.gpxPoints(), pins) }
        }
    } ?: return false
    withContext(Dispatchers.Main) { shareFile(context, file, "application/gpx+xml", appString(R.string.gpx_share_gpx)) }
    return true
}

/** Top-bar button on the session screen. Without a route it says so instead of sharing an empty file. */
@Composable
fun ExportGpxButton(sessionId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(sessionId) { mutableStateOf(false) }
    var taps by remember { mutableStateOf(0) }
    IconButton(
        enabled = sessionId > 0 && !busy,
        onClick = {
            busy = true
            taps++
            scope.launch {
                try {
                    if (!shareSessionGpx(context, sessionId)) SessionSnacks.message(appString(R.string.gpx_no_route))
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    SessionSnacks.message(appString(R.string.gpx_export_failed))
                } finally {
                    busy = false
                }
            }
        },
        colors = IconButtonDefaults.iconButtonColors(containerColor = DA.bg.copy(alpha = 0.45f)),
        modifier = Modifier.pop(taps, taps > 0),
    ) { Icon(Icons.Rounded.Route, stringResource(R.string.gpx_export_gpx)) }
}
