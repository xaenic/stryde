package com.dailyactive.health

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.DailyActiveApp
import com.dailyactive.data.ActivityTypeRepository
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Session
import com.dailyactive.data.SessionRepository
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.HcWorkout
import com.dailyactive.domain.ImportDecision
import com.dailyactive.domain.LinkKind
import com.dailyactive.domain.RoutePoint
import com.dailyactive.domain.SessionSpan
import com.dailyactive.domain.decideImport
import com.dailyactive.domain.exerciseKeyFor
import com.dailyactive.domain.exportCaloriesId
import com.dailyactive.domain.exportClientId
import com.dailyactive.domain.exportDistanceId
import com.dailyactive.domain.healthSourceName
import com.dailyactive.domain.mergeInto
import com.dailyactive.domain.resolveType
import com.dailyactive.domain.routeLegs
import com.dailyactive.domain.sessionFromWorkout
import com.dailyactive.domain.shouldDeleteOnRemoteDeletion
import com.dailyactive.domain.shouldExport
import com.dailyactive.domain.targetTypeFor
import com.dailyactive.domain.updateFromWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

sealed interface SyncOutcome {
    data class Done(val imported: Int, val exported: Int) : SyncOutcome
    data object NotConnected : SyncOutcome
    data object Unavailable : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

/** Heart rate around one session: the workout's own numbers and that day's resting rate. */
data class HeartSummary(val avg: Int?, val min: Int?, val max: Int?, val resting: Int?) {
    val isEmpty get() = avg == null && max == null && resting == null
}

/**
 * Two-way Health Connect sync. Import reads exercise sessions incrementally with a changes token
 * (a full scan only the first time, or when the token expires); export writes Stryde sessions with
 * a client record id, so writing again updates the same record. Import and export share one lock,
 * so an export never races an import that is merging into the same session.
 */
class HealthSync(
    private val context: Context,
    private val db: AppDatabase,
    private val sessions: SessionRepository,
    private val types: ActivityTypeRepository,
) {
    val store = HealthStore(context)
    private val links get() = db.healthLinks()
    private val lock = Mutex()
    private val ownPackage = context.packageName

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    suspend fun sync(background: Boolean = false): SyncOutcome = lock.withLock {
        val prefs = store.current()
        if (!prefs.connected) return SyncOutcome.NotConnected
        val client = HealthConnect.client(context) ?: return SyncOutcome.Unavailable
        _running.value = true
        try {
            val granted = client.permissionController.getGrantedPermissions()
            // Without the background permission Health Connect refuses reads from a worker: export only.
            val canRead = HealthConnect.READ_EXERCISE in granted &&
                (!background || HealthConnect.READ_BACKGROUND in granted)
            val imported = if (canRead) importChanges(client, granted, prefs) else 0
            val exported = exportLocked(client, granted)
            store.update { it.copy(lastSyncAt = System.currentTimeMillis(), lastImported = imported, lastError = null) }
            SyncOutcome.Done(imported, exported)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Health Connect sync failed", e)
            val message = friendlyError(e)
            if (!background) store.update { it.copy(lastError = message) }
            SyncOutcome.Failed(message)
        } finally {
            _running.value = false
        }
    }

    /** Writes changed sessions now (after a save), without importing. */
    suspend fun exportPending() = lock.withLock {
        val prefs = store.current()
        if (!prefs.connected || !prefs.exportEnabled) return@withLock
        val client = HealthConnect.client(context) ?: return@withLock
        try {
            exportLocked(client, client.permissionController.getGrantedPermissions())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Health Connect export failed", e)
        }
    }

    suspend fun connect() {
        store.update { it.copy(connected = true, lastError = null) }
        schedulePeriodicSync(context)
    }

    /** Revokes Stryde's access and forgets the sync position. Imported sessions stay in Stryde. */
    suspend fun disconnect() {
        HealthConnect.client(context)?.let { client ->
            try {
                client.permissionController.revokeAllPermissions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Couldn't revoke Health Connect permissions", e)
            }
        }
        store.update { it.copy(connected = false, changesToken = null, lastError = null) }
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    /** Re-reads the whole history on the next sync, e.g. after a source is switched back on. */
    suspend fun rescanOnNextSync() = store.update { it.copy(changesToken = null) }

    // ---- import -------------------------------------------------------------------------------

    private suspend fun importChanges(client: HealthConnectClient, granted: Set<String>, prefs: HealthPrefs): Int {
        var token = prefs.changesToken
        var count = 0
        if (token != null) {
            while (true) {
                val response = client.getChanges(token!!)
                if (response.changesTokenExpired) {
                    token = null
                    break
                }
                for (change in response.changes) {
                    when (change) {
                        is UpsertionChange -> (change.record as? ExerciseSessionRecord)?.let {
                            if (importRecord(client, it, granted, prefs.disabledSources)) count++
                        }
                        is DeletionChange -> handleDeletion(change.recordId)
                    }
                }
                token = response.nextChangesToken
                store.update { it.copy(changesToken = token) }
                if (!response.hasMore) break
            }
        }
        if (token == null) count += fullScan(client, granted, prefs.disabledSources)
        return count
    }

    /** Reads every workout from the last year, then switches to change tokens. */
    private suspend fun fullScan(client: HealthConnectClient, granted: Set<String>, disabled: Set<String>): Int {
        // Taken before reading, so anything written during the scan shows up in the next changes.
        val nextToken = client.getChangesToken(ChangesTokenRequest(setOf(ExerciseSessionRecord::class)))
        val since = Instant.now().minus(Duration.ofDays(FULL_SCAN_DAYS))
        var pageToken: String? = null
        var count = 0
        do {
            val page = client.readRecords(
                ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.after(since), pageSize = 200, pageToken = pageToken),
            )
            for (record in page.records) if (importRecord(client, record, granted, disabled)) count++
            pageToken = page.pageToken
        } while (pageToken != null)
        store.update { it.copy(changesToken = nextToken) }
        return count
    }

    /** True when the workout added or refreshed a session. */
    private suspend fun importRecord(
        client: HealthConnectClient,
        record: ExerciseSessionRecord,
        granted: Set<String>,
        disabled: Set<String>,
    ): Boolean {
        val origin = record.metadata.dataOrigin.packageName
        val recordId = record.metadata.id
        val existing = links.byRecord(recordId)
        val bare = HcWorkout(
            recordId = recordId,
            originPackage = origin,
            exerciseKey = ExerciseKeys.key(record.exerciseType),
            startMs = record.startTime.toEpochMilli(),
            endMs = record.endTime.toEpochMilli(),
            lastModifiedMs = record.metadata.lastModifiedTime.toEpochMilli(),
            title = record.title,
            notes = record.notes,
        )
        val candidates = if (existing == null) {
            links.sessionsNear(bare.startMs, bare.endMs)
                .filter { it.source != com.dailyactive.domain.HEALTH_SOURCE }
                .map { SessionSpan(it.id, it.startAt, it.startAt + it.durationSec * 1000L) }
        } else emptyList()
        val decision = decideImport(bare, ownPackage, existing?.state, disabled, candidates)
        if (decision is ImportDecision.Skip) return false

        val workout = withTotals(client, record, bare, granted)
        val allTypes = types.stored.first()
        val resolved = resolveType(targetTypeFor(workout.exerciseKey), allTypes)
        resolved.toSave?.let { types.save(it) }

        val now = System.currentTimeMillis()
        fun link(sessionId: Long, kind: String) = HealthLink(
            recordId = recordId, sessionId = sessionId, kind = kind, sourcePackage = origin,
            avgHr = workout.avgHr, minHr = workout.minHr, maxHr = workout.maxHr,
            version = workout.lastModifiedMs, linkedAt = now,
        )
        when (decision) {
            ImportDecision.Create -> {
                val id = sessions.save(sessionFromWorkout(workout, resolved.id, now), emptyList())
                links.put(link(id, LinkKind.IMPORT).copy(linkedAt = System.currentTimeMillis()))
                saveRoute(id, record.exerciseRouteResult)
            }
            is ImportDecision.Update -> {
                val current = sessions.get(decision.sessionId) ?: return false
                sessions.save(updateFromWorkout(current.session, workout, resolved.id), current.photos.map { it.path })
                links.put(link(decision.sessionId, LinkKind.IMPORT).copy(id = existing!!.id, linkedAt = System.currentTimeMillis()))
            }
            is ImportDecision.Merge -> {
                val current = sessions.get(decision.sessionId) ?: return false
                // Link first, so the save below is never picked up for export.
                links.put(link(decision.sessionId, LinkKind.MERGE))
                mergeInto(current.session, workout)?.let { sessions.save(it, current.photos.map { p -> p.path }) }
                // The watch's workout now stands for this session in Health Connect: drop our copy.
                links.exportFor(decision.sessionId)?.let { export ->
                    deleteExported(client, export.recordId)
                    links.delete(export)
                }
                saveRoute(decision.sessionId, record.exerciseRouteResult)
            }
            is ImportDecision.Skip -> return false
        }
        return true
    }

    /** Adds the distance, calories, climb and heart rate recorded during the workout by the same app. */
    private suspend fun withTotals(
        client: HealthConnectClient,
        record: ExerciseSessionRecord,
        w: HcWorkout,
        granted: Set<String>,
    ): HcWorkout {
        val metrics = buildSet {
            if (HealthConnect.READ_DISTANCE in granted) add(DistanceRecord.DISTANCE_TOTAL)
            if (HealthConnect.READ_CALORIES in granted) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            if (HealthConnect.READ_ELEVATION in granted) add(ElevationGainedRecord.ELEVATION_GAINED_TOTAL)
            if (HealthConnect.READ_HEART_RATE in granted) {
                add(HeartRateRecord.BPM_AVG); add(HeartRateRecord.BPM_MIN); add(HeartRateRecord.BPM_MAX)
            }
        }
        if (metrics.isEmpty() || w.endMs <= w.startMs) return w
        val totals = try {
            client.aggregate(
                AggregateRequest(
                    metrics, TimeRangeFilter.between(record.startTime, record.endTime),
                    setOf(DataOrigin(w.originPackage)),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't total workout ${w.recordId}", e)
            return w
        }
        return w.copy(
            distanceM = totals[DistanceRecord.DISTANCE_TOTAL]?.inMeters,
            calories = totals[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories,
            elevationGainM = totals[ElevationGainedRecord.ELEVATION_GAINED_TOTAL]?.inMeters,
            avgHr = totals[HeartRateRecord.BPM_AVG]?.toInt(),
            minHr = totals[HeartRateRecord.BPM_MIN]?.toInt(),
            maxHr = totals[HeartRateRecord.BPM_MAX]?.toInt(),
        )
    }

    /** Routes arrive with the record only when the user allowed all routes; others need consent per workout. */
    private suspend fun saveRoute(sessionId: Long, result: ExerciseRouteResult) {
        val route = (result as? ExerciseRouteResult.Data)?.exerciseRoute ?: return
        saveRoute(sessionId, route)
    }

    suspend fun saveRoute(sessionId: Long, route: ExerciseRoute) {
        val tracks = db.tracks()
        if (tracks.observe(sessionId).first().isNotEmpty() || route.route.size < 2) return
        val sorted = route.route.sortedBy { it.time }
        val legs = routeLegs(sorted.map { RoutePoint(it.latitude, it.longitude, it.time.toEpochMilli()) })
        tracks.insert(
            sorted.mapIndexed { i, p ->
                TrackPoint(
                    sessionId = sessionId, lat = p.latitude, lon = p.longitude,
                    altitude = p.altitude?.inMeters, accuracy = p.horizontalAccuracy?.inMeters ?: 0.0,
                    time = p.time.toEpochMilli(), segmentMeters = legs[i].meters, segmentSeconds = legs[i].seconds,
                    smoothedAltitude = p.altitude?.inMeters,
                )
            },
        )
    }

    private suspend fun handleDeletion(recordId: String) {
        val link = links.byRecord(recordId) ?: return
        when (link.kind) {
            LinkKind.IMPORT -> {
                val id = link.sessionId ?: return
                val session = sessions.get(id)?.session ?: return
                // The FK turns the link into a tombstone, so the workout won't come back.
                if (shouldDeleteOnRemoteDeletion(link.state, session.updatedAt)) sessions.delete(id)
            }
            LinkKind.MERGE -> links.delete(link)
        }
    }

    // ---- export -------------------------------------------------------------------------------

    private suspend fun exportLocked(client: HealthConnectClient, granted: Set<String>): Int {
        val prefs = store.current()
        if (!prefs.exportEnabled || HealthConnect.WRITE_EXERCISE !in granted) return 0
        for (orphan in links.orphanExports()) {
            deleteExported(client, orphan.recordId)
            links.delete(orphan)
        }
        val typesById = types.stored.first().associateBy { it.id }
        var count = 0
        while (true) {
            val batch = links.sessionsToExport(EXPORT_BATCH)
            if (batch.isEmpty()) break
            for (session in batch) {
                if (exportSession(client, session, typesById[session.typeId], granted, prefs)) count++
            }
            if (batch.size < EXPORT_BATCH) break
        }
        return count
    }

    private suspend fun exportSession(
        client: HealthConnectClient,
        session: Session,
        type: com.dailyactive.data.ActivityType?,
        granted: Set<String>,
        prefs: HealthPrefs,
    ): Boolean {
        val clientId = exportClientId(session.id)
        val previous = links.exportFor(session.id)
        val done = HealthLink(
            id = previous?.id ?: 0, recordId = clientId, sessionId = session.id, kind = LinkKind.EXPORT,
            sourcePackage = ownPackage, version = session.updatedAt,
        )
        if (!shouldExport(session, type)) {
            // Still mark it, so it isn't looked at again until it changes.
            if (previous != null) deleteExported(client, clientId)
            links.put(done)
            return false
        }
        val start = Instant.ofEpochMilli(session.startAt)
        val end = start.plusSeconds(session.durationSec.toLong())
        val zone = ZoneId.systemDefault()
        val startOffset = zone.rules.getOffset(start)
        val endOffset = zone.rules.getOffset(end)
        val version = session.updatedAt
        val device = Device(type = Device.TYPE_PHONE)
        fun meta(id: String) = if (session.source == "gps") Metadata.activelyRecorded(device, id, version)
        else Metadata.manualEntry(id, version, device)

        val records = mutableListOf<Record>(
            ExerciseSessionRecord(
                startTime = start, startZoneOffset = startOffset, endTime = end, endZoneOffset = endOffset,
                metadata = meta(clientId), exerciseType = ExerciseKeys.type(exerciseKeyFor(type)),
                title = type?.name, notes = session.notes.takeIf { it.isNotBlank() },
            ),
        )
        val distance = session.distanceM?.takeIf { it > 0 && prefs.exportDistance && HealthConnect.WRITE_DISTANCE in granted }
        if (distance != null) {
            records += DistanceRecord(start, startOffset, end, endOffset, Length.meters(distance), meta(exportDistanceId(clientId)))
        }
        val calories = session.calories?.takeIf { it > 0 && prefs.exportCalories && HealthConnect.WRITE_CALORIES in granted }
        if (calories != null) {
            records += ActiveCaloriesBurnedRecord(start, startOffset, end, endOffset, Energy.kilocalories(calories.toDouble()), meta(exportCaloriesId(clientId)))
        }
        client.insertRecords(records)
        // Cleared or switched off since the last export: take the old value out of Health Connect.
        if (previous != null && distance == null && HealthConnect.WRITE_DISTANCE in granted) {
            quietly { client.deleteRecords(DistanceRecord::class, emptyList(), listOf(exportDistanceId(clientId))) }
        }
        if (previous != null && calories == null && HealthConnect.WRITE_CALORIES in granted) {
            quietly { client.deleteRecords(ActiveCaloriesBurnedRecord::class, emptyList(), listOf(exportCaloriesId(clientId))) }
        }
        links.put(done)
        return true
    }

    private suspend fun deleteExported(client: HealthConnectClient, clientId: String) {
        quietly { client.deleteRecords(ExerciseSessionRecord::class, emptyList(), listOf(clientId)) }
        quietly { client.deleteRecords(DistanceRecord::class, emptyList(), listOf(exportDistanceId(clientId))) }
        quietly { client.deleteRecords(ActiveCaloriesBurnedRecord::class, emptyList(), listOf(exportCaloriesId(clientId))) }
    }

    // ---- reads for the UI ----------------------------------------------------------------------

    /** Today's steps from Health Connect, or null when it isn't connected, allowed or reachable. */
    suspend fun todaySteps(): Long? {
        val prefs = store.current()
        if (!prefs.connected || !prefs.stepsEnabled) return null
        val client = HealthConnect.client(context) ?: return null
        return try {
            if (HealthConnect.READ_STEPS !in client.permissionController.getGrantedPermissions()) return null
            val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant()
            val result = client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(start, Instant.now())))
            // No step data at all (e.g. no watch or phone writes steps) means "not available".
            result[StepsRecord.COUNT_TOTAL]
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't read steps", e)
            null
        }
    }

    /** Heart rate during [startMs, endMs] and resting heart rate on that day. */
    suspend fun heartAround(startMs: Long, endMs: Long): HeartSummary? {
        if (!store.current().connected || endMs <= startMs) return null
        val client = HealthConnect.client(context) ?: return null
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            val during = if (HealthConnect.READ_HEART_RATE in granted) {
                client.aggregate(
                    AggregateRequest(
                        setOf(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX),
                        TimeRangeFilter.between(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs)),
                    ),
                )
            } else null
            val resting = if (HealthConnect.READ_RESTING_HR in granted) {
                val zone = ZoneId.systemDefault()
                val day = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
                client.aggregate(
                    AggregateRequest(
                        setOf(RestingHeartRateRecord.BPM_AVG),
                        TimeRangeFilter.between(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant()),
                    ),
                )[RestingHeartRateRecord.BPM_AVG]?.toInt()
            } else null
            HeartSummary(
                avg = during?.get(HeartRateRecord.BPM_AVG)?.toInt(),
                min = during?.get(HeartRateRecord.BPM_MIN)?.toInt(),
                max = during?.get(HeartRateRecord.BPM_MAX)?.toInt(),
                resting = resting,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't read heart rate", e)
            null
        }
    }

    fun sourceName(packageName: String): String {
        val label = try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            null
        }
        return healthSourceName(packageName, label)
    }

