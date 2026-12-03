package com.waypoint.app.offline

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.waypoint.app.Cream
import com.waypoint.app.Muted
import com.waypoint.app.Panel
import com.waypoint.app.WaypointColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class RegionPackInfo(
    val slug: String,
    val displayName: String,
    val tilesUrl: String?,
    val tilesBytes: Long,
    val routingUrl: String?,
    val routingBytes: Long,
    val remoteUpdatedAt: String? = null,
    val installedUpdatedAt: String? = null,
    val installed: Boolean = false,
    val active: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val statusText: String? = null,
) {
    val updateAvailable: Boolean
        get() = installed && !remoteUpdatedAt.isNullOrBlank() && remoteUpdatedAt != installedUpdatedAt
}

data class WorldRegionEntry(
    val id: String,
    val name: String,
    val parent: String,
)

data class RegionPacksUiState(
    val loading: Boolean = false,
    val packs: List<RegionPackInfo> = emptyList(),
    val worldRegions: List<WorldRegionEntry> = emptyList(),
    val error: String? = null,
)

object RegionPackManager {
    private const val RELEASE_API = "https://api.github.com/repos/Makarand9/QuestMap/releases/tags/map-packs"
    private const val GEOFABRIK_INDEX = "https://download.geofabrik.de/index-v1-nogeom.json"
    private const val PREFS_NAME = "questmap_region_packs"
    private const val KEY_ACTIVE_SLUG = "active_slug"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(RegionPacksUiState())
    val state: StateFlow<RegionPacksUiState> = _state.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun packsRoot(context: Context): File =
        File(context.applicationContext.filesDir, "questmap_packs").apply { mkdirs() }

    private fun packDir(context: Context, slug: String): File = File(packsRoot(context), slug)

    fun activeSlug(context: Context): String? = prefs(context).getString(KEY_ACTIVE_SLUG, null)

    fun setActiveSlug(context: Context, slug: String?) {
        prefs(context).edit().putString(KEY_ACTIVE_SLUG, slug).apply()
        val cur = _state.value
        _state.value = cur.copy(packs = cur.packs.map { it.copy(active = it.slug == slug && it.installed) })
    }

    private fun installedVersion(context: Context, slug: String): String? =
        prefs(context).getString("ver_$slug", null)

    private fun saveInstalledVersion(context: Context, slug: String, updatedAt: String?) {
        prefs(context).edit().putString("ver_$slug", updatedAt ?: "").apply()
    }

    fun activePmtilesUri(context: Context): String? {
        val slug = activeSlug(context) ?: return null
        val file = File(packDir(context, slug), "tiles.pmtiles")
        return if (file.isFile && file.length() > 1024L) "pmtiles://${Uri.fromFile(file)}" else null
    }

    fun activeRoutingDir(context: Context): File? {
        val slug = activeSlug(context) ?: return null
        val dir = File(packDir(context, slug), "routing/graph-cache")
        return if (dir.isDirectory && File(dir, "properties").isFile) dir else null
    }

    fun rewriteStyleForOfflinePack(context: Context, styleJson: String): String {
        val pmtilesUri = activePmtilesUri(context) ?: return styleJson
        return styleJson.replace("https://tiles.openfreemap.org/planet", pmtilesUri)
    }

