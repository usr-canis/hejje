package com.canis.hejje.ui.live

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Geo
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.recording.LiveState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.LinkRow
import com.canis.hejje.ui.detail.TimeSection
import com.canis.hejje.ui.detail.TripElevation
import com.canis.hejje.ui.detail.TripSpeed
import com.canis.hejje.ui.detail.TripTimeline
import com.canis.hejje.ui.detail.timelineLookups
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEngine
import com.canis.hejje.ui.map.MapFrame
import com.canis.hejje.ui.map.MapStyle
import com.canis.hejje.ui.map.OverlayButton
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.EngineLine
import com.canis.hejje.ui.trips.ShownSpeed
import com.canis.hejje.ui.trips.elapsed
import com.canis.hejje.ui.trips.engineAlert
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView

/** The three ways to look at the live map; one button goes round them. */
internal enum class LiveView(val northUp: Boolean, /** Null: whatever it was. */ val tilt: Float?) {
    TILTED(false, 50f), FLAT(false, 0f), NORTH(true, null);

    fun next() = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(northUp: Boolean, tilt: Float) = if (northUp) NORTH else if (tilt < 10f) FLAT else TILTED
    }
}

/**
 * The drive being recorded, live: a sheet over its map, like a trip's page. Down, it leaves the speed,
 * the road and the area; in the middle also the drive's figures and Stop; up, the drive so far.
 * The screen stays on while it is open.
 */
