package com.canis.hejje.ui.map

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PointF
import android.view.Gravity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.LandCover
import com.canis.hejje.domain.Season
import com.canis.hejje.domain.Simplifier
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import com.canis.hejje.ui.theme.Palette
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.maplibre.android.MapLibre
import org.maplibre.android.RenderingEngine
import org.maplibre.android.WellKnownTileServer
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource

/** Extra room below the route for the colour chip that sits over the map's bottom edge. */
private val BOTTOM_ROOM = 20.dp

object MapEngine {
    /** Whether a map can be made without the wait of loading the engine. */
    var ready by mutableStateOf(false)
        private set

    /**
     * What draws the maps. The library carries both, as phones without Vulkan (many on Android 8 and 9)
     * can only use OpenGL. The same rule as the library's own, 4194307 being Vulkan 1.0.3.
     */
    private fun engine(context: Context) =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 4194307)) RenderingEngine.Type.VULKAN else RenderingEngine.Type.OPENGL

    /** Comes before anything else of MapLibre: its first use loads the engine chosen by then, for good. */
    private fun start(context: Context) {
        val app = context.applicationContext
        MapLibre.getInstance(app, null, WellKnownTileServer.MapLibre, engine(app))
    }

    /** One-time setup: our HTTP client (with the app's User-Agent) and the tile cache size limit. */
    fun init(context: Context, container: AppContainer) {
        if (ready) return
        start(context)
        // MapLibre keeps its own tile cache on disk, so its HTTP client needs none.
        HttpRequestUtil.setOkHttpClient(container.http.newBuilder().cache(null).build())
        setCacheSize(context, container.settings.current.tileCacheMb)
        ready = true
    }

    /**
     * Loads the map engine before the first map needs it: its library is large, and loading it as the
     * first trip opened made that one page stutter. Harmless when a map got there first.
     */
    suspend fun warmUp(context: Context, container: AppContainer) {
        if (ready) return
        runCatching {
            // Not LibraryLoader.load(): before start() that is always the Vulkan one.
            withContext(Dispatchers.IO) { System.loadLibrary(if (engine(context) == RenderingEngine.Type.OPENGL) "maplibre-opengl" else "maplibre") }
            init(context, container)
        }
    }

    fun setCacheSize(context: Context, megabytes: Int) {
        runCatching {
            start(context)
            OfflineManager.getInstance(context.applicationContext).setMaximumAmbientCacheSize(megabytes.coerceAtLeast(10) * 1024L * 1024L, null)
        }
    }

    fun clearCache(context: Context) {
        runCatching {
            start(context)
            OfflineManager.getInstance(context.applicationContext).clearAmbientCache(null)
        }
    }
}

private const val MAX_STOPS = 160

/** Space kept above a framed route so a flag on it stays on the map. */
internal val FLAG_ROOM = 34.dp

/**
 * The map. It first shows the route on a plain background from a style stored in the app, so it
 * works offline and appears at once; map tiles then load underneath when there is internet.
 * If the map engine cannot start at all, the route is drawn on a plain canvas instead.
 */
