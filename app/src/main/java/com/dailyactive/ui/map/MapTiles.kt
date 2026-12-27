package com.dailyactive.ui.map

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.BuildConfig
import com.dailyactive.domain.MapStyle
import com.dailyactive.domain.RouteTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.MapTileRequestState
import org.osmdroid.tileprovider.modules.IFilesystemCache
import org.osmdroid.tileprovider.modules.MapTileApproximater
import org.osmdroid.tileprovider.modules.MapTileDownloader
import org.osmdroid.tileprovider.modules.MapTileSqlCacheProvider
import org.osmdroid.tileprovider.modules.NetworkAvailabliltyCheck
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.modules.TileDownloader
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.util.MapTileIndex
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

internal const val OFFLINE_ZOOM = 16
internal const val OFFLINE_TILE_LIMIT = 256
private const val OSM_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
private const val MAX_TILE_BYTES = 512 * 1024L
private const val OFFLINE_BYTES = 96 * 1024 * 1024L
private const val WEEK_MS = 7 * 24 * 60 * 60 * 1000L
private val userAgent = "Stryde/${BuildConfig.VERSION_NAME} (+https://github.com/xaenic/stryde)"
private val Context.mapSettings by preferencesDataStore("route_maps")
private val sourceKey = stringPreferencesKey("offline_tile_url")
private val styleKey = stringPreferencesKey("map_style")
private const val TOPO_URL = "https://tile.opentopomap.org/{z}/{x}/{y}.png"
internal const val OSM_ATTRIBUTION = "© OpenStreetMap contributors"
internal const val TOPO_ATTRIBUTION = "© OpenStreetMap contributors, SRTM · © OpenTopoMap (CC-BY-SA)"

/** The saved map look; a missing key (every existing install) means the dark default. */
internal fun mapStyles(context: Context) = context.mapSettings.data.catch {
    if (it is IOException) emit(emptyPreferences()) else throw it
}.map { MapStyle.fromId(it[styleKey]) }

internal suspend fun saveMapStyle(context: Context, style: MapStyle) {
    context.mapSettings.edit { it[styleKey] = style.id }
}

internal fun tileUrls(context: Context) = context.mapSettings.data.catch {
    if (it is IOException) emit(emptyPreferences()) else throw it
}.map { it[sourceKey].orEmpty() }

internal suspend fun saveTileUrl(context: Context, url: String) {
    context.mapSettings.edit { it[sourceKey] = url }
}

internal fun validOfflineTileUrl(template: String): Boolean {
    if (!listOf("{z}", "{x}", "{y}").all { it in template }) return false
    val url = template.replace("{z}", "16").replace("{x}", "0").replace("{y}", "0").toHttpUrlOrNull() ?: return false
    val host = url.host.trimEnd('.')
    return url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
        !host.endsWith(".openstreetmap.org") && host != "openstreetmap.org" &&
        !host.endsWith(".osm.org") && host != "osm.org" &&
        // OpenTopoMap's volunteer servers don't allow bulk downloads either.
        !host.endsWith(".opentopomap.org") && host != "opentopomap.org"
}

/**
 * One raster source. Topo always reads OpenTopoMap; Dark and Standard read the user's offline tile
 * server when one is set, otherwise openstreetmap.org (Dark tints those tiles, see RouteMapView).
 */
