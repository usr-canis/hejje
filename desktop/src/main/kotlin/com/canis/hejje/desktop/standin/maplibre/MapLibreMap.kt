package org.maplibre.android.maps

import android.content.Context
import android.content.res.Resources
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.canis.hejje.ui.components.HejjeIcons
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextAlign
import com.canis.hejje.desktop.LocalKeys
import com.canis.hejje.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.nativeffi.CameraOptions
import org.maplibre.nativeffi.FrameDemand
import org.maplibre.nativeffi.FrameDemandFlag
import org.maplibre.nativeffi.JsonDocument
import org.maplibre.nativeffi.LogicalExtent
import org.maplibre.nativeffi.LogicalSize
import org.maplibre.nativeffi.MapCreateOptions
import org.maplibre.nativeffi.MapHandle
import org.maplibre.nativeffi.OffscreenTarget
import org.maplibre.nativeffi.RenderAttachOptions
import org.maplibre.nativeffi.RenderDriverKind
import org.maplibre.nativeffi.RenderResult
import org.maplibre.nativeffi.RenderTarget
import org.maplibre.nativeffi.RenderedFeatureQueryOptions
import org.maplibre.nativeffi.RenderedQueryGeometry
import org.maplibre.nativeffi.ScreenBox
import org.maplibre.nativeffi.ScreenPoint
import org.maplibre.nativeffi.Wake
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/** The world as a square of side 1. */
private fun wx(lon: Double) = (lon + 180) / 360
private fun wy(lat: Double): Double = Math.toRadians(lat.coerceIn(-85.05, 85.05)).let { (1 - ln(tan(it) + 1 / cos(it)) / PI) / 2 }
private fun lonOf(x: Double) = x * 360 - 180
private fun latOf(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y))))
/** How wide the world is at [zoom], in dp. */
private fun world(zoom: Double) = 512 * 2.0.pow(zoom)

class MapLibreMapOptions private constructor() {
    internal var credit = intArrayOf(0, 0, 0, 0)
    internal var tint = 0xFF68625D.toInt()
    internal var background = 0
    fun logoEnabled(on: Boolean) = this
    fun compassEnabled(on: Boolean) = this
    fun attributionGravity(g: Int) = this
    fun attributionMargins(m: IntArray) = apply { credit = m }
    fun attributionTintColor(c: Int) = apply { tint = c }
    fun foregroundLoadColor(c: Int) = apply { background = c }
    fun textureMode(on: Boolean) = this
    companion object { fun createFromAttributes(context: Context) = MapLibreMapOptions() }
}

class UiSettings internal constructor(o: MapLibreMapOptions) {
    var isRotateGesturesEnabled = false
    var isTiltGesturesEnabled = false
    internal var gestures = true
    fun setAllGesturesEnabled(on: Boolean) { gestures = on }
    internal var tint by mutableStateOf(o.tint)
    internal var credit by mutableStateOf(o.credit.toList())
    fun setAttributionTintColor(c: Int) { tint = c }
    fun setAttributionMargins(left: Int, top: Int, right: Int, bottom: Int) { credit = listOf(left, top, right, bottom) }
}

class Feature internal constructor(private val properties: Map<String, String>) { fun getStringProperty(name: String): String? = properties[name] }

class Projection internal constructor(private val map: MapLibreMap) {
    private fun scale() = world(map.camera.zoom) * map.density
    fun toScreenLocation(p: LatLng): PointF = map.camera.target!!.let { c ->
        PointF(((wx(p.longitude) - wx(c.longitude)) * scale() + map.width / 2.0).toFloat(), ((wy(p.latitude) - wy(c.latitude)) * scale() + map.height / 2.0).toFloat())
    }
    fun fromScreenLocation(p: PointF): LatLng = map.camera.target!!.let { c -> LatLng(latOf(wy(c.latitude) + (p.y - map.height / 2.0) / scale()), lonOf(wx(c.longitude) + (p.x - map.width / 2.0) / scale())) }
    fun getMetersPerPixelAtLatitude(lat: Double) = 40_075_016.7 * cos(Math.toRadians(lat)) / scale()
}

