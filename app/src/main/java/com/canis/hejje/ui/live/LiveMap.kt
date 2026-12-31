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
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withRotation
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Glide
import com.canis.hejje.domain.Simplifier
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.MultiLineString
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

/** What a live map is for: the page, the recording card's picture of the whole drive, or the parked vehicle. */
internal enum class LiveKind { PAGE, DRIVE, PARKED }

/**
 * The live map of the drive being recorded: it moves [view]'s map with the vehicle, heading-up and tilted,
 * until the user pans; it then stays put until [recenter]. It also reads which road and area the vehicle is
 * on from the map's own data, so no address lookups are needed.
 *
 * Everything that moves is moved together, frame by frame, by [frame]: the vehicle ([Glide]), the arrow
 * or the [tiger] in its place, the camera behind it and the end of the drive line. It stops when nothing moves any more,
 * and while the page is not looked at ([running] false between [stop] and [start]).
 */
internal class LiveMap(
    private val view: MapView, /** Null: the vehicle is the arrow. */ private val tiger: TigerView?, /** The arrow: also instead of a tiger the phone cannot draw. */ private val puckView: PuckView,
    private val density: Float, private val kind: LiveKind = LiveKind.PAGE,
) {
    /** A small picture that takes no fingers. */
    private val overview = kind != LiveKind.PAGE
    /** What the drive covers so far: south, west, north, east. */
    private var box: DoubleArray? = null
    /** The overview as it is, easing: middle (as [Overview] has it) and zoom. */
    private var over: DoubleArray? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleKey: String? = null
    /** A style is on the map. */
    var onStyle: ((Style) -> Unit)? = null
    /** The part of the map not covered by the sheet and the buttons, px. */
    var visible: Rect? = null
        set(value) { if (field != value) { field = value; wake() } }
    private var fix: LiveFix? = null
    private val glide = Glide()
    /** The drive so far and how far along each point is; [route] is it without its last stretch, and that stretch: only this follows the vehicle. */
    private var line: List<Pair<Double, Double>> = emptyList()
    private var along = DoubleArray(0)
    private var route: List<Pair<Double, Double>> = emptyList()
    private var tail: List<Pair<Double, Double>> = emptyList()
    private var tailAt = 0
    private var tailStep = 0.0
    /** What the stripes were last drawn for. */
    private var striped: List<Any>? = null
    /** The part long behind, as last handed to the map: as long as the drive, so only when it really grew. */
    private var old: List<Pair<Double, Double>>? = null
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
    /** Two fingers on the map: they set the zoom, and it goes on following. */
    private var held = false
    private var pinch: ScaleGestureDetector? = null
    private var places: List<LivePlace> = emptyList()
    /** The user moved the map: it stops following until [recenter]. */
    private var browsing = false
        set(value) {
            if (field == value) return
            field = value
            // Followed, a pinch goes round the vehicle ([pinch]); moved, the map's own does.
            map?.uiSettings?.isZoomGesturesEnabled = value
            tell()
        }
    /** Whether the view is not the usual one any more, for the button that brings it back. */
    var onMoved: ((Boolean) -> Unit)? = null
    /** The zoom while following: a pinch changes it, [recenter] resets it. */
    private var zoom = DEFAULT_ZOOM

    private fun tell() { onMoved?.invoke(browsing || abs(zoom - DEFAULT_ZOOM) > .05) }

    /** The road and area under the vehicle, as last read from the map (each confirmed twice). */
    var road: String? = null
        private set
    var area: String? = null
        private set
    private var roadCandidate: String? = null
    /** The road is [told] by the drive's own line, which knows better than the names on the map. */
    private var told = false
    /** Roads beside or above the one driven: their names would lie on the drive's line too. */
    private val beside = ArrayDeque<String>()
    private var besideBefore: Set<String> = emptySet()
    /** Every area seen on this drive: close in, the middle of the one the vehicle is in is mostly out of view. */
    private val areas = LinkedHashSet<MapArea>()
    private var areaReadAt = 0L
    /** Called on the main thread whenever [road] or [area] change. */
    var onChanged: (() -> Unit)? = null

    @SuppressLint("ClickableViewAccessibility") // Only watches how many fingers there are; the map handles them.
    fun attach(m: MapLibreMap) {
        map = m
        m.uiSettings.apply {
            isRotateGesturesEnabled = false
            // The tilt belongs to the zoom.
            isTiltGesturesEnabled = false
            isZoomGesturesEnabled = false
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
        pinch = ScaleGestureDetector(view.context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                if (browsing) return true
                zoom = (zoom + log2(d.scaleFactor.toDouble())).coerceIn(MIN_ZOOM, MAX_ZOOM)
                tell()
                wake()
                return true
            }
        }).apply { isQuickScaleEnabled = false }
        view.addOnDidFinishRenderingFrameListener { _, _, _ -> if (browsing) showPuck() }
        m.addOnMoveListener(object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: MoveGestureDetector) { if (!held && detector.pointersCount == 1) browsing = true }
            override fun onMove(detector: MoveGestureDetector) = Unit
            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
        })
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                // Two fingers do not pan while it follows.
                MotionEvent.ACTION_POINTER_DOWN -> if (!browsing) { held = true; m.uiSettings.isScrollGesturesEnabled = false }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held) { held = false; m.uiSettings.isScrollGesturesEnabled = true }
            }
            pinch?.onTouchEvent(e)
            false
        }
        pending?.let { (key, json) -> load(key, json) }
        wake()
    }

    /** The page is looked at: things move. */
    fun start() { looked = true; tiger?.awake = true; wake() }

    /** Out of sight, or on the way out: nothing is drawn. */
    fun stop() {
        looked = false
        tiger?.awake = false
        Choreographer.getInstance().removeFrameCallback(ticker)
        running = false; camera = null
    }

    fun detach() { stop(); tiger?.close(); view.setOnTouchListener(null); map = null; style = null; styleKey = null }

    private var pending: Pair<String, String>? = null

    /** Shows this style; [key] tells when it changed (day or night, 3D). */
    fun setStyle(key: String, json: String) {
        pending = key to json
        if (key != styleKey) load(key, json)
    }

    private fun load(key: String, json: String) {
        val m = map ?: return
        styleKey = key
        m.setStyle(Style.Builder().fromJson(json)) { s ->
            style = s
            onStyle?.invoke(s)
            striped = null
            old = null
            namesBut()
            pushRoute()
            pushTip()
            pushPlaces()
        }
    }

    fun setRoute(points: List<Pair<Double, Double>>) {
        if (kind == LiveKind.DRIVE) { box = Overview.box(points); wake() }
        line = points
        along = along(points)
        striped = null
        split()
        pushTip()
    }

    /**
     * Split where the last stretch begins, on a round number of metres, so that the long line seldom starts
     * anew. Both parts have that point: the line is unbroken.
     */
    private fun split() {
        tailStep = tailStep(behind())
        tailAt = tailStart(along, tailStep)
        tail = line.subList(tailAt, line.size)
        val head = line.subList(0, if (line.isEmpty()) 0 else tailAt + 1)
        if (head != route) { route = head; pushRoute() }
    }

    /** The parked vehicle stands here. */
    fun park(lat: Double, lon: Double) {
        glide.fix(listOf(lat to lon), 0f, 0f)
        wake()
    }

    fun setPlaces(list: List<LivePlace>) {
        if (list == places) return
        places = list
        pushPlaces()
    }

    private fun pushRoute() = pushLine(LiveMapStyle.ROUTE, route)

    /** How far behind the vehicle the line ends, metres: clear of the tiger and its tail; it runs on under the arrow. */
    private fun behind(): Double {
        if (tiger == null || tiger.failed || !glide.placed) return 0.0
        val scale = scale() ?: return 0.0
        return ROOM * Tiger.size(scale) / scale
    }

    /** Dp to a metre where the vehicle is. */
    private fun scale(): Double? {
        val m = map ?: return null
        val flat = 512 * 2.0.pow(m.cameraPosition.zoom) / (EARTH * cos(Math.toRadians(glide.lat)))
        // Followed, the map's middle is the vehicle; moved away, things farther off are smaller.
        if (!browsing) return flat
        val a = m.projection.toScreenLocation(LatLng(glide.lat, glide.lon))
        val turn = Math.toRadians(m.cameraPosition.bearing)
        val b = m.projection.toScreenLocation(LatLng(glide.lat - sin(turn) * SPAN / 110_540, glide.lon + cos(turn) * SPAN / (111_320 * cos(Math.toRadians(glide.lat)))))
        return (hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) / SPAN / density).takeIf { it.isFinite() && it > 0 } ?: flat
    }

    /** The last stretch of the drive, up to just behind the vehicle, and the stripes on it. */
    private fun pushTip() {
        if (kind == LiveKind.PARKED) return
        val behind = behind()
        if (tailStep(behind) != tailStep) split()
        if (!glide.placed || tail.isEmpty()) { pushLine(LiveMapStyle.TIP, tail); return }
        val tip = cutEnd(Glide.tip(onward(tail, fix?.path.orEmpty()), glide.lat, glide.lon), behind)
        pushLine(LiveMapStyle.TIP, tip)
        pushStripes(tip)
    }

    /** Stripes at fixed places on the road: as the drive goes on there are more of them, and none ever moves. */
    private fun pushStripes(tip: List<Pair<Double, Double>>) {
        val gap = stripeGap(map?.cameraPosition?.zoom ?: return)
        val end = along[tailAt] + along(tip).let { if (it.isEmpty()) 0.0 else it.last() }
        val now = listOf(gap, floor((end - gap * LiveMapStyle.STRIPE) / gap))
        if (now == striped) return
        striped = now
        // Long behind, plain dashes do.
        val from = floor((end - NEAR_STRIPES * gap) / (20 * gap)) * 20 * gap
        val near = along.indexOfLast { it <= from }.coerceIn(0, tailAt)
        val behind = line.subList(0, near + 1)
        if (behind != old) { old = behind; pushLine(LiveMapStyle.OLD, behind) }
        pushLines(LiveMapStyle.STRIPES, stripes(line.subList(near, tailAt) + tip, along[near], gap))
    }

    private fun pushLine(source: String, points: List<Pair<Double, Double>>) = pushLines(source, listOf(points))

    private fun pushLines(source: String, lines: List<List<Pair<Double, Double>>>) {
        val src = style?.getSourceAs<GeoJsonSource>(source) ?: return
        val shapes = lines.filter { it.size >= 2 }.map { l -> l.map { GeoPoint.fromLngLat(it.second, it.first) } }
        src.setGeoJson(FeatureCollection.fromFeatures(if (shapes.isEmpty()) emptyList() else listOf(Feature.fromGeometry(MultiLineString.fromLngLats(shapes)))))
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

    /** The road being driven, where the road shapes are [known]; until then the map's names say it. */
    fun tellRoad(name: String?, known: Boolean) {
        told = known
        if (!known || name == road) return
        road = name
        namesBut()
        onChanged?.invoke()
    }

    /** The speed between two positions, m/s. */
    fun setSpeed(v: Float) {
        if (fix == null) return
        glide.speed(v)
        if (v > 1f) wake()
    }

    /** Back to the vehicle, and to the usual zoom, tilt and direction. */
    fun recenter() {
        browsing = false
        zoom = DEFAULT_ZOOM
        tell()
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
        // 60 frames a second at most, also on a phone with a faster screen; the small picture needs only 30.
        if (dt < if (kind == LiveKind.DRIVE) 0.03 else 0.012) { Choreographer.getInstance().postFrameCallback(ticker); return }
        lastFrame = now
        var moving = glide.step(dt.coerceAtMost(0.25))
        when (kind) {
            LiveKind.DRIVE -> moving = moveOver(m, dt.coerceAtMost(0.25)) || moving
            LiveKind.PARKED -> m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(glide.lat, glide.lon))
                .zoom(PARKED_ZOOM).tilt(MAX_TILT).bearing(PARKED_TURN).padding(0.0, 36.0 * density, 0.0, 0.0).build()))
            LiveKind.PAGE -> if (!browsing) moving = moveCamera(m, dt.coerceAtMost(0.25)) || moving
        }
        tiger?.speed = glide.pace.toFloat()
        showPuck()
        // Ten times a second is enough for the line: the vehicle is on or ahead of its end.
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
        val (above, below) = framing(v, density)
        val want = doubleArrayOf(
            zoom, tiltAt(zoom), glide.heading,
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
        val p = puck()
        // Parked, which way it faces is not known: the arrow points up.
        if (tiger == null || tiger.failed) { puckView.set(p?.first, if (kind == LiveKind.PARKED) 0f else p?.second ?: 0f); return }
        tiger.place(p?.first, p?.second?.toDouble() ?: 0.0, map?.cameraPosition?.tilt ?: 0.0, scale() ?: return)
    }

    /** The vehicle on screen and which way it goes there, or null before the map or a position. */
    private fun puck(): Pair<PointF, Float>? {
        val m = map ?: return null
        if (!glide.placed) return null
        return m.projection.toScreenLocation(LatLng(glide.lat, glide.lon)) to Glide.angle(m.cameraPosition.bearing, glide.heading).toFloat()
    }

    /** Reads the road under the vehicle (kept until another one shows twice) and, every few seconds, the nearest area. */
    private fun readPlace() {
        val m = map ?: return
        val f = fix ?: return
        if (style == null || kind == LiveKind.PARKED) return
        val (pt, _) = puck() ?: return
        if (overview) {
            // Too far out for roads; the area is the one it can name.
            if (f.t - areaReadAt < AREA_EVERY_MS && area != null) return
            areaReadAt = f.t
            val a = areaAt(m, f, RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())) ?: return
            if (a != area) { area = a; onChanged?.invoke() }
            return
        }
        val r = 20f * density
        val roads = runCatching { m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), LiveMapStyle.ROAD_QUERY) }.getOrNull().orEmpty()
            .mapNotNull(::roadName).distinct()
        // Seen twice: a street only crossed keeps its name.
        val more = roads.filter { it in besideBefore && it !in beside }
        besideBefore = roads.toSet()
        if (more.isNotEmpty()) {
            beside += more
            while (beside.size > BESIDE) beside.removeFirst()
            namesBut()
        }
        val next = when {
            told -> road
            road != null && road in roads -> road
            roads.isEmpty() -> null
            else -> roads.first()
        }
        var changed = false
        if (next != road) {
            if (next == roadCandidate || road == null) { road = next; changed = true; namesBut() } else roadCandidate = next
        } else roadCandidate = null
        if (f.t - areaReadAt >= AREA_EVERY_MS || area == null) {
            areaReadAt = f.t
            val v = visible ?: Rect(0, 0, view.width, view.height)
            val a = areaAt(m, f, RectF(v))
            if (a != area) { area = a; changed = true }
        }
        if (changed) onChanged?.invoke()
    }

    /** The area the vehicle is in, from all that the map has loaded, in view ([box]) or not. */
    private fun areaAt(m: MapLibreMap, f: LiveFix, box: RectF): String? {
        val loaded = runCatching { style?.getSourceAs<VectorSource>(LiveMapStyle.MAP)?.querySourceFeatures(arrayOf("place"), null) }.getOrNull().orEmpty()
        val shown = runCatching { m.queryRenderedFeatures(box, LiveMapStyle.AREA_QUERY) }.getOrNull().orEmpty()
        (loaded + shown).mapNotNullTo(areas, ::areaOf)
        if (areas.size > AREAS) areas.removeAll { Geo.distance(it.lat, it.lon, f.lat, f.lon) > 40_000 }
        return nearestArea(areas, f.lat, f.lon)
    }

    /**
     * The road being driven has its name on the page, not on the drive's line; nor have those that run with it.
     * The small picture has no road names at all: its line covers most of them.
     */
    private fun namesBut() {
        val s = style ?: return
        val without = (beside + listOfNotNull(road)).distinct()
        for (id in listOf(LiveMapStyle.ROAD_NAME, LiveMapStyle.STREET_NAME)) {
            val names = s.getLayer(id) as? SymbolLayer ?: continue
            if (kind == LiveKind.DRIVE) names.setProperties(PropertyFactory.visibility(Property.NONE))
            else names.setFilter(Expression.raw(LiveMapStyle.namesBut(without, street = id == LiveMapStyle.STREET_NAME)))
        }
    }

    private fun roadName(f: Feature): String? =
        (f.getStringProperty("name:latin") ?: f.getStringProperty("name") ?: f.getStringProperty("ref"))?.trim()?.takeIf { it.isNotEmpty() }

    private fun areaOf(f: Feature): MapArea? {
        val p = f.geometry() as? GeoPoint ?: return null
        val name = (f.getStringProperty("name:latin") ?: f.getStringProperty("name"))?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return MapArea(name, f.getStringProperty("class").orEmpty(), p.latitude(), p.longitude())
    }

    companion object {
        /** The usual view: streets close enough to read, and the road ahead. */
        const val DEFAULT_ZOOM = 17.5
        const val MAX_TILT = 50.0

        /** The tilt belongs to the zoom: close in it looks ahead, far out it lies flat. */
        fun tiltAt(zoom: Double) = MAX_TILT * Tiger.smooth(12.8, 15.6, zoom)

        /** From one stripe to the next, metres: about the same on screen at every zoom. */
        fun stripeGap(zoom: Double) = 11 * 2.0.pow(maxOf(-1.0, Math.round(2 * (16.5 - zoom)) / 2.0))

        private const val PARKED_ZOOM = 17.2
        /** Seen from the side, so that its face shows. */
        private const val PARKED_TURN = 92.0
        /** From the vehicle to the end of the line, in the tiger's own measure. */
        private const val ROOM = 1.5
        private const val EARTH = 40_075_016.686
        private const val SPAN = 20.0
        private const val NEAR_STRIPES = 130
        private const val MIN_ZOOM = 4.0
        private const val MAX_ZOOM = 19.5
        /** The camera's own easing, seconds: turning, and everything else. */
        private const val TURN_S = 0.45
        private const val VIEW_S = 0.18
        private const val OVER_S = 0.5
        private const val ZOOM = 0
        private const val TILTED = 1
        private const val BEARING = 2
        /** The stretch of the drive line redrawn as the vehicle moves, metres, and how often. */
        private const val TIP_NS = 100_000_000L
        private const val AREA_EVERY_MS = 5_000L
        private const val BESIDE = 4
        private const val AREAS = 400
        /** Around a stop looked at, degrees. */
        private const val NEAR = 0.002
    }
}

