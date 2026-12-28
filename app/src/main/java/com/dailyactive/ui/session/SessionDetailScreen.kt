package com.dailyactive.ui.session

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import com.dailyactive.data.TrackPoint
import com.dailyactive.ui.track.RouteCard
import com.dailyactive.ui.trails.SaveTrailDialog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import com.dailyactive.ui.share.ShareSessionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.data.SessionWithPhotos
import com.dailyactive.domain.duplicateSession
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.formatPace
import com.dailyactive.domain.parseTags
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.components.iconFor
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Faces for Session.mood 1–5, shared by the log form and the detail screen. */
val MoodFaces = listOf("😫", "😕", "🙂", "😄", "🤩")

data class DetailState(val loaded: Boolean = false, val item: SessionWithPhotos? = null)

class SessionDetailViewModel(private val graph: AppGraph, private val id: Long) : ViewModel() {
    val state: StateFlow<DetailState> = graph.sessions.observe(id)
        .map { DetailState(loaded = true, item = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState())

    /** "Log again": a copy starting now, without photos. Calls [done] with the new id. */
    fun duplicate(done: (Long) -> Unit) = viewModelScope.launch {
        val original = state.value.item?.session ?: return@launch
        val newId = graph.sessions.save(duplicateSession(original, System.currentTimeMillis()), emptyList())
        done(newId)
    }

    fun saveTemplate(name: String, typeName: String) = viewModelScope.launch {
        val session = state.value.item?.session ?: return@launch
        val template = graph.templates.from(session, typeName).let { if (name.isNotBlank()) it.copy(name = name.trim()) else it }
        graph.templates.save(template)
        SessionSnacks.message(appString(R.string.session_saved_template, template.name))
    }
}

@Composable
fun SessionDetailScreen(nav: Nav, id: Long) {
    val graph = appGraph()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val vm = graphViewModel(key = "detail-$id") { SessionDetailViewModel(it, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val cloudConfig by graph.cloud.configuration.collectAsStateWithLifecycle()
    val viewer = rememberPhotoViewer()
    var leaving by remember { mutableStateOf(false) }
    var templateDialog by remember { mutableStateOf(false) }
    var trailPoints by remember(id) { mutableStateOf<List<TrackPoint>?>(null) }
    val trackDao = graph.db.tracks()
    val routePoints by remember(trackDao, id) { trackDao.observe(id) }.collectAsStateWithLifecycle(null)
    val analysis = com.dailyactive.ui.map.rememberRouteAnalysis(routePoints, overview.settings.useMiles)
    var scrub by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf<Double?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val hasRoute = routePoints?.any { it.segmentMeters > 0 } == true
    val photoPaths = remember(state.item?.photos) { state.item?.photos.orEmpty().sortedBy { it.sortOrder }.map { it.path } }
    val pinSet = com.dailyactive.ui.pins.rememberSessionPinSet(id, routePoints, photoPaths)
    val pinSheet = com.dailyactive.ui.pins.rememberPinSheet()

    val item = state.item
    // Deleted from the edit screen underneath: there's nothing left to show.
    LaunchedEffect(state.loaded, item == null) {
        if (state.loaded && item == null && !leaving) {
            leaving = true
            nav.back()
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (item == null) {
            if (state.loaded) EmptyState(Icons.Rounded.EventBusy, stringResource(R.string.session_not_found), stringResource(R.string.session_not_found_body), Modifier.statusBarsPadding().padding(top = 80.dp))
        } else {
            val s = item.session
            val type = overview.typesById[s.typeId]
            val miles = overview.settings.useMiles
            val tint = type?.tint ?: DA.muted
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("hero") {
                    if (hasRoute) {
                        Column {
                            com.dailyactive.ui.session.SessionHeroMap(analysis, scrub, onReplay = { nav.to(com.dailyactive.ui.nav.Routes.RouteReplay(s.id)) }, pins = pinSet.mapPins) {
                                nav.to(com.dailyactive.ui.nav.Routes.FullRouteMap(s.id))
                            }
                            Hero(item, type, miles, withMap = true)
                        }
                    } else Hero(item, type, miles)
                }
                item("stats") { StatsGrid(item, miles, tint, Modifier.padding(horizontal = 20.dp)) }
                item("records") {
                    com.dailyactive.ui.records.SessionRecordsCard(s.id, miles, Modifier.padding(horizontal = 20.dp)) {
                        nav.to(com.dailyactive.ui.nav.Routes.Records)
                    }
                }
                item("best-efforts") {
                    com.dailyactive.ui.records.BestEffortsSection(s.id, miles, Modifier.padding(horizontal = 20.dp))
                }
                item("matched") { com.dailyactive.ui.matched.MatchedActivitiesSection(nav, s.id, miles, Modifier.padding(horizontal = 20.dp)) }
                item("ghost-result") { com.dailyactive.ui.ghost.GhostResultLine(s.id, miles, Modifier.padding(horizontal = 20.dp)) }
                if (s.place.isNotBlank() || s.notes.isNotBlank() || s.tags.isNotBlank()) {
                    item("about") { About(item, tint, Modifier.padding(horizontal = 20.dp).scaleUp("detail-about")) }
                }
                if (item.photos.isNotEmpty()) {
                    item("photos") {
                        Column(Modifier.slideUp("detail-photos")) {
                            SectionHeader(stringResource(R.string.log_photos), modifier = Modifier.padding(horizontal = 20.dp))
                            Spacer(Modifier.height(8.dp))
                            val paths = item.photos.sortedBy { it.sortOrder }.map { it.path }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(paths, key = { _, p -> p }) { i, path ->
                                    AsyncImage(
                                        File(path), stringResource(R.string.session_photo, i + 1), contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(132.dp).slideIn("detail-photo-$path")
                                            .photoOrigin(viewer, path)
                                            .clip(RoundedCornerShape(18.dp)).background(DA.surface2)
                                            .clickable { viewer.show(paths, i) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (pinSet.pins.isNotEmpty()) item("pins") {
                    com.dailyactive.ui.pins.SessionPinsSection(pinSet.pins, pinSheet, Modifier.padding(horizontal = 20.dp))
                }
                if (analysis != null) item("extras") {
                    com.dailyactive.ui.analysis.SessionAnalysisSection(
                        analysis, { nav.to(com.dailyactive.ui.nav.Routes.SessionAnalysis(s.id)) },
                        Modifier.padding(horizontal = 20.dp),
                    ) {
                        com.dailyactive.ui.track.RouteHeader(analysis, { nav.to(com.dailyactive.ui.nav.Routes.FullRouteMap(s.id)) }) { points ->
                            if (points.any { it.segmentMeters > 0 }) {
                                TextButton({ trailPoints = points }) { Text(stringResource(R.string.session_save_trail)) }
                            }
                        }
                    }
                }
                if (hasRoute) item("segments") {
                    com.dailyactive.ui.segments.SessionSegments(
                        s.id, s.typeId, analysis?.profile?.totalMeters ?: 0.0, miles, nav, Modifier.padding(horizontal = 20.dp),
                    )
                }
                if (cloudConfig != null) item("cloud-sharing") {
                    Box(Modifier.padding(horizontal = 20.dp)) { com.dailyactive.ui.social.SessionCloudSharing(s) }
                }
                item("actions") {
                    Actions(
                        Modifier.navigationBarsPadding().padding(horizontal = 20.dp).scaleUp("detail-actions"),
                        onEdit = { nav.editSession(s.id) },
                        onAgain = { vm.duplicate { newId -> SessionSnacks.message(appString(R.string.session_logged_again)); nav.replaceSessionDetail(newId) } },
                        onTemplate = { templateDialog = true },
                        onDelete = {
                            leaving = true
                            SessionSnacks.delete(graph, s.id, type?.name ?: appString(R.string.home_activity))
                            nav.back()
                        },
                    )
                }
            }
            // Scrubbing a chart with the hero map scrolled away: a pinned route shows where that is.
            com.dailyactive.ui.session.StickyScrubMap(analysis, scrub, listState.firstVisibleItemIndex > 0)
            trailPoints?.let { points -> SaveTrailDialog(s, points) { trailPoints = null } }
            com.dailyactive.ui.pins.SessionPinSheet(pinSheet)
            if (templateDialog) {
                TemplateNameDialog(
                    initial = graph.templates.from(s, type?.name ?: stringResource(R.string.home_activity)).name,
                    onDismiss = { templateDialog = false },
                    onSave = { name -> templateDialog = false; vm.saveTemplate(name, type?.name ?: appString(R.string.home_activity)) },
                )
            }
        }

        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
            IconButton(
                { if (!leaving) { leaving = true; nav.back() } },
                colors = IconButtonDefaults.iconButtonColors(containerColor = DA.bg.copy(alpha = 0.45f)),
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Spacer(Modifier.weight(1f))
            if (item != null) com.dailyactive.ui.gpx.ExportGpxButton(item.session.id)
            if (item != null) ShareSessionButton(item.session.id)
            if (item != null) IconButton(
                { nav.editSession(item.session.id) },
                colors = IconButtonDefaults.iconButtonColors(containerColor = DA.bg.copy(alpha = 0.45f)),
            ) { Icon(Icons.Rounded.Edit, stringResource(R.string.action_edit)) }
        }

        PhotoViewer(viewer)
    }
}

@Composable
fun SessionExtras(sessionId: Long) {
    RouteCard(sessionId)
    com.dailyactive.ui.health.SessionHealthCard(sessionId)
}

@Composable
private fun Hero(item: SessionWithPhotos, type: ActivityType?, miles: Boolean, withMap: Boolean = false) {
    val s = item.session
    val tint = type?.tint ?: DA.muted
    val start = Instant.ofEpochMilli(s.startAt).atZone(ZoneId.systemDefault())
    Box(
        Modifier.fillMaxWidth().background(
            Brush.verticalGradient(0f to tint.copy(alpha = 0.32f), 0.6f to tint.copy(alpha = 0.10f), 1f to Color.Transparent),
        ),
    ) {
        // Oversized, faint watermark of the type's icon behind the header.
        if (!withMap) Icon(
            iconFor(type?.icon ?: "bolt"), null, tint = tint.copy(alpha = 0.10f),
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 24.dp).size(220.dp)
                .scaleUp("detail-hero-mark"),
        )
        val top = if (withMap) Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)
        else Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 64.dp, bottom = 12.dp)
        Column(top.slideUp("detail-hero")) {
            if (!withMap) {
                Box(
                    Modifier.size(88.dp).scaleUp("detail-hero-icon").clip(CircleShape).background(tint.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(iconFor(type?.icon ?: "bolt"), type?.name, tint = tint, modifier = Modifier.size(52.dp)) }
                Spacer(Modifier.height(16.dp))
            }
            Text(start.format(com.dailyactive.ui.i18n.localDate("EEEE d MMMM yyyy · HH:mm")).uppercase(), style = Eyebrow.copy(color = tint))
            Spacer(Modifier.height(4.dp))
            Text(com.dailyactive.ui.titles.activityTitleText(s, type), style = MaterialTheme.typography.displaySmall)
            // The title replaced the type's name; with the map there's no icon either, so name it here.
            val typeName = if (withMap) (type?.name ?: stringResource(R.string.home_activity)) else null
            val line = listOfNotNull(typeName, formatDuration(s.durationSec), s.distanceM?.let { formatDistance(it, miles) })
            Text(line.joinToString(" · "), style = MaterialTheme.typography.titleMedium, color = DA.text2)
            if (type != null && !type.countsAsActive) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.settings_logged_not_counted_toward_streaks), style = MaterialTheme.typography.labelMedium, color = DA.muted)
            }
        }
    }
}

@Composable
private fun StatsGrid(item: SessionWithPhotos, miles: Boolean, tint: Color, modifier: Modifier) {
    val s = item.session
    val tiles = listOfNotNull(
        Triple(formatDuration(s.durationSec), stringResource(R.string.log_duration), DA.text),
        s.distanceM?.let { Triple(formatDistance(it, miles), stringResource(R.string.home_distance), tint) },
        formatPace(s.durationSec, s.distanceM, miles)?.let { Triple(it, stringResource(R.string.session_pace), DA.sky) },
        s.effort?.let { Triple("$it/10", stringResource(R.string.session_effort), DA.sunrise) },
        s.mood?.let { Triple(MoodFaces.getOrElse(it - 1) { "🙂" }, stringResource(R.string.session_mood), DA.text) },
        s.calories?.let { Triple(stringResource(R.string.session_kcal, it), stringResource(R.string.session_calories), DA.ember) },
        s.elevationGainM?.let { Triple(formatElevation(it, miles), stringResource(R.string.session_elevation), DA.good) },
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEachIndexed { row, pair ->
            TileRow {
                pair.forEachIndexed { col, (value, label, accent) ->
                    StatTile(value, label, Modifier.weight(1f).scaleUp("detail-stat-$row-$col"), accent)
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(item: SessionWithPhotos, tint: Color, modifier: Modifier) {
    val s = item.session
    DACard(modifier.fillMaxWidth()) {
        if (s.place.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Place, null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(s.place, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (s.notes.isNotBlank()) {
            if (s.place.isNotBlank()) Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.session_notes_eyebrow), style = Eyebrow)
            Spacer(Modifier.height(4.dp))
            Text(s.notes, style = MaterialTheme.typography.bodyLarge, color = DA.text2)
        }
        val tags = parseTags(s.tags)
        if (tags.isNotEmpty()) {
            if (s.place.isNotBlank() || s.notes.isNotBlank()) Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { TagPill(it) }
            }
        }
    }
}

@Composable
fun TagPill(tag: String, modifier: Modifier = Modifier) {
    Text(
        "#$tag", style = MaterialTheme.typography.labelMedium, color = DA.volt,
        modifier = modifier.clip(CircleShape).background(DA.volt.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun Actions(modifier: Modifier, onEdit: () -> Unit, onAgain: () -> Unit, onTemplate: () -> Unit, onDelete: () -> Unit) {
    Column(modifier) {
        SectionHeader(stringResource(R.string.session_actions))
        Spacer(Modifier.height(8.dp))
        TileRow {
            ActionTile(Icons.Rounded.Replay, stringResource(R.string.session_log_again), DA.volt, Modifier.weight(1f), onAgain)
            ActionTile(Icons.Rounded.Edit, stringResource(R.string.action_edit), DA.sky, Modifier.weight(1f), onEdit)
        }
        Spacer(Modifier.height(10.dp))
        TileRow {
            ActionTile(Icons.Rounded.BookmarkAdd, stringResource(R.string.session_save_as_template), DA.sunrise, Modifier.weight(1f), onTemplate)
            ActionTile(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), DA.bad, Modifier.weight(1f), onDelete)
        }
    }
}

@Composable
private fun ActionTile(icon: ImageVector, label: String, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    DACard(modifier, onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
fun TemplateNameDialog(
    initial: String,
    title: String = stringResource(R.string.session_save_as_template),
    body: String? = stringResource(R.string.session_template_note),
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (body != null) {
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.session_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ onSave(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save), color = DA.volt) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
