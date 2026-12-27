package com.dailyactive.ui.share

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.dailyactive.DailyActiveApp
import com.dailyactive.domain.sessionsCsv
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal fun sharedFile(context: Context, name: String): File {
    val root = File(context.cacheDir, "shared-exports").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { directory ->
        directory.listFiles()?.forEach { it.delete() }
        directory.delete()
    }
    return File(File(root, UUID.randomUUID().toString()).apply { mkdir() }, name)
}

internal fun shareFile(context: Context, file: File, mime: String, title: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    val intent = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(file.name, uri) }
    context.startActivity(Intent.createChooser(intent, title).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    })
}

/** Shares [only] (a filtered list) or, when null, every session as an Excel-safe CSV. */
suspend fun shareSessionsCsv(context: Context, only: List<com.dailyactive.data.Session>? = null) {
    val graph = (context.applicationContext as DailyActiveApp).graph
    val file = withContext(Dispatchers.IO) {
        val sessions = only ?: graph.sessions.all.first().map { it.session }
        val types = graph.types.all.first().associateBy { it.id }
        val miles = graph.settings.settings.first().useMiles
        val headers = com.dailyactive.domain.CsvHeaders(
            date = appString(R.string.gpx_csv_date), type = appString(R.string.gpx_csv_type),
            duration = appString(R.string.gpx_csv_duration), distance = appString(R.string.gpx_csv_distance),
            elevation = appString(R.string.gpx_csv_elevation), calories = appString(R.string.gpx_csv_calories),
            effort = appString(R.string.gpx_csv_effort), mood = appString(R.string.gpx_csv_mood),
            tags = appString(R.string.gpx_csv_tags), notes = appString(R.string.gpx_csv_notes),
            place = appString(R.string.gpx_csv_place), source = appString(R.string.gpx_csv_source),
        )
        sharedFile(context, "stryde-sessions.csv").apply { writeText(sessionsCsv(sessions, types, miles, headers), Charsets.UTF_8) }
    }
    withContext(Dispatchers.Main) { shareFile(context, file, "text/csv", appString(R.string.share_share_sessions)) }
}
