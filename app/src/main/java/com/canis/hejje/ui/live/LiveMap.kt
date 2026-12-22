package com.canis.hejje.ui.live

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withRotation
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Glide
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.tan
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point as GeoPoint

/** One of the user's places on the live map. */
internal data class LivePlace(val name: String, val lat: Double, val lon: Double)

/** Where the live map is centred: the vehicle, which way it points, and how fast it goes. */
internal data class LiveFix(
    val lat: Double, val lon: Double, val heading: Float?, val speed: Float, val t: Long,
    /** The way ahead, starting at the position (empty: straight on). */
    val path: List<Pair<Double, Double>> = emptyList(),
    /** How long ago it was measured, seconds. */
    val age: Double = 0.0,
    /** [path] goes through a tunnel: drive on along it without GPS. */
    val tunnel: Boolean = false,
)

/**
 * The live map of the drive being recorded: it moves [view]'s map with the vehicle, heading-up and
 * tilted by default or north-up, until the user pans; it then stays put until [recenter]. It also
 * reads which road and area the vehicle is on from the map's own data, so no address lookups are
 * needed.
 *
 * Everything that moves is moved together, frame by frame, by [frame]: the arrow ([Glide], drawn by
 * [puckView]), the camera behind it and the end of the drive line. It stops when nothing moves any
 * more, and while the page is not looked at ([running] false between [stop] and [start]).
 */
