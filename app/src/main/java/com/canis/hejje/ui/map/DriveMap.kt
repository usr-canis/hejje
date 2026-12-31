package com.canis.hejje.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.canis.hejje.data.ExtraForm
import com.canis.hejje.data.held
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Saved
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.LandCover
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.Zone
import com.canis.hejje.data.Weather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * The light a drive had, for its map. [ready] once worked out; [scene] stays null for a trip too short to have
 * one. [ground] is the land as satellites saw it, once fetched.
 */
class DriveSky(val ready: Boolean = false, val scene: DriveLight.Scene? = null, val ground: List<LandCover.Picture>? = null) {
    companion object {
        /**
         * The light of the visible part of [segments] with what is kept of the trip: from the sun and its [hours] of
         * weather (null: not known), then the land it had, [ground]. Nothing is looked up. [hidden] is what the map hides.
         */
        fun of(segments: List<Segment>, hidden: List<Zone>, hours: List<Weather.Hour>?, ground: List<LandCover.Cut>?): Flow<DriveSky> = flow {
            val pieces = Gpx.pointsOf(segments, hidden).map { p -> p.map { DriveLight.At(it.lat, it.lon, it.time) } }
            val scene = runCatching { DriveLight.scene(pieces, hours?.map(::sky)) }.getOrNull()
            emit(DriveSky(true, scene))
            // The land comes last, after the drive is drawn.
            if (scene != null && !ground.isNullOrEmpty()) runCatching { ground.map(LandCover::picture) }.getOrNull()?.let { emit(DriveSky(true, scene, it)) }
        }.flowOn(Dispatchers.Default)

        /** The same, with [known]: what is kept with the trip from [start] to [end], as far as the settings show it. */
        fun of(segments: List<Segment>, hidden: List<Zone>, known: Map<String, Saved>, start: Long, end: Long, weather: Boolean, land: Boolean): Flow<DriveSky> = of(
            segments, hidden,
            if (weather) known.held(Extras.WEATHER, start, end, ExtraForm::hours) else null, if (land) known.held(Extras.GROUND, start, end, ExtraForm::cuts) else null,
        )

        /** The archive has no visibility, but its weather code still tells fog. */
        internal fun sky(h: Weather.Hour) =
            DriveLight.Sky(h.time * 1000, h.cloud, h.rain, (if (h.code == 45 || h.code == 48) minOf(h.visibility, 800.0) else h.visibility) / 1000)
    }
}

/** What the map tells the page around it: how dark the map is behind the top buttons. */
data class MapLook(val topDark: Boolean = false)

/**
 * The routes as the lit map draws them: each point knows whether it was dark, and the line is cut where
 * the drive's days and nights change. Later parts come first, so on a road driven twice the first pass
 * lies on top: the whole map shows that one's light.
 */
internal fun litRoutes(routes: List<MapRoute>, scene: DriveLight.Scene): List<MapRoute> {
    if (routes.any { it.time == null }) return routes
    val dark = routes.map { r -> BooleanArray(r.size) { Geo.sunAltitudeDeg(r.time!![it], r.lat[it], r.lon[it]) < DriveLight.DARK_EL } }
    if (scene.parts.isEmpty()) return routes.mapIndexed { k, r -> r.cut(0, r.size - 1, dark[k], 0) }
    val out = ArrayList<MapRoute>()
    routes.forEachIndexed { k, r ->
        var from = 0
        for (i in 0 until r.size) {
            val part = scene.partAt(r.time!![from])
            if (i < r.size - 1 && scene.partAt(r.time[i + 1]) == part) continue
            // Each part runs on to the first point of the next, so the line has no gaps.
            val to = minOf(i + 1, r.size - 1)
            if (to > from) out += r.cut(from, to, dark[k], part)
            from = i + 1
            if (from >= r.size) break
        }
    }
    return out.asReversed()
}

/** Where the drive was during [part], a day or night of it, for the map to go there: nothing for the whole drive, or one that had only one of them. */
internal fun placesOf(routes: List<MapRoute>, scene: DriveLight.Scene, part: Int): List<Pair<Double, Double>> =
    if (part == 0 || scene.parts.isEmpty()) emptyList()
    else routes.flatMap { r -> r.time?.let { t -> (0 until r.size).filter { scene.partAt(t[it]) == part }.map { r.lat[it] to r.lon[it] } }.orEmpty() }

private fun MapRoute.cut(a: Int, b: Int, dark: BooleanArray, part: Int) = MapRoute(
    lat.copyOfRange(a, b + 1), lon.copyOfRange(a, b + 1), v.copyOfRange(a, b + 1), fuel?.copyOfRange(a, b + 1), fuelScale,
    time?.copyOfRange(a, b + 1), dark.copyOfRange(a, b + 1), part,
)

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