/** Where the map is, is decided here; the engine is told and draws it. */
class MapLibreMap internal constructor(private val view: MapView, options: MapLibreMapOptions) {
    fun interface OnCameraMoveStartedListener { fun onCameraMoveStarted(reason: Int); companion object { const val REASON_API_GESTURE = 1 } }
    fun interface OnCameraMoveListener { fun onCameraMove() }
    fun interface OnCameraIdleListener { fun onCameraIdle() }
    fun interface OnMapClickListener { fun onMapClick(at: LatLng): Boolean }

    internal val background = options.background
    internal var width = 0
    internal var height = 0
    internal var density = 1f
    internal var camera by mutableStateOf(CameraPosition(LatLng(0.0, 0.0), 0.0))
        private set
    internal var style by mutableStateOf<Style?>(null)
    val cameraPosition get() = camera
    val uiSettings = UiSettings(options)
    val projection = Projection(this)
    private var least = 0.0
    private var most = 25.5
    private var area: LatLngBounds? = null
    private var moving: Job? = null

    private val started = ArrayList<OnCameraMoveStartedListener>()
    private val moves = ArrayList<OnCameraMoveListener>()
    private val idles = ArrayList<OnCameraIdleListener>()
    private val clicks = ArrayList<OnMapClickListener>()
    fun addOnCameraMoveStartedListener(l: OnCameraMoveStartedListener) { started += l }
    fun addOnCameraMoveListener(l: OnCameraMoveListener) { moves += l }
    fun removeOnCameraMoveListener(l: OnCameraMoveListener) { moves -= l }
    fun addOnCameraIdleListener(l: OnCameraIdleListener) { idles += l }
    fun removeOnCameraIdleListener(l: OnCameraIdleListener) { idles -= l }
    fun addOnMapClickListener(l: OnMapClickListener) { clicks += l }
    internal fun click(x: Float, y: Float) { val at = projection.fromScreenLocation(PointF(x, y)); clicks.toList().any { it.onMapClick(at) } }
    internal fun gesture() { moving?.cancel(); started.toList().forEach { it.onCameraMoveStarted(OnCameraMoveStartedListener.REASON_API_GESTURE) } }
    internal fun idle() = idles.toList().forEach { it.onCameraIdle() }

    fun setMinZoomPreference(z: Double) { least = z; if (camera.zoom < z) { moving?.cancel(); move(camera); idle() } }
    fun setMaxZoomPreference(z: Double) { most = z }
    fun setLatLngBoundsForCameraTarget(b: LatLngBounds?) { area = b }

    internal fun move(to: CameraPosition) {
        val t = to.target ?: camera.target!!
        val b = area
        val at = if (b == null) t else LatLng(t.latitude.coerceIn(b.latitudeSouth, b.latitudeNorth), t.longitude.coerceIn(b.longitudeWest, b.longitudeEast))
        val new = CameraPosition(at, to.zoom.coerceIn(least, maxOf(least, most)))
        if (new == camera) return
        camera = new
        view.tell()
        moves.toList().forEach { it.onCameraMove() }
    }
    internal fun zoomBy(d: Double, x: Float = width / 2f, y: Float = height / 2f) {
        val before = projection.fromScreenLocation(PointF(x, y))
        move(camera.copy(zoom = camera.zoom + d))
        // What is under the pointer stays there.
        val now = projection.toScreenLocation(before)
        move(camera.copy(target = projection.fromScreenLocation(PointF(width / 2f + now.x - x, height / 2f + now.y - y))))
    }

    fun moveCamera(u: CameraUpdate) { moving?.cancel(); u.of(this)?.let { move(it); idle() } }
    fun easeCamera(u: CameraUpdate, ms: Int) = go(u, ms, false)
    fun animateCamera(u: CameraUpdate, ms: Int = 300) = go(u, ms, true)

    private fun go(u: CameraUpdate, ms: Int, fly: Boolean) {
        val to = u.of(this) ?: return
        val scope = view.scope ?: return moveCamera { to }
        moving?.cancel()
        moving = scope.launch {
            val path = path(camera, to, fly)
            val from = withFrameNanos { it }
            while (true) {
                val k = withFrameNanos { ((it - from) / 1e6 / ms).coerceIn(0.0, 1.0) }
                move(path(FastOutSlowInEasing.transform(k.toFloat()).toDouble()))
                if (k >= 1) break
            }
            idle()
        }
    }