internal class LiveMap(
    private val view: MapView, private val puckView: PuckView, private val density: Float,
    /** A small picture of the whole drive, north up, that takes no fingers. */
    private val overview: Boolean = false,
) {
    /** What the drive covers so far: south, west, north, east. */
    private var box: DoubleArray? = null
    /** The overview as it is, easing: middle (as [Overview] has it) and zoom. */
    private var over: DoubleArray? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleKey: String? = null
    /** The part of the map not covered by the sheet and the buttons, px. */
    var visible: Rect? = null
        set(value) { if (field != value) { field = value; wake() } }
    private var fix: LiveFix? = null
    private val glide = Glide()
    /** The drive so far without its last stretch, and that stretch: only this follows the arrow. */
    private var route: List<Pair<Double, Double>> = emptyList()
    private var tail: List<Pair<Double, Double>> = emptyList()
    private var tipAt = 0L
    /** The camera as it is, easing to where it should be: zoom, tilt, turn, and the space around the vehicle. */
    private var camera: DoubleArray? = null
    /** What the camera still is beside the vehicle after the user looked elsewhere, degrees. */
    private var asideLat = 0.0
    private var asideLon = 0.0
    private var running = false
    private var lastFrame = 0L
    private val ticker = Choreographer.FrameCallback(::frame)
    private var looked = false
    /** Two fingers on the map: it is theirs until they let go. */
    private var held = false
    private var places: List<LivePlace> = emptyList()
    var northUp = false
        set(value) { field = value; map?.uiSettings?.isTiltGesturesEnabled = !value; wake() }
    /** The user moved the map: it stops following until [recenter]. */
    var browsing = false
        private set(value) { if (field != value) { field = value; onBrowsing?.invoke(value) } }
    var onBrowsing: ((Boolean) -> Unit)? = null
    /** The zoom while following: only a pinch changes it. */
    var zoom = DEFAULT_ZOOM
        set(value) { field = value.coerceIn(MIN_ZOOM, MAX_ZOOM); wake() }
    /** Called with the zoom and tilt two fingers left, to keep them for next time. */
    var onView: ((zoom: Double, tilt: Double) -> Unit)? = null
    /** The tilt while following heading-up, degrees. */
    var tilt = TILT
        set(value) { field = value.coerceIn(0.0, MAX_TILT); wake() }

    /** The road and area under the vehicle, as last read from the map (each confirmed twice). */
    var road: String? = null
        private set
    var area: String? = null
        private set
    private var roadCandidate: String? = null
    private var areaReadAt = 0L
    /** Called on the main thread whenever [road] or [area] change. */
    var onChanged: (() -> Unit)? = null

    @SuppressLint("ClickableViewAccessibility") // Only watches how many fingers there are; the map handles them.
    fun attach(m: MapLibreMap) {
        map = m
        m.uiSettings.apply {
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = !northUp
            isDoubleTapGesturesEnabled = false
            isQuickZoomGesturesEnabled = false
            isScaleVelocityAnimationEnabled = false
        }
        m.setMinZoomPreference(if (overview) 0.0 else MIN_ZOOM)
        m.setMaxZoomPreference(MAX_ZOOM)
        if (overview) {
            m.uiSettings.setAllGesturesEnabled(false)
            m.uiSettings.isAttributionEnabled = false
            pending?.let { (key, json) -> load(key, json) }
            wake()
            return
        }
        view.addOnDidFinishRenderingFrameListener { _, _, _ -> if (browsing || held) showPuck() }
        m.addOnMoveListener(object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: MoveGestureDetector) { if (!held && detector.pointersCount == 1) browsing = true }
            override fun onMove(detector: MoveGestureDetector) = Unit
            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
        })
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                // A pinch goes round the vehicle, so following it is not lost.
                MotionEvent.ACTION_POINTER_DOWN -> if (!held) { held = true; m.uiSettings.focalPoint = if (browsing) null else puck()?.first }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held) { held = false; letGo(m) }
            }
            false
        }
        pending?.let { (key, json) -> load(key, json) }
        wake()
    }

    private fun letGo(m: MapLibreMap) {
        m.uiSettings.focalPoint = null
        if (browsing) return
        zoom = m.cameraPosition.zoom
        if (!northUp) tilt = m.cameraPosition.tilt
        onView?.invoke(zoom, tilt)
        recenter()
    }

    /** The page is looked at: things move. */
    fun start() { looked = true; wake() }

    /** Out of sight, or on the way out: nothing is drawn. */
    fun stop() {
        looked = false
        Choreographer.getInstance().removeFrameCallback(ticker)
        running = false; camera = null
    }

    fun detach() { stop(); view.setOnTouchListener(null); map = null; style = null; styleKey = null }

    private var pending: Pair<String, String>? = null

    /** Shows [skin]; [key] tells when it changed (skin, day or night, 3D). */
    fun setStyle(key: String, json: String) {
        pending = key to json
        if (key != styleKey) load(key, json)
    }

    private fun load(key: String, json: String) {
        val m = map ?: return
        styleKey = key
        m.setStyle(Style.Builder().fromJson(json)) { s ->
            style = s
            pushRoute()
            pushTip()
            pushPlaces()
        }
    }

    fun setRoute(points: List<Pair<Double, Double>>) {
        if (overview) { box = Overview.box(points); wake() }
        // Split where the last stretch begins, on a round number of metres, so that the long line
        // (and a skin's stripes) seldom starts anew. Both parts have that point: the line is unbroken.
        val at = tailStart(points)
        tail = points.subList(at, points.size)
        val head = points.subList(0, if (points.isEmpty()) 0 else at + 1)
        if (head != route) { route = head; pushRoute() }
        pushTip()
    }

    fun setPlaces(list: List<LivePlace>) {
        if (list == places) return
        places = list
        pushPlaces()
    }

    private fun pushRoute() = pushLine(LiveMapStyle.ROUTE, route)

    /** The last stretch of the drive, up to exactly where the arrow is. */
    private fun pushTip() = pushLine(LiveMapStyle.TIP, if (glide.placed) Glide.tip(if (tail.isEmpty()) tail else tail + fix?.path.orEmpty(), glide.lat, glide.lon) else tail)

    private fun pushLine(source: String, points: List<Pair<Double, Double>>) {
        val src = style?.getSourceAs<GeoJsonSource>(source) ?: return
        val pts = points.map { GeoPoint.fromLngLat(it.second, it.first) }
        src.setGeoJson(FeatureCollection.fromFeatures(if (pts.size >= 2) listOf(Feature.fromGeometry(LineString.fromLngLats(pts))) else emptyList()))
    }

    private fun pushPlaces() {
        val src = style?.getSourceAs<GeoJsonSource>(LiveMapStyle.PLACES) ?: return
        src.setGeoJson(FeatureCollection.fromFeatures(places.map { p ->
            Feature.fromGeometry(GeoPoint.fromLngLat(p.lon, p.lat)).also { it.addStringProperty("name", p.name) }
        }))
    }

    fun setFix(f: LiveFix) {
        fix = f
        glide.fix(f.path.ifEmpty { listOf(f.lat to f.lon) }, f.heading, f.speed, f.age, f.tunnel)
        wake()
        readPlace()
    }

    /** The speed between two positions, m/s. */
    fun setSpeed(v: Float) {
        if (fix == null) return
        glide.speed(v)
        if (v > 1f) wake()
    }

    fun recenter() {
        browsing = false
        map?.cameraPosition?.let { c ->
            val t = c.target ?: return@let
            camera?.let { cam -> cam[ZOOM] = c.zoom; cam[TILTED] = c.tilt; cam[BEARING] = c.bearing }
            // From close by it glides back; from far away it is there at once.
            val near = glide.placed && Geo.distance(t.latitude, t.longitude, glide.lat, glide.lon) < 3_000
            asideLat = if (near) t.latitude - glide.lat else 0.0
            asideLon = if (near) t.longitude - glide.lon else 0.0
        }
        wake()
    }

    /** Shows a stop or a leg of the drive; [recenter] goes back to the vehicle. */
    fun look(points: List<Pair<Double, Double>>) {
        val m = map ?: return
        if (points.isEmpty()) return
        browsing = true
        val v = visible ?: Rect(0, 0, view.width, view.height)
        val b = LatLngBounds.Builder().includes(points.map { LatLng(it.first, it.second) } + points.take(1).flatMap { (la, lo) -> listOf(LatLng(la - NEAR, lo - NEAR), LatLng(la + NEAR, lo + NEAR)) }).build()
        val gap = (24 * density).toInt()
        val room = intArrayOf(v.left + gap, v.top + gap, view.width - v.right + gap, view.height - v.bottom + gap)
        m.getCameraForLatLngBounds(b, room, 0.0, 0.0)?.let { m.easeCamera(CameraUpdateFactory.newCameraPosition(it), 500) }
    }

    /** Something is to move: frames run until all of it has settled. */
    private fun wake() {
        if (running || !looked || map == null || !glide.placed) return
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(ticker)
    }

    private fun frame(now: Long) {
        val m = map
        if (m == null) { running = false; return }
        val dt = if (lastFrame == 0L) 1.0 / 60 else (now - lastFrame) / 1e9
        // 60 frames a second at most, also on a phone with a faster screen; the small picture needs only 20.
        if (dt < if (overview) 0.045 else 0.012) { Choreographer.getInstance().postFrameCallback(ticker); return }
        lastFrame = now
        var moving = glide.step(dt.coerceAtMost(0.25))
        if (overview) moving = moveOver(m, dt.coerceAtMost(0.25)) || moving
        else if (!browsing && !held) moving = moveCamera(m, dt.coerceAtMost(0.25)) || moving
        showPuck()
        // Ten times a second is enough for the line: its end is under the arrow.
        if (tail.isNotEmpty() && (now - tipAt >= TIP_NS || !moving)) { tipAt = now; pushTip() }
        if (moving) Choreographer.getInstance().postFrameCallback(ticker) else running = false
    }

    /** The camera over the whole drive, easing as it grows. True while it still moves. */
    private fun moveOver(m: MapLibreMap, dt: Double): Boolean {
        val want = Overview.of(Overview.with(box, glide.lat, glide.lon), view.width / density, view.height / density) ?: return false
        val now = over ?: want.copyOf().also { over = it }
        val scale = 512 * 2.0.pow(want[2])
        var left = 0.0
        for (i in want.indices) {
            val d = want[i] - now[i]
            now[i] += d * (1 - exp(-dt / OVER_S))
            left = maxOf(left, abs(d) * if (i == 2) 100.0 else scale)
        }
        m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(Overview.lat(now[1]), Overview.lon(now[0]))).zoom(now[2]).tilt(0.0).bearing(0.0).build()))
        return left > 0.3
    }

    /** The camera on the vehicle, easing to the zoom, tilt, turn and framing it should have. True while it still moves. */
    private fun moveCamera(m: MapLibreMap, dt: Double): Boolean {
        val v = visible ?: Rect(0, 0, view.width, view.height)
        val (above, below) = framing(v, density, northUp)
        val want = doubleArrayOf(
            zoom, if (northUp) 0.0 else tilt, if (northUp) 0.0 else glide.heading,
            v.left.toDouble(), v.top + above, (view.width - v.right).toDouble(), view.height - v.bottom + below,
        )
        val cam = camera ?: want.copyOf().also { camera = it }
        var left = 0.0
        for (i in want.indices) {
            val d = if (i == BEARING) Glide.angle(cam[i], want[i]) else want[i] - cam[i]
            cam[i] += d * (1 - exp(-dt / if (i == BEARING) TURN_S else VIEW_S))
            left = maxOf(left, abs(d) * if (i == ZOOM) 100 else 1)
        }
        val fade = exp(-dt / VIEW_S)
        asideLat *= fade; asideLon *= fade
        m.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(glide.lat + asideLat, glide.lon + asideLon)).zoom(cam[ZOOM]).tilt(cam[TILTED])
                    .bearing((cam[BEARING] % 360 + 360) % 360).padding(cam[3], cam[4], cam[5], cam[6]).build(),
            ),
        )
        return left > 0.3 || abs(asideLat) + abs(asideLon) > 1e-6
    }

    private fun showPuck() {
        val (at, angle) = puck() ?: (null to 0f)
        puckView.set(at, angle)
    }

    /** The vehicle on screen and which way its arrow points, or null before the map or a position. */
    private fun puck(): Pair<PointF, Float>? {
        val m = map ?: return null
        if (!glide.placed) return null
        return m.projection.toScreenLocation(LatLng(glide.lat, glide.lon)) to Glide.angle(m.cameraPosition.bearing, glide.heading).toFloat()
    }

    /** Reads the road under the vehicle (kept until another one shows twice) and, every few seconds, the nearest area. */
    private fun readPlace() {
        val m = map ?: return
        val f = fix ?: return
        if (style == null || overview) return
        val (pt, _) = puck() ?: return
        val r = 20f * density
        val roads = runCatching { m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), LiveMapStyle.ROAD_QUERY) }.getOrNull().orEmpty()
            .mapNotNull(::roadName).distinct()
        val next = when {
            road != null && road in roads -> road
            roads.isEmpty() -> null
            else -> roads.first()
        }
        var changed = false
        if (next != road) {
            if (next == roadCandidate || road == null) { road = next; changed = true } else roadCandidate = next
        } else roadCandidate = null
        if (f.t - areaReadAt >= AREA_EVERY_MS || area == null) {
            areaReadAt = f.t
            val v = visible ?: Rect(0, 0, view.width, view.height)
            val found = runCatching { m.queryRenderedFeatures(RectF(v), LiveMapStyle.AREA_QUERY) }.getOrNull().orEmpty()
            val a = nearestArea(found.mapNotNull(::areaOf), f.lat, f.lon)
            if (a != area) { area = a; changed = true }
        }
        if (changed) onChanged?.invoke()
    }

    private fun roadName(f: Feature): String? =
        (f.getStringProperty("name:latin") ?: f.getStringProperty("name") ?: f.getStringProperty("ref"))?.trim()?.takeIf { it.isNotEmpty() }

    private fun areaOf(f: Feature): MapArea? {
        val p = f.geometry() as? GeoPoint ?: return null
        val name = (f.getStringProperty("name:latin") ?: f.getStringProperty("name"))?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return MapArea(name, f.getStringProperty("class").orEmpty(), p.latitude(), p.longitude())
    }

    private companion object {
        const val TILT = 50.0
        const val MAX_TILT = 60.0
        const val DEFAULT_ZOOM = 16.5
        const val MIN_ZOOM = 4.0
        const val MAX_ZOOM = 19.5
        /** The camera's own easing, seconds: turning, and everything else. */
        const val TURN_S = 0.45
        const val VIEW_S = 0.18
        const val OVER_S = 0.5
        const val ZOOM = 0
        const val TILTED = 1
        const val BEARING = 2
        /** The stretch of the drive line redrawn as the vehicle moves, metres, and how often. */
        const val TIP_NS = 100_000_000L
        const val AREA_EVERY_MS = 5_000L
        /** Around a stop looked at, degrees. */
        const val NEAR = 0.002
    }
}