@Composable
fun TripMap(
    routes: List<MapRoute>,
    modifier: Modifier = Modifier,
    bySpeed: Boolean = true,
    /** Colour by fuel economy instead (routes that carry it). */
    byFuel: Boolean = false,
    markers: List<MapMarker> = emptyList(),
    highlight: Pair<Double, Double>? = null,
    circles: List<MapCircle> = emptyList(),
    interactive: Boolean = true,
    description: String = "",
    center: Pair<Double, Double>? = null,
    onCenterChanged: ((Double, Double) -> Unit)? = null,
    /** Fly the camera to these points (one point: close up), e.g. a stop tapped in the timeline. */
    focus: List<Pair<Double, Double>>? = null,
    /** Bring this place to the middle, close enough to see where it is: a moment picked in a graph. */
    follow: Pair<Double, Double>? = null,
    /** Straight dashed lines for what was not recorded (from the probable start to the first GPS position). */
    dashed: List<MapRoute> = emptyList(),
    /** The light the drive had: a [part] of it looks as the places did then. The whole drive follows the app's theme. */
    scene: DriveLight.Scene? = null,
    /** The land around the drive as satellites saw it; the usual season's colours until it is there. */
    ground: List<LandCover.Picture>? = null,
    /** Which day or night of the drive is shown, from 1; 0 is the whole drive. A drive that was all day or all night has one part, itself. */
    part: Int = 0,
    /** Set when the map has its controls on it: what they cover, and whether it fills the screen. */
    frame: MapFrame? = null,
    onLook: ((MapLook) -> Unit)? = null,
    /** Shared with the page's own recentre button; without one the map shows its own. */
    centre: MapCentre? = null,
    /** The route is on the map: what stood in for it can go. */
    onDrawn: () -> Unit = {},
    /** Animals along the drive; [onWild] is told the id of the one tapped. */
    wild: List<WildMark> = emptyList(),
    onWild: (String) -> Unit = {},
    /** A mark that is dragged; [onPin] is told where the finger is. */
    pin: WildMark? = null,
    onPin: ((Double, Double) -> Unit)? = null,
) {
    // The part whose light the map has: the chosen one, once the map has gone there.
    var lit by remember { mutableIntStateOf(part) }
    val light = lightOf(scene, lit)
    val own = remember { MapCentre() }
    val back = centre ?: own
    // In dark mode the drive's own light is dimmed: the map never takes the light colours there.
    val palette = LocalPalette.current
    val context = LocalContext.current
    val container = LocalContainer.current
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val inspection = LocalInspectionMode.current
    val mapView = remember {
        if (inspection) null else try {
            MapEngine.init(context, container)
            val options = MapLibreMapOptions.createFromAttributes(context)
                .logoEnabled(false).compassEnabled(false).attributionGravity(Gravity.BOTTOM or Gravity.END).attributionMargins(MapStyle.creditMargins(context, frame))
                .attributionTintColor(if (palette.isDark) 0xFFA39E99.toInt() else 0xFF68625D.toInt())
                .foregroundLoadColor(MapStyle.backgroundColor(palette.isDark).toColorInt())
                .textureMode(true)
            MapView(context, options)
        } catch (t: Throwable) {
            null
        }
    }
    val drawnCallback by rememberUpdatedState(onDrawn)
    val lookCallback by rememberUpdatedState(onLook)
    if (mapView == null) {
        LaunchedEffect(palette.isDark) { lookCallback?.invoke(MapLook(topDark = palette.isDark)) }
        LaunchedEffect(Unit) { onDrawn() }
        RouteCanvas(routes, modifier, bySpeed, markers, byFuel, dashed, frame?.cover ?: 0.dp, wild + listOfNotNull(pin))
        return
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val flags = rememberFlags(palette)
    val centerCallback by rememberUpdatedState(onCenterChanged)
    val wildTap by rememberUpdatedState(onWild)
    // Moving this map is how a place is picked: nothing to go back to.
    val picking = onCenterChanged != null
    // The lines as drawn: cut by day and night, and shaded, when the map has the drive's light.
    var lines by remember { mutableStateOf(routes) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // The zoom that shows the whole route, and the area it was worked out for.
    var fit by remember { mutableStateOf<Double?>(null) }
    var framed by remember { mutableStateOf<Any?>(null) }
    // The same for what is framed now: the whole route, or the chosen day or night of it.
    var aim by remember { mutableStateOf<Double?>(null) }
    var aimedAt by remember { mutableIntStateOf(part) }
    // From one light to another the map as it was fades over what it has become.
    var veil by remember { mutableStateOf<Veil?>(null) }
    val veiled = remember { Animatable(0f) }
    var hurry by remember { mutableIntStateOf(0) }
    val movedAt = remember { LongArray(1) }
    var lightDone by remember { mutableStateOf<Pair<Style, Int>?>(null) }
    var landDone by remember { mutableStateOf<Style?>(null) }
    var sky by remember { mutableStateOf<SkyNow?>(null) }
    // The same drive with the same days and nights: only then can the light change without a new style.
    val lightKey = light?.let { listOf(it.parts.map { p -> p.from }, it.samples.size, it.samples.first().lat, it.samples.last().time) }
    val f = rememberFormatter(false) // only for times
    val resources = LocalResources.current

    val lifecycle = LocalLifecycleOwner.current.lifecycle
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
            m.uiSettings.setAllGesturesEnabled(interactive)
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.setMaxZoomPreference(18.0)
            m.addOnCameraMoveStartedListener { if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE && !picking) back.moved = true }
            m.addOnCameraMoveListener { movedAt[0] = System.nanoTime(); if (veil != null) hurry++ }
            m.addOnMapClickListener { p ->
                val at = m.projection.toScreenLocation(p)
                val reach = 14 * density.density
                val id = runCatching { m.queryRenderedFeatures(android.graphics.RectF(at.x - reach, at.y - reach, at.x + reach, at.y + reach), "wild-mine", "wild").firstOrNull()?.getStringProperty("id") }.getOrNull()
                if (id != null) wildTap(id)
                id != null
            }
            m.addOnCameraIdleListener { m.cameraPosition.target?.let { centerCallback?.invoke(it.latitude, it.longitude) } }
            map = m
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    val pinNow by rememberUpdatedState(pin)
    val pinMoved by rememberUpdatedState(onPin)
    if (onPin != null) PinDrag(mapView, map, density.density, { pinNow }) { la, lo -> back.moved = true; pinMoved?.invoke(la, lo) }

    val land = remember(lightKey) { light?.samples?.let { s -> s[s.size / 2] }?.let { Season.of(it.lat, it.time) } }
    // (Re)load the style when the map is ready, the theme flips or the light is another drive's.
    val placed = fit != null
    LaunchedEffect(map, palette.isDark, lightKey, light != null && placed) {
        val m = map ?: return@LaunchedEffect
        val zoom = fit
        if (light != null && zoom == null) return@LaunchedEffect
        style = null
        val json = withContext(Dispatchers.Default) {
            MapStyle.json(palette.isDark, night = light?.let { MapStyle.Night(farthest(zoom ?: 0.0) - 1.2 - SHEET_ZOOM, it.field(0).night, it.parts.isNotEmpty()) }, land = land)
        }
        m.setStyle(Style.Builder().fromJson(json)) { style = it }
    }

    LaunchedEffect(map, frame) {
        val m = map ?: return@LaunchedEffect
        val c = MapStyle.creditMargins(context, frame)
        m.uiSettings.setAttributionMargins(c[0], c[1], c[2], c[3])
    }

    // Camera: frame the whole route, its chosen day or night (or the given centre) without animation, so nothing jumps.
    // Opening full screen, shrinking back or pulling the page over it frames it again, unless one had zoomed in to look
    // closer. Another day or night asked for ([MapCentre.recentre]) is gone to, slowly enough to follow.
    var asked by remember { mutableIntStateOf(back.asked) }
    LaunchedEffect(map, routes, center, size, frame, back.asked, part) {
        val m = map ?: return@LaunchedEffect
        val again = asked != back.asked
        asked = back.asked
        if (size == IntSize.Zero) return@LaunchedEffect
        val pad = with(density) { 44.dp.roundToPx() }
        val under = (frame?.cover ?: 0.dp) / 2
        // Room above the route for a flag standing on its first or last point, and for the buttons.
        val top = max(pad + with(density) { FLAG_ROOM.roundToPx() }, with(density) { ((frame?.top ?: 0.dp) + 16.dp).roundToPx() }) + with(density) { under.roundToPx() }
        val bottom = pad + with(density) { (BOTTOM_ROOM + (frame?.bottom ?: 0.dp) + under).roundToPx() }
        val points = routes.flatMap { r -> (0 until r.size).mapNotNull { latLngOrNull(r.lat[it], r.lon[it]) } } + markers.mapNotNull { latLngOrNull(it.lat, it.lon) }
        runCatching {
            when {
                center != null && Geo.valid(center.first, center.second) -> {
                    val camera = CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(center.first, center.second)).zoom(14.5).build())
                    if (again && !reduceMotion) m.animateCamera(camera, GLIDE_MS) else m.moveCamera(camera)
                }

                points.size >= 2 && points.any { it.latitude != points[0].latitude || it.longitude != points[0].longitude } -> {
                    val box = LatLngBounds.Builder().includes(points).build()
                    val turned = aimedAt != part
                    val whole = again || !turned && !back.moved && (aim?.let { m.cameraPosition.zoom < it + 0.7 } ?: true)
                    m.setMinZoomPreference(0.0)
                    val room = intArrayOf(pad, top, pad, bottom)
                    val all = m.getCameraForLatLngBounds(box, room) ?: return@runCatching
                    val there = scene?.let { withContext(Dispatchers.Default) { placesOf(routes, it, part) } }.orEmpty().mapNotNull { latLngOrNull(it.first, it.second) }
                    val camera = there.takeIf { p -> p.any { it.latitude != p[0].latitude || it.longitude != p[0].longitude } }
                        ?.let { m.getCameraForLatLngBounds(LatLngBounds.Builder().includes(it).build(), room) } ?: all
                    val glide = framed == box && whole && (again || under > 0.dp) && !reduceMotion
                    val ms = if (turned) PART_MS else GLIDE_MS
                    if (glide) m.easeCamera(CameraUpdateFactory.newCameraPosition(camera), ms)
                    else if (whole || framed != box) m.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
                    framed = box
                    fit = all.zoom
                    aim = camera.zoom
                    // The limits come after the glide: set during it, they would cut it short.
                    if (glide) delay(ms + 30L)
                    aimedAt = part
                    holdArea(m, box, all.zoom, lightOf(scene, part)?.box, size.width / density.density.toDouble(), size.height / density.density.toDouble() - under.value * 2)
                }
                points.isNotEmpty() -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(points[0], 15.0))
                else -> Unit
            }
        }
    }

    LaunchedEffect(map, focus) {
        val m = map ?: return@LaunchedEffect
        val points = focus?.mapNotNull { latLngOrNull(it.first, it.second) } ?: return@LaunchedEffect
        if (frame != null) back.moved = true
        val pad = with(density) { 48.dp.roundToPx() }
        val under = with(density) { ((frame?.cover ?: 0.dp) / 2).roundToPx() }
        val top = pad + under + with(density) { max(FLAG_ROOM.roundToPx(), (frame?.top ?: 0.dp).roundToPx() - pad / 2) }
        runCatching {
            if (points.size < 2 || points.all { it.latitude == points[0].latitude && it.longitude == points[0].longitude }) {
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(points[0], 15.0), 700)
            } else {
                m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(points).build(), pad, top, pad, pad + under), 700)
            }
        }
    }

    LaunchedEffect(map, follow) {
        val m = map ?: return@LaunchedEffect
        val at = follow?.let { latLngOrNull(it.first, it.second) } ?: return@LaunchedEffect
        if (frame != null) back.moved = true
        val zoom = max(m.cameraPosition.zoom, min(14.0, max(fit ?: 0.0, 11.0) + 1.5))
        val camera = CameraUpdateFactory.newLatLngZoom(at, zoom)
        runCatching { if (reduceMotion) m.moveCamera(camera) else m.animateCamera(camera, GLIDE_MS) }
    }

    LaunchedEffect(style, routes, markers, circles, dashed, lightKey) {
        val s = style ?: return@LaunchedEffect
        val routes = if (light == null) routes else withContext(Dispatchers.Default) { litRoutes(routes, light) }
        lines = routes
        runCatching { MapLayers.sync(s, routes, markers, circles, palette, bySpeed, flags, byFuel, dashed) }
        if (routes.isNotEmpty()) drawnCallback()
        if (light == null) lightDone = s to 0
    }
    LaunchedEffect(style, bySpeed, byFuel) {
        val s = style ?: return@LaunchedEffect
        runCatching { MapLayers.gradients(s, lines, palette, bySpeed, byFuel) }
    }
    var pictured by remember { mutableStateOf<Pair<Style, DriveLight.Scene>?>(null) }
    // Which light each picture on this style was made from: a part's is made when it is first shown.
    val made = remember(style) { HashMap<Int, DriveLight.Scene>() }
    LaunchedEffect(style, light, lit, lines) {
        val s = style ?: return@LaunchedEffect
        val l = light ?: return@LaunchedEffect
        val k = lit.coerceIn(0, l.parts.size)
        runCatching {
            LightLayers.part(s, l, lines, k, palette)
            LightLayers.moments(s, l, k, fit ?: 0.0, density.density, palette.isDark) { m -> skyText(resources, f, m) }
        }
        val fresh = if (made[k] === l) null else withContext(Dispatchers.Default) { LightLayers.picture(l.field(k), palette.isDark) }
        runCatching {
            if (fresh != null) { LightLayers.put(s, l, k, fresh); made[k] = l }
            pictured = s to l
            LightLayers.show(s, l, k, if (reduceMotion || veil != null) 0 else 450)
        }
        lightDone = s to lit
    }
    // The hills and the land as it was: last, so they never hold up the drive itself.
    var raised by remember(style) { mutableStateOf(false) }
    LaunchedEffect(style, pictured == null, ground) {
        val s = style ?: return@LaunchedEffect
        if (pictured?.first !== s || land == null) return@LaunchedEffect
        if (!raised) {
            if (veil == null) delay(500)
            runCatching { MapGround.hills(s) }
            raised = true
        }
        val pictures = ground ?: run { landDone = s; return@LaunchedEffect }
        val bitmaps = withContext(Dispatchers.Default) { pictures.map { Bitmap.createBitmap(it.argb, it.width, it.height, Bitmap.Config.ARGB_8888) } }
        runCatching { MapGround.put(s, pictures, bitmaps, if (reduceMotion || veil != null) 0 else 600) }
        landDone = s
    }
    LaunchedEffect(light == null, palette.isDark) { if (light == null) { sky = null; lookCallback?.invoke(MapLook(topDark = palette.isDark)) } }
    // Everything but a part of a drive lies on the land in the theme's colours.
    val shown = remember(routes, markers, circles, center) {
        MapGround.box(routes.asSequence().flatMap { r -> (0 until r.size).asSequence().map { r.lat[it] to r.lon[it] } } + markers.asSequence().map { it.lat to it.lon } +
            circles.asSequence().map { it.lat to it.lon } + listOfNotNull(center).asSequence())
    }
    MapLand(if (light == null) style else null, shown, MapGround.tone(palette.isDark), reduceMotion, ground, { veil != null }) { landDone = it }
    // What the middle of the map had for a sky, and what is behind the buttons.
    DisposableEffect(map, style, light, lit, pictured, aim, frame) {
        val m = map
        val l = light
        val zoom = aim
        if (m == null || l == null || zoom == null) return@DisposableEffect onDispose { }
        fun over() {
            val z = m.cameraPosition.zoom
            val strength = (z - zoom - 0.6).coerceIn(0.0, 1.0).toFloat()
            val at = if (strength > 0f) m.cameraPosition.target?.let { l.near(it.latitude, it.longitude, lit, 15_000.0) } else null
            sky = at?.let { SkyNow(it, strength) }
        }
        fun settled() = runCatching {
            over()
            val z = m.cameraPosition.zoom
            // Only the part of the map that no sheet covers counts as seen.
            val under = with(density) { ((frame?.cover ?: 0.dp) / 2).toPx() }
            fun place(x: Float, y: Float) = m.projection.fromScreenLocation(PointF(size.width * x, under + (size.height - 2 * under) * y))
            val k = lit.coerceIn(0, l.parts.size)
            // A part whose light is still being made is as dark as its time of day.
            fun shade(x: Float, y: Float) = if (l.ready(k)) place(x, y).let { l.field(k).shade(it.latitude, it.longitude) } else if (l.parts[k - 1].day) 0f else 1f
            m.uiSettings.setAttributionTintColor(if (palette.isDark || shade(0.8f, 0.95f) > 0.5f) 0xFFD6D2CD.toInt() else 0xFF68625D.toInt())
            lookCallback?.invoke(MapLook(topDark = palette.isDark || shade(0.5f, 0.05f) > 0.5f))
            style?.let { s ->
                LightLayers.shadows(s, sky?.at, z)
                m.cameraPosition.target?.let { l.near(it.latitude, it.longitude, lit, Double.MAX_VALUE) }?.let { LightLayers.hillsFrom(s, it.sunAz) }
            }
            Unit
        }
        val move = MapLibreMap.OnCameraMoveListener { over() }
        val idle = MapLibreMap.OnCameraIdleListener { settled() }
        m.addOnCameraMoveListener(move)
        m.addOnCameraIdleListener(idle)
        settled()
        onDispose { m.removeOnCameraMoveListener(move); m.removeOnCameraIdleListener(idle) }
    }
    // After the lines are drawn: the marks stay on top of them.
    LaunchedEffect(style, wild, pin, lit, light, lines) {
        val s = style ?: return@LaunchedEffect
        val shown = if (light == null) wild else wild.filter { light.within(lit.coerceIn(0, light.parts.size), it.time, it.time) }
        runCatching { WildLayers.sync(s, shown, pin, palette.isDark, density.density) }
    }
    LaunchedEffect(style, highlight) {
        val s = style ?: return@LaunchedEffect
        runCatching { MapLayers.highlight(s, highlight) }
    }

    // Another day or night: first the map goes there, then the light it had comes up.
    LaunchedEffect(map, part) {
        if (part == lit) return@LaunchedEffect
        if (map == null || style == null || scene == null || reduceMotion) { lit = part; return@LaunchedEffect }
        if (veil != null) { veiled.animateTo(0f, tween(VEIL_AWAY_MS)); veil = null }
        delay(80)
        withTimeoutOrNull(2_000) { while (System.nanoTime() - movedAt[0] < 90_000_000L) delay(16) }
        val before = mapView.picture()
        if (before == null) { lit = part; return@LaunchedEffect }
        veiled.snapTo(1f)
        veil = Veil(before.asImageBitmap(), sky)
        // The picture is on screen before anything under it changes.
        repeat(2) { withFrameNanos { } }
        lit = part
        withTimeoutOrNull(3_000) { snapshotFlow { style != null && lightDone == (style to part) && landDone === style }.first { it } }
        mapView.settled()
        veiled.animateTo(0f, tween(LIGHT_MS, easing = FastOutSlowInEasing))
        veil = null
    }
    // A picture cannot be moved along: once the map moves, it goes.
    LaunchedEffect(hurry > 0, veil) {
        if (hurry == 0) return@LaunchedEffect
        if (veil != null) { veiled.animateTo(0f, tween(VEIL_AWAY_MS)); veil = null }
        hurry = 0
    }

    Box(modifier.onSizeChanged { size = it }) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize().semantics { contentDescription = description })
        if (light != null) SkyOverlay(sky)
        veil?.let { v ->
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = veiled.value }) {
                Image(v.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                SkyOverlay(v.sky)
            }
        }
        if (centre == null && interactive && !picking) RecentreButton(back, Modifier.align(Alignment.TopEnd).padding(MapEdge))
    }
}

