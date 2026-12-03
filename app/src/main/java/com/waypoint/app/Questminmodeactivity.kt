package com.waypoint.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
      "id": "oled-water-outline",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "water",
      "paint": {
        "line-color": "#262626",
        "line-width": 1.0
      }
    },
    {
      "id": "oled-roads-minor",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "minzoom": 13,
      "paint": {
        "line-color": "#2E2E2E",
        "line-width": 1.6
      }
    },
    {
      "id": "oled-roads-major",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "motorway", "trunk", "primary", "secondary"],
      "paint": {
        "line-color": "#4A4A4A",
        "line-width": 3.0
      }
    }
  ]
}
"""

class QuestMinModeActivity : ComponentActivity() {
    // 0 = Auto (system light sensor), 1 = Night Dim (10%), 2 = Sunlight Boost (85%)
    private val brightnessSteps = floatArrayOf(
        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
        0.10f,
        0.85f
    )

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
            var modeStep by remember { mutableIntStateOf(0) }

                        val wasNavigating = remember { androidx.compose.runtime.mutableStateOf(state.navigating) }
            LaunchedEffect(state.arrived, state.navigating) {
                if (state.navigating) wasNavigating.value = true
                if (state.arrived || (wasNavigating.value && !state.navigating)) {
                    finish()
                }
            }

            QuestMinModeScreen(
                state = state,
                brightnessStep = modeStep,
                onCycleBrightness = {
                    modeStep = (modeStep + 1) % brightnessSteps.size
                    applyBrightness(brightnessSteps[modeStep])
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
    brightnessStep: Int,
    onCycleBrightness: () -> Unit,
    onExitToFullMap: () -> Unit,
) {
    // 8-point AMOLED burn-in protection drift every 45 seconds
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(45_000L)
            shiftStep = (shiftStep + 1) % 8
        }
    }
    val shiftX = when (shiftStep) { 1, 2 -> 3.dp; 5, 6 -> (-3).dp; else -> 0.dp }
    val shiftY = when (shiftStep) { 2, 3, 4 -> 3.dp; 6, 7 -> (-3).dp; else -> 0.dp }

    val context = LocalContext.current
    val guidance = routeGuidance(state.route, state.progress)
    val progress = state.progress
    val steps = state.route?.steps.orEmpty()
    val nextIndex = progress?.nextStep ?: 0
    val nextManeuver = guidance.maneuver ?: steps.getOrNull(nextIndex)
    val thenManeuver = steps.getOrNull(nextIndex + 1)
    val currentRoadName = steps.getOrNull((nextIndex - 1).coerceAtLeast(0))?.road?.takeIf { it.isNotBlank() }
        ?: nextManeuver?.road?.takeIf { it.isNotBlank() }
    val nextRoadLabel = nextManeuver?.road?.takeIf { it.isNotBlank() }

    val remSeconds = progress?.seconds ?: state.route?.seconds ?: 0.0
    val remEtaText = formatMinModeEta(remSeconds)
    val remDistText = formatDistance(progress?.remaining ?: state.route?.meters ?: 0.0, state.imperial)
    val arrivalTimeText = remember(remSeconds.roundToInt() / 30) {
        val arrivalMillis = System.currentTimeMillis() + (remSeconds * 1000.0).toLong()
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(arrivalMillis))
    }
    val toTurnText = if (progress != null) formatDistance(progress.toTurn, state.imperial) else "—"
    val primaryCue = if (!state.gpsReady) state.gpsStatus
        else if (state.offRoute) "Rerouting..."
        else nextRoadLabel ?: guidance.instruction

    var turnScreenPoint by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Full-screen 10 FPS pure-black monochrome MapLibre map
        OledMinMapView(
            state = state,
            nextManeuver = nextManeuver,
            onTurnScreenPoint = { turnScreenPoint = it },
            modifier = Modifier.fillMaxSize()
        )

        // Tap anywhere on the map area to exit back to the full game map (just like Google Maps)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onExitToFullMap
                )
        )

        // 2. Floating next-turn street callout bubble ("↱ Marion St") anchored at turn coordinate
        if (nextRoadLabel != null && turnScreenPoint != null) {
            val pt = turnScreenPoint!!
            val bubbleW = with(density) { 140.dp.toPx() }
            val bubbleH = with(density) { 34.dp.toPx() }
            Row(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (pt.x - bubbleW).roundToInt().coerceAtLeast(16),
                            y = (pt.y - bubbleH - 12).roundToInt().coerceAtLeast(220)
                        )
                    }
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF2B2B2B))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = minModeManeuverIcon(nextManeuver),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = nextRoadLabel,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 3. Lower-third navigation puck (dark oval + crisp white chevron) + current road pill ("US-101 S")
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(width = 62.dp, height = 42.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF1A1A1A)),
                contentAlignment = Alignment.Center
            ) {
                val customBmp = remember(state.mode) { CustomCursorManager.loadBitmap(context, state.mode) }
                if (customBmp != null) {
                    Image(
                        bitmap = customBmp.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(34.dp)
                    )
                } else {
                    Canvas(modifier = Modifier.size(22.dp)) {
                        val path = Path().apply {
                            moveTo(size.width / 2f, 0f)
                            lineTo(size.width * 0.90f, size.height)
                            lineTo(size.width / 2f, size.height * 0.72f)
                            lineTo(size.width * 0.10f, size.height)
                            close()
                        }
                        drawPath(path, color = Color.White)
                    }
                }
            }
            if (currentRoadName != null) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF3A3A3A))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = currentRoadName,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4. Top floating rounded Turn Card + attached "Then ↱" sub-tab
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .offset(x = shiftX, y = shiftY)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF121212))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = minModeManeuverIcon(nextManeuver),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = toTurnText,
                        color = Color(0xFFE5E5E5),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Text(
                        text = primaryCue,
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF222222))
                        .clickable(onClick = onCycleBrightness)
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = when (brightnessStep) {
                            0 -> Icons.Default.BrightnessAuto
                            1 -> Icons.Default.BrightnessLow
                            else -> Icons.Default.BrightnessHigh
                        },
                        contentDescription = "Cycle brightness",
                        tint = Color(0xFFD0D0D0),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (thenManeuver != null) {
                Row(
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                        .background(Color(0xFF121212))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Then",
                        color = Color(0xFFD5D5D5),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = minModeManeuverIcon(thenManeuver),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 5. Minimal centered Google-style bottom ETA strip ("7 min / 2.6 mi · 6:09 PM")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black)
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 14.dp)
                .offset(x = shiftX, y = shiftY),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = remEtaText,
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "$remDistText · $arrivalTimeText",
                color = Color(0xFFBDBDBD),
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal
            )
        }
    }
}

@Composable
private fun OledMinMapView(
    state: NavState,
    nextManeuver: Maneuver?,
    onTurnScreenPoint: (Offset?) -> Unit,
    modifier: Modifier = Modifier,
) {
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
            map.setStyle(Style.Builder().fromJson(com.waypoint.app.offline.RegionPackManager.rewriteStyleForOfflinePack(context, OLED_MIN_STYLE_JSON))) { style ->
                style.addSource(GeoJsonSource("min-route-past", FeatureCollection.fromFeatures(emptyArray<Feature>())))
                style.addLayer(
                    LineLayer("min-route-past-line", "min-route-past").withProperties(
                        lineColor("#555555"),
                        lineWidth(6.5f),
                        lineCap(Property.LINE_CAP_ROUND),
                        lineJoin(Property.LINE_JOIN_ROUND)
                    )
                )
                style.addSource(GeoJsonSource("min-route", FeatureCollection.fromFeatures(emptyArray<Feature>())))
                style.addLayer(
                    LineLayer("min-route-line", "min-route").withProperties(
                        lineColor("#FFFFFF"),
                        lineWidth(8.0f),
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
        val fullPts = state.route?.points.orEmpty()
        val remPts = state.progress?.remainingShape?.takeIf { it.size >= 2 } ?: fullPts

        mapRef?.style?.getSourceAs<GeoJsonSource>("min-route-past")?.let { pastSrc ->
            if (fullPts.size >= 2) {
                pastSrc.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(fullPts.map { Point.fromLngLat(it.lon, it.lat) })))
            } else {
                pastSrc.setGeoJson(FeatureCollection.fromFeatures(emptyArray<Feature>()))
            }
        }
        mapRef?.style?.getSourceAs<GeoJsonSource>("min-route")?.let { src ->
            if (remPts.size >= 2) {
                src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(remPts.map { Point.fromLngLat(it.lon, it.lat) })))
            } else {
                src.setGeoJson(FeatureCollection.fromFeatures(emptyArray<Feature>()))
            }
        }
    }

    LaunchedEffect(styleReady, state.fix, state.progress?.snapped, state.bearing, nextManeuver) {
        val map = mapRef ?: return@LaunchedEffect
        val pos = state.progress?.snapped ?: state.fix ?: state.route?.points?.firstOrNull() ?: return@LaunchedEffect
        val topPad = (mapView.height * 0.42).toDouble().coerceAtLeast(0.0)
        val camera = CameraPosition.Builder()
            .target(LatLng(pos.lat, pos.lon))
            .zoom(16.2)
            .tilt(48.0)
            .bearing(state.bearing.toDouble())
            .padding(0.0, topPad, 0.0, 0.0)
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))

        if (nextManeuver != null && mapView.width > 0 && mapView.height > 0) {
            val screenPt = map.projection.toScreenLocation(LatLng(nextManeuver.point.lat, nextManeuver.point.lon))
            if (screenPt.y in (mapView.height * 0.20f)..(mapView.height * 0.72f)) {
                onTurnScreenPoint(Offset(screenPt.x, screenPt.y))
            } else {
                onTurnScreenPoint(null)
            }
        } else {
            onTurnScreenPoint(null)
        }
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