@Composable
internal fun LiveScreen(onBack: () -> Unit, onStyle: () -> Unit) {
    val vm = hejjeViewModel { LiveViewModel(it) }
    val container = LocalContainer.current
    val now by vm.live.collectAsStateWithLifecycle()
    // Kept while the page slides away after the drive ended.
    val kept = remember { arrayOfNulls<LiveState>(1) }
    now?.let { kept[0] = it }
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(now == null) { if (now == null) back() }
    val live = kept[0] ?: return
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obd by container.obd.live.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val owner = LocalLifecycleOwner.current
    val sheet = rememberPullSheet()
    val read = sheet.rest != PullSheet.Stop.DOWN
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.follow() } }
    LaunchedEffect(owner, read) { if (read) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.tell() } }

    val centre = remember { MapCentre() }
    val place = remember { LivePlaceNames() }
    val reserve by vm.reserve.collectAsStateWithLifecycle()
    val soFar by vm.soFar.collectAsStateWithLifecycle()
    var look by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    var selected by remember { mutableIntStateOf(-1) }
    val stopped = stringResource(R.string.drive_stopped)
    val goOn = stringResource(R.string.drive_continue)

    SheetPage(
        sheet, rememberLazyListState(), onBack, centre,
        map = { frame -> LiveMapView(vm, Modifier.fillMaxSize(), frame, sheet, centre, place, look) },
        end = {
            // One button for the view, showing what a tap gives.
            val next = LiveView.of(settings.liveNorthUp, settings.liveTilt).next()
            OverlayButton(
                when (next) { LiveView.TILTED -> HejjeIcons.ViewTilted; LiveView.FLAT -> HejjeIcons.ViewFlat; LiveView.NORTH -> HejjeIcons.ViewNorth },
                stringResource(when (next) { LiveView.TILTED -> R.string.live_view_tilted; LiveView.FLAT -> R.string.live_view_flat; LiveView.NORTH -> R.string.live_view_north }),
            ) {
                haptics.tick()
                vm.update { it.copy(liveNorthUp = next.northUp, liveTilt = next.tilt ?: it.liveTilt) }
            }
        },
        head = {
            val area = reserve?.let { stringResource(R.string.live_reserve, it) } ?: place.area
            LiveHead(live, obd, place.road, area, f)
        },
        more = R.string.live_more,
        backLeaves = true,
    ) {
        item(key = "figures") {
            val time = rememberNow()
            engineAlert(obd)?.takeIf { obd.status == ObdStatus.LIVE }?.let { EngineLine(it, obd) }
            StatRow {
                StatTile(stringResource(R.string.stat_distance), f.distance(live.distanceM), Modifier.weight(1f))
                StatTile(stringResource(R.string.live_time), elapsed(time - live.startedAt), Modifier.weight(1f))
                val alt = live.last?.alt?.takeIf { !it.isNaN() && live.hasFix }
                StatTile(stringResource(R.string.detail_elevation), alt?.let { f.height(it) } ?: "–", Modifier.weight(1f))
            }
            Button(
                onClick = {
                    haptics.confirm()
                    vm.stopRecording()
                    // Stopping is one tap, so for a moment one tap also takes it back.
                    undo.offer(stopped, goOn) { vm.continueRecording() }
                },
                Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface),
            ) {
                Icon(HejjeIcons.Stop, null, Modifier.padding(end = 8.dp).size(16.dp))
                Text(stringResource(R.string.stop_drive))
            }
        }
        val told = soFar?.takeIf { it.drive == live.startedAt }
        if (told == null) {
            if (System.currentTimeMillis() - live.startedAt < 90_000) item(key = "soon") {
                Text(
                    stringResource(R.string.live_soon), Modifier.padding(top = 28.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item(key = "timeline") {
                TimeSection(told.stats, f) {
                    val names by vm.names.names.collectAsStateWithLifecycle()
                    // Where the vehicle is now is never looked up: it is gone again in a moment.
                    val lookups = timelineLookups(told.timeline, null, "")
                    LaunchedEffect(lookups) { vm.names.lookUp(lookups) }
                    TripTimeline(told.timeline, names, null, place.road, f, ongoing = true) { points, _, _ -> haptics.tick(); look = points.toList() }
                }
            }
            item(key = "speed") { TripSpeed(told.stats, told.chart, selected, { selected = it }, f, null, R.string.live_chart_hint) }
            item(key = "elevation") { TripElevation(told.stats, told.chart, selected, { selected = it }, told.baro, f) }
        }
        item(key = "style") {
            LinkRow(stringResource(R.string.live_style), stringResource(MapSkin.of(settings.mapSkin).label), Modifier.padding(top = 28.dp)) { haptics.tick(); onStyle() }
        }
    }
}

/** The road and area the vehicle is on, as the map says. */
@Stable
internal class LivePlaceNames {
    var road by mutableStateOf<String?>(null)
    var area by mutableStateOf<String?>(null)
}

/** Ticks every second while shown. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    return now
}

/** Always in view, also with the sheet down: the speed, and beside it the road and the area. */
@Composable
private fun LiveHead(live: LiveState, obd: com.canis.hejje.obd.ObdLive, road: String?, area: String?, f: Formatter) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val s = ShownSpeed.of(live, obd, rememberNow())
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 72.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val said = s.said(f)
        Row(Modifier.width(132.dp).clearAndSetSemantics { contentDescription = said }) {
            Text(
                s.speed?.let { f.speedValue(it) } ?: "–", Modifier.alignByBaseline(), maxLines = 1,
                style = TextStyle(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum", letterSpacing = (-0.5).sp),
                color = if (s.unsure || s.speed == null) muted else MaterialTheme.colorScheme.onSurface,
            )
            Text(f.speedUnit, Modifier.alignByBaseline().padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
        }
        Box(Modifier.padding(vertical = 8.dp).width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
        val status = stringResource(if (live.hasFix) R.string.live_recording else R.string.notif_waiting_gps)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(
                road ?: area ?: status, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (road != null && area != null) 1 else 3, overflow = TextOverflow.Ellipsis,
            )
            if (road != null && area != null) Text(area, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The recording card's picture of the drive so far: the whole route, and where the vehicle is on it. */
@Composable
internal fun LivePreview(modifier: Modifier = Modifier) {
    val vm = hejjeViewModel { LiveViewModel(it) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.follow() } }
    LiveMapView(vm, modifier)
}

/**
 * The map, under the page's [sheet], or without one as a small picture of the whole drive. Where the map
 * engine is missing, the line and the arrow alone.
 */
@Composable
private fun LiveMapView(
    vm: LiveViewModel, modifier: Modifier, frame: MapFrame = MapFrame(false, 0.dp, 0.dp), sheet: PullSheet? = null,
    centre: MapCentre = remember { MapCentre() }, place: LivePlaceNames = remember { LivePlaceNames() }, look: List<Pair<Double, Double>>? = null,
) {
    val overview = sheet == null
    val context = LocalContext.current
    val container = LocalContainer.current
    val density = LocalDensity.current
    val dark = LocalPalette.current.isDark
    val settings by vm.settings.collectAsStateWithLifecycle()
    val line by vm.line.collectAsStateWithLifecycle()
    val fix by vm.fix.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val skin = MapSkin.of(settings.mapSkin)
    val colors = skin.colors(dark)
    val described = stringResource(R.string.live_map_description)
    BoxWithConstraints(modifier.semantics { contentDescription = described }) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // The map slides half as far as the sheet: what of it is free moves with it.
        fun free(top: Float?): Rect {
            if (top == null) return Rect(0, 0, width, height)
            val off = (height - top) / 2
            return with(density) { Rect(0, (off + frame.top.toPx()).roundToInt(), width, (off + top - 12.dp.toPx()).roundToInt()) }
        }
        val mapView = remember {
            try {
                MapEngine.init(context, container)
                MapView(
                    context,
                    MapLibreMapOptions.createFromAttributes(context).logoEnabled(false).compassEnabled(false).textureMode(true)
                        .attributionGravity(android.view.Gravity.BOTTOM or android.view.Gravity.END).attributionMargins(MapStyle.creditMargins(context, frame))
                        .foregroundLoadColor(colors.background.toColorInt())
                        // Where the vehicle was last parked, until the first position.
                        .apply { val la = settings.parkedLat; val lo = settings.parkedLon; if (la != null && lo != null) camera(CameraPosition.Builder().target(LatLng(la, lo)).zoom(15.0).build()) },
                )
            } catch (_: Throwable) {
                null
            }
        }
        if (mapView == null) {
            LiveCanvas(line, fix, colors, settings.liveNorthUp || overview, free(sheet?.top), overview, Modifier.fillMaxSize())
            return@BoxWithConstraints
        }
        val puck = remember { PuckView(context) }
        val map = remember { LiveMap(mapView, puck, density.density, overview) }
        val names by rememberUpdatedState(place)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(mapView, lifecycle) {
            var started = false
            var resumed = false
            mapView.onCreate(null)
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> { mapView.onStart(); started = true; map.start() }
                    Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                    Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                    Lifecycle.Event.ON_STOP -> { map.stop(); mapView.onStop(); started = false }
                    else -> Unit
                }
            }
            map.zoom = settings.liveZoom.toDouble()
            map.onBrowsing = { centre.moved = it }
            map.onChanged = { names.road = map.road; names.area = map.area }
            map.onView = { zoom, tilt -> vm.update { it.copy(liveZoom = zoom.toFloat(), liveTilt = tilt.toFloat()) } }
            lifecycle.addObserver(observer)
            mapView.getMapAsync(map::attach)
            onDispose {
                lifecycle.removeObserver(observer)
                map.detach()
                if (resumed) mapView.onPause()
                if (started) mapView.onStop()
                mapView.onDestroy()
            }
        }
        LaunchedEffect(map, width, height, frame.top) { snapshotFlow { sheet?.top }.collect { map.visible = free(it) } }
        LaunchedEffect(map, skin, dark, settings.live3d) {
            puck.colors = colors
            map.setStyle("${skin.key}:$dark:${settings.live3d}", LiveMapStyle.json(colors, settings.live3d && !overview))
        }
        if (!overview) LaunchedEffect(map, frame) {
            mapView.getMapAsync { m ->
                val (l, t, r, b) = MapStyle.creditMargins(context, frame)
                m.uiSettings.setAttributionMargins(l, t, r, b)
                m.uiSettings.setAttributionTintColor(colors.labelMinor.toColorInt())
            }
        }
        LaunchedEffect(map, settings.liveNorthUp, settings.liveTilt) { map.tilt = settings.liveTilt.toDouble(); map.northUp = settings.liveNorthUp }
        LaunchedEffect(map, places) { map.setPlaces(places) }
        LaunchedEffect(map, line) { map.setRoute(line) }
        LaunchedEffect(map, fix) { fix?.let(map::setFix) }
        LaunchedEffect(map, centre.asked) { if (centre.asked > 0) map.recenter() }
        LaunchedEffect(map, look) { look?.let(map::look) }
        // The speed comes more often than the position.
        LaunchedEffect(map) {
            vm.live.collect { l ->
                val time = System.currentTimeMillis()
                l?.let { LiveViewModel.liveSpeed(it, time) }?.let(map::setSpeed)
                puck.fresh = l != null && time - l.lastFixAt <= LiveViewModel.FRESH_MS
            }
        }
        AndroidView({ FrameLayout(it).apply { addView(mapView); addView(puck) } }, Modifier.fillMaxSize())
    }
}

/** The drive so far and the arrow, without a map. */
@Composable
private fun LiveCanvas(line: List<Pair<Double, Double>>, fix: LiveFix?, c: SkinColors, northUp: Boolean, free: Rect, overview: Boolean, modifier: Modifier) {
    val density = LocalDensity.current.density
    val fill = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val path = remember { Path() }
    Canvas(modifier.background(Color(c.background.toColorInt()))) {
        val at = fix ?: return@Canvas
        val (above, below) = framing(free, density, northUp)
        val whole = if (overview) Overview.of(Overview.with(Overview.box(line), at.lat, at.lon), size.width / density, size.height / density) else null
        val turn = Math.toRadians(if (northUp) 0.0 else (at.heading ?: 0f).toDouble())
        val kx = Geo.distance(at.lat, at.lon, at.lat, at.lon + 0.01) / 0.01
        val ky = 110_540.0
        // Pixels to a metre.
        val scale = if (whole != null) (512 * Math.pow(2.0, whole[2]) * density / (360 * kx)).toFloat() else 0.9f * density
        val px = if (whole != null) Offset((size.width / 2 + (at.lon - Overview.lon(whole[0])) * kx * scale).toFloat(), (size.height / 2 - (at.lat - Overview.lat(whole[1])) * ky * scale).toFloat())
        else Offset(size.width / 2, ((free.top + above + free.bottom - below) / 2).toFloat())
        val pts = line.map { (la, lo) ->
            val x = (lo - at.lon) * kx; val y = (la - at.lat) * ky
            Offset(px.x + ((x * cos(turn) - y * kotlin.math.sin(turn)) * scale).toFloat(), px.y - ((x * kotlin.math.sin(turn) + y * cos(turn)) * scale).toFloat())
        }
        if (pts.size > 1) {
            val way = androidx.compose.ui.graphics.Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(way, Color(c.routeCasing.toColorInt()), style = Stroke(16 * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(way, Color(c.route.toColorInt()), style = Stroke(11 * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            c.stripes?.let { drawPath(way, Color(it.toColorInt()), style = Stroke(11 * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * density, 7 * density)))) }
        }
        drawIntoCanvas { drawPuck(it.nativeCanvas, PointF(px.x, px.y), if (northUp) at.heading ?: 0f else 0f, c, true, density, fill, path) }
    }
}