/** The farthest one can zoom out from a map that shows the whole route at zoom [fit]. */
internal fun farthest(fit: Double) = (fit - 1.8).coerceAtLeast(0.0)

/** How many levels farther out the whole route may need when a sheet is pulled up over the map. */
private const val SHEET_ZOOM = 1.7

/** How long the map takes to frame the route again when the sheet over it moves. */
private const val GLIDE_MS = 320

/** How long it takes to another day or night of the drive, how long that one's light then takes to come up, and to be done with it early. */
private const val PART_MS = 900
private const val LIGHT_MS = 1_100
private const val VEIL_AWAY_MS = 160

/** The map as it was a moment ago, with the sky it had. */
private class Veil(val picture: ImageBitmap, val sky: SkyNow?)

private fun skyText(res: android.content.res.Resources, f: Formatter, m: DriveLight.Moment): String = when (m.kind) {
    DriveLight.Kind.SUNRISE -> res.getString(R.string.sky_sunrise, f.time(m.from))
    DriveLight.Kind.SUNSET -> res.getString(R.string.sky_sunset, f.time(m.from))
    DriveLight.Kind.RAIN -> res.getString(R.string.sky_rain, f.time(m.from), f.time(m.to))
    DriveLight.Kind.MIST -> res.getString(R.string.sky_mist, f.time(m.from), f.time(m.to))
}