/**
 * Space to leave above and below the vehicle in the free area [v], px, so that it sits seven tenths down
 * (more of the road ahead shows), and always clear of the edge.
 */
internal fun framing(v: Rect, d: Float): Pair<Double, Double> {
    val y = minOf(v.top + v.height() * .70f, maxOf(v.bottom - 52f * d, v.exactCenterY()))
    val shift = 2.0 * y - v.top - v.bottom
    return if (shift >= 0) shift to 0.0 else 0.0 to -shift
}

/**
 * The end of the drive line and the way ahead of it, as one line. The way ahead may be the one of the position
 * before, which begins behind the line's end: only what lies beyond it is added, so the line never doubles back.
 */
internal fun onward(line: List<Pair<Double, Double>>, path: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
    val (la, lo) = line.lastOrNull() ?: return line
    val k = 111_320 * cos(Math.toRadians(la))
    var best = 30.0
    var from = -1
    for (i in 0 until path.size - 1) {
        val d = Simplifier.segmentDistance(0.0, 0.0, (path[i].second - lo) * k, (path[i].first - la) * 110_540, (path[i + 1].second - lo) * k, (path[i + 1].first - la) * 110_540)
        if (d < best) { best = d; from = i + 1 }
    }
    // The line has come past the end of it: nothing lies beyond.
    val past = path.lastOrNull()?.let { (a, o) -> hypot((o - lo) * k, (a - la) * 110_540) <= best + .01 } == true
    return if (from < 0 || past) line else line + path.subList(from, path.size)
}

