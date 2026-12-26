package com.dailyactive.ui.health

import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.health.HcAvailability
import com.dailyactive.health.HcPermission
import com.dailyactive.health.HealthConnect
import com.dailyactive.health.HealthPrefs
import com.dailyactive.health.SourceCount
import com.dailyactive.health.SyncOutcome
import com.dailyactive.ui.session.SessionSnacks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the phone says about Health Connect right now; refreshed on resume and after a permission request. */
data class HealthProbe(
    val loaded: Boolean = false,
    val availability: HcAvailability = HcAvailability.Unsupported,
    val permissions: List<HcPermission> = emptyList(),
    val granted: Set<String> = emptySet(),
)

data class HealthUi(
    val probe: HealthProbe = HealthProbe(),
    val prefs: HealthPrefs = HealthPrefs(),
    val sources: List<SourceCount> = emptyList(),
    val imported: Int = 0,
    val exported: Int = 0,
    val running: Boolean = false,
    /** The last permission request came back with nothing granted. */
    val deniedAll: Boolean = false,
) {
    val loaded get() = probe.loaded
    val available get() = probe.availability == HcAvailability.Available
    val missing get() = probe.permissions.filter { it.id !in probe.granted }
    val canImport get() = HealthConnect.READ_EXERCISE in probe.granted
}

class HealthViewModel(graph: AppGraph, private val context: Context) : ViewModel() {
    private val health = graph.health
    private val probe = MutableStateFlow(HealthProbe())
    private val deniedAll = MutableStateFlow(false)
    private val dao = graph.db.healthLinks()

    private data class Counts(val sources: List<SourceCount>, val imported: Int, val exported: Int)

    private val counts = combine(dao.observeSources(), dao.observeImportedCount(), dao.observeExportedCount(), ::Counts)

    val state: StateFlow<HealthUi> = combine(probe, health.store.prefs, counts, health.running, deniedAll) { probe, prefs, counts, running, denied ->
        HealthUi(probe, prefs, counts.sources, counts.imported, counts.exported, running, denied)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HealthUi())

    fun refresh() = viewModelScope.launch {
        val availability = HealthConnect.availability(context)
        val permissions = if (availability == HcAvailability.Available) HealthConnect.permissions(context) else emptyList()
        probe.value = HealthProbe(true, availability, permissions, HealthConnect.granted(context))
    }

    fun requestedPermissions(onlyMissing: Boolean): Set<String> =
        (if (onlyMissing) state.value.missing else state.value.probe.permissions).map { it.id }.toSet()

    fun onPermissionsResult(result: Set<String>) = viewModelScope.launch {
        val granted = HealthConnect.granted(context).ifEmpty { result }
        deniedAll.value = granted.isEmpty()
        if (granted.isNotEmpty()) {
            if (!health.store.current().connected) health.connect()
            refresh().join()
            syncNow(quiet = true)
        } else refresh()
    }

    fun syncNow(quiet: Boolean = false) = viewModelScope.launch {
        when (val outcome = health.sync()) {
            is SyncOutcome.Done -> if (!quiet || outcome.imported > 0) SessionSnacks.message(
                when {
                    outcome.imported > 0 -> appPlural(R.plurals.health_workouts_synced, outcome.imported, outcome.imported)
                    else -> appString(R.string.health_up_to_date_with_health)
                },
            )
            is SyncOutcome.Failed -> SessionSnacks.message(outcome.message)
            SyncOutcome.Unavailable -> SessionSnacks.message(appString(R.string.health_hc_unavailable))
            SyncOutcome.NotConnected -> Unit
        }
    }

    fun update(transform: (HealthPrefs) -> HealthPrefs) = viewModelScope.launch {
        val before = health.store.current()
        health.store.update(transform)
        val after = health.store.current()
        // Switching sharing (back) on, or adding distance/calories, should write right away.
        if (after.exportEnabled && after != before) health.exportPending()
    }

    fun setSource(packageName: String, on: Boolean) = viewModelScope.launch {
        health.store.update {
            it.copy(disabledSources = if (on) it.disabledSources - packageName else it.disabledSources + packageName)
        }
        // Workouts skipped while it was off only come back with a full re-read.
        if (on) {
            health.rescanOnNextSync()
            syncNow(quiet = true)
        }
    }

    fun disconnect() = viewModelScope.launch {
        health.disconnect()
        deniedAll.value = false
        refresh()
        SessionSnacks.message(appString(R.string.health_disconnected))
    }

    fun sourceName(packageName: String) = health.sourceName(packageName)
}
