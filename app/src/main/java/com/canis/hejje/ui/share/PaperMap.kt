package com.canis.hejje.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withSave
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Route
import com.canis.hejje.ui.map.Flags
import com.canis.hejje.ui.map.MapGround
import com.canis.hejje.ui.map.MapStyle
import com.canis.hejje.ui.theme.LightPalette
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer

/** Which piece of the earth a flat map of [width] by [height] shows: Web Mercator, as the map engine draws it. */
class PaperFrame(val lat: Double, val lon: Double, val zoom: Double, val width: Int, val height: Int) {
    private val world = TILE * 2.0.pow(zoom)
    fun x(lon: Double): Float = (width / 2.0 + (mx(lon) - mx(this.lon)) * world).toFloat()
    fun y(lat: Double): Float = (height / 2.0 + (my(lat) - my(this.lat)) * world).toFloat()

    /** The land in the frame. */
    fun box(): DriveLight.Box {
        fun lat(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y))))
        val across = width / 2.0 / world
        val up = height / 2.0 / world
        return DriveLight.Box(lat((my(lat) + up).coerceAtMost(1.0)), (lon - 360 * across).coerceAtLeast(-180.0), lat((my(lat) - up).coerceAtLeast(0.0)), (lon + 360 * across).coerceAtMost(180.0))
    }

    companion object {
        private const val TILE = 512.0
        /** Closer in, a short drive would show little more than its own street. */
        private const val MOST_ZOOM = 15.0
        private fun mx(lon: Double) = (lon + 180) / 360
        private fun my(lat: Double) = (1 - asinh(tan(Math.toRadians(lat))) / PI) / 2

        /** The frame that holds all of [pieces], [pad] from its edges; null without a position. */
        fun around(pieces: List<Route>, width: Int, height: Int, pad: Int): PaperFrame? {
            val some = pieces.filter { it.size > 0 }.ifEmpty { return null }
            val west = some.minOf { it.lon.min() }
            val east = some.maxOf { it.lon.max() }
            val top = my(some.maxOf { it.lat.max() })
            val bottom = my(some.minOf { it.lat.min() })
            val fit = min((width - 2 * pad) / ((mx(east) - mx(west)) * TILE), (height - 2 * pad) / ((bottom - top) * TILE))
            val zoom = if (fit.isInfinite() || fit.isNaN()) MOST_ZOOM else (ln(fit) / ln(2.0)).coerceIn(1.0, MOST_ZOOM)
            val lat = Math.toDegrees(atan(sinh(PI * (1 - (top + bottom)))))
            return PaperFrame(lat, (west + east) / 2, zoom, width, height)
        }
    }
}

/** A map for paper and pictures: always light, whatever the phone's theme. */
object PaperMap {
    /** Long enough for a slow connection; then the drive is drawn without a map. */
    private const val WAIT_MS = 25_000L
    /** The satellites' land is waited for only so long: the map is there without it too. */
    private const val LAND_MS = 8_000L

    /** What a map shows in a picture that goes out: it must be said on it. */
    const val CREDIT = "© OpenMapTiles © OpenStreetMap · Mapzen · NASA"

    /** The land, roads and names of [frame], [ratio] pixels to each of its points; null without internet or when it takes too long. */
    suspend fun load(context: Context, frame: PaperFrame, ratio: Float, names: MapStyle.Names): Bitmap? = withContext(Dispatchers.Main) {
        val land = withTimeoutOrNull(LAND_MS) {
            (context.applicationContext as? com.canis.hejje.HejjeApp)?.container?.let { c ->
                MapGround.pictures(c, frame.box())?.let { p -> withContext(Dispatchers.Default) { p.zip(MapGround.bitmaps(p, MapGround.LIGHT)) } }
            }
        }
        val style = Style.Builder().fromJson(MapStyle.json(dark = false, names = names, hills = MapGround.LIGHT.hills))
        runCatching {
            land?.forEachIndexed { i, (p, bitmap) ->
                style.withSource(MapGround.source("ground-$i", p.box, bitmap))
                style.withLayerBelow(RasterLayer("ground-$i", "ground-$i").withProperties(PropertyFactory.rasterFadeDuration(0f)), "landcover")
            }
        }
        withTimeoutOrNull(WAIT_MS) {
            suspendCancellableCoroutine { done ->
                // An engine that cannot start is a map that cannot be had, never a lost export.
                runCatching {
                    MapLibre.getInstance(context.applicationContext)
                    val snap = MapSnapshotter(
                        context.applicationContext,
                        MapSnapshotter.Options(frame.width, frame.height).withPixelRatio(ratio).withLogo(false).withAttribution(false)
                            .withStyleBuilder(style)
                            .withCameraPosition(CameraPosition.Builder().target(LatLng(frame.lat, frame.lon)).zoom(frame.zoom).build()),
                    )
                    done.invokeOnCancellation { runCatching { snap.cancel() } }
                    snap.start({ if (done.isActive) done.resume(it.bitmap) }) { if (done.isActive) done.resume(null) }
                }.onFailure { if (done.isActive) done.resume(null) }
            }
        }
    }

