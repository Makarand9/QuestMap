package com.waypoint.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Native pure-black OLED Power-Saving Mode for QuestMap.
 * Inspired by Google Maps' MinModeActivity, but runs natively on any Android 8.1+
 * device across all travel modes with zero Shizuku or Root required.
 */
class QuestMinModeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyBrightness(0.18f)

        val controller = (application as WaypointApplication).navigation
        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            var dimLevel by remember { mutableFloatStateOf(0.18f) }

            LaunchedEffect(state.arrived, state.navigating) {
                if (state.arrived || !state.navigating) {
                    finish()
                }
            }

            QuestMinModeScreen(
                state = state,
                isDimmed = dimLevel <= 0.25f,
                onToggleBrightness = {
                    dimLevel = if (dimLevel <= 0.25f) 0.55f else 0.18f
                    applyBrightness(dimLevel)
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
    isDimmed: Boolean,
    onToggleBrightness: () -> Unit,
    onExitToFullMap: () -> Unit,
) {
    // Subtle pixel shift every 60 seconds to prevent OLED burn-in.
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            shiftStep = (shiftStep + 1) % 4
        }
    }
    val shiftX = when (shiftStep) { 1 -> 3.dp; 2 -> (-3).dp; else -> 0.dp }
    val shiftY = when (shiftStep) { 2 -> 3.dp; 3 -> (-3).dp; else -> 0.dp }

    val guidance = routeGuidance(state.route, state.progress)
    val progress = state.progress
    val accent = Color(0xFFFFB000)
    val muted = Color(0xFF8A8A8A)
    val speedVal = if (state.imperial) (state.speed * 2.23694f).roundToInt() else (state.speed * 3.6f).roundToInt()
    val speedUnit = if (state.imperial) "mph" else "km/h"
    val remMinutes = ((progress?.seconds ?: state.route?.seconds ?: 0.0) / 60.0).roundToInt().coerceAtLeast(1)
    val remDist = formatDistance(progress?.remaining ?: state.route?.meters ?: 0.0, state.imperial)
    val toTurnText = if (progress != null) formatDistance(progress.toTurn, state.imperial) else "—"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 24.dp, vertical = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .offset(x = shiftX, y = shiftY),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: Mode + Power Saver badge + Dim toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    Text(
                        text = "POWER SAVER · ${state.mode.name}",
                        color = muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Color(0xFF2B2B2B), RoundedCornerShape(20.dp))
                        .clickable(onClick = onToggleBrightness)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = if (isDimmed) Icons.Default.BrightnessLow else Icons.Default.BrightnessHigh,
                        contentDescription = "Toggle brightness",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Center: Giant OLED maneuver arrow + distance + instruction
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = minModeManeuverIcon(guidance.maneuver),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(116.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (state.offRoute) "Rerouting..." else toTurnText,
                    color = accent,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (!state.gpsReady) state.gpsStatus else guidance.instruction,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                state.selected?.name?.let { dest ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = dest,
                        color = muted,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom: ETA + Remaining + Speed + Exit button
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color(0xFF222222), RoundedCornerShape(16.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("$remMinutes min", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(remDist, color = muted, fontSize = 13.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("$speedVal", color = if (state.overSpeedLimit) Color(0xFFFF5252) else Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(speedUnit, color = muted, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .border(1.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                        .clickable(onClick = onExitToFullMap)
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("Tap to return to full map", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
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