/** How far the middle of a map may be dragged from what it shows: [box] and its own size again (at least 25 km) on every side. */
internal fun dragArea(box: LatLngBounds): LatLngBounds {
    val lat = max(box.latitudeSpan, 0.23)
    val lon = max(box.longitudeSpan, 0.23)
    return LatLngBounds.from(
        (box.latitudeNorth + lat).coerceAtMost(85.0), (box.longitudeEast + lon).coerceAtMost(180.0),
        (box.latitudeSouth - lat).coerceAtLeast(-85.0), (box.longitudeWest - lon).coerceAtLeast(-180.0),
    )
}

/** Any corner of what the map shows can be dragged to the middle, but one cannot get lost far from it. */
internal fun holdArea(m: MapLibreMap, box: LatLngBounds, fit: Double, lit: DriveLight.Box? = null, widthDp: Double = 0.0, heightDp: Double = 0.0) {
    val area = dragArea(box)
    m.setLatLngBoundsForCameraTarget(area)
    // Zoomed out all the way and dragged to a corner, the map still shows only places whose light is known.
    val covered = lit?.let { DriveLight.coverZoom(it, DriveLight.Box(area.latitudeSouth, area.longitudeWest, area.latitudeNorth, area.longitudeEast), widthDp, heightDp) }
    m.setMinZoomPreference(min(fit, max(farthest(fit), covered ?: 0.0)))
}