    class Mark(val lat: Double, val lon: Double, val text: String)

    /** Draws [map] (or its plain ground) into [box], the drive on it, its two flags and the numbered [marks]. */
    fun draw(context: Context, canvas: Canvas, box: RectF, frame: PaperFrame, map: Bitmap?, pieces: List<Route>, bySpeed: Boolean, marks: List<Mark> = emptyList(), corner: Float = 0f) {
        val k = box.width() / frame.width
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.withSave {
            if (corner > 0) clipPath(Path().apply { addRoundRect(box, corner, corner, Path.Direction.CW) })
            paint.color = LightPalette.mapBackground.toArgb()
            drawRect(box, paint)
            if (map != null) drawBitmap(map, null, box, paint)
            fun x(lon: Double) = box.left + frame.x(lon) * k
            fun y(lat: Double) = box.top + frame.y(lat) * k
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            val lines = pieces.filter { it.size >= 2 }
            val paths = lines.map { r ->
                Path().apply {
                    moveTo(x(r.lon[0]), y(r.lat[0]))
                    for (i in 1 until r.size) lineTo(x(r.lon[i]), y(r.lat[i]))
                }
            }
            stroke.color = LightPalette.routeCasing.toArgb()
            stroke.strokeWidth = 6.4f * k
            paths.forEach { drawPath(it, stroke) }
            stroke.color = LightPalette.accent.toArgb()
            stroke.strokeWidth = 3.6f * k
            if (!bySpeed) paths.forEach { drawPath(it, stroke) }
            else for (r in lines) for (i in 1 until r.size) {
                stroke.color = LightPalette.speedColor((r.v[i - 1] + r.v[i]) / 2).toArgb()
                drawLine(x(r.lon[i - 1]), y(r.lat[i - 1]), x(r.lon[i]), y(r.lat[i]), stroke)
            }
            marks.forEach { m ->
                paint.color = 0xFFFFFFFF.toInt()
                drawCircle(x(m.lon), y(m.lat), 9.5f * k, paint)
                paint.color = MARK
                drawCircle(x(m.lon), y(m.lat), 8f * k, paint)
                paint.color = 0xFFFFFFFF.toInt()
                paint.textSize = 9f * k
                paint.typeface = PaperFonts.semibold(context)
                paint.textAlign = Paint.Align.CENTER
                drawText(m.text, x(m.lon), y(m.lat) + 3.2f * k, paint)
                paint.textAlign = Paint.Align.LEFT
            }
            val first = pieces.firstOrNull { it.size > 0 }
            val last = pieces.lastOrNull { it.size > 0 }
            if (first != null && last != null) {
                val size = .82f * k
                val base = Flags.BASE_DP * size
                val casing = LightPalette.routeCasing.toArgb()
                val start = Flags.bitmap(context, false, LightPalette.accent.toArgb(), casing, INK, size)
                val finish = Flags.bitmap(context, true, LightPalette.accent.toArgb(), casing, INK, size)
                drawBitmap(start, x(first.lon[0]) - base, y(first.lat[0]) - (start.height - base), null)
                drawBitmap(finish, x(last.lon.last()) - base, y(last.lat.last()) - (finish.height - base), null)
            }
            if (map != null) {
                paint.typeface = PaperFonts.medium(context)
                paint.textSize = 7.5f * k
                val w = paint.measureText(CREDIT)
                paint.color = 0xD9FFFFFF.toInt()
                drawRoundRect(RectF(box.right - w - 16f * k, box.bottom - 18f * k, box.right - 5f * k, box.bottom - 5f * k), 4f * k, 4f * k, paint)
                paint.color = 0xFF574E43.toInt()
                drawText(CREDIT, box.right - w - 10.5f * k, box.bottom - 9f * k, paint)
            }
        }
    }

    const val INK = 0xFF1C1711.toInt()
    const val MARK = 0xFF633500.toInt()
}
