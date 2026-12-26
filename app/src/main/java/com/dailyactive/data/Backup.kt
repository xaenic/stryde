package com.dailyactive.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.dailyactive.AppGraph
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.ImportMode
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.sessionsToMerge
import com.dailyactive.platform.refreshPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class Backup(private val graph: AppGraph) {
    suspend fun export(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val settings = graph.settings.settings.first()
        val snapshot = graph.db.withTransaction {
            BackupData(
                sessions = graph.sessions.all.first().map { it.session },
                activityTypes = graph.types.stored.first(),
                settings = settings,
            )
        }
        val resolver = context.contentResolver
        checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(encodeBackup(snapshot)) }
    }

    suspend fun read(context: Context, uri: Uri): BackupData = withContext(Dispatchers.IO) {
        checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { decodeBackup(it.readText()) }
    }

    suspend fun restore(context: Context, backup: BackupData, mode: ImportMode) = withContext(Dispatchers.IO + NonCancellable) {
        val replace = mode == ImportMode.Replace
        val previousSettings = if (replace) graph.settings.settings.first() else null
        var settingsWritten = false
        val oldPhotos = try {
            graph.db.withTransaction {
                val existing = graph.sessions.all.first()
                if (replace) {
                    existing.forEach { graph.db.sessions().delete(it.session.id) }
                    graph.types.all.first().forEach { graph.types.delete(it) }
                }
                val types = graph.db.activityTypes()
                types.insertIgnore(backup.activityTypes)
                graph.types.ensureBuiltIns()
                val incoming = if (replace) backup.sessions else sessionsToMerge(existing.map { it.session }, backup.sessions)
                incoming.forEach { graph.db.sessions().upsert(it) }

                if (replace) {
                    graph.settings.update { backup.settings }
                    settingsWritten = true
                }
                if (replace) existing.flatMap { it.photos } else emptyList()
            }
        } catch (error: Exception) {
            if (settingsWritten && previousSettings != null) {
                try {
                    graph.settings.update { previousSettings }
                } catch (restoreError: Exception) {
                    error.addSuppressed(restoreError)
                }
            }
            throw error
        }
        oldPhotos.map { it.path }.distinct().forEach(graph.photos::delete)
        refreshPlatform(context)
    }
}