/** The drive's light on the map: its pictures, the lights at night, the sky's marks and the buildings' shadows. */
private object LightLayers {
    fun picture(f: DriveLight.Field, dim: Boolean) = createBitmap(f.size, f.size).apply { setPixels(if (dim) f.dimmed() else f.argb, 0, f.size, 0, 0, f.size, f.size) }

    /** Puts the light of [part] on the map, unseen until [show]. */
    fun put(style: Style, l: DriveLight.Scene, part: Int, bitmap: Bitmap) {
        val id = "light-$part"
        val b = l.box
        val old = style.getSourceAs<ImageSource>(id)
        if (old != null) old.setImage(bitmap) else {
            style.addSource(ImageSource(id, LatLngQuad(LatLng(b.north, b.west), LatLng(b.north, b.east), LatLng(b.south, b.east), LatLng(b.south, b.west)), bitmap))
            style.addLayerBelow(RasterLayer(id, id).withProperties(PropertyFactory.rasterFadeDuration(0f), PropertyFactory.rasterOpacity(0f)), MapStyle.LIGHT_TOP)
        }
    }

    /** Only the chosen part's light shows; the one before it fades. */
    fun show(style: Style, l: DriveLight.Scene, part: Int, ms: Long) {
        for (i in 0..l.parts.size) style.getLayerAs<RasterLayer>("light-$i")?.apply {
            rasterOpacityTransition = TransitionOptions(ms, 0)
            setProperties(PropertyFactory.rasterOpacity(if (i == part) 1f else 0f))
        }
    }

    /** Names and lights as they belong to [part], its line bright, and the rest of the drive thin and pale under it. */
    fun part(style: Style, l: DriveLight.Scene, lines: List<MapRoute>, part: Int, palette: Palette) {
        val look = if (part == 0) MapStyle.WHOLE else if (l.parts[part - 1].day) MapStyle.DAY else MapStyle.NIGHT
        if (l.parts.isNotEmpty()) for (k in MapStyle.WHOLE..MapStyle.NIGHT) for (id in MapStyle.looks(k)) {
            style.getLayer(id)?.setProperties(PropertyFactory.visibility(if (k == look) Property.VISIBLE else Property.NONE))
        }
        lines.forEachIndexed { i, r ->
            val o = PropertyFactory.lineOpacity(if (part == 0 || r.part == part) 1f else 0f)
            style.getLayer("route-$i")?.setProperties(o)
            style.getLayer("casing-$i")?.setProperties(o)
        }
        MapLayers.rest(style, if (part == 0) emptyList() else lines, if (look == MapStyle.NIGHT) 0xFF5E6577.toInt() else if (palette.isDark) 0xFFA59F92.toInt() else 0xFF8B8468.toInt())
    }

    fun moments(style: Style, l: DriveLight.Scene, part: Int, fit: Double, density: Float, dim: Boolean, text: (DriveLight.Moment) -> String) {
        val json = kotlinx.serialization.json.buildJsonObject {
            put("type", "FeatureCollection")
            putJsonArray("features") {
                for (m in l.moments) if (l.within(part, m.from, m.to)) addJsonObject {
                    put("type", "Feature")
                    putJsonObject("properties") { put("icon", SkyMarks.image(m.kind)); put("text", text(m)) }
                    putJsonObject("geometry") { put("type", "Point"); putJsonArray("coordinates") { add(m.lon); add(m.lat) } }
                }
            }
        }.toString()
        val old = style.getSourceAs<GeoJsonSource>("moments")
        if (old != null) { old.setGeoJson(json); return }
        for (k in DriveLight.Kind.entries) if (style.getImage(SkyMarks.image(k)) == null) style.addImage(SkyMarks.image(k), SkyMarks.bitmap(k, density))
        style.addSource(GeoJsonSource("moments", json))
        style.addLayer(
            SymbolLayer("moments", "moments").withProperties(
                PropertyFactory.iconImage(Expression.get("icon")), PropertyFactory.iconAnchor(Property.ICON_ANCHOR_LEFT), PropertyFactory.iconOffset(arrayOf(10f, 0f)),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
                // Zoomed in, the mark says when.
                PropertyFactory.textField(Expression.step(Expression.zoom(), Expression.literal(""), Expression.stop(kotlin.math.ceil(fit + 0.6), Expression.get("text")))),
                PropertyFactory.textFont(arrayOf(MapStyle.FONT)), PropertyFactory.textSize(13f), PropertyFactory.textAnchor(Property.TEXT_ANCHOR_LEFT),
                PropertyFactory.textOffset(arrayOf(3.1f, 0f)), PropertyFactory.textMaxWidth(20f), PropertyFactory.textOptional(true),
                PropertyFactory.textColor(if (dim) 0xFFECE9E6.toInt() else 0xFF1C1B1A.toInt()), PropertyFactory.textHaloColor(if (dim) 0xF2141A2A.toInt() else 0xF2FFFFFF.toInt()), PropertyFactory.textHaloWidth(2f),
            ),
        )
    }

