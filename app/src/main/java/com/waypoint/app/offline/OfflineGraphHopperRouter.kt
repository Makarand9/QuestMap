package com.waypoint.app.offline

import android.content.Context
import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.util.Instruction
import com.waypoint.app.Coordinate
import com.waypoint.app.Maneuver
import com.waypoint.app.RoadRoute
import com.waypoint.app.TravelMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device offline turn-by-turn router powered by GraphHopper 9.1.
 * Reads the pre-compiled graph-cache from the active downloaded Region Pack.
 */
object OfflineGraphHopperRouter {
    @Volatile
    private var loadedDirPath: String? = null
    @Volatile
    private var hopper: GraphHopper? = null
    private val lock = Any()

    private fun ensureLoaded(dir: File): GraphHopper? {
        synchronized(lock) {
            if (loadedDirPath == dir.absolutePath && hopper != null) return hopper
            runCatching { hopper?.close() }
            hopper = null
            loadedDirPath = null
            return runCatching {
                GraphHopper().apply {
                    graphHopperLocation = dir.absolutePath
                    setAllowWrites(false)
                    load()
                }.also {
                    hopper = it
                    loadedDirPath = dir.absolutePath
                }
            }.getOrNull()
        }
    }

    suspend fun route(
        context: Context,
        from: Coordinate,
        to: Coordinate,
        mode: TravelMode,
    ): RoadRoute? = withContext(Dispatchers.IO) {
        val dir = RegionPackManager.activeRoutingDir(context) ?: return@withContext null
        val gh = ensureLoaded(dir) ?: return@withContext null
        val profile = when (mode) {
            TravelMode.CAR, TravelMode.MOTORCYCLE -> "car"
            TravelMode.BICYCLE -> "bike"
            TravelMode.WALK -> "foot"
        }
        val req = GHRequest(from.lat, from.lon, to.lat, to.lon).setProfile(profile)
        val rsp = runCatching { gh.route(req) }.getOrNull() ?: return@withContext null
        if (rsp.hasErrors() || rsp.all.isEmpty()) return@withContext null

        val best = rsp.best
        val pl = best.points
        val points = ArrayList<Coordinate>(pl.size())
        for (i in 0 until pl.size()) {
            points.add(Coordinate(pl.getLat(i), pl.getLon(i)))
        }
        if (points.size < 2) return@withContext null

        val steps = best.instructions.map { inst ->
            val ipt = inst.points
            val coord = if (ipt.size() > 0) Coordinate(ipt.getLat(0), ipt.getLon(0)) else points.first()
            val (type, modifier) = mapSign(inst.sign)
            Maneuver(
                point = coord,
                type = type,
                modifier = modifier,
                road = inst.name.orEmpty(),
                distance = inst.distance,
                duration = inst.time / 1000.0,
            )
        }

        RoadRoute(
            points = points,
            steps = steps,
            meters = best.distance,
            seconds = best.time / 1000.0,
            mode = mode,
        )
    }

    private fun mapSign(sign: Int): Pair<String, String> = when (sign) {
        Instruction.FINISH -> "arrive" to ""
        Instruction.USE_ROUNDABOUT -> "roundabout" to ""
        Instruction.LEAVE_ROUNDABOUT -> "exit roundabout" to ""
        Instruction.TURN_LEFT -> "turn" to "left"
        Instruction.TURN_RIGHT -> "turn" to "right"
        Instruction.TURN_SHARP_LEFT -> "turn" to "sharp left"
        Instruction.TURN_SHARP_RIGHT -> "turn" to "sharp right"
        Instruction.TURN_SLIGHT_LEFT, Instruction.KEEP_LEFT -> "turn" to "slight left"
        Instruction.TURN_SLIGHT_RIGHT, Instruction.KEEP_RIGHT -> "turn" to "slight right"
        Instruction.U_TURN_LEFT, Instruction.U_TURN_RIGHT, Instruction.U_TURN_UNKNOWN -> "turn" to "uturn"
        else -> "continue" to "straight"
    }
}
