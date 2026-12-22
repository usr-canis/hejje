package com.canis.hejje.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.canis.hejje.AppContainer
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.LandCover
import com.canis.hejje.domain.Replay
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.Zone
import com.canis.hejje.replay.Weather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/**
 * The light a drive had, for its map. [ready] once worked out; [scene] stays null for a trip too short to have
 * one. [ground] is the land as satellites saw it, once fetched.
 */
class DriveSky(val ready: Boolean = false, val scene: DriveLight.Scene? = null, val ground: List<LandCover.Picture>? = null) {
    companion object {
        /**
         * The light of the visible part of [segments]: at once from the sun (and the weather, when it was
         * looked up before), then again when the weather has been fetched. [hidden] is what the map hides;
         * the weather request leaves out every private place, whatever the map shows. The land comes last.
         */
        fun of(container: AppContainer, segments: List<Segment>, hidden: List<Zone>, weather: Boolean, land: Boolean, cache: File): Flow<DriveSky> = flow {
            val pieces = Gpx.pointsOf(segments, hidden).map { p -> p.map { DriveLight.At(it.lat, it.lon, it.time) } }
            fun light(hours: List<Weather.Hour>?) = DriveSky(true, runCatching { DriveLight.scene(pieces, hours?.map(::sky)) }.getOrNull())
            val ask = if (!weather && !land) emptyList() else {
                Replay.points(Gpx.pointsOf(segments, container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }))
            }
            val saved = if (weather) Weather.saved(cache, ask) else null
            var now = light(saved)
            emit(now)
            if (weather && saved == null) Weather.keep(container.http, cache, ask)?.let { now = light(it); emit(now) }
            val scene = now.scene
            if (land && scene != null && ask.isNotEmpty()) {
                val s = scene.samples
                container.landTiles.around(DriveLight.around(s), scene.fields[0].box, s[s.size / 2].time)?.let { emit(DriveSky(true, scene, it)) }
            }
        }.flowOn(Dispatchers.Default)

        /** The archive has no visibility, but its weather code still tells fog. */
        internal fun sky(h: Weather.Hour) =
            DriveLight.Sky(h.time * 1000, h.cloud, h.rain, (if (h.code == 45 || h.code == 48) minOf(h.visibility, 800.0) else h.visibility) / 1000)
    }
}

/** What the map tells the page around it: whether the road driven both ways is in view, and how dark the map is behind the top buttons. */
data class MapLook(val waysInView: Boolean = false, val topDark: Boolean = false)

/** Bits of road shorter than this do not switch between shared and not shared. */
private const val MIN_RUN_M = 250.0

/**
 * The routes as the lit map draws them: each point knows whether it was dark, and with two ways over
 * one road the line is cut where the way changes and where the shared road begins and ends.
 */
internal fun litRoutes(routes: List<MapRoute>, scene: DriveLight.Scene): List<MapRoute> {
    if (routes.any { it.time == null }) return routes
    val dark = routes.map { r -> BooleanArray(r.size) { Geo.sunAltitudeDeg(r.time!![it], r.lat[it], r.lon[it]) < DriveLight.DARK_EL } }
    val ways = scene.ways ?: return routes.mapIndexed { k, r -> r.part(0, r.size - 1, dark[k], -1, false) }
    val shared = DriveLight.shared(routes.map { r -> List(r.size) { DriveLight.At(r.lat[it], r.lon[it], r.time!![it]) } }, ways.split)
    return routes.flatMapIndexed { k, r ->
        class Run(val from: Int, var to: Int, val way: Int, var both: Boolean)
        val runs = ArrayList<Run>()
        for (i in 0 until r.size) {
            val way = if (r.time!![i] < ways.split) 0 else 1
            val l = runs.lastOrNull()
            if (l != null && l.way == way && l.both == shared[k][i]) l.to = i else runs += Run(i, i, way, shared[k][i])
        }
        fun length(x: Run) = (x.from + 1..x.to).sumOf { Geo.distance(r.lat[it - 1], r.lon[it - 1], r.lat[it], r.lon[it]) }
        for (i in runs.indices) {
            if (length(runs[i]) >= MIN_RUN_M) continue
            val near = listOfNotNull(runs.getOrNull(i - 1), runs.getOrNull(i + 1)).firstOrNull { it.way == runs[i].way } ?: continue
            runs[i].both = near.both
        }
        val out = ArrayList<Run>()
        for (x in runs) out.lastOrNull()?.takeIf { it.way == x.way && it.both == x.both }?.let { it.to = x.to } ?: out.add(x)
        // Each part runs on to the first point of the next, so the line has no gaps.
        out.map { r.part(it.from, minOf(it.to + 1, r.size - 1), dark[k], it.way, it.both) }.filter { it.size >= 2 }
    }
}

private fun MapRoute.part(a: Int, b: Int, dark: BooleanArray, way: Int, both: Boolean) = MapRoute(
    lat.copyOfRange(a, b + 1), lon.copyOfRange(a, b + 1), v.copyOfRange(a, b + 1), fuel?.copyOfRange(a, b + 1), fuelScale,
    time?.copyOfRange(a, b + 1), dark.copyOfRange(a, b + 1), way, both,
)

/** How strongly a part of the route shows when [shown] is the way chosen: the other way is faint, and not drawn at all on the shared road. */
internal fun MapRoute.strength(shown: Int): Float = if (way < 0 || way == shown) 1f else if (both) 0f else 0.4f

/** The small round marks for sunrise, sunset, rain and mist. */
internal object SkyMarks {
    private const val SIZE_DP = 26f
    private val paths = mapOf(
        DriveLight.Kind.SUNRISE to "M3 18h18M7 14a5 5 0 0 1 10 0M12 7V2.500M9.500 5L12 2.500L14.500 5M4.500 8.500l1.500 1.500M19.500 8.500l-1.500 1.500",
        DriveLight.Kind.SUNSET to "M3 18h18M7 14a5 5 0 0 1 10 0M12 2.500V7M9.500 4.500L12 7L14.500 4.500M4.500 8.500l1.500 1.500M19.500 8.500l-1.500 1.500",
        DriveLight.Kind.RAIN to "M7 15a4 4 0 0 1 0 -8a5 5 0 0 1 9.600 -1a4.500 4.500 0 0 1 0.400 9M8 18l-1 3M12 18l-1 3M16 18l-1 3",
        DriveLight.Kind.MIST to "M4 9h13M7 13h13M4 17h11M9 5h9",
    )

    fun image(kind: DriveLight.Kind) = "sky-" + kind.name.lowercase()

    fun bitmap(kind: DriveLight.Kind, density: Float): Bitmap {
        val px = (SIZE_DP * density).toInt()
        val bmp = createBitmap(px, px)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = if (kind == DriveLight.Kind.SUNRISE || kind == DriveLight.Kind.SUNSET) 0xFFD9590F.toInt() else 0xFF4A6A85.toInt()
        val r = px / 2f
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(r, r, r - density, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.2f * density
        p.color = ink
        c.drawCircle(r, r, r - density, p)
        val s = px * 0.62f / 24
        c.translate(r - 12 * s, r - 12 * s)
        c.scale(s, s)
        p.strokeWidth = 2f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.drawPath(PathParser.createPathFromPathData(paths.getValue(kind)), p)
        return bmp
    }
}
