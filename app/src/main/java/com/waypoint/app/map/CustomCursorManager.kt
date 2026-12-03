package com.waypoint.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileOutputStream

/**
 * Manages user-imported custom 2D cursor icons (PNG/WebP) per travel mode.
 * Stored in app-private storage so they survive app updates with zero extra permissions.
 */
object CustomCursorManager {
    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, "custom_cursors").apply { mkdirs() }

    private fun fileFor(context: Context, mode: TravelMode): File =
        File(dir(context), "${mode.name.lowercase()}.png")

    fun saveIcon(context: Context, mode: TravelMode, uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val decoded = BitmapFactory.decodeStream(input) ?: return false
            val maxDim = 256
            val scale = minOf(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height, 1f)
            val w = (decoded.width * scale).toInt().coerceAtLeast(1)
            val h = (decoded.height * scale).toInt().coerceAtLeast(1)
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(decoded, w, h, true) else decoded
            FileOutputStream(fileFor(context, mode)).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            true
        } ?: false
    }.getOrDefault(false)

    fun loadBitmap(context: Context, mode: TravelMode): Bitmap? {
        val f = fileFor(context, mode)
        if (!f.isFile || f.length() == 0L) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    fun deleteIcon(context: Context, mode: TravelMode) {
        fileFor(context, mode).delete()
    }
}

@Composable
internal fun CustomCursorImporterSection() {
    val context = LocalContext.current
    var pendingMode by remember { mutableStateOf<TravelMode?>(null) }
    var revision by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingMode
        if (uri != null && target != null) {
            if (CustomCursorManager.saveIcon(context, target, uri)) {
                revision++
            }
        }
        pendingMode = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Custom vehicle & avatar icons", style = MaterialTheme.typography.titleMedium)
        Text(
            "Import any transparent PNG or WebP icon (cars, bikes, bicycles, or walking avatars) for each travel mode.",
            style = MaterialTheme.typography.bodySmall,
            color = Muted
        )

        TravelMode.entries.forEach { mode ->
            val bitmap = remember(mode, revision) { CustomCursorManager.loadBitmap(context, mode) }
            Surface(shape = RoundedCornerShape(14.dp), color = Panel, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF14181F))
                                .border(1.dp, Color(0xFF2B313B), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "${mode.label} custom icon",
                                    modifier = Modifier.size(36.dp)
                                )
                            } else {
                                Icon(Icons.Default.AddPhotoAlternate, null, tint = Muted, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column {
                            Text(mode.label, color = Cream, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (bitmap != null) "Custom icon active" else "Default marker",
                                color = if (bitmap != null) WaypointColors.accent else Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = {
                            pendingMode = mode
                            picker.launch(arrayOf("image/png", "image/webp", "image/*"))
                        }) {
                            Text(if (bitmap != null) "Change" else "Pick PNG")
                        }
                        if (bitmap != null) {
                            Spacer(Modifier.size(4.dp))
                            IconButton(onClick = {
                                CustomCursorManager.deleteIcon(context, mode)
                                revision++
                            }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Reset icon", tint = Color(0xFFFF6B6B))
                            }
                        }
                    }
                }
            }
        }
    }
}