    /** Longer shadows the lower the sun; none at night, faint under cloud. */
    fun shadows(style: Style, s: DriveLight.Sample?, zoom: Double) {
        val length = if (s == null || s.sunEl <= 1.5) 0.0 else min(16.0, 3.2 / Math.tan(Math.toRadians(s.sunEl))) * Math.pow(2.0, min(zoom, 17.0) - 15.4)
        val az = Math.toRadians((s?.sunAz ?: 0.0) + 180)
        val clear = if (s == null) 0.0 else 1 - (s.cloud / 100) * (s.cloud / 100) * 0.75
        for ((id, _, times) in MapStyle.SHADOWS) {
            val far = min(length * times, 30.0)
            style.getLayer(id)?.setProperties(
                PropertyFactory.fillTranslate(arrayOf((sin(az) * far).toFloat(), (-cos(az) * far).toFloat())),
                PropertyFactory.fillOpacity(if (length > 0) (0.34 * clear).toFloat() else 0f),
            )
        }
    }

    fun hillsFrom(style: Style, sunAz: Double) {
        style.getLayer(MapStyle.HILLS)?.setProperties(PropertyFactory.hillshadeIlluminationDirection(arrayOf(Season.hillLight(sunAz).toFloat())))
    }
}

/** Creates and updates the route, marker and zone layers on top of the base style. */
private object MapLayers {
    private fun num(v: Double) = String.format(Locale.US, "%.6f", v)

    private fun lineJson(r: MapRoute): String = buildString {
        append("""{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[""")
        for (i in 0 until r.size) {
            if (i > 0) append(',')
            append('[').append(num(r.lon[i])).append(',').append(num(r.lat[i])).append(']')
        }
        append("]}}")
    }