/** How far along the line each of its points is, metres. */
internal fun along(points: List<Pair<Double, Double>>): DoubleArray {
    val out = DoubleArray(points.size)
    for (i in 1 until points.size) out[i] = out[i - 1] + Geo.distance(points[i - 1].first, points[i - 1].second, points[i].first, points[i].second)
    return out
}

/** The steps in which the last stretch of the line moves on, metres: longer than what is left out [behind] the vehicle. */
internal fun tailStep(behind: Double): Double {
    var step = TAIL_STEP_M
    while (step < behind) step *= 2
    return step
}

/** Where the last stretch of the drive line begins: at least 80 m and a [step] from its end. */
internal fun tailStart(along: DoubleArray, step: Double = TAIL_STEP_M): Int {
    if (along.size < 2) return 0
    val from = floor((along.last() - TAIL_M - step) / step) * step
    return along.indexOfLast { it <= from }.coerceAtLeast(0)
}

/** The point [part] of the way from [a] to [b]. */
private fun between(a: Pair<Double, Double>, b: Pair<Double, Double>, part: Double) = (a.first + (b.first - a.first) * part) to (a.second + (b.second - a.second) * part)

/** [line] without its last [m] metres. */
internal fun cutEnd(line: List<Pair<Double, Double>>, m: Double): List<Pair<Double, Double>> {
    if (m <= 0 || line.size < 2) return line
    val at = along(line)
    val end = at.last() - m
    if (end <= 0) return emptyList()
    val i = at.indexOfLast { it <= end }.coerceAtMost(line.size - 2)
    val l = at[i + 1] - at[i]
    return line.subList(0, i + 1) + between(line[i], line[i + 1], if (l > 0) (end - at[i]) / l else .0)
}

