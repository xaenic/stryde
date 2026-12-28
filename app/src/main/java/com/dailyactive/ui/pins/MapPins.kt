package com.dailyactive.ui.pins

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.data.Pin
import com.dailyactive.data.PhotoLocations
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.timedCoordinates
import com.dailyactive.domain.PinKind
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.photoSpot
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.session.PhotoViewerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A session photo that knows where it was taken. */
internal class PhotoSpot(val path: String, val coordinate: RouteCoordinate, val thumbnail: Bitmap?)

internal fun pinKey(pin: Pin) = "pin:${pin.id}"
internal fun photoKey(path: String) = "photo:$path"

/** Pins and photos as drawn on one map, with what a tap on each should open. */
@Stable
internal class MapPinSet(val pins: List<Pin>, val photos: List<PhotoSpot>, val mapPins: List<MapPin>) {
    fun pin(key: String) = pins.firstOrNull { pinKey(it) == key }
    fun photoIndex(key: String) = photos.indexOfFirst { photoKey(it.path) == key }
}

@Composable
internal fun rememberMapPinSet(pins: List<Pin>, photos: List<PhotoSpot> = emptyList()): MapPinSet {
    val icons = rememberPinIcons()
    // Read here, so a theme change redraws the discs in the new palette.
    val tints = PinKind.entries.associateWith { pinTint(it).toArgb() }
    return remember(pins, photos, icons, tints) {
        val drawn = pins.map { MapPin(pinKey(it), it.coordinate, tints.getValue(it.pinKind), icons[it.pinKind]) } +
            photos.map { MapPin(photoKey(it.path), it.coordinate, tints.getValue(PinKind.PHOTO), icons[PinKind.PHOTO], it.thumbnail) }
        MapPinSet(pins, photos, drawn)
    }
}

/**
 * Places [paths] on the route: by their EXIF GPS, or by matching the time they were taken to the
 * track. Photos with neither (screenshots, edited copies, a manual log) simply stay off the map.
 */
@Composable
internal fun rememberPhotoSpots(paths: List<String>, points: List<TrackPoint>?): List<PhotoSpot> {
    val px = with(LocalDensity.current) { 72.dp.toPx() }.roundToInt()
    val spots by produceState(emptyList<PhotoSpot>(), paths, points, px) {
        if (paths.isEmpty() || points.isNullOrEmpty()) {
            value = emptyList()
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            val track = points.timedCoordinates()
            paths.mapNotNull { path ->
                val spot = photoSpot(PhotoLocations.read(path), track) ?: return@mapNotNull null
                PhotoSpot(path, spot, withContext(Dispatchers.IO) { thumbnail(path, px) })
            }
        }
    }
    return spots
}

/** A small, upright copy of the photo for its map pin; null if the file can't be decoded. */
private fun thumbnail(path: String, size: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
    val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching null
    val degrees = when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (degrees == 0f) bitmap
    else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, android.graphics.Matrix().apply { postRotate(degrees) }, true)
}.getOrNull()

/** Which pin sheet is open on a screen, if any. */
@Stable
internal class PinSheetState {
    var open by mutableStateOf<Pin?>(null)
}

@Composable
internal fun rememberPinSheet() = remember { PinSheetState() }

/** A tap on a map pin: a pin opens its sheet, a photo opens the viewer at that photo. */
internal fun MapPinSet.tap(pin: MapPin, sheet: PinSheetState, viewer: PhotoViewerState?) {
    pin(pin.key)?.let { sheet.open = it; return }
    val index = photoIndex(pin.key)
    if (index >= 0 && viewer != null) viewer.show(photos.map { it.path }, index)
}

/** Everything a session's maps show: its pins, and its photos that can be placed. */
@Composable
internal fun rememberSessionPinSet(sessionId: Long, points: List<TrackPoint>?, photoPaths: List<String>): MapPinSet {
    val repo = appGraph().pins
    val pins by remember(repo, sessionId) { repo.observe(sessionId) }.collectAsStateWithLifecycle(emptyList())
    val photos = rememberPhotoSpots(photoPaths, points)
    return rememberMapPinSet(pins, photos)
}

/** The sheet for a session's own pin: it can be edited and deleted there. */
@Composable
internal fun SessionPinSheet(sheet: PinSheetState) {
    val pin = sheet.open ?: return
    val graph = appGraph()
    PinSheet(
        pin, onDismiss = { sheet.open = null },
        onSave = { kind, note -> graph.scope.launch { graph.pins.edit(pin, kind, note) } },
        onDelete = { graph.scope.launch { graph.pins.delete(pin.id) } },
    )
}

/** A pin seen on someone else's map (a trail, a replay): look, don't touch. */
@Composable
internal fun ReadOnlyPinSheet(sheet: PinSheetState, fromSession: Long? = null) {
    val pin = sheet.open ?: return
    val subtitle = if (fromSession != null && pin.sessionId != fromSession) stringResource(R.string.pins_from_earlier) else null
    PinSheet(pin, subtitle = subtitle, onDismiss = { sheet.open = null })
}

/** Pins earlier sessions left along [route], for a saved trail's maps. */
@Composable
internal fun rememberTrailPins(route: List<RouteVertex>): List<Pin> {
    val repo = appGraph().pins
    val flow = remember(repo, route) { repo.observeNear(route) }
    return flow.collectAsStateWithLifecycle(emptyList()).value
}