/**
 * Space to leave above and below the vehicle in the free area [v], px, so that it sits about two
 * thirds down (more of the road ahead shows), or in the middle with north up, and always clear of
 * the edge.
 */
internal fun framing(v: Rect, d: Float, northUp: Boolean): Pair<Double, Double> {
    val y = minOf(if (northUp) v.exactCenterY() else v.top + v.height() * .68f, maxOf(v.bottom - 44f * d, v.exactCenterY()))
    val shift = 2.0 * y - v.top - v.bottom
    return if (shift >= 0) shift to 0.0 else 0.0 to -shift
}

/** Where the last stretch of the drive line begins: 80 to 180 m from its end, moving on in steps. */
internal fun tailStart(points: List<Pair<Double, Double>>): Int {
    if (points.size < 2) return 0
    val along = DoubleArray(points.size)
    for (i in 1 until points.size) along[i] = along[i - 1] + Geo.distance(points[i - 1].first, points[i - 1].second, points[i].first, points[i].second)
    val from = floor((along.last() - TAIL_M) / TAIL_STEP_M) * TAIL_STEP_M
    return along.indexOfLast { it <= from }.coerceAtLeast(0)
}

/** The view that holds a whole drive, in the map's own flat square (0 to 1 from west to east and from north to south). */
internal object Overview {
    /** Room around the drive, dp. */
    private const val EDGE = 28f
    private const val CLOSEST = 16.0