    private fun pointsJson(points: List<Triple<Double, Double, Int>>): String =
        points.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") { (lat, lon, kind) ->
            """{"type":"Feature","properties":{"kind":$kind},"geometry":{"type":"Point","coordinates":[${num(lon)},${num(lat)}]}}"""
        }

    private fun circleJson(circles: List<MapCircle>): String =
        circles.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") { c ->
            val ring = (0..64).joinToString(",") { i ->
                val a = Math.toRadians(i * 360.0 / 64)
                val lat = c.lat + c.radiusM * cos(a) / 110_540.0
                val lon = c.lon + c.radiusM * sin(a) / (111_320.0 * cos(Math.toRadians(c.lat)))
                "[${num(lon)},${num(lat)}]"
            }
            """{"type":"Feature","properties":{},"geometry":{"type":"Polygon","coordinates":[[$ring]]}}"""
        }

    private fun source(style: Style, id: String, json: String, lineMetrics: Boolean = false) {
        val existing = style.getSourceAs<GeoJsonSource>(id)
        if (existing != null) existing.setGeoJson(json)
        else style.addSource(GeoJsonSource(id, json, GeoJsonOptions().withLineMetrics(lineMetrics).withTolerance(0.2f)))
    }

    /** The rest of the drive while one part of it is shown, under every bright line. */
    fun rest(style: Style, lines: List<MapRoute>, color: Int) {
        source(style, "rest", lines.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") { lineJson(it) })
        if (style.getLayer("rest") == null) {
            style.addLayerAbove(
                LineLayer("rest", "rest").withProperties(
                    PropertyFactory.lineWidth(2.5f), PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
                "zones-line",
            )
        }
        style.getLayer("rest")?.setProperties(PropertyFactory.lineColor(color))
    }

    fun sync(
        style: Style, routes: List<MapRoute>, markers: List<MapMarker>, circles: List<MapCircle>, palette: Palette, bySpeed: Boolean,
        flags: Pair<Bitmap, Bitmap>, byFuel: Boolean = false, dashed: List<MapRoute> = emptyList(),
    ) {
        // Zones (under the route).
        source(style, "zones", circleJson(circles))
        if (style.getLayer("zones-fill") == null) {
            style.addLayer(FillLayer("zones-fill", "zones").withProperties(PropertyFactory.fillColor(palette.accent.toArgb()), PropertyFactory.fillOpacity(0.16f)))
            style.addLayer(LineLayer("zones-line", "zones").withProperties(PropertyFactory.lineColor(palette.accent.toArgb()), PropertyFactory.lineWidth(1.5f)))
        }
        // Remove route layers left over from a previous route set.
        var i = routes.size
        while (style.getLayer("route-$i") != null) {
            style.removeLayer("route-$i"); style.removeLayer("casing-$i"); style.removeSource("route-$i")
            i++
        }
        routes.forEachIndexed { index, r ->
            source(style, "route-$index", lineJson(r), lineMetrics = true)
            if (style.getLayer("route-$index") == null) {
                val round = arrayOf(PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND))
                style.addLayer(LineLayer("casing-$index", "route-$index").withProperties(PropertyFactory.lineWidth(7.5f), *round))
                style.addLayer(LineLayer("route-$index", "route-$index").withProperties(PropertyFactory.lineWidth(4.5f), *round))
            }
        }
        gradients(style, routes, palette, bySpeed, byFuel)
        // Not recorded: dashed and muted, so it never passes for a measured route.
        source(style, "dashed", dashed.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") { lineJson(it) })
        if (style.getLayer("dashed") == null) {
            style.addLayer(
                LineLayer("dashed", "dashed").withProperties(
                    PropertyFactory.lineWidth(3f), PropertyFactory.lineColor(palette.accent.copy(alpha = 0.7f).toArgb()),
                    PropertyFactory.lineDasharray(arrayOf(1.2f, 1.6f)), PropertyFactory.lineCap(Property.LINE_CAP_BUTT),
                ),
            )
        }
        // Markers and the highlighted point sit above the route.
        source(style, "markers", pointsJson(markers.map { Triple(it.lat, it.lon, it.kind) }))
        source(style, "highlight", pointsJson(emptyList()))
        listOf("marker-stop", "marker-gap", "marker-start", "marker-end", "marker-parked", "highlight").forEach { style.removeLayer(it) }
        val accent = palette.accent.toArgb()
        val casing = palette.routeCasing.toArgb()
        fun marker(id: String, kind: Int, radius: Float, fill: Int, stroke: Int, strokeWidth: Float) = style.addLayer(
            CircleLayer(id, "markers").withFilter(Expression.eq(Expression.get("kind"), Expression.literal(kind))).withProperties(
                PropertyFactory.circleRadius(radius), PropertyFactory.circleColor(fill),
                PropertyFactory.circleStrokeColor(stroke), PropertyFactory.circleStrokeWidth(strokeWidth),
            ),
        )
        marker("marker-stop", 2, 3.5f, casing, accent, 1.5f)
        marker("marker-gap", 4, 4.5f, casing, accent, 2f)
        addFlags(style, flags)
        val round = roundTrip(routes, markers)
        flagLayer(style, "marker-start", "markers", 0, if (round) Flags.START_LEFT else Flags.START, left = round)
        flagLayer(style, "marker-end", "markers", 1, Flags.END)
        marker("marker-parked", 3, 9f, accent, casing, 3.5f)
        style.addLayer(
            CircleLayer("highlight", "highlight").withProperties(
                PropertyFactory.circleRadius(7f), PropertyFactory.circleColor(accent),
                PropertyFactory.circleStrokeColor(casing), PropertyFactory.circleStrokeWidth(3f),
            ),
        )
    }

    /** Colours each route by speed, fuel economy or the plain accent. */
    fun gradients(style: Style, routes: List<MapRoute>, palette: Palette, bySpeed: Boolean, byFuel: Boolean = false) {
        routes.forEachIndexed { index, r ->
            if (r.size < 2) return@forEachIndexed
            val keep = Simplifier.thin(r.size, MAX_STOPS)
            val fr = FloatArray(keep.size) { r.fractions[keep[it]] }
            val colors = IntArray(keep.size) { r.color(palette, keep[it], bySpeed, byFuel).toArgb() }
            style.getLayerAs<LineLayer>("route-$index")?.setProperties(PropertyFactory.lineGradient(expression(fr, colors)))
            val casing = IntArray(keep.size) { r.at(palette, keep[it]).routeCasing.toArgb() }
            style.getLayerAs<LineLayer>("casing-$index")?.setProperties(PropertyFactory.lineGradient(expression(fr, casing)))
        }
    }

    private fun expression(fractions: FloatArray, colors: IntArray): Expression {
        val stops = ArrayList<Expression.Stop>()
        var last = -1f
        fun add(f: Float, color: Int) {
            val x = if (f <= last) last + 1e-4f else f
            if (x > 1f) return
            stops += Expression.stop(x, Expression.color(color))
            last = x
        }
        for (i in fractions.indices) add(fractions[i], colors[i])
        if (stops.size < 2) add(1f, colors.last())
        return Expression.interpolate(Expression.linear(), Expression.lineProgress(), *stops.toTypedArray())
    }

    fun highlight(style: Style, point: Pair<Double, Double>?) {
        style.getSourceAs<GeoJsonSource>("highlight")?.setGeoJson(pointsJson(listOfNotNull(point?.let { Triple(it.first, it.second, 9) })))
    }
}

/**
 * The route's line alone, where the map will draw it: seen from the first moment, while the map behind
 * it is still being made. One thin path, so it costs nothing while the page slides in.
 */
@Composable
internal fun RouteSketch(routes: List<MapRoute>, markers: List<MapMarker>, frame: MapFrame, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val lines = remember(routes) {
        val most = max(2, 400 / routes.size.coerceAtLeast(1))
        routes.filter { it.size > 1 }.map { r -> Simplifier.thin(r.size, most).let { k -> DoubleArray(k.size) { r.lat[k[it]] } to DoubleArray(k.size) { r.lon[k[it]] } } }
    }
    val box = remember(routes, markers) {
        val lats = routes.flatMap { it.lat.asList() } + markers.map { it.lat }
        val lons = routes.flatMap { it.lon.asList() } + markers.map { it.lon }
        if (lats.size < 2) null else doubleArrayOf(lats.min(), lons.min(), lats.max(), lons.max())
    } ?: return
    Spacer(modifier.drawWithCache {
        // Framed as the map frames it, in its own (Mercator) measure, so nothing moves when it takes over.
        fun my(lat: Double) = Math.toDegrees(kotlin.math.ln(kotlin.math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)))
        val pad = 44.dp.toPx()
        val under = frame.cover.toPx() / 2
        val top = max(pad + FLAG_ROOM.toPx(), (frame.top + 16.dp).toPx()) + under
        val bottom = pad + (BOTTOM_ROOM + frame.bottom).toPx() + under
        val south = my(box[0]); val north = my(box[2])
        val scale = min((size.width - 2 * pad) / max(1e-6, box[3] - box[1]), (size.height - top - bottom) / max(1e-6, north - south))
        val x0 = size.width / 2 - (box[1] + box[3]) / 2 * scale
        val y0 = top + (size.height - top - bottom) / 2 + (south + north) / 2 * scale
        val path = androidx.compose.ui.graphics.Path()
        if (scale > 0) for ((lat, lon) in lines) for (i in lat.indices) {
            val x = (x0 + lon[i] * scale).toFloat(); val y = (y0 - my(lat[i]) * scale).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        fun stroke(w: Dp) = androidx.compose.ui.graphics.drawscope.Stroke(w.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        val casing = stroke(7.5.dp); val line = stroke(4.5.dp)
        onDrawBehind { drawPath(path, palette.routeCasing, style = casing); drawPath(path, palette.accent, style = line) }
    })
}

/** Plain drawing of the route, used when the map engine is unavailable and in previews. */
@Composable
fun RouteCanvas(
    routes: List<MapRoute>, modifier: Modifier = Modifier, bySpeed: Boolean = true, markers: List<MapMarker> = emptyList(), byFuel: Boolean = false,
    dashed: List<MapRoute> = emptyList(), cover: Dp = 0.dp, wild: List<WildMark> = emptyList(),
) {
    val palette = LocalPalette.current
    val flags = rememberFlags(palette)
    val flagImages = remember(flags) { flags.first.asImageBitmap() to flags.second.asImageBitmap() }
    val density = LocalDensity.current.density
    val animals = remember(wild, palette.isDark) { wild.map { it.picture(palette.isDark, density).asImageBitmap() } }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(palette.mapBackground)
            val lats = routes.flatMap { it.lat.asList() } + markers.map { it.lat }
            val lons = routes.flatMap { it.lon.asList() } + markers.map { it.lon }
            if (lats.isEmpty()) return@Canvas
            val lat0 = (lats.min() + lats.max()) / 2
            val lon0 = (lons.min() + lons.max()) / 2
            val spanX = max(1.0, Geo.x(lons.max(), lon0, lat0) - Geo.x(lons.min(), lon0, lat0))
            val spanY = max(1.0, Geo.y(lats.max(), lat0) - Geo.y(lats.min(), lat0))
            val pad = 44.dp.toPx()
            val top = pad + FLAG_ROOM.toPx() + cover.toPx() / 2
            val bottom = pad + BOTTOM_ROOM.toPx() + cover.toPx() / 2
            val scale = min((size.width - 2 * pad) / spanX, (size.height - bottom - top) / spanY).toFloat()
            val midY = top + (size.height - bottom - top) / 2
            fun at(lat: Double, lon: Double) = Offset(
                size.width / 2 + (Geo.x(lon, lon0, lat0) * scale).toFloat(),
                midY - (Geo.y(lat, lat0) * scale).toFloat(),
            )
            for (r in routes) {
                for (i in 1 until r.size) {
                    drawLine(palette.routeCasing, at(r.lat[i - 1], r.lon[i - 1]), at(r.lat[i], r.lon[i]), 7.5.dp.toPx(), StrokeCap.Round)
                }
                for (i in 1 until r.size) {
                    val color: Color = if (byFuel && r.fuel != null) r.color(palette, i, bySpeed, true)
                    else if (bySpeed) palette.speedColor((r.v[i - 1] + r.v[i]) / 2) else palette.accent
                    drawLine(color, at(r.lat[i - 1], r.lon[i - 1]), at(r.lat[i], r.lon[i]), 4.5.dp.toPx(), StrokeCap.Round)
                }
            }
            // Not recorded: a dashed straight line, never mistaken for the route itself.
            val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
            for (r in dashed) {
                for (i in 1 until r.size) {
                    drawLine(palette.accent.copy(alpha = 0.7f), at(r.lat[i - 1], r.lon[i - 1]), at(r.lat[i], r.lon[i]), 3.dp.toPx(), StrokeCap.Butt, dash)
                }
            }
            wild.forEachIndexed { i, m -> at(m.lat, m.lon).let { drawImage(animals[i], Offset(it.x - if (m.beside) animals[i].width + 10.dp.toPx() else animals[i].width / 2f, it.y - animals[i].height / 2)) } }
            val round = roundTrip(routes, markers)
            for (m in markers) {
                val p = at(m.lat, m.lon)
                when (m.kind) {
                    0 -> if (round) scale(-1f, 1f, p) { drawFlag(flagImages.first, p) } else drawFlag(flagImages.first, p)
                    1 -> drawFlag(flagImages.second, p)
                    2 -> { drawCircle(palette.accent, 4.5.dp.toPx(), p); drawCircle(palette.routeCasing, 3.dp.toPx(), p) }
                    4 -> { drawCircle(palette.accent, 6.5.dp.toPx(), p); drawCircle(palette.routeCasing, 4.5.dp.toPx(), p) }
                    else -> { drawCircle(palette.routeCasing, 8.5.dp.toPx(), p); drawCircle(palette.accent, 6.dp.toPx(), p) }
                }
            }
        }
    }
}