    private inline fun quietly(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Health Connect cleanup failed", e)
        }
    }

    private fun friendlyError(e: Throwable): String = when (e) {
        is SecurityException -> appString(R.string.health_err_permission)
        is java.io.IOException, is android.os.RemoteException -> appString(R.string.health_err_timeout)
        is IllegalStateException -> if (e.message?.contains("quota", ignoreCase = true) == true) {
            appString(R.string.health_err_rate_limit)
        } else appString(R.string.health_sync_stopped, e.message ?: "unknown error")
        else -> appString(R.string.health_sync_stopped, e.message ?: e.javaClass.simpleName)
    }

    companion object {
        private const val TAG = "StrydeHealth"
        private const val FULL_SCAN_DAYS = 365L
        private const val EXPORT_BATCH = 100
        const val PERIODIC_WORK = "health-connect-sync"
    }
}

class HealthSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? DailyActiveApp ?: return Result.success()
        app.graph.health.sync(background = true)
        importSleepInBackground(app)
        return Result.success()
    }
}

fun schedulePeriodicSync(context: Context) {
    val request = PeriodicWorkRequestBuilder<HealthSyncWorker>(3, TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(HealthSync.PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

private const val RESUME_SYNC_GAP_MS = 10 * 60_000L

/**
 * Hooks sync into the app: export after every session change, import when Stryde comes to the
 * front (Health Connect allows reads in the foreground without the background permission), and a
 * periodic background job. Does nothing until the user connects.
 */
fun installHealthSync(app: DailyActiveApp) {
    val graph = app.graph
    val health = graph.health
    val scope: CoroutineScope = graph.scope
    val previous = graph.sessions.onSessionsChanged
    graph.sessions.onSessionsChanged = {
        previous()
        scope.launch { health.exportPending() }
    }
    app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            scope.launch {
                val prefs = health.store.current()
                if (prefs.connected && System.currentTimeMillis() - prefs.lastSyncAt > RESUME_SYNC_GAP_MS) health.sync()
            }
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
    scope.launch { if (health.store.current().connected) schedulePeriodicSync(app) }
}