    fun refresh(context: Context) {
        val appCtx = context.applicationContext
        _state.value = _state.value.copy(loading = true, error = null)
        scope.launch {
            try {
                val active = activeSlug(appCtx)
                val packsBySlug = linkedMapOf<String, RegionPackInfo>()

                // 1. Scan installed local packs (works offline in Airplane Mode)
                packsRoot(appCtx).listFiles()?.filter { it.isDirectory }?.forEach { dir ->
                    val slug = dir.name
                    val tilesFile = File(dir, "tiles.pmtiles")
                    if (tilesFile.isFile && tilesFile.length() > 1024L) {
                        packsBySlug[slug] = RegionPackInfo(
                            slug = slug,
                            displayName = formatSlugName(slug),
                            tilesUrl = null,
                            tilesBytes = tilesFile.length(),
                            routingUrl = null,
                            routingBytes = 0L,
                            installedUpdatedAt = installedVersion(appCtx, slug),
                            installed = true,
                            active = slug == active,
                        )
                    }
                }

                // 2. Fetch available pre-built State packs + timestamps from GitHub Releases
                runCatching {
                    val req = Request.Builder().url(RELEASE_API).header("Accept", "application/vnd.github+json").build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val assets = JSONObject(resp.body.string()).optJSONArray("assets")
                            if (assets != null) {
                                val tileMap = mutableMapOf<String, Triple<String, Long, String>>()
                                val routeMap = mutableMapOf<String, Pair<String, Long>>()
                                for (i in 0 until assets.length()) {
                                    val a = assets.getJSONObject(i)
                                    val name = a.optString("name")
                                    val url = a.optString("browser_download_url")
                                    val size = a.optLong("size", 0L)
                                    val updatedAt = a.optString("updated_at")
                                    when {
                                        name.endsWith("-tiles.pmtiles") ->
                                            tileMap[name.removeSuffix("-tiles.pmtiles")] = Triple(url, size, updatedAt)
                                        name.endsWith("-routing.zip") ->
                                            routeMap[name.removeSuffix("-routing.zip")] = url to size
                                    }
                                }
                                tileMap.forEach { (slug, tInfo) ->
                                    val rPair = routeMap[slug]
                                    val existing = packsBySlug[slug]
                                    packsBySlug[slug] = RegionPackInfo(
                                        slug = slug,
                                        displayName = formatSlugName(slug),
                                        tilesUrl = tInfo.first,
                                        tilesBytes = tInfo.second,
                                        routingUrl = rPair?.first,
                                        routingBytes = rPair?.second ?: 0L,
                                        remoteUpdatedAt = tInfo.third.take(10),
                                        installedUpdatedAt = existing?.installedUpdatedAt ?: installedVersion(appCtx, slug),
                                        installed = existing?.installed == true,
                                        active = existing?.active == true,
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Worldwide Geofabrik directory
                val worldList = mutableListOf<WorldRegionEntry>()
                runCatching {
                    val req = Request.Builder().url(GEOFABRIK_INDEX).build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val features = JSONObject(resp.body.string()).optJSONArray("features")
                            if (features != null) {
                                for (i in 0 until features.length()) {
                                    val props = features.getJSONObject(i).optJSONObject("properties") ?: continue
                                    val id = props.optString("id")
                                    val name = props.optString("name")
                                    val parent = props.optString("parent", "World")
                                    if (id.isNotBlank() && name.isNotBlank()) {
                                        worldList += WorldRegionEntry(id, name, parent)
                                    }
                                }
                            }
                        }
                    }
                }

                _state.value = RegionPacksUiState(
                    loading = false,
                    packs = packsBySlug.values.sortedWith(compareByDescending<RegionPackInfo> { it.installed }.thenBy { it.displayName }),
                    worldRegions = worldList.sortedBy { it.name },
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = e.message ?: "Couldn't load region packs.")
            }
        }
    }

    fun downloadPack(context: Context, pack: RegionPackInfo) {
        val appCtx = context.applicationContext
        val tilesUrl = pack.tilesUrl ?: return
        scope.launch {
            val dir = packDir(appCtx, pack.slug).apply { mkdirs() }
            try {
                updatePack(pack.slug) { it.copy(downloading = true, progress = 0.02f, statusText = "Downloading map tiles...") }
                val tilesTmp = File(dir, "tiles.pmtiles.part")
                downloadFile(tilesUrl, tilesTmp) { frac ->
                    updatePack(pack.slug) { it.copy(progress = frac * 0.65f, statusText = "Map tiles ${(frac * 100).toInt()}%") }
                }
                val tilesFinal = File(dir, "tiles.pmtiles")
                if (tilesFinal.exists()) tilesFinal.delete()
                tilesTmp.renameTo(tilesFinal)

                if (pack.routingUrl != null) {
                    updatePack(pack.slug) { it.copy(progress = 0.68f, statusText = "Downloading offline routing...") }
                    val zipTmp = File(dir, "routing.zip")
                    downloadFile(pack.routingUrl, zipTmp) { frac ->
                        updatePack(pack.slug) { it.copy(progress = 0.65f + frac * 0.25f, statusText = "Routing ${(frac * 100).toInt()}%") }
                    }
                    updatePack(pack.slug) { it.copy(progress = 0.92f, statusText = "Extracting routing graph...") }
                    val routingDir = File(dir, "routing").apply { deleteRecursively(); mkdirs() }
                    unzip(zipTmp, routingDir)
                    zipTmp.delete()
                }

                saveInstalledVersion(appCtx, pack.slug, pack.remoteUpdatedAt)
                setActiveSlug(appCtx, pack.slug)
                updatePack(pack.slug) {
                    it.copy(
                        installed = true,
                        active = true,
                        installedUpdatedAt = pack.remoteUpdatedAt,
                        downloading = false,
                        progress = 1f,
                        statusText = "Up to date · Ready offline",
                    )
                }
            } catch (e: Exception) {
                updatePack(pack.slug) {
                    it.copy(downloading = false, progress = 0f, statusText = "Failed: ${e.message ?: "network error"}")
                }
            }
        }
    }

    fun deletePack(context: Context, slug: String) {
        val appCtx = context.applicationContext
        scope.launch {
            packDir(appCtx, slug).deleteRecursively()
            saveInstalledVersion(appCtx, slug, null)
            if (activeSlug(appCtx) == slug) setActiveSlug(appCtx, null)
            refresh(appCtx)
        }
    }

    private fun updatePack(slug: String, transform: (RegionPackInfo) -> RegionPackInfo) {
        val cur = _state.value
        _state.value = cur.copy(packs = cur.packs.map { if (it.slug == slug) transform(it) else it })
    }

    private fun downloadFile(url: String, dest: File, onProgress: (Float) -> Unit) {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val total = resp.body.contentLength().coerceAtLeast(1L)
            resp.body.byteStream().use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var readTotal = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        if (readTotal - lastEmit > 256 * 1024L) {
                            lastEmit = readTotal
                            onProgress((readTotal.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            onProgress(1f)
        }
    }

    private fun unzip(zipFile: File, targetDir: File) {
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath)) continue
                if (entry.isDirectory) outFile.mkdirs() else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun formatSlugName(slug: String): String =
        slug.split("-").joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.getDefault()) } }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))
        bytes > 0L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> ""
    }
}