    fun box(points: List<Pair<Double, Double>>): DoubleArray? = if (points.isEmpty()) null
    else doubleArrayOf(points.minOf { it.first }, points.minOf { it.second }, points.maxOf { it.first }, points.maxOf { it.second })

    fun with(box: DoubleArray?, lat: Double, lon: Double): DoubleArray =
        box?.let { doubleArrayOf(minOf(it[0], lat), minOf(it[1], lon), maxOf(it[2], lat), maxOf(it[3], lon)) } ?: doubleArrayOf(lat, lon, lat, lon)

    private fun x(lon: Double) = (lon + 180) / 360
    private fun y(lat: Double) = .5 - ln(tan(PI / 4 + Math.toRadians(lat) / 2)) / (2 * PI)
    fun lon(x: Double) = x * 360 - 180
    fun lat(y: Double) = Math.toDegrees(2 * atan(exp((.5 - y) * 2 * PI)) - PI / 2)

    /** Middle x and y, and the zoom, for a view of [w] by [h] dp; null before it has a size. */
    fun of(b: DoubleArray, w: Float, h: Float): DoubleArray? {
        if (w <= 2 * EDGE || h <= 2 * EDGE) return null
        val dx = maxOf(x(b[3]) - x(b[1]), 1e-9)
        val dy = maxOf(y(b[0]) - y(b[2]), 1e-9)
        val zoom = log2(minOf((w - 2 * EDGE) / dx, (h - 2 * EDGE) / dy) / 512).coerceIn(0.0, CLOSEST)
        return doubleArrayOf((x(b[1]) + x(b[3])) / 2, (y(b[0]) + y(b[2])) / 2, zoom)
    }
}

private const val TAIL_M = 80.0
private const val TAIL_STEP_M = 100.0

/** The vehicle on the live map: an arrow in a soft halo, grey when the position is old. */
internal class PuckView(context: Context) : View(context) {
    private var at: PointF? = null
    private var angle = 0f
    var colors: SkinColors? = null
        set(value) { if (field !== value) { field = value; invalidate() } }
    var fresh = true
        set(value) { if (field != value) { field = value; invalidate() } }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun set(to: PointF?, turn: Float) {
        val was = at
        // Following, the arrow stays put on screen: nothing to redraw.
        val same = if (was == null || to == null) was == to else abs(was.x - to.x) < .25f && abs(was.y - to.y) < .25f
        if (same && abs(turn - angle) < .2f) return
        at = to; angle = turn
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val c = colors ?: return
        at?.let { drawPuck(canvas, it, angle, c, fresh, resources.displayMetrics.density, fill, path) }
    }
}

internal fun drawPuck(canvas: Canvas, p: PointF, angle: Float, c: SkinColors, fresh: Boolean, d: Float, fill: Paint, path: Path) {
    val r = 13f * d
    fill.style = Paint.Style.FILL
    fill.color = if (c.dark) 0x40FFFFFF else 0x30000000
    canvas.drawCircle(p.x, p.y, r * 1.9f, fill)
    canvas.withRotation(angle, p.x, p.y) {
        path.reset()
        path.moveTo(p.x, p.y - r * 1.25f)
        path.lineTo(p.x + r, p.y + r)
        path.lineTo(p.x, p.y + r * .45f)
        path.lineTo(p.x - r, p.y + r)
        path.close()
        fill.color = if (fresh) c.route.toColorInt() else 0xFF8D96A3.toInt()
        drawPath(path, fill)
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 2.5f * d; fill.strokeJoin = Paint.Join.ROUND
        fill.color = Color.WHITE
        drawPath(path, fill)
    }
}

/** A named area the map knows (suburb, village, town, city) at its centre point. */
internal data class MapArea(val name: String, val kind: String, val lat: Double, val lon: Double)

/**
 * The area to name for a vehicle at [lat], [lon]: the nearest suburb or village within 3 km, else
 * the nearest town within 12 km, else the nearest city within 40 km; null when none is that close.
 */
internal fun nearestArea(areas: List<MapArea>, lat: Double, lon: Double): String? {
    fun near(kinds: Set<String>, withinM: Double) = areas.filter { it.kind in kinds }
        .map { it to Geo.distance(lat, lon, it.lat, it.lon) }
        .filter { it.second <= withinM }.minByOrNull { it.second }?.first?.name
    return near(setOf("suburb", "neighbourhood", "quarter", "village", "hamlet"), 3_000.0)
        ?: near(setOf("town"), 12_000.0)
        ?: near(setOf("city"), 40_000.0)
}
