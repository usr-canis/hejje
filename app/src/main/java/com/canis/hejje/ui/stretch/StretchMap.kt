package com.canis.hejje.ui.stretch

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PointF
import android.view.Gravity
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag as followDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.canis.hejje.domain.Geo
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.insights.ROAD_DP
import com.canis.hejje.ui.insights.roadColor
import com.canis.hejje.ui.map.FLAG_ROOM
import com.canis.hejje.ui.map.Flags
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEngine
import com.canis.hejje.ui.map.MapFrame
import com.canis.hejje.ui.map.MapGround
import com.canis.hejje.ui.map.MapLand
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.map.MapStyle
import com.canis.hejje.ui.map.holdArea
import com.canis.hejje.ui.map.latLngOrNull
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import com.canis.hejje.ui.theme.Palette
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource

/** How far (in screen distance) from a road a tap may land and still pick that road. */
private val TAP_REACH = 28.dp

/**
 * Map for measuring a stretch: every road driven (faint, darker where driven often), the chosen
 * stretch highlighted, and the start and end points. A tap reports its position and how many
 * metres the tap reach covers at the current zoom. Once both ends are set, either can be dragged:
 * [onDrag] says which (0 the start, 1 the end) and where to. With [hold] the camera stays put.
 */
@Composable
fun StretchMap(
    lines: List<MapRoute>,
    frame: List<MapRoute>,
    a: Pair<Double, Double>?,
    b: Pair<Double, Double>?,
    stretch: MapRoute?,
    onTap: (lat: Double, lon: Double, reachM: Double) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "",
    /** How often each of [lines] was driven ([com.canis.hejje.domain.DrivenRoads.Road.level]); without it they are all drawn alike. */
    often: List<Int>? = null,
    size: MapFrame? = null,
    onDrag: (end: Int, lat: Double, lon: Double) -> Unit = { _, _, _ -> },
    onDragEnd: () -> Unit = {},
    dragging: Int = -1,
    hold: Boolean = false,
    /** A moment picked in the page below. */
    highlight: Pair<Double, Double>? = null,
    /** What the map moves to: one point, or a part of the route. */
    focus: List<Pair<Double, Double>>? = null,
    centre: MapCentre = remember { MapCentre() },
    /** Single positions. */
    dots: List<Pair<Double, Double>> = emptyList(),
    /** Zoomed out as far as it goes, the map shows just [lines]: not a country around them. */
    capped: Boolean = false,
    /** The flags stay where they are. */
    fixed: Boolean = false,
    /** What it shows is still to come: until then there is plain ground, not the whole world. */
    loading: Boolean = false,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val container = LocalContainer.current
    val density = LocalDensity.current
    val inspection = LocalInspectionMode.current
    val tap by rememberUpdatedState(onTap)
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)
    val ends by rememberUpdatedState(if (fixed) null to null else a to b)
    val reduceMotion = LocalReduceMotion.current
    val mapView = remember {
        if (inspection) null else try {
            MapEngine.init(context, container)
            val options = MapLibreMapOptions.createFromAttributes(context)
                .logoEnabled(false).compassEnabled(false).attributionGravity(Gravity.BOTTOM or Gravity.END).attributionMargins(MapStyle.creditMargins(context, size))
                .attributionTintColor(if (palette.isDark) 0xFFA39E99.toInt() else 0xFF68625D.toInt())
                .foregroundLoadColor(MapStyle.backgroundColor(palette.isDark).toColorInt())
                .textureMode(true)
            MapView(context, options)
        } catch (t: Throwable) {
            null
        }
    }
    if (mapView == null) {
        StretchCanvas(lines, often, frame, a, b, stretch, onTap, onDrag, onDragEnd, dragging, highlight, size?.cover ?: 0.dp, modifier, description, dots)
        return
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val flags = rememberEnds()
    val reachPx = with(density) { TAP_REACH.toPx() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // An end taken hold of is dragged; every other touch is the map's own.
    @SuppressLint("ClickableViewAccessibility") // The slider below does the same without a drag.
    DisposableEffect(mapView, map) {
        val m = map
        var end = -1
        var off = Offset.Zero
        if (m != null) mapView.setOnTouchListener { _, e ->
            fun at(p: Pair<Double, Double>) = m.projection.toScreenLocation(LatLng(p.first, p.second)).let { Offset(it.x, it.y) }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val (s, t) = ends
                    end = if (s == null || t == null) -1 else grabbed(Offset(e.x, e.y), at(s), at(t), density.density)
                    if (end >= 0) off = at(if (end == 0) s!! else t!!) - Offset(e.x, e.y)
                }
                MotionEvent.ACTION_MOVE -> if (end >= 0) {
                    val p = m.projection.fromScreenLocation(PointF(e.x + off.x, e.y + off.y))
                    drag(end, p.latitude, p.longitude)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (end >= 0) { end = -1; dragEnd(); return@setOnTouchListener true }
            }
            end >= 0
        }
        onDispose { mapView.setOnTouchListener(null) }
    }
    DisposableEffect(mapView, lifecycle) {
        var started = false
        var resumed = false
        mapView.onCreate(null)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.setMaxZoomPreference(18.0)
            m.addOnMapClickListener { p ->
                val reach = m.projection.getMetersPerPixelAtLatitude(p.latitude) * reachPx
                tap(p.latitude, p.longitude, reach)
                true
            }
            m.addOnCameraMoveStartedListener { if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) centre.moved = true }
            map = m
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    val waits = loading && lines.isEmpty() && frame.isEmpty()
    LaunchedEffect(map, palette.isDark, waits) {
        val m = map ?: return@LaunchedEffect
        if (waits) return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(MapStyle.json(palette.isDark))) { style = it }
    }

    val shown = remember(lines, frame, stretch, dots) {
        MapGround.box((lines + frame + listOfNotNull(stretch)).asSequence().flatMap { r -> (0 until r.size).asSequence().map { r.lat[it] to r.lon[it] } } + dots.asSequence())
    }
    MapLand(style, shown, MapGround.tone(palette.isDark), reduceMotion)

    LaunchedEffect(map, size) {
        val c = MapStyle.creditMargins(context, size)
        map?.uiSettings?.setAttributionMargins(c[0], c[1], c[2], c[3])
    }

    // The middle of the map stays around the roads driven; the whole of them fits when zoomed out.
    LaunchedEffect(map, lines, frame, if (capped) size else null) {
        val m = map ?: return@LaunchedEffect
        val points = withContext(Dispatchers.Default) { (lines + frame).flatMap { r -> (0 until r.size).mapNotNull { latLngOrNull(r.lat[it], r.lon[it]) } } }
        bounds(points)?.let { box ->
            runCatching {
                m.setMinZoomPreference(0.0)
                if (!capped) m.getCameraForLatLngBounds(box)?.let { holdArea(m, box, it.zoom) }
                else m.getCameraForLatLngBounds(box, framePads(density, size))?.let { m.setLatLngBoundsForCameraTarget(cappedArea(box)); m.setMinZoomPreference(it.zoom.coerceIn(0.0, MOST_CAP)) }
            }
        }
    }

    // Frames the chosen stretch, or first the roads. When the sheet over the map moves they are framed
    // again, unless one had moved the map; after dragging an end the map stays as it is.
    var framed by remember { mutableStateOf<Any?>(null) }
    var asked by remember { mutableIntStateOf(centre.asked) }
    LaunchedEffect(map, frame, stretch, hold, size, centre.asked) {
        val m = map ?: return@LaunchedEffect
        val again = asked != centre.asked
        asked = centre.asked
        val target: Any = stretch ?: frame
        if (stretch == null && frame.isEmpty()) return@LaunchedEffect
        val first = framed == null
        val fresh = framed !== target
        if (!again && (hold || (fresh && !first && stretch == null))) { framed = target; centre.moved = true; return@LaunchedEffect }
        if (!again && !fresh && centre.moved) return@LaunchedEffect
        val box = bounds((stretch?.let(::listOf) ?: frame).flatMap { r -> (0 until r.size).mapNotNull { latLngOrNull(r.lat[it], r.lon[it]) } }) ?: return@LaunchedEffect
        val (pad, top, _, bottom) = framePads(density, size)
        runCatching {
            val update = CameraUpdateFactory.newLatLngBounds(box, pad, top, pad, bottom)
            if (first || reduceMotion) m.moveCamera(update) else if (fresh) m.animateCamera(update, 600) else m.easeCamera(update, 320)
        }
        framed = target
        centre.moved = false
    }
    LaunchedEffect(map, focus) {
        val m = map ?: return@LaunchedEffect
        val points = focus?.mapNotNull { latLngOrNull(it.first, it.second) }?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        val pad = with(density) { 48.dp.roundToPx() }
        val under = (size?.cover ?: 0.dp) / 2
        val top = with(density) { (maxOf(48.dp + FLAG_ROOM, (size?.top ?: 0.dp) + 16.dp) + under).roundToPx() }
        centre.moved = true
        runCatching {
            val box = bounds(points)
            m.animateCamera(
                if (box == null) CameraUpdateFactory.newLatLngZoom(points[0], 15.0)
                else CameraUpdateFactory.newLatLngBounds(box, pad, top, pad, pad + with(density) { under.roundToPx() }),
                700,
            )
        }
    }

    LaunchedEffect(style, lines) {
        val s = style ?: return@LaunchedEffect
        runCatching { Layers.lines(s, lines, often, palette, stretch != null) }
    }
    LaunchedEffect(style, dots) {
        val s = style ?: return@LaunchedEffect
        if (dots.isNotEmpty()) runCatching { Layers.dots(s, dots, palette) }
    }
    LaunchedEffect(style, stretch != null) {
        runCatching { style?.getLayer("driven")?.setProperties(PropertyFactory.lineOpacity(if (often != null) 1f else drivenAlpha(stretch != null))) }
    }
    LaunchedEffect(style, highlight, dragging, if (dragging == 0) a else if (dragging == 1) b else null) {
        val s = style ?: return@LaunchedEffect
        runCatching { Layers.marks(s, highlight, if (dragging == 0) a else if (dragging == 1) b else null, palette) }
    }
    LaunchedEffect(style, a, b, stretch) {
        val s = style ?: return@LaunchedEffect
        runCatching { Layers.stretch(s, a, b, stretch, palette, flags) }
    }

    AndroidView(factory = { mapView }, modifier = modifier.semantics { contentDescription = description })
}