/**
 * The stripes across [line], whose first point is [first] metres into the drive: one every [gap] metres of the
 * drive, each a piece of the line. Only whole ones.
 */
internal fun stripes(line: List<Pair<Double, Double>>, first: Double, gap: Double): List<List<Pair<Double, Double>>> {
    if (line.size < 2) return emptyList()
    val at = along(line)
    val out = ArrayList<List<Pair<Double, Double>>>()
    var i = 0
    fun point(d: Double): Pair<Double, Double> {
        while (i < line.size - 2 && at[i + 1] < d) i++
        val l = at[i + 1] - at[i]
        return between(line[i], line[i + 1], if (l > 0) (d - at[i]) / l else .0)
    }
    var q = ceil(first / gap) * gap - first
    while (q + gap * LiveMapStyle.STRIPE <= at.last()) {
        val one = arrayListOf(point(q))
        val end = q + gap * LiveMapStyle.STRIPE
        while (i < line.size - 2 && at[i + 1] < end) { i++; one += line[i] }
        one += point(end)
        out += one
        q += gap
    }
    return out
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

/** The vehicle, unless the tiger is chosen and the phone can draw it: an arrow in a soft halo, grey when the position is old. */
internal class PuckView(context: Context) : View(context) {
    private var at: PointF? = null
    private var angle = 0f
    var colors: LiveColors? = null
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

internal fun drawPuck(canvas: Canvas, p: PointF, angle: Float, c: LiveColors, fresh: Boolean, d: Float, fill: Paint, path: Path) {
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
internal fun nearestArea(areas: Collection<MapArea>, lat: Double, lon: Double): String? {
    fun near(kinds: Set<String>, withinM: Double) = areas.filter { it.kind in kinds }
        .map { it to Geo.distance(lat, lon, it.lat, it.lon) }
        .filter { it.second <= withinM }.minByOrNull { it.second }?.first?.name
    return near(setOf("suburb", "neighbourhood", "quarter", "village", "hamlet"), 3_000.0)
        ?: near(setOf("town"), 12_000.0)
        ?: near(setOf("city"), 40_000.0)
}