    /** From one view to another; flying, it first draws back so that both are seen on the way (van Wijk and Nuij). */
    private fun path(a: CameraPosition, b: CameraPosition, fly: Boolean): (Double) -> CameraPosition {
        val (x0, y0) = a.target!!.let { wx(it.longitude) to wy(it.latitude) }
        val (x1, y1) = (b.target ?: a.target).let { wx(it.longitude) to wy(it.latitude) }
        val far = hypot(x1 - x0, y1 - y0)
        fun at(k: Double, zoom: Double) = CameraPosition(LatLng(latOf(y0 + (y1 - y0) * k), lonOf(x0 + (x1 - x0) * k)), zoom)
        val seen = min(width, height).coerceAtLeast(1) / density.toDouble()
        val w0 = seen / world(a.zoom); val w1 = seen / world(b.zoom)
        val end = CameraPosition(b.target ?: a.target, b.zoom)
        if (!fly || far < w0 * 0.05) return { k ->
            // As much of the way as the picture has grown, so the place comes straight closer.
            val w = w0 * (w1 / w0).pow(k)
            if (k >= 1) end else at(if (kotlin.math.abs(w1 - w0) < w0 * 1e-3) k else (w - w0) / (w1 - w0), a.zoom + (b.zoom - a.zoom) * k)
        }
        val rho = 1.42; val r2 = rho * rho
        fun r(w: Double, sign: Int): Double { val q = (w1 * w1 - w0 * w0 + sign * r2 * r2 * far * far) / (2 * w * r2 * far); return ln(sqrt(q * q + 1) - q) }
        val r0 = r(w0, 1); val r1 = r(w1, -1)
        val length = (r1 - r0) / rho
        return { k ->
            val s = k * length
            val w = w0 * cosh(r0) / cosh(r0 + rho * s)
            val u = w0 * (cosh(r0) * tanh(r0 + rho * s) - sinh(r0)) / r2
            if (k >= 1) end else at((u / far).coerceIn(0.0, 1.0), log2(seen / w / 512))
        }
    }

    fun getCameraForLatLngBounds(box: LatLngBounds, padding: IntArray = intArrayOf(0, 0, 0, 0)): CameraPosition? {
        if (width == 0 || height == 0) return null
        val (left, top, right, bottom) = padding
        val x0 = wx(box.longitudeWest); val x1 = wx(box.longitudeEast); val y0 = wy(box.latitudeNorth); val y1 = wy(box.latitudeSouth)
        val scale = min((width - left - right).coerceAtLeast(32) / (x1 - x0).coerceAtLeast(1e-9), (height - top - bottom).coerceAtLeast(32) / (y1 - y0).coerceAtLeast(1e-9))
        val zoom = log2(scale / density / 512).coerceIn(least, maxOf(least, most))
        val s = world(zoom) * density
        return CameraPosition(LatLng(latOf((y0 + y1) / 2 + (bottom - top) / 2.0 / s), lonOf((x0 + x1) / 2 + (right - left) / 2.0 / s)), zoom)
    }

    fun queryRenderedFeatures(box: RectF, vararg layers: String): List<Feature> {
        val there = layers.filter { style?.getLayer(it) != null }
        val handle = view.handle ?: return emptyList()
        if (there.isEmpty()) return emptyList()
        fun p(x: Float, y: Float) = ScreenPoint(x / density.toDouble(), y / density.toDouble())
        // One look at what is drawn already: a few thousandths of a second.
        val found = runBlocking { withTimeoutOrNull(300) { handle.queryRenderedFeatures(RenderedQueryGeometry.Box(ScreenBox(p(box.left, box.top), p(box.right, box.bottom))), RenderedFeatureQueryOptions(there)).await() } }.orEmpty()
        return found.map { f -> Feature(Json.parseToJsonElement(f.feature).jsonObject["properties"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }) }
    }

    fun setStyle(b: Style.Builder, done: (Style) -> Unit) = view.load(b.json, done)
}