private fun bounds(points: List<LatLng>): LatLngBounds? {
    if (points.size < 2 || points.all { it.latitude == points[0].latitude && it.longitude == points[0].longitude }) return null
    return LatLngBounds.Builder().includes(points).build()
}

private object Layers {
    private fun num(v: Double) = String.format(Locale.US, "%.6f", v)

    private fun line(r: MapRoute, level: Int = 0): String = buildString {
        append("""{"type":"Feature","properties":{"n":$level},"geometry":{"type":"LineString","coordinates":[""")
        for (i in 0 until r.size) {
            if (i > 0) append(',')
            append('[').append(num(r.lon[i])).append(',').append(num(r.lat[i])).append(']')
        }
        append("]}}")
    }

    private fun collection(features: List<String>) = features.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}")

    private fun source(style: Style, id: String, json: String) {
        val existing = style.getSourceAs<GeoJsonSource>(id)
        if (existing != null) existing.setGeoJson(json) else style.addSource(GeoJsonSource(id, json, GeoJsonOptions().withTolerance(0.3f)))
    }

    private val round = arrayOf(PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND))

    fun lines(style: Style, lines: List<MapRoute>, often: List<Int>?, palette: Palette, chosen: Boolean) {
        source(style, "driven", collection(lines.mapIndexed { i, r -> line(r, often?.getOrNull(i) ?: 0) }))
        if (style.getLayer("driven") == null) {
            style.addLayer(
                LineLayer("driven", "driven").withProperties(
                    PropertyFactory.lineColor(palette.accent.toArgb()), PropertyFactory.lineOpacity(drivenAlpha(chosen)),
                    PropertyFactory.lineWidth(3f), *round,
                ),
            )
            if (often != null) {
                fun by(values: List<Expression>) = Expression.match(Expression.get("n"), values[0], Expression.stop(1, values[1]), Expression.stop(2, values[2]))
                style.getLayer("driven")?.setProperties(
                    PropertyFactory.lineColor(by((0..2).map { Expression.color(roadColor(palette, it).toArgb()) })), PropertyFactory.lineOpacity(1f),
                    PropertyFactory.lineWidth(by((0..2).map { Expression.literal(ROAD_DP[it]) })), PropertyFactory.lineSortKey(Expression.get("n")),
                )
            }
        }
    }

    /** Under the picked one, whichever is drawn first. */
    fun dots(style: Style, dots: List<Pair<Double, Double>>, palette: Palette) {
        source(style, "dots", collection(dots.map { """{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[${num(it.second)},${num(it.first)}]}}""" }))
        if (style.getLayer("dots") != null) return
        val layer = CircleLayer("dots", "dots").withProperties(
            PropertyFactory.circleRadius(if (dots.size > 200) 3.5f else 5f), PropertyFactory.circleColor(palette.accent.toArgb()), PropertyFactory.circleOpacity(0.75f),
            PropertyFactory.circleStrokeColor(palette.routeCasing.toArgb()), PropertyFactory.circleStrokeWidth(if (dots.size > 200) 0f else 1.5f),
        )
        if (style.getLayer("grip") != null) style.addLayerBelow(layer, "grip") else style.addLayer(layer)
    }

    /** The picked moment, and the ring around an end while it is dragged. */
    fun marks(style: Style, spot: Pair<Double, Double>?, grip: Pair<Double, Double>?, palette: Palette) {
        fun point(p: Pair<Double, Double>?) =
            collection(listOfNotNull(p?.let { """{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[${num(it.second)},${num(it.first)}]}}""" }))
        source(style, "spot", point(spot))
        source(style, "grip", point(grip))
        if (style.getLayer("spot") == null) {
            val accent = palette.accent.toArgb()
            style.addLayer(
                CircleLayer("grip", "grip").withProperties(
                    PropertyFactory.circleRadius(GRIP_DP), PropertyFactory.circleColor(accent), PropertyFactory.circleOpacity(0.16f),
                    PropertyFactory.circleStrokeColor(accent), PropertyFactory.circleStrokeWidth(1.5f),
                ),
            )
            style.addLayer(
                CircleLayer("spot", "spot").withProperties(
                    PropertyFactory.circleRadius(6f), PropertyFactory.circleColor(accent),
                    PropertyFactory.circleStrokeColor(palette.routeCasing.toArgb()), PropertyFactory.circleStrokeWidth(3f),
                ),
            )
        }
    }

    fun stretch(style: Style, a: Pair<Double, Double>?, b: Pair<Double, Double>?, stretch: MapRoute?, palette: Palette, flags: Pair<Bitmap, Bitmap>) {
        source(style, "stretch", collection(listOfNotNull(stretch?.takeIf { it.size > 1 }?.let { line(it) })))
        val points = listOfNotNull(a?.let { Triple(it.first, it.second, 0) }, b?.let { Triple(it.first, it.second, 1) })
        source(
            style, "ends",
            collection(points.map { (lat, lon, kind) -> """{"type":"Feature","properties":{"kind":$kind},"geometry":{"type":"Point","coordinates":[${num(lon)},${num(lat)}]}}""" }),
        )
        if (style.getLayer("stretch") == null) {
            val accent = palette.accent.toArgb()
            val casing = palette.routeCasing.toArgb()
            style.addLayer(LineLayer("stretch-casing", "stretch").withProperties(PropertyFactory.lineColor(casing), PropertyFactory.lineWidth(9f), *round))
            style.addLayer(LineLayer("stretch", "stretch").withProperties(PropertyFactory.lineColor(accent), PropertyFactory.lineWidth(5.5f), *round))
        }
        for ((name, image) in listOf(Flags.SEGMENT_START to flags.first, Flags.SEGMENT_END to flags.second)) if (style.getImage(name) == null) style.addImage(name, image)
        if (style.getLayer("end-a") == null) for ((kind, name) in listOf(Flags.SEGMENT_START, Flags.SEGMENT_END).withIndex()) {
            style.addLayer(
                SymbolLayer(if (kind == 0) "end-a" else "end-b", "ends").withFilter(Expression.eq(Expression.get("kind"), Expression.literal(kind))).withProperties(
                    PropertyFactory.iconImage(name), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
                ),
            )
        }
    }
}