/** The start and finish flag images for the current theme. */
@Composable
internal fun rememberFlags(palette: Palette): Pair<Bitmap, Bitmap> {
    val context = LocalContext.current
    return remember(palette.isDark) {
        val ink = if (palette.isDark) 0xFFECE9E6.toInt() else 0xFF1C1B1A.toInt()
        Flags.bitmap(context, false, palette.accent.toArgb(), palette.routeCasing.toArgb(), ink) to
            Flags.bitmap(context, true, palette.accent.toArgb(), palette.routeCasing.toArgb(), ink)
    }
}

/** Whether the drive ends where it began, as the map shows it: the two flags then lean apart, or one would hide the other. */
internal fun roundTrip(routes: List<MapRoute>, markers: List<MapMarker>): Boolean {
    val a = markers.firstOrNull { it.kind == 0 } ?: return false
    val b = markers.firstOrNull { it.kind == 1 } ?: return false
    val lit = routes.filter { it.size > 0 }
    if (lit.isEmpty()) return false
    val across = Geo.distance(lit.minOf { it.lat.min() }, lit.minOf { it.lon.min() }, lit.maxOf { it.lat.max() }, lit.maxOf { it.lon.max() })
    return Geo.distance(a.lat, a.lon, b.lat, b.lon) < across * 0.07
}

internal fun addFlags(style: Style, flags: Pair<Bitmap, Bitmap>) {
    if (style.getImage(Flags.START) == null) style.addImage(Flags.START, flags.first)
    if (style.getImage(Flags.START_LEFT) == null) {
        val b = flags.first
        style.addImage(Flags.START_LEFT, Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { setScale(-1f, 1f) }, true))
    }
    if (style.getImage(Flags.END) == null) style.addImage(Flags.END, flags.second)
}

/** A flag standing on each point of [source] whose "kind" is [kind]. */
internal fun flagLayer(style: Style, id: String, source: String, kind: Int, image: String, left: Boolean = false) {
    style.removeLayer(id)
    style.addLayer(
        SymbolLayer(id, source).withFilter(Expression.eq(Expression.get("kind"), Expression.literal(kind))).withProperties(
            PropertyFactory.iconImage(image), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconAnchor(if (left) Property.ICON_ANCHOR_BOTTOM_RIGHT else Property.ICON_ANCHOR_BOTTOM_LEFT),
            PropertyFactory.iconOffset(arrayOf(if (left) Flags.BASE_DP else -Flags.BASE_DP, Flags.BASE_DP)),
        ),
    )
}

/** Draws a flag image so its pole stands on [at]. */
internal fun DrawScope.drawFlag(image: ImageBitmap, at: Offset) {
    val base = Flags.BASE_DP * density
    drawImage(image, topLeft = Offset(at.x - base, at.y - (image.height - base)))
}

/** A map position, or null for one the map refuses (latitude over 90°, not a number): skipped, not a crash. */
internal fun latLngOrNull(lat: Double, lon: Double): LatLng? = if (Geo.valid(lat, lon)) LatLng(lat, lon) else null

/** The light the map takes: that of the chosen day or night, and none for the whole trip (0), which follows the theme. */
internal fun lightOf(scene: DriveLight.Scene?, part: Int): DriveLight.Scene? = scene?.takeIf { part > 0 }