class MapView(context: Context, options: MapLibreMapOptions) : View() {
    private val map = MapLibreMap(this, options)
    private val life = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    internal var scope: CoroutineScope? = null
    internal var handle: MapHandle? = null
        private set
    private var gone = false
    /** The newest picture, and where the map was when it was drawn. */
    private class Shot(val image: Image, val lat: Double, val lon: Double, val zoom: Double)
    private var shot by mutableStateOf<Shot?>(null)
    /** When it came. */
    internal var drawnAt = 0L
        private set
    internal fun shown(): android.graphics.Bitmap? = shot?.takeIf { kotlin.math.abs(it.zoom - map.camera.zoom) < 1e-6 && kotlin.math.abs(it.lat - map.camera.target!!.latitude) < 1e-6 }?.let { android.graphics.Bitmap(org.jetbrains.skia.Bitmap.makeFromImage(it.image)) }
    private var broken by mutableStateOf(false)
    private var load: Job? = null

    // Fails here, where the page can still draw the drive plainly.
    init { MapLibre.gpu }

    fun onCreate(state: Nothing?) {}
    fun onStart() {}
    fun onResume() {}
    fun onPause() {}
    fun onStop() {}
    fun getMapAsync(ready: (MapLibreMap) -> Unit) = ready(map)

    internal fun tell() {
        val c = map.camera
        handle?.updateCamera(org.maplibre.nativeffi.CameraUpdate(camera = CameraOptions(center = c.target!!.let { org.maplibre.nativeffi.LatLng(it.latitude, it.longitude) }, zoom = c.zoom)))
    }

    internal fun load(json: String, done: (Style) -> Unit) {
        map.style?.over = true
        map.style = null
        load?.cancel()
        load = life.launch {
            while (handle == null) delay(10)
            handle!!.setStyle(JsonDocument.Text(json)).await()
            val s = withContext(Dispatchers.Default) { Style(handle!!, json) }
            map.style = s
            done(s)
        }
    }

