package com.waypoint.app.offline

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.waypoint.app.Ink
import com.waypoint.app.Muted
import com.waypoint.app.Panel
import com.waypoint.app.WaypointColors
import com.waypoint.app.places.OfflinePlacesStore
import com.waypoint.app.places.VelaNearbyPlacesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

private const val MAX_DOWNLOAD_TILES = 100_000L
private const val MAX_DOWNLOAD_BYTES = 2048L * 1024L * 1024L
private const val MAX_STYLE_ZOOM = 14
private const val DEVICE_TILE_LIMIT = 500_000L
private const val WEB_MERCATOR_MAX_LAT = 85.05112878
private const val OPENFREEMAP_DOWNLOAD_STYLE = "https://tiles.openfreemap.org/styles/liberty"

/** One visible map view, retained as a rectangular offline region. */
data class OfflineMapArea(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
    val zoom: Double,
) {
    val valid: Boolean
        get() = south.isFinite() && west.isFinite() && north.isFinite() && east.isFinite() &&
            zoom.isFinite() && south < north && west <= east &&
            south >= -WEB_MERCATOR_MAX_LAT && north <= WEB_MERCATOR_MAX_LAT &&
            west >= -180.0 && east <= 180.0

    val minimumZoom: Int
        get() = (floor(zoom) - 2.0).toInt().coerceIn(0, MAX_STYLE_ZOOM - 2)

    /** Exact OpenFreeMap vector tile count for this box at the zooms that will be saved. */
    val estimatedTiles: Long
        get() {
            if (!valid) return 0L
            return (minimumZoom..MAX_STYLE_ZOOM).sumOf { z ->
                val n = 1L shl z
                val x0 = longitudeTile(west, z)
                val x1 = longitudeTile(east, z)
                val y0 = latitudeTile(north, z)
                val y1 = latitudeTile(south, z)
                (x1 - x0 + 1L).coerceAtLeast(0L) * (y1 - y0 + 1L).coerceAtLeast(0L)
            }
        }

    val centerLabel: String
        get() = String.format(Locale.getDefault(), "%.4f, %.4f", (south + north) / 2.0, (west + east) / 2.0)

    fun bounds(): LatLngBounds = LatLngBounds.from(north, east, south, west)

    private fun longitudeTile(longitude: Double, zoom: Int): Long {
        val n = 1L shl zoom
        return floor((longitude + 180.0) / 360.0 * n).toLong().coerceIn(0L, n - 1L)
    }

    private fun latitudeTile(latitude: Double, zoom: Int): Long {
        val n = 1L shl zoom
        val radians = Math.toRadians(latitude.coerceIn(-WEB_MERCATOR_MAX_LAT, WEB_MERCATOR_MAX_LAT))
        val y = (1.0 - ln(tan(radians) + 1.0 / cos(radians)) / PI) / 2.0 * n
        return floor(y).toLong().coerceIn(0L, n - 1L)
    }
}

/** The stable style URI shared by phone and projected-car maps and their offline regions. */
internal object OfflineMapStyleFile {
    private fun file(context: Context): File = File(context.filesDir, "offline-map/active-style.json")

    fun uri(context: Context): String = Uri.fromFile(file(context)).toString()

