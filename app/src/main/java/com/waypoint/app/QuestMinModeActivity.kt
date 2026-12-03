package com.waypoint.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.RoundaboutRight
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.TurnSharpLeft
import androidx.compose.material.icons.filled.TurnSharpRight
import androidx.compose.material.icons.filled.TurnSlightLeft
import androidx.compose.material.icons.filled.TurnSlightRight
import androidx.compose.material.icons.filled.UTurnLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.roundToInt

private const val OLED_MIN_STYLE_JSON = """
{
  "version": 8,
  "sources": {
    "openmaptiles": {
      "type": "vector",
      "url": "https://tiles.openfreemap.org/planet"
    }
  },
  "layers": [
    {
      "id": "oled-bg",
      "type": "background",
      "paint": { "background-color": "#000000" }
    },
    {
      "id": "oled-roads-minor",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "minzoom": 13,
      "paint": {
        "line-color": "#262626",
        "line-width": 1.2
      }
    },
    {
      "id": "oled-roads-major",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "motorway", "trunk", "primary", "secondary"],
      "paint": {
        "line-color": "#454545",
        "line-width": 2.2
      }
    }
  ]
}
"""

class QuestMinModeActivity : ComponentActivity() {
    private val brightnessSteps = floatArrayOf(0.01f, 0.05f, 0.20f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyBrightness(brightnessSteps[0])

        val controller = (application as WaypointApplication).navigation
        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            var dimStep by remember { mutableIntStateOf(0) }

            LaunchedEffect(state.arrived, state.navigating) {
                if (state.arrived || !state.navigating) {
                    finish()
                }
            }

            QuestMinModeScreen(
                state = state,
                dimStep = dimStep,
                onCycleBrightness = {
                    dimStep = (dimStep + 1) % brightnessSteps.size
                    applyBrightness(brightnessSteps[dimStep])
                },
                onExitToFullMap = {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                    finish()
                }
            )
        }
    }

    private fun applyBrightness(value: Float) {
        val params = window.attributes
        params.screenBrightness = value
        window.attributes = params
    }
}

@Composable
private fun QuestMinModeScreen(
    state: NavState,
    dimStep: Int,
    onCycleBrightness: () -> Unit,
    onExitToFullMap: () -> Unit,
) {
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            shiftStep = (shiftStep + 1) % 4
        }
    }
    val shiftX = when (shiftStep) { 1 -> 2.dp; 2 -> (-2).dp; else -> 0.dp }
    val shiftY = when (shiftStep) { 2 -> 2.dp; 3 -> (-2).dp; else -> 0.dp }

    val guidance = routeGuidance(state.route, state.progress)
    val progress = state.progress
    val muted = Color(0xFF7A7A7A)
    val softWhite = Color(0xFFDADADA)
    val speedVal = if (state.imperial) (state.speed * 2.23694f).roundToInt() else (state.speed * 3.6f).roundToInt()
    val speedUnit = if (state.imperial) "mph" else "km/h"
    val remText = formatMinModeEta(progress?.seconds ?: state.route?.seconds ?: 0.0)
    val remDist = formatDistance(progress?.remaining ?: state.route?.meters ?: 0.0, state.imperial)
    val toTurnText = if (progress != null) formatDistance(progress.toTurn, state.imperial) else "—"
    val veilAlpha = when (dimStep) { 0 -> 0.35f; 1 -> 0.18f; else -> 0.0f }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Live 10 FPS pure-black monochrome OLED MapLibre map
        OledMinMapView(state = state, modifier = Modifier.fillMaxSize())

        // Centered monochrome navigation arrow
        Canvas(
            modifier = Modifier
                .size(28.dp)
                .align(Alignment.Center)
        ) {
            val path = Path().apply {
                moveTo(size.width / 2f, 0f)
                lineTo(size.width * 0.88f, size.height)
                lineTo(size.width / 2f, size.height * 0.76f)
                lineTo(size.width * 0.12f, size.height)
                close()
            }
            drawPath(path, color = softWhite)
        }

        // Top compact monochrome turn banner
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.88f))
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .offset(x = shiftX, y = shiftY)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, tint = softWhite, modifier = Modifier.size(16.dp))
                    Text(
                        text = "POWER SAVER · ${state.mode.name}",
                        color = muted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Color(0xFF2B2B2B), RoundedCornerShape(18.dp))
                        .clickable(onClick = onCycleBrightness)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = when (dimStep) {
                            0 -> Icons.Default.BrightnessLow
                            1 -> Icons.Default.BrightnessMedium
                            else -> Icons.Default.BrightnessHigh
                        },
                        contentDescription = "Cycle brightness",
                        tint = softWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = minModeManeuverIcon(guidance.maneuver),
                    contentDescription = null,
                    tint = softWhite,
                    modifier = Modifier.size(54.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.offRoute) "Rerouting..." else toTurnText,
                        color = softWhite,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (!state.gpsReady) state.gpsStatus else guidance.instruction,
                        color = Color(0xFFB0B0B0),
                        fontSize = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Bottom compact ETA + Speed + Exit bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.88f))
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .offset(x = shiftX, y = shiftY),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF242424), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(remText, color = softWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(remDist, color = muted, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "$speedVal",
                        color = if (state.overSpeedLimit) Color(0xFFD96B6B) else softWhite,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(speedUnit, color = muted, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.dp, Color(0xFF2E2E2E), RoundedCornerShape(20.dp))
                    .clickable(onClick = onExitToFullMap)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = null, tint = softWhite, modifier = Modifier.size(16.dp))
                Text("Return to full map", color = softWhite, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Extra software OLED dimming veil (touch pass-through)
        if (veilAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = veilAlpha))
            )
        }
    }
}