    private fun size(width: Int, height: Int, density: Float) {
        if (width == 0 || height == 0 || gone) return
        map.width = width; map.height = height; map.density = density
        val w = (width / density).toInt().coerceAtLeast(1).toUInt()
        val h = (height / density).toInt().coerceAtLeast(1).toUInt()
        val extent = LogicalExtent(w, h, density.toDouble())
        handle?.let { it.resize(extent); return }
        val m = MapLibre.runtime.createMap(MapCreateOptions(extent))
        val ready = Channel<Unit>(Channel.CONFLATED)
        val attached = m.attachTarget(RenderTarget.Offscreen(OffscreenTarget(LogicalSize(w, h))), MapLibre.gpu, RenderAttachOptions(RenderDriverKind.CORE_WORKER, frameWake = Wake { ready.trySend(Unit) }))
        handle = m
        tell()
        life.launch(Dispatchers.Default) {
            try {
                attached.await()
                // One frame at a time, each asked for when the last has been taken; without news the engine rests.
                while (true) {
                    m.demandFrame(FrameDemand(FrameDemandFlag.WAIT_FOR_UPDATE))
                    ready.receive()
                    val frame = m.drainFrameResults().lastOrNull { it.disposition == RenderResult.RENDERED } ?: continue
                    val read = m.readTexture().await()
                    val c = frame.view.camera
                    val image = Image.makeRaster(ImageInfo(read.info.width.toInt(), read.info.height.toInt(), ColorType.RGBA_8888, ColorAlphaType.PREMUL), read.data, read.info.stride.toInt())
                    withContext(Dispatchers.Main) { shot = Shot(image, c.center.latitude, c.center.longitude, c.zoom); drawnAt = System.nanoTime() }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                System.err.println("The map stopped: ${e.message}")
                withContext(Dispatchers.Main) { broken = true }
            }
        }
    }

    fun onDestroy() {
        gone = true
        map.style?.over = true
        life.cancel()
        handle?.dispose()
        handle = null
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    internal fun Content(modifier: Modifier) {
        val density = LocalDensity.current.density
        val keys = LocalKeys.current
        val still = LocalReduceMotion.current
        scope = rememberCoroutineScope()
        var size by remember { mutableStateOf(IntSize.Zero) }
        DisposableEffect(keys) {
            val mine: (Double) -> Unit = { d -> if (map.uiSettings.gestures) { map.gesture(); if (still) { map.zoomBy(d); map.idle() } else map.easeCamera({ m -> CameraPosition(m.camera.target, m.camera.zoom + d) }, 200) } }
            keys.zoom = mine
            onDispose { if (keys.zoom === mine) keys.zoom = {} }
        }
        // A wheel has no moment of letting go.
        var wheel by remember { mutableStateOf(0) }
        LaunchedEffect(wheel) { if (wheel > 0) { delay(150); map.idle() } }
        Box(modifier.clipToBounds().onSizeChanged { size = it; size(it.width, it.height, density) }) {
            Canvas(
                Modifier.fillMaxSize().background(Color(map.background))
                    .onPointerEvent(PointerEventType.Scroll) { e ->
                        if (!map.uiSettings.gestures) return@onPointerEvent
                        val c = e.changes.first()
                        map.gesture(); map.zoomBy(-c.scrollDelta.y * 0.25, c.position.x, c.position.y); wheel++; c.consume()
                    }
                    .pointerInput(Unit) { gestures() },
            ) {
                val s = shot ?: return@Canvas
                val c = map.camera
                // Between two pictures the last one is moved along, so the map never lags behind the hand.
                val k = 2.0.pow(c.zoom - s.zoom)
                val scale = world(c.zoom) * density
                val x = this.size.width / 2 + (wx(s.lon) - wx(c.target!!.longitude)) * scale
                val y = this.size.height / 2 + (wy(s.lat) - wy(c.target.latitude)) * scale
                val w = s.image.width * k; val h = s.image.height * k
                val exact = kotlin.math.abs(k - 1) < 1e-6
                fun at(v: Double) = (if (exact) Math.round(v).toDouble() else v).toFloat()
                val left = at(x - w / 2); val top = at(y - h / 2)
                drawIntoCanvas { it.nativeCanvas.drawImageRect(s.image, Rect(0f, 0f, s.image.width.toFloat(), s.image.height.toFloat()), Rect.makeXYWH(left, top, w.toFloat(), h.toFloat()), if (exact) SamplingMode.DEFAULT else SamplingMode.LINEAR, null, true) }
            }
            val credit = map.style?.credit
            val m = map.uiSettings.credit
            if (!credit.isNullOrEmpty()) with(LocalDensity.current) {
                val at = Modifier.align(Alignment.BottomEnd).padding(end = m[2].toDp(), bottom = m[3].toDp())
                var told by remember { mutableStateOf(false) }
                // On a small map it is behind a sign, as on the phone; the left is for what the route's colours say.
                if (size.width.toDp() >= 700.dp) Text(credit, at.width(size.width.toDp() * 0.58f - 48.dp), Color(map.uiSettings.tint), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
                else Box(at.clickable { told = !told }, Alignment.BottomEnd) {
                    if (told) Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerLow) { Text(credit, Modifier.widthIn(max = 240.dp).padding(8.dp), style = MaterialTheme.typography.labelSmall) }
                    else Icon(HejjeIcons.Info, "Map credit", Modifier.padding(4.dp).size(20.dp), Color(map.uiSettings.tint))
                }
            }
            if (broken) Text("The map cannot be drawn here", Modifier.align(Alignment.Center), Color(map.uiSettings.tint), style = MaterialTheme.typography.bodyMedium)
        }
    }

    private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.gestures() {
        var before: Job? = null
        awaitEachGesture {
            val down = awaitFirstDown()
            fun touch(action: Int, at: Offset) = touched?.invoke(this@MapView, MotionEvent(action, at.x, at.y)) == true
            val held = touch(MotionEvent.ACTION_DOWN, down.position)
            var dragged = false
            var last = down
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) { last = c; break }
                if (held) { touch(MotionEvent.ACTION_MOVE, c.position); c.consume(); continue }
                if (!map.uiSettings.gestures) continue
                if (!dragged && (c.position - down.position).getDistance() > viewConfiguration.touchSlop / 3) { dragged = true; map.gesture() }
                if (dragged) {
                    val d = c.positionChange()
                    map.move(map.camera.copy(target = map.projection.fromScreenLocation(PointF(map.width / 2f - d.x, map.height / 2f - d.y))))
                    c.consume()
                }
            }
            if (held) { touch(MotionEvent.ACTION_UP, last.position); return@awaitEachGesture }
            if (dragged) { map.idle(); return@awaitEachGesture }
            // Twice: closer. Once: a click, known when no second one follows.
            val at = down.position
            if (before?.isActive == true) {
                before?.cancel(); before = null
                if (map.uiSettings.gestures) { map.gesture(); map.zoomBy(1.0, at.x, at.y); map.idle() }
            } else before = scope?.launch { delay(220); map.click(at.x, at.y) }
        }
    }
}