internal class RasterSource(context: Context, template: String, val style: MapStyle = MapStyle.STANDARD) : OnlineTileSourceBase(
    when {
        style == MapStyle.TOPO -> "stryde-topo"
        template.isBlank() -> "stryde-osm"
        else -> UUID.nameUUIDFromBytes(template.toByteArray()).toString()
    },
    0, when {
        style == MapStyle.TOPO -> 17
        template.isBlank() -> 19
        else -> OFFLINE_ZOOM
    }, 256, ".png", emptyArray(),
    if (style == MapStyle.TOPO) TOPO_ATTRIBUTION else OSM_ATTRIBUTION,
    TileSourcePolicy(2, TileSourcePolicy.FLAG_NO_PREVENTIVE or TileSourcePolicy.FLAG_NO_BULK),
) {
    val canDownload = style != MapStyle.TOPO && validOfflineTileUrl(template)
    private val url = when {
        style == MapStyle.TOPO -> TOPO_URL
        canDownload -> template
        else -> OSM_URL
    }
    val attribution get() = copyrightNotice
    val copyrightUrl get() = if (style == MapStyle.TOPO) "https://opentopomap.org/about" else "https://www.openstreetmap.org/copyright"
    private val offlineRoot = File(context.noBackupFilesDir, "offline-route-tiles")
    private val offline = File(offlineRoot, name())
    private val http = TileNetwork.client(context)

    override fun getTileURLString(index: Long): String = url
        .replace("{z}", MapTileIndex.getZoom(index).toString())
        .replace("{x}", MapTileIndex.getX(index).toString())
        .replace("{y}", MapTileIndex.getY(index).toString())

    fun offlineTile(index: Long): File = File(offline, index.toString())

    fun fetch(index: Long): TileResponse? {
        val request = Request.Builder().url(getTileURLString(index)).header("User-Agent", userAgent).build()
        return try {
            http.newCall(request).execute().use { response ->
                val body = response.body ?: return null
                if (!response.isSuccessful || body.contentType()?.type != "image") return null
                val stream = body.source()
                if (body.contentLength() > MAX_TILE_BYTES || stream.request(MAX_TILE_BYTES + 1)) return null
                val now = System.currentTimeMillis()
                val date = response.headers.getDate("Date")?.time ?: now
                val age = response.header("Age")?.toLongOrNull()?.coerceIn(0, WEEK_MS / 1000) ?: 0
                val expiry = when {
                    response.cacheControl.noCache || response.cacheControl.noStore -> now
                    response.cacheControl.maxAgeSeconds >= 0 ->
                        minOf(date, now - age * 1000) + response.cacheControl.maxAgeSeconds * 1000L
                    else -> response.headers.getDate("Expires")?.time ?: (now + WEEK_MS)
                }
                val bytes = stream.readByteArray()
                val image = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, image)
                if (image.outWidth != 256 || image.outHeight != 256) return null
                TileResponse(bytes, expiry, response.cacheControl.noStore)
            }
        } catch (_: IOException) {
            null
        }
    }

    suspend fun downloadArea(tiles: List<RouteTile>, progress: suspend (Int) -> Unit) = withContext(Dispatchers.IO) {
        check(canDownload && tiles.size <= OFFLINE_TILE_LIMIT)
        TileNetwork.downloadLock.withLock {
            offline.mkdirs()
            var used = offlineRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            for ((position, tile) in tiles.withIndex()) {
                currentCoroutineContext().ensureActive()
                val index = MapTileIndex.getTileIndex(tile.zoom, tile.x, tile.y)
                val target = offlineTile(index)
                if (!target.isFile) {
                    val response = fetch(index) ?: throw IOException(appString(R.string.map_tiles_incomplete))
                    if (response.noStore) throw IOException(appString(R.string.map_tiles_no_store))
                    if (used + response.bytes.size > OFFLINE_BYTES) throw IOException(appString(R.string.map_tiles_full))
                    val temporary = File.createTempFile("tile-", ".tmp", offline)
                    try {
                        temporary.writeBytes(response.bytes)
                        if (!temporary.renameTo(target)) throw IOException(appString(R.string.map_tile_save_failed))
                    } finally {
                        temporary.delete()
                    }
                    used += response.bytes.size
                }
                progress(position + 1)
            }
        }
    }

    suspend fun clearDownloads() = withContext(Dispatchers.IO) {
        TileNetwork.downloadLock.withLock {
            if (!offlineRoot.deleteRecursively()) throw IOException(appString(R.string.map_couldnt_clear_areas))
        }
    }
}

internal data class TileResponse(val bytes: ByteArray, val expiry: Long, val noStore: Boolean)

private object TileNetwork {
    val downloadLock = Mutex()
    private var http: OkHttpClient? = null

    @Synchronized
    fun client(context: Context): OkHttpClient {
        http?.let { return it }
        // Kept out of cacheDir, which Android empties when storage runs low: the places you've
        // looked at should still have a map later with no signal.
        val tileCache = File(context.noBackupFilesDir, "viewed-route-tiles").apply { mkdirs() }
        File(context.cacheDir, "viewed-route-tiles").takeIf { it.exists() }?.let { old -> Thread { old.deleteRecursively() }.start() }
        Configuration.getInstance().apply {
            osmdroidBasePath = tileCache
            osmdroidTileCache = tileCache
            userAgentValue = userAgent
            tileFileSystemCacheMaxBytes = 200 * 1024 * 1024L
            tileFileSystemCacheTrimBytes = 160 * 1024 * 1024L
        }
        return OkHttpClient.Builder()
            // The HTTP cache retains validators for conditional requests once a viewed tile expires.
            .cache(Cache(File(tileCache, "http"), 32 * 1024 * 1024L))
            .followRedirects(false)
            // A stalled tile frees its download slot sooner; there are only two (OSM's limit).
            .connectTimeout(6, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build().also { http = it }
    }
}

internal class RouteTileProvider private constructor(
    source: RasterSource,
    receiver: SimpleRegisterReceiver,
    private val network: NetworkAvailabliltyCheck,
    cache: MapTileSqlCacheProvider,
) : MapTileProviderArray(
    source, receiver, arrayOf(
        cache,
        // Scales up a saved tile from a lower zoom while the real one loads, or for good when
        // offline: a slow connection shows a soft map at once instead of empty squares.
        MapTileApproximater().apply { addProvider(cache) },
        RouteTileDownloader(source, SqlTileWriter(), network),
    ),
) {
    constructor(
        context: Context,
        source: RasterSource,
        receiver: SimpleRegisterReceiver = SimpleRegisterReceiver(context.applicationContext),
        network: NetworkAvailabliltyCheck = NetworkAvailabliltyCheck(context.applicationContext),
    ) : this(source, receiver, network, cacheFor(receiver, source))

    private companion object {
        fun cacheFor(receiver: SimpleRegisterReceiver, source: RasterSource) = object : MapTileSqlCacheProvider(receiver, source) {
            override fun getTileLoader(): TileLoader = object : TileLoader() {
                override fun loadTile(index: Long): Drawable? {
                    val file = source.offlineTile(index)
                    if (source.canDownload && file.isFile) source.getDrawable(file.absolutePath)?.let { return it }
                    return super.loadTile(index)
                }
            }
        }
    }

    override fun isDowngradedMode(index: Long): Boolean = !useDataConnection() || !network.networkAvailable
}

private class RouteTileDownloader(
    source: RasterSource,
    writer: SqlTileWriter,
    network: NetworkAvailabliltyCheck,
) : MapTileDownloader(source, writer, network) {
    init {
        setTileDownloader(object : TileDownloader() {
            override fun downloadTile(
                index: Long,
                redirectCount: Int,
                targetUrl: String?,
                cache: IFilesystemCache?,
                source: OnlineTileSourceBase,
            ): Drawable? {
                val response = (source as RasterSource).fetch(index) ?: return null
                val drawable = source.getDrawable(response.bytes.inputStream()) ?: return null
                if (!response.noStore) cache?.saveFile(source, index, response.bytes.inputStream(), response.expiry)
                return drawable
            }
        })
    }

    private val renderLoader = object : TileLoader() {
        override fun tileLoaded(state: MapTileRequestState, drawable: Drawable) {
            // Return the response directly, including tiles the server marks non-storable.
            removeTileFromQueues(state.mapTile)
            state.callback.mapTileRequestCompleted(state, drawable)
        }
    }

    override fun getTileLoader(): TileLoader = renderLoader
}