@Composable
private fun OledMinMapView(state: NavState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
            setMaximumFps(10)
        }
    }

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            mapRef = map
            map.uiSettings.apply {
                isCompassEnabled = false
                isLogoEnabled = false
                isAttributionEnabled = false
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
                isScrollGesturesEnabled = false
                isZoomGesturesEnabled = false
            }
            map.setStyle(Style.Builder().fromJson(OLED_MIN_STYLE_JSON)) { style ->
                style.addSource(GeoJsonSource("min-route", FeatureCollection.fromFeatures(emptyArray<Feature>())))
                style.addLayer(
                    LineLayer("min-route-line", "min-route").withProperties(
                        lineColor("#E0E0E0"),
                        lineWidth(6.0f),
                        lineCap(Property.LINE_CAP_ROUND),
                        lineJoin(Property.LINE_JOIN_ROUND)
                    )
                )
                styleReady = true
            }
        }
    }

    LaunchedEffect(styleReady, state.route, state.progress?.remainingShape) {
        if (!styleReady) return@LaunchedEffect
        val pts = state.progress?.remainingShape?.takeIf { it.size >= 2 } ?: state.route?.points.orEmpty()
        val source = mapRef?.style?.getSourceAs<GeoJsonSource>("min-route") ?: return@LaunchedEffect
        if (pts.size >= 2) {
            val line = LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) })
            source.setGeoJson(Feature.fromGeometry(line))
        } else {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyArray<Feature>()))
        }
    }

    LaunchedEffect(styleReady, state.fix, state.progress?.snapped, state.bearing) {
        val map = mapRef ?: return@LaunchedEffect
        val pos = state.progress?.snapped ?: state.fix ?: state.route?.points?.firstOrNull() ?: return@LaunchedEffect
        val camera = CameraPosition.Builder()
            .target(LatLng(pos.lat, pos.lon))
            .zoom(16.0)
            .tilt(45.0)
            .bearing(state.bearing.toDouble())
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun formatMinModeEta(seconds: Double): String {
    val totalMin = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    val hrs = totalMin / 60
    val mins = totalMin % 60
    return if (hrs > 0) "${hrs} hr ${mins} min" else "${mins} min"
}

private fun minModeManeuverIcon(maneuver: Maneuver?): ImageVector {
    if (maneuver == null) return Icons.Default.Straight
    return when (maneuver.type) {
        "arrive" -> Icons.Default.Flag
        "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> Icons.Default.RoundaboutRight
        else -> when (maneuver.modifier) {
            "uturn" -> Icons.Default.UTurnLeft
            "left" -> Icons.Default.TurnLeft
            "right" -> Icons.Default.TurnRight
            "sharp left" -> Icons.Default.TurnSharpLeft
            "sharp right" -> Icons.Default.TurnSharpRight
            "slight left" -> Icons.Default.TurnSlightLeft
            "slight right" -> Icons.Default.TurnSlightRight
            else -> Icons.Default.Straight
        }
    }
}