/**
 * The end taken hold of by a touch at [at]: 0 the one at [a], 1 the one at [b], or -1. [dp] is the
 * pixels in one dp.
 */
internal fun grabbed(at: Offset, a: Offset, b: Offset, dp: Float): Int {
    fun far(p: Offset) = (at - p).getDistance()
    val end = if (far(a) < far(b)) 0 else 1
    return if (far(if (end == 0) a else b) <= 32 * dp) end else -1
}

@Composable
private fun rememberEnds(): Pair<Bitmap, Bitmap> {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember { Flags.segment(context, false) to Flags.segment(context, true) }
}

private const val GRIP_DP = 24f

/** The roads driven step back once a segment is set: many drives' lines side by side would crowd its own. */
private fun drivenAlpha(chosen: Boolean) = if (chosen) 0.12f else 0.32f

/** Plain drawing used when the map engine is unavailable; taps still work. */
@Composable
private fun StretchCanvas(
    lines: List<MapRoute>,
    often: List<Int>?,
    frame: List<MapRoute>,
    a: Pair<Double, Double>?,
    b: Pair<Double, Double>?,
    stretch: MapRoute?,
    onTap: (Double, Double, Double) -> Unit,
    onDrag: (Int, Double, Double) -> Unit,
    onDragEnd: () -> Unit,
    dragging: Int,
    highlight: Pair<Double, Double>?,
    cover: Dp,
    modifier: Modifier,
    description: String,
    dots: List<Pair<Double, Double>> = emptyList(),
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val tap by rememberUpdatedState(onTap)
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)
    val ends by rememberUpdatedState(a to b)
    val flags = rememberEnds()
    val flagImages = remember(flags) { flags.first.asImageBitmap() to flags.second.asImageBitmap() }
    val view = (frame.ifEmpty { lines })
    val lats = view.flatMap { it.lat.asList() }
    val lons = view.flatMap { it.lon.asList() }
    if (lats.isEmpty()) {
        Canvas(modifier) { drawRect(palette.mapBackground) }
        return
    }
    val lat0 = (lats.min() + lats.max()) / 2
    val lon0 = (lons.min() + lons.max()) / 2
    val spanX = max(1.0, Geo.x(lons.max(), lon0, lat0) - Geo.x(lons.min(), lon0, lat0))
    val spanY = max(1.0, Geo.y(lats.max(), lat0) - Geo.y(lats.min(), lat0))
    val pad = with(density) { 40.dp.toPx() }
    val padY = with(density) { (72.dp + cover / 2).toPx() }
    val reachPx = with(density) { TAP_REACH.toPx() }
    fun scaleIn(w: Float, h: Float) = min((w - 2 * pad) / spanX, max(1.0, h - 2.0 * padY) / spanY)
    Canvas(
        modifier.semantics { contentDescription = description }.pointerInput(lat0, lon0, spanX, spanY, padY) {
            detectTapGestures { o ->
                val scale = scaleIn(size.width.toFloat(), size.height.toFloat())
                val lat = lat0 + (size.height / 2 - o.y) / scale / 110_540.0
                val lon = lon0 + (o.x - size.width / 2) / scale / (111_320.0 * Math.cos(Math.toRadians(lat0)))
                tap(lat, lon, reachPx / scale)
            }
        }.pointerInput(lat0, lon0, spanX, spanY, padY) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val scale = scaleIn(size.width.toFloat(), size.height.toFloat())
                fun at(p: Pair<Double, Double>) = Offset((size.width / 2 + Geo.x(p.second, lon0, lat0) * scale).toFloat(), (size.height / 2 - Geo.y(p.first, lat0) * scale).toFloat())
                val (s, t) = ends
                if (s == null || t == null) return@awaitEachGesture
                val end = grabbed(down.position, at(s), at(t), density.density)
                if (end < 0) return@awaitEachGesture
                down.consume()
                val off = at(if (end == 0) s else t) - down.position
                followDrag(down.id) {
                    it.consume()
                    val o = it.position + off
                    drag(end, lat0 + (size.height / 2 - o.y) / scale / 110_540.0, lon0 + (o.x - size.width / 2) / scale / (111_320.0 * Math.cos(Math.toRadians(lat0))))
                }
                dragEnd()
            }
        },
    ) {
        drawRect(palette.mapBackground)
        val scale = scaleIn(size.width, size.height).toFloat()
        fun at(lat: Double, lon: Double) = Offset(
            size.width / 2 + (Geo.x(lon, lon0, lat0) * scale).toFloat(),
            size.height / 2 - (Geo.y(lat, lat0) * scale).toFloat(),
        )
        fun path(r: MapRoute) = Path().apply {
            for (i in 0 until r.size) at(r.lat[i], r.lon[i]).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        }
        fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
        lines.forEachIndexed { i, r ->
            val n = often?.getOrNull(i)
            if (n != null) drawPath(path(r), roadColor(palette, n), style = stroke(ROAD_DP[n].dp.toPx()))
            else drawPath(path(r), palette.accent.copy(alpha = drivenAlpha(stretch != null)), style = stroke(3.dp.toPx()))
        }
        stretch?.let { r ->
            val p = path(r)
            drawPath(p, palette.routeCasing, style = stroke(9.dp.toPx()))
            drawPath(p, palette.accent, style = stroke(5.5.dp.toPx()))
        }
        for ((end, image) in listOf(a to flagImages.first, b to flagImages.second)) end?.let { at(it.first, it.second) }?.let { drawImage(image, topLeft = Offset(it.x - image.width / 2f, it.y - image.height / 2f)) }
        (if (dragging == 0) a else if (dragging == 1) b else null)?.let {
            drawCircle(palette.accent.copy(alpha = 0.16f), GRIP_DP.dp.toPx(), at(it.first, it.second))
            drawCircle(palette.accent, GRIP_DP.dp.toPx(), at(it.first, it.second), style = Stroke(1.5.dp.toPx()))
        }
        for ((la, lo) in dots) drawCircle(palette.accent.copy(alpha = 0.75f), (if (dots.size > 200) 3.5.dp else 5.dp).toPx(), at(la, lo))
        highlight?.let {
            drawCircle(palette.routeCasing, 9.dp.toPx(), at(it.first, it.second))
            drawCircle(palette.accent, 6.dp.toPx(), at(it.first, it.second))
        }
    }
}

/** The room left around what a map frames: left, top, right, bottom. */
private fun framePads(density: androidx.compose.ui.unit.Density, size: MapFrame?): IntArray = with(density) {
    val pad = 44.dp.roundToPx()
    val under = (size?.cover ?: 0.dp) / 2
    intArrayOf(pad, (maxOf(44.dp + FLAG_ROOM, (size?.top ?: 0.dp) + 16.dp) + under).roundToPx(), pad, (64.dp + under).roundToPx())
}

/** Any road can still be dragged to the middle: a tenth of the area beyond it, at least some 500 m. */
internal fun cappedArea(box: LatLngBounds): LatLngBounds {
    val lat = maxOf(box.latitudeSpan * 0.1, 0.005)
    val lon = maxOf(box.longitudeSpan * 0.1, 0.005)
    return LatLngBounds.from(
        (box.latitudeNorth + lat).coerceAtMost(85.0), (box.longitudeEast + lon).coerceAtMost(180.0),
        (box.latitudeSouth - lat).coerceAtLeast(-85.0), (box.longitudeWest - lon).coerceAtLeast(-180.0),
    )
}

/** A single short road must not hold the map this close: the streets around it say where it is. */
private const val MOST_CAP = 14.0