    fun write(context: Context, json: String): String {
        val target = file(context)
        val parent = requireNotNull(target.parentFile)
        if (!parent.isDirectory) check(parent.mkdirs()) { "Couldn't prepare the local map style." }
        val atomic = AtomicFile(target)
        val stream = atomic.startWrite()
        try {
            stream.write(json.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (error: Throwable) {
            atomic.failWrite(stream)
            throw error
        }
        return Uri.fromFile(target).toString()
    }
}

data class OfflineMapRegion(
    val id: Long,
    val name: String,
    val center: String,
    val complete: Boolean = false,
    val active: Boolean = false,
    val error: String? = null,
    val completedResources: Long = 0L,
    val requiredResources: Long = 0L,
    val progressIsPrecise: Boolean = false,
    val completedTiles: Long = 0L,
    val completedBytes: Long = 0L,
    val placesIncluded: Boolean = false,
    val placesComplete: Boolean = false,
    val placesActive: Boolean = false,
    val placesProgress: Float? = null,
    val placesError: String? = null,
    val placesBytes: Long = 0L,
) {
    val progress: Float?
        get() = if (complete) 1f else if (progressIsPrecise && requiredResources > 0L)
            (completedResources.toFloat() / requiredResources).coerceIn(0f, 1f) else null
}

data class OfflineMapsState(
    val regions: List<OfflineMapRegion> = emptyList(),
    val preparingName: String? = null,
    val notice: String? = null,
)

/** Owns MapLibre's persistent offline-region database for the life of the application process. */
class OfflineMapDownloads(context: Context) {
    private val appContext = context.applicationContext
    private val manager = OfflineManager.getInstance(appContext)
    private val mutableState = MutableStateFlow(OfflineMapsState())
    val state: StateFlow<OfflineMapsState> = mutableState.asStateFlow()
    private val regions = linkedMapOf<Long, OfflineRegion>()
    private val entries = linkedMapOf<Long, OfflineMapRegion>()
    private val sizeLimitStops = mutableSetOf<Long>()
    private val offlinePlaces = OfflinePlacesStore(appContext)
    private val placeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val placeJobs = linkedMapOf<Long, Job>()

    fun refresh() {
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val found = offlineRegions.orEmpty().toList()
                val ids = found.mapTo(hashSetOf()) { it.id }
                regions.keys.retainAll(ids)
                entries.keys.retainAll(ids)
                found.forEach { attach(it) }
                publish()
            }

            override fun onError(error: String) {
                mutableState.value = mutableState.value.copy(notice = "Saved map areas couldn't be loaded. Reopen Offline maps to try again.")
            }
        })
    }

    fun download(area: OfflineMapArea, name: String, includePlaces: Boolean = true) {
        val safeName = name.trim().take(48).ifBlank { "Saved map area" }
        if (!area.valid) {
            message("Move the map away from the date line and try again.")
            return
        }
        if (area.estimatedTiles !in 1L..MAX_DOWNLOAD_TILES) {
            message("This view needs ${area.estimatedTiles} tiles. Zoom in to keep each download within 100,000 tiles.")
            return
        }
        if (!File(appContext.filesDir, "offline-map/active-style.json").exists()) {
            message("Open the map once before saving an offline area.")
            return
        }
        val minZoom = area.minimumZoom.toDouble()
        val maxZoom = MAX_STYLE_ZOOM.toDouble()
        val bounds = area.bounds()
        val definition = OfflineTilePyramidRegionDefinition(
            // OfflineManager resolves its style URL through MapLibre's HTTP resource loader.
            // The phone and car maps render Waypoint's local styles, but their vector tiles and
            // fallback glyphs use these same OpenFreeMap endpoints. Passing our file:// style
            // URI here is not supported by that loader and silently leaves regions at 0 resources.
            OPENFREEMAP_DOWNLOAD_STYLE, bounds, minZoom, maxZoom, 1f,
        )
        val metadata = JSONObject()
            .put(KEY_NAME, safeName)
            .put(KEY_CENTER, area.centerLabel)
            .put(KEY_SOUTH, area.south).put(KEY_WEST, area.west)
            .put(KEY_NORTH, area.north).put(KEY_EAST, area.east)
            .put(KEY_PLACES, includePlaces)
            .toString()
            .toByteArray(Charsets.UTF_8)

        mutableState.value = mutableState.value.copy(preparingName = safeName, notice = null)
        manager.setOfflineMapboxTileCountLimit(DEVICE_TILE_LIMIT)
        manager.createOfflineRegion(definition, metadata, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                mutableState.value = mutableState.value.copy(preparingName = null)
                attach(offlineRegion)
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                if (includePlaces) startPlaceDownload(offlineRegion.id, area)
            }

            override fun onError(error: String) {
                mutableState.value = mutableState.value.copy(
                    preparingName = null,
                    notice = "Waypoint couldn't prepare this map area. Check your connection and try again.",
                )
            }
        })
    }

    fun pause(id: Long) {
        regions[id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        offlinePlaces.cancelSave(id)
        placeJobs.remove(id)?.cancel()
        entries[id]?.let { entries[id] = it.copy(active = false, error = null, placesActive = false, placesProgress = null) }
        publish()
    }

    fun resume(id: Long) {
        val region = regions[id] ?: return
        entries[id]?.let { entries[id] = it.copy(active = true, error = null) }
        publish()
        attach(region)
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        if (metadataIncludesPlaces(region) && !offlinePlaces.contains(id)) readArea(region)?.let { startPlaceDownload(id, it) }
    }

    fun delete(id: Long) {
        val region = regions[id] ?: return
        offlinePlaces.beginDelete(id)
        placeJobs.remove(id)?.cancel()
        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() {
                regions.remove(id)
                entries.remove(id)
                sizeLimitStops.remove(id)
                offlinePlaces.remove(id)
                publish()
                packDatabase()
            }

            override fun onError(error: String) {
                offlinePlaces.deleteFailed(id)
                message("Waypoint couldn't remove this map area. Try again.")
            }
        })
    }

    fun clearNotice() {
        mutableState.value = mutableState.value.copy(notice = null)
    }

    private fun attach(region: OfflineRegion) {
        regions[region.id] = region
        val hasPlaces = offlinePlaces.contains(region.id)
        val includesPlaces = metadataIncludesPlaces(region)
        val current = entries[region.id] ?: OfflineMapRegion(
            id = region.id,
            name = metadataName(region),
            center = metadataCenter(region),
            active = false,
            placesIncluded = includesPlaces,
            placesComplete = hasPlaces,
            placesError = if (includesPlaces && !hasPlaces) "Place download interrupted. Resume this area to try again." else null,
            placesBytes = offlinePlaces.bytes(region.id),
        )
        entries[region.id] = current.copy(placesIncluded = includesPlaces, placesComplete = hasPlaces, placesBytes = offlinePlaces.bytes(region.id))
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if ((status.completedResourceSize > MAX_DOWNLOAD_BYTES || status.completedTileCount > MAX_DOWNLOAD_TILES) &&
                    !sizeLimitStops.contains(region.id)) {
                    sizeLimitStops += region.id
                    stopForSizeLimit(region)
                    return
                }
                entries[region.id] = entryFrom(region, status)
                publish()
            }

            override fun onError(error: OfflineRegionError) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                entries[region.id]?.let {
                    entries[region.id] = it.copy(active = false, error = "Download paused. Check your connection, then resume it.")
                }
                publish()
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                entries[region.id]?.let {
                    entries[region.id] = it.copy(active = false, error = "Device map storage is full. Remove an area and try again.")
                }
                publish()
            }
        })
        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                if (status == null) return
                entries[region.id] = entryFrom(region, status)
                publish()
            }

            override fun onError(error: String?) = Unit
        })
    }

    private fun entryFrom(region: OfflineRegion, status: OfflineRegionStatus): OfflineMapRegion {
        val previous = entries[region.id] ?: OfflineMapRegion(region.id, metadataName(region), metadataCenter(region))
        val placesComplete = offlinePlaces.contains(region.id)
        return previous.copy(
            name = metadataName(region), center = metadataCenter(region), complete = status.isComplete,
            active = status.downloadState == OfflineRegion.STATE_ACTIVE && !status.isComplete,
            completedResources = status.completedResourceCount, requiredResources = status.requiredResourceCount,
            progressIsPrecise = status.isRequiredResourceCountPrecise, completedTiles = status.completedTileCount,
            completedBytes = status.completedResourceSize, placesIncluded = metadataIncludesPlaces(region),
            placesComplete = placesComplete, placesBytes = offlinePlaces.bytes(region.id),
        )
    }

    private fun startPlaceDownload(id: Long, area: OfflineMapArea) {
        if (placeJobs[id]?.isActive == true || offlinePlaces.contains(id)) return
        val saveToken = offlinePlaces.beginSave(id) ?: return
        entries[id]?.let { entries[id] = it.copy(placesIncluded = true, placesActive = true, placesProgress = 0f, placesError = null) }
        publish()
        val job = placeScope.launch(start = CoroutineStart.LAZY) {
            val ownedJob = coroutineContext[Job]
            try {
                val places = VelaNearbyPlacesRepository().downloadArea(area.south, area.west, area.north, area.east) { completed, total ->
                    withContext(Dispatchers.Main.immediate) {
                        entries[id]?.let { entries[id] = it.copy(placesActive = true, placesProgress = (completed.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)) }
                        publish()
                    }
                }
                val bytes = offlinePlaces.save(id, saveToken, OfflinePlacesStore.Bounds(area.south, area.west, area.north, area.east), places)
                entries[id]?.let {
                    entries[id] = it.copy(placesIncluded = true, placesComplete = true, placesActive = false, placesProgress = 1f, placesError = null, placesBytes = bytes)
                }
                publish()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                entries[id]?.let {
                    entries[id] = it.copy(placesIncluded = true, placesActive = false, placesProgress = null,
                        placesError = error.message?.take(180) ?: "Open places couldn't be saved. Resume the area to try again.")
                }
                publish()
            } finally {
                offlinePlaces.cancelSave(id, saveToken)
                if (placeJobs[id] === ownedJob) placeJobs.remove(id)
            }
        }
        placeJobs[id] = job
        job.start()
    }

    private fun readArea(region: OfflineRegion): OfflineMapArea? = runCatching {
        val json = JSONObject(String(region.metadata, Charsets.UTF_8))
        OfflineMapArea(
            south = json.optDouble(KEY_SOUTH, Double.NaN), west = json.optDouble(KEY_WEST, Double.NaN),
            north = json.optDouble(KEY_NORTH, Double.NaN), east = json.optDouble(KEY_EAST, Double.NaN),
            zoom = 14.0,
        ).takeIf { it.valid }
    }.getOrNull()

    private fun metadataIncludesPlaces(region: OfflineRegion