@Composable
fun RegionPacksSection(context: Context) {
    val ui by RegionPackManager.state.collectAsState()
    var search by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { RegionPackManager.refresh(context) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Public, contentDescription = null, tint = WaypointColors.accent, modifier = Modifier.size(20.dp))
                Text("Offline State & Region Packs", style = MaterialTheme.typography.titleMedium, color = Cream, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { RegionPackManager.refresh(context) }) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh packs", tint = Muted)
            }
        }

        if (ui.loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        ui.packs.forEach { pack ->
            val totalSize = RegionPackManager.formatBytes(pack.tilesBytes + pack.routingBytes)
            Surface(shape = RoundedCornerShape(16.dp), color = Panel, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pack.displayName, style = MaterialTheme.typography.titleSmall, color = Cream, fontWeight = FontWeight.SemiBold)
                            Text(
                                buildString {
                                    if (totalSize.isNotBlank()) append(totalSize)
                                    if (!pack.remoteUpdatedAt.isNullOrBlank()) append(" · ${pack.remoteUpdatedAt}")
                                    if (pack.routingUrl != null || pack.installed) append(" · Offline Nav")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted
                            )
                            if (pack.updateAvailable) {
                                Text(
                                    "Update available (${pack.remoteUpdatedAt})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFFFB000),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (pack.installed) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (pack.updateAvailable && !pack.downloading) {
                                    FilledTonalButton(onClick = { RegionPackManager.downloadPack(context, pack) }) {
                                        Icon(Icons.Default.SystemUpdateAlt, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("Update")
                                    }
                                    Spacer(Modifier.size(4.dp))
                                } else {
                                    FilledTonalButton(onClick = {
                                        RegionPackManager.setActiveSlug(context, if (pack.active) null else pack.slug)
                                    }) {
                                        Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text(if (pack.active) "Active" else "Use")
                                    }
                                }
                                IconButton(onClick = { RegionPackManager.deletePack(context, pack.slug) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete pack", tint = Color(0xFFFF6B6B))
                                }
                            }
                        } else if (!pack.downloading) {
                            FilledTonalButton(onClick = { RegionPackManager.downloadPack(context, pack) }) {
                                Icon(Icons.Default.CloudDownload, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Download")
                            }
                        }
                    }
                    if (pack.downloading) LinearProgressIndicator(progress = { pack.progress }, modifier = Modifier.fillMaxWidth())
                    pack.statusText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = WaypointColors.accent) }
                }
            }
        }

        if (ui.worldRegions.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Browse worldwide Geofabrik regions") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (search.trim().length >= 2) {
                val matches = remember(search, ui.worldRegions) {
                    val q = search.trim().lowercase(Locale.getDefault())
                    ui.worldRegions.filter { it.name.lowercase(Locale.getDefault()).contains(q) || it.id.contains(q) }.take(8)
                }
                matches.forEach { region ->
                    Surface(shape = RoundedCornerShape(12.dp), color = Panel, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(region.name, color = Cream, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Region ID: ${region.id} · ${region.parent}", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}