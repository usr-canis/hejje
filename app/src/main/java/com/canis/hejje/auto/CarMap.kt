package com.canis.hejje.auto

import android.app.Presentation
import android.content.Context
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Choreographer
import android.widget.FrameLayout
import androidx.car.app.SurfaceContainer
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.nav.Glide
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point as GeoPoint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/** One of the user's places on the car map. */
internal data class CarPlace(val name: String, val lat: Double, val lon: Double)

/** Where the car map is centred: the vehicle, which way it points, and how fast it goes. */
internal data class CarFix(
    val lat: Double, val lon: Double, val heading: Float?, val speed: Float, val t: Long,
    /** The way ahead, starting at the position (empty: straight on). */
    val path: List<Pair<Double, Double>> = emptyList(),
    /** How long ago it was measured, seconds. */
    val age: Double = 0.0,
    /** [path] goes through a tunnel: drive on along it without GPS. */
    val tunnel: Boolean = false,
)

/**
 * The car map: a MapLibre map drawn on the Android Auto surface (through a virtual display), with
 * [overlay] on top. It follows the vehicle, heading-up and tilted by default or north-up, until the
 * driver pans; it then stays put until [recenter]. It also reads which road and area the car is on
 * from the map's own data, so no address lookups are needed.
 *
 * Everything that moves is moved together, frame by frame, by [frame]: the arrow ([Glide]), the
 * camera behind it and the end of the drive line. It stops when nothing moves any more.
 */
internal class CarMap(private val context: Context) {
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var view: MapView? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleKey: String? = null
    var overlay: CarMapOverlay? = null
        private set

    private var size = Point()
    private var visible: Rect? = null
    private var fix: CarFix? = null
    private val glide = Glide()
    /** The drive so far without its last stretch, and that stretch: only this follows the arrow. */
    private var route: List<Pair<Double, Double>> = emptyList()
    private var tail: List<Pair<Double, Double>> = emptyList()
    private var tipAt = 0L
    /** The camera as it is, easing to where it should be: zoom, tilt, turn, and the space around the vehicle. */
    private var camera: DoubleArray? = null
    /** What the camera still is beside the vehicle after the driver looked elsewhere, degrees. */
    private var asideLat = 0.0
    private var asideLon = 0.0
    private var running = false
    private var lastFrame = 0L
    private val ticker = Choreographer.FrameCallback(::frame)
    private var guide: List<Pair<Double, Double>> = emptyList()
    private var places: List<CarPlace> = emptyList()
    var northUp = false
        set(value) { field = value; wake() }
    /** The driver moved the map: it stops following until [recenter]. */
    var browsing = false
        private set
    /** The zoom while following: only the driver changes it (buttons, pinch). */
    var zoom = DEFAULT_ZOOM
        set(value) { field = value.coerceIn(MIN_ZOOM, MAX_ZOOM) }
    /** Called when the driver changes [zoom], to keep it for next time. */
    var onZoom: ((Double) -> Unit)? = null
    /** The tilt while following heading-up, degrees. */
    var tilt = TILT
        set(value) { field = value.coerceIn(0.0, MAX_TILT) }

    /** The road and area under the vehicle, as last read from the map (each confirmed twice). */
    var road: String? = null
        private set
    var area: String? = null
        private set
    private var roadCandidate: String? = null
    private var areaReadAt = 0L
    /** Called on the main thread whenever [road] or [area] change. */
    var onChanged: (() -> Unit)? = null

    fun attach(container: SurfaceContainer) {
        val surface = container.surface ?: return
        detach()
        if (container.width <= 0 || container.height <= 0) return
        MapLibre.getInstance(context.applicationContext)
        size = Point(container.width, container.height)
        val dm = context.getSystemService(DisplayManager::class.java) ?: return
        val vd = dm.createVirtualDisplay(
            "HejjeCarMap", container.width, container.height, container.dpi, surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        ) ?: return
        display = vd
        val p = Presentation(context, vd.display)
        val options = MapLibreMapOptions.createFromAttributes(p.context)
            .textureMode(true).compassEnabled(false).logoEnabled(false).attributionEnabled(false)
        val mv = MapView(p.context, options)
        val top = CarMapOverlay(p.context).also { it.density = container.dpi / 160f; it.visible = visible }
        overlay = top
        val root = FrameLayout(p.context)
        root.addView(mv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(top, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        p.setContentView(root)
        runCatching { p.show() }.onFailure { detach(); return }
        presentation = p
        view = mv
        mv.onCreate(null)
        mv.onStart()
        mv.onResume()
        mv.addOnDidFinishRenderingFrameListener { _, _, _ -> if (browsing) showPuck() }
        mv.getMapAsync { m ->
            map = m
            m.uiSettings.setAllGesturesEnabled(false)
            pending?.let { (key, json) -> load(key, json) }
            wake()
        }
    }

    fun detach() {
        Choreographer.getInstance().removeFrameCallback(ticker)
        running = false; camera = null
        view?.let { runCatching { it.onPause(); it.onStop(); it.onDestroy() } }
        runCatching { presentation?.dismiss() }
        display?.release()
        view = null; map = null; style = null; styleKey = null; presentation = null; display = null; overlay = null
    }

    fun setVisibleArea(area: Rect) {
        visible = Rect(area)
        overlay?.visible = visible
        wake()
    }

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
            pushGuide()
            pushPlaces()
        }
    }

    fun setRoute(points: List<Pair<Double, Double>>) {
        // Split where the last stretch begins; both have that point, so the line is unbroken.
        var i = points.size - 1
        var d = 0.0
        while (i > 0 && d < TAIL_M) { d += Geo.distance(points[i - 1].first, points[i - 1].second, points[i].first, points[i].second); i-- }
        val start = i.coerceAtLeast(0)
        tail = points.subList(start, points.size)
        val head = points.subList(0, if (points.isEmpty()) 0 else start + 1)
        if (head != route) { route = head; pushRoute() }
        pushTip()
    }

    /** The old trip being followed (empty: none). */
    fun setGuide(points: List<Pair<Double, Double>>) {
        if (points === guide) return
        guide = points
        pushGuide()
    }

    private fun pushGuide() = pushLine(CarMapStyle.GUIDE, guide)

    fun setPlaces(list: List<CarPlace>) {
        if (list == places) return
        places = list
        pushPlaces()
    }

    private fun pushRoute() = pushLine(CarMapStyle.ROUTE, route)

    /** The last stretch of the drive, up to exactly where the arrow is. */
    private fun pushTip() = pushLine(CarMapStyle.TIP, if (glide.placed) Glide.tip(if (tail.isEmpty()) tail else tail + fix?.path.orEmpty(), glide.lat, glide.lon) else tail)

    private fun pushLine(source: String, points: List<Pair<Double, Double>>) {
        val src = style?.getSourceAs<GeoJsonSource>(source) ?: return
        val pts = points.map { GeoPoint.fromLngLat(it.second, it.first) }
        src.setGeoJson(FeatureCollection.fromFeatures(if (pts.size >= 2) listOf(Feature.fromGeometry(LineString.fromLngLats(pts))) else emptyList()))
    }

    private fun pushPlaces() {
        val src = style?.getSourceAs<GeoJsonSource>(CarMapStyle.PLACES) ?: return
        src.setGeoJson(FeatureCollection.fromFeatures(places.map { p ->
            Feature.fromGeometry(GeoPoint.fromLngLat(p.lon, p.lat)).also { it.addStringProperty("name", p.name) }
        }))
    }

    fun setFix(f: CarFix) {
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

    fun zoomBy(steps: Double) {
        if (browsing) map?.easeCamera(CameraUpdateFactory.zoomBy(steps), 300)
        else { zoom += steps; onZoom?.invoke(zoom); wake() }
    }

    fun scroll(dx: Float, dy: Float) {
        val m = map ?: return
        browsing = true
        m.scrollBy(-dx, -dy)
    }

    fun scale(focusX: Float, focusY: Float, factor: Float) {
        if (factor <= 0f || !factor.isFinite()) return
        val steps = ln(factor.toDouble()) / ln(2.0)
        if (browsing) map?.moveCamera(CameraUpdateFactory.zoomBy(steps, Point(focusX.toInt(), focusY.toInt())))
        else { zoom += steps; onZoom?.invoke(zoom); wake() }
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

    /** Something is to move: frames run until all of it has settled. */
    private fun wake() {
        if (running || map == null || !glide.placed) return
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(ticker)
    }

    private fun frame(now: Long) {
        val m = map
        if (m == null) { running = false; return }
        val dt = if (lastFrame == 0L) 1.0 / 60 else (now - lastFrame) / 1e9
        // 60 frames a second at most, also on a phone with a faster screen.
        if (dt < 0.012) { Choreographer.getInstance().postFrameCallback(ticker); return }
        lastFrame = now
        var moving = glide.step(dt.coerceAtMost(0.25))
        if (!browsing) moving = moveCamera(m, dt.coerceAtMost(0.25)) || moving
        showPuck()
        // Ten times a second is enough for the line: its end is under the arrow.
        if (tail.isNotEmpty() && (now - tipAt >= TIP_NS || !moving)) { tipAt = now; pushTip() }
        if (moving) Choreographer.getInstance().postFrameCallback(ticker) else running = false
    }

    /** The camera on the vehicle, easing to the zoom, tilt, turn and framing it should have. True while it still moves. */
    private fun moveCamera(m: MapLibreMap, dt: Double): Boolean {
        val v = visible ?: Rect(0, 0, size.x, size.y)
        val (above, below) = framing(v, overlay?.density ?: 1f, northUp)
        val want = doubleArrayOf(
            zoom, if (northUp) 0.0 else tilt, if (northUp) 0.0 else glide.heading,
            v.left.toDouble(), v.top + above, (size.x - v.right).toDouble(), size.y - v.bottom + below,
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
        overlay?.setPuck(at, angle)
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
        if (style == null) return
        val (pt, _) = puck() ?: return
        val r = 20f * (overlay?.density ?: 1f)
        val roads = runCatching { m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), CarMapStyle.ROAD_QUERY) }.getOrNull().orEmpty()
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
            val v = visible ?: Rect(0, 0, size.x, size.y)
            val found = runCatching { m.queryRenderedFeatures(RectF(v), CarMapStyle.AREA_QUERY) }.getOrNull().orEmpty()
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
        const val ZOOM = 0
        const val TILTED = 1
        const val BEARING = 2
        /** The stretch of the drive line redrawn as the vehicle moves, metres, and how often. */
        const val TAIL_M = 80.0
        const val TIP_NS = 100_000_000L
        const val AREA_EVERY_MS = 5_000L
    }
}

/**
 * Space to leave above and below the vehicle in the free area [v], px, so that it sits about two
 * thirds down (more of the road ahead shows), or in the middle with north up, and always clear of
 * the dock.
 */
internal fun framing(v: Rect, d: Float, northUp: Boolean): Pair<Double, Double> {
    val dockTop = CarMapOverlay.dock(RectF(v), d).top
    val y = minOf(if (northUp) (v.top + dockTop) / 2f else v.top + v.height() * .66f, dockTop - 40f * d)
    val shift = 2.0 * y - v.top - v.bottom
    return if (shift >= 0) shift to 0.0 else 0.0 to -shift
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
