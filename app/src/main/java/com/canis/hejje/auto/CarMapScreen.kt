package com.canis.hejje.auto

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Rect
import android.content.Intent
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.canis.hejje.HejjeApp
import com.canis.hejje.R
import com.canis.hejje.domain.TripProcessor
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.nav.Destinations
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import com.canis.hejje.data.SettingsData
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.recording.LiveState
import com.canis.hejje.recording.TraceState
import com.canis.hejje.ui.formatter
import com.canis.hejje.ui.trips.elapsed
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Android Auto screen: Hejje's own map over the whole car screen. It follows the vehicle
 * (heading-up, or north-up), draws the drive so far and the user's places, and keeps a small box
 * at the bottom with the speed, the drive and the elevation. The buttons switch the map's
 * style and how it turns; the map buttons pan, zoom and return to the vehicle.
 */
internal class CarMapScreen(carContext: CarContext) : Screen(carContext), SurfaceCallback {
    private val container = (carContext.applicationContext as HejjeApp).container
    private val map = CarMap(carContext)
    private var now = Snapshot()
    private var lastFix: Location? = null
    private var zoomSave: Job? = null
    internal val guidance = CarGuidance(carContext, container, lifecycleScope)
    private val roadLine = LiveRoadLine()
    private val wheels = CarSpeed(carContext) { drive(); refreshOverlay() }
    /** When the vehicle was last put where the GPS said (elapsed time). */
    private var placedAt = SystemClock.elapsedRealtime()
    private var roadJob: Job? = null
    private var placeJob: Job? = null
    private var arrivedAt = 0L
    /** The car asked for a simulated drive ("test drive"): guidance then drives itself along the trip. */
    private var autoDrive = false
    private var simJob: Job? = null

    private data class Snapshot(
        val live: LiveState? = null,
        val trace: TraceState = TraceState.EMPTY,
        val settings: SettingsData = SettingsData(),
        val obd: ObdLive = ObdLive(),
    )

    private val location = runCatching { LocationServices.getFusedLocationProviderClient(carContext) }.getOrNull()
    private val onLocation = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (simJob?.isActive == true) return
            result.lastLocation?.let(::onFix)
        }
    }

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        // The host (or the user, from elsewhere) can end the guidance.
        runCatching {
            nav().setNavigationManagerCallback(object : NavigationManagerCallback {
                override fun onStopNavigation() = endGuidance()
                override fun onAutoDriveEnabled() {
                    autoDrive = true
                    if (guidance.active) simulate()
                }
            })
        }
        guidance.voice = container.settings.current.carVoice
        guidance.onChanged = {
            map.setGuide(guidance.line)
            if (guidance.active) runCatching { guidance.trip()?.let(nav()::updateTrip) }
            invalidate()
        }
        map.tilt = container.settings.current.carTilt.toDouble()
        map.onChanged = { refreshOverlay() }
        map.zoom = container.settings.current.carZoom.toDouble()
        // Kept for next time, a moment after the driver stops zooming.
        map.onZoom = { z ->
            zoomSave?.cancel()
            zoomSave = lifecycleScope.launch { delay(800); container.settings.update { it.copy(carZoom = z.toFloat()) } }
        }
        lifecycleScope.launch {
            combine(container.controller.live, container.controller.trace.state, container.settings.data, container.obd.live, ::Snapshot)
                .collect { s ->
                    val styleChanged = s.settings.carSkin != now.settings.carSkin || s.settings.car3d != now.settings.car3d
                    val turnChanged = s.settings.carNorthUp != now.settings.carNorthUp || s.settings.carTilt != now.settings.carTilt
                    val traceChanged = s.trace !== now.trace
                    val roadsChanged = s.settings.followRoads != now.settings.followRoads
                    now = s
                    if (roadsChanged) roadLine.reset()
                    if (styleChanged) applyStyle()
                    if (turnChanged) { map.tilt = s.settings.carTilt.toDouble(); map.northUp = s.settings.carNorthUp; invalidate() }
                    if (traceChanged) place()
                    drive()
                    refreshOverlay()
                }
        }
        lifecycleScope.launch {
            container.db.zones().observe().combine(container.settings.data) { zones, settings ->
                zones.filter { it.id !in settings.carHiddenPlaces }.map { CarPlace(it.name, it.lat, it.lon) }
            }.collect(map::setPlaces)
        }
        // "Follow along" chosen for a trip on the phone.
        container.follow.carOpen = true
        lifecycleScope.launch { container.follow.wanted.collect { if (it != null) container.follow.take()?.let(::followAlong) } }
        // A speed or position grown old goes, even when nothing new comes in.
        lifecycleScope.launch { while (true) { delay(2_000); refreshOverlay() } }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                guidance.onScreen = true
                startLocation()
            }
            override fun onStop(owner: LifecycleOwner) {
                guidance.onScreen = false
                // Guidance goes on (voice, notification) while another app is on the car screen.
                if (!guidance.active) stopLocation()
            }
            override fun onDestroy(owner: LifecycleOwner) {
                container.follow.carOpen = false
                stopLocation()
                if (guidance.active) runCatching { nav().navigationEnded() }
                guidance.release()
                map.detach()
            }
        })
        map.northUp = now.settings.carNorthUp
    }

    override fun onGetTemplate(): Template {
        val strip = ActionStrip.Builder()
        if (guidance.active) {
            strip.addAction(Action.Builder().setTitle(carContext.getString(R.string.car_end)).setOnClickListener { endGuidance() }.build())
            strip.addAction(Action.Builder().setIcon(icon(if (guidance.voice) R.drawable.ic_car_voice else R.drawable.ic_car_mute)).setOnClickListener {
                val on = !guidance.voice
                guidance.voice = on
                lifecycleScope.launch { container.settings.update { it.copy(carVoice = on) } }
                invalidate()
            }.build())
        } else {
            strip.addAction(Action.Builder().setTitle(carContext.getString(R.string.car_style)).setOnClickListener {
                screenManager.push(CarSkinScreen(carContext))
            }.build())
            strip.addAction(Action.Builder().setTitle(carContext.getString(R.string.car_places)).setOnClickListener {
                screenManager.pushForResult(PlacesScreen(carContext, ::here)) { r -> (r as? FollowChoice)?.let(::startGuidance) }
            }.build())
        }
        // One button for the view, showing what a tap gives: tilted, flat, north up.
        val view = CarView.of(now.settings.carNorthUp, now.settings.carTilt).next()
        strip.addAction(Action.Builder().setIcon(icon(view.icon)).setOnClickListener {
            lifecycleScope.launch { container.settings.update { it.copy(carNorthUp = view.northUp, carTilt = view.tilt ?: it.carTilt) } }
        }.build())
        val builder = NavigationTemplate.Builder().setActionStrip(strip.build())
        if (guidance.active) {
            guidance.navigationInfo()?.let(builder::setNavigationInfo)
            guidance.estimate()?.let(builder::setDestinationTravelEstimate)
        }
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_2) {
            val mapStrip = ActionStrip.Builder().addAction(Action.PAN)
                .addAction(Action.Builder().setIcon(icon(R.drawable.ic_car_zoom_in)).setOnClickListener { map.zoomBy(1.0) }.build())
                .addAction(Action.Builder().setIcon(icon(R.drawable.ic_car_zoom_out)).setOnClickListener { map.zoomBy(-1.0) }.build())
            if (map.browsing) {
                // Back to following the vehicle.
                mapStrip.addAction(Action.Builder().setIcon(icon(R.drawable.ic_car_recenter)).setOnClickListener {
                    map.recenter(); refreshOverlay(); invalidate()
                }.build())
            }
            builder.setMapActionStrip(mapStrip.build())
        }
        return builder.build()
    }

    private fun nav() = carContext.getCarService(NavigationManager::class.java)

    private fun startGuidance(c: FollowChoice) {
        guidance.start(c.tripId, c.reversed) { ok ->
            if (!ok) return@start
            arrivedAt = 0L
            runCatching { nav().navigationStarted() }
            lastFix?.let { guidance.onFix(it.latitude, it.longitude, if (it.hasSpeed()) it.speed else 0f) }
            if (autoDrive) simulate()
            invalidate()
        }
    }

    /** Test drive: moves along the followed trip at its recorded pace, a fix a second. */
    internal fun simulate() {
        val r = guidance.route ?: return
        simJob?.cancel()
        simJob = lifecycleScope.launch {
            var along = 0.0
            while (guidance.active) {
                val ahead = (along + SIM_LOOK_M).coerceAtMost(r.length)
                val dt = r.timeAt(ahead) - r.timeAt(along)
                val v = if (ahead > along && dt > 0) ((ahead - along) / dt).coerceIn(SIM_MIN_MS, SIM_MAX_MS) else SIM_MIN_MS
                val (lat, lon) = r.latLonAt(along)
                onFix(
                    Location("test-drive").apply {
                        latitude = lat; longitude = lon; speed = v.toFloat(); time = System.currentTimeMillis()
                        if (ahead > along) bearing = r.bearing(along, ahead).toFloat()
                    },
                )
                delay(1000)
                along = (along + v).coerceAtMost(r.length)
            }
        }
    }

    /**
     * "Navigate to X" from Google Assistant, Gemini or another app: follows a trip the user drove to
     * X, or says there is none yet.
     */
    fun navigateTo(intent: Intent) {
        if (intent.action != CarContext.ACTION_NAVIGATE) return
        val wanted = Destinations.parse(intent.dataString) ?: return showNoTrip(null)
        lifecycleScope.launch {
            val places = container.db.zones().all().map { Destinations.Place(it.name, it.lat, it.lon, it.radiusM) }
            val trips = container.trips.all().filter { !it.passenger && it.distanceM >= MIN_FOLLOW_M }.map {
                Destinations.Candidate(it.id, it.startTime, it.startLat, it.startLon, it.endLat, it.endLon, it.startPlace, it.endPlace)
            }
            val choice = Destinations.pick(wanted, places, trips, here()) ?: return@launch showNoTrip(wanted.query)
            screenManager.popToRoot()
            endGuidance()
            startGuidance(FollowChoice(choice.tripId, choice.reversed))
        }
    }

    /** Where the vehicle is, or was parked while there is no position yet. */
    private fun here(): Pair<Double, Double>? = lastFix?.let { it.latitude to it.longitude }
        ?: now.settings.parkedLat?.let { lat -> now.settings.parkedLon?.let { lat to it } }

    private fun followAlong(tripId: Long) {
        screenManager.popToRoot()
        endGuidance()
        // Behind another app the position is not read until there is guidance.
        if (!guidance.onScreen) startLocation()
        startGuidance(FollowChoice(tripId, false))
    }

    private fun showNoTrip(name: String?) {
        screenManager.popToRoot()
        screenManager.push(NoTripScreen(carContext, name))
    }

    private fun endGuidance() {
        if (!guidance.active) return
        runCatching { nav().navigationEnded() }
        simJob?.cancel()
        guidance.stop()
        arrivedAt = 0L
        if (!guidance.onScreen) stopLocation()
        invalidate()
    }

    private fun icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    fun onCarConfigurationChanged() {
        // Every style has a day and a night version; the car says which.
        applyStyle()
        refreshOverlay()
    }

    private fun colors() = CarSkin.of(now.settings.carSkin).colors(carContext.isDarkMode)

    private fun applyStyle() {
        val skin = CarSkin.of(now.settings.carSkin)
        val c = colors()
        map.setStyle("${skin.key}:${c.dark}:${now.settings.car3d}", CarMapStyle.json(c, now.settings.car3d))
    }

    /**
     * Puts the vehicle and the drive so far on the map, on the roads when it knows them. Fitting
     * them to the roads happens off the main thread, so the map keeps moving meanwhile.
     */
    private fun place() {
        val l = lastFix
        val here = l?.let { it.latitude to it.longitude }
        val t = now.trace
        val live = now.live
        val roads = now.settings.followRoads
        if (live == null) roadLine.reset()
        placeJob?.cancel()
        placeJob = lifecycleScope.launch {
            val line = when {
                live == null -> LiveRoadLine.Line(emptyList(), null)
                // Up to where the vehicle is now, so the line reaches the arrow.
                !roads -> LiveRoadLine.Line(t.lat.indices.map { t.lat[it] to t.lon[it] } + listOfNotNull(here), null)
                else -> withContext(Dispatchers.Default) { roadLine.update(t.lat, t.lon, here, t.acc, if (l?.hasAccuracy() == true) l.accuracy else Float.NaN) }
            }
            map.setRoute(line.points)
            // GPS not to be believed: the vehicle drives on along the road meanwhile.
            if (l != null && !line.held) {
                map.setFix(fixOf(l, line))
                placedAt = SystemClock.elapsedRealtime()
            }
        }
    }

    /** The speed to go by; the car's own while there is no GPS. */
    private fun speedNow(time: Long): Float? =
        CarSpeed.choose(now.live?.let { carSpeed(it, time) }, wheels.now(), SystemClock.elapsedRealtime() - placedAt)

    /** Tells the moving arrow the speed. */
    private fun drive() { speedNow(System.currentTimeMillis())?.let(map::setSpeed) }

    /** The vehicle's position with the way ahead: along the trip being followed, else along the road it is on. */
    private fun fixOf(l: Location, line: LiveRoadLine.Line): CarFix {
        val gps = if (l.hasSpeed()) l.speed else 0f
        val speed = now.live?.let { carSpeed(it, System.currentTimeMillis()) } ?: gps
        val heading = l.bearing.takeIf { l.hasBearing() && gps > 1.5f } ?: now.trace.heading
        val age = if (l.elapsedRealtimeNanos > 0) (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1e9 else 0.0
        val path = guidance.ahead().takeIf { !line.tunnel } ?: line.ahead.ifEmpty { listOf(line.onRoad ?: (l.latitude to l.longitude)) }
        // An old position (the last known one, at the start) says nothing about moving now.
        return CarFix(l.latitude, l.longitude, heading, if (age > FIX_FRESH_MS / 1000) 0f else speed, l.time, path, age, line.tunnel)
    }

    /** Keeps the road shapes around the vehicle loaded (from the phone's tile cache, or downloaded). */
    private fun loadRoads(lat: Double, lon: Double) {
        if (!now.settings.followRoads || roadJob?.isActive == true) return
        val want = roadLine.wanted(lat, lon)
        if (TileKey.of(lat, lon) in roadLine.keys && roadLine.keys.containsAll(want)) return
        val bicycle = now.settings.vehicle(vehicleId()).kind == VehicleKind.BICYCLE
        roadJob = lifecycleScope.launch {
            val net = runCatching {
                withContext(Dispatchers.IO) {
                    val tiles = container.roadTiles.get(want)
                    RoadNet.build(tiles, lat, lon, bicycle)
                }
            }.getOrNull() ?: return@launch
            roadLine.setNet(net, want)
            place()
        }
    }

    private fun startLocation() {
        wheels.start()
        val client = location ?: return
        if (ContextCompat.checkSelfPermission(carContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            fallbackCentre()
            return
        }
        try {
            client.lastLocation.addOnSuccessListener { it?.let(::onFix) ?: fallbackCentre() }
            client.requestLocationUpdates(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).build(), onLocation, Looper.getMainLooper())
        } catch (_: SecurityException) {
            fallbackCentre()
        }
    }

    private fun stopLocation() {
        wheels.stop()
        location?.removeLocationUpdates(onLocation)
    }

    /** No position yet: start where the vehicle was parked. */
    private fun fallbackCentre() {
        if (lastFix != null) return
        val s = now.settings
        val lat = s.parkedLat ?: return
        val lon = s.parkedLon ?: return
        map.setFix(CarFix(lat, lon, null, 0f, System.currentTimeMillis()))
    }

    private fun onFix(l: Location) {
        if (!believable(l, lastFix)) return
        lastFix = l
        val speed = if (l.hasSpeed()) l.speed else 0f
        if (l.hasSpeed() && speed < 0.3f && simJob?.isActive != true) wheels.askOnce()
        loadRoads(l.latitude, l.longitude)
        if (guidance.active) {
            guidance.onFix(l.latitude, l.longitude, speed)
            if (guidance.progress?.arrived == true) {
                if (arrivedAt == 0L) arrivedAt = l.time
                else if (l.time - arrivedAt >= ARRIVED_END_MS) endGuidance()
            }
        }
        place()
        refreshOverlay()
    }

    private fun vehicleId() = now.live?.vehicleId ?: now.settings.lastVehicleId

    private fun refreshOverlay() {
        val o = map.overlay ?: return
        val f = carContext.formatter(now.settings.miles)
        val time = System.currentTimeMillis()
        val live = now.live
        val fix = lastFix
        val speed = speedNow(time)
            ?: fix?.takeIf { time - it.time <= FIX_FRESH_MS && it.hasSpeed() }?.speed
        val obdLive = live != null && now.obd.status == ObdStatus.LIVE
        val sample = now.obd.sample.takeIf { obdLive }
        val hot = sample?.coolant?.let { it.isFinite() && it >= HOT_C } == true
        o.state = OverlayState(
            colors = colors(),
            speed = speed?.let(f::speedValue),
            speedUnit = f.speedUnit,
            line = if (live != null) "${f.distance(live.distanceM)} · ${elapsed(time - live.startedAt)}" else carContext.getString(R.string.car_not_recording),
            alt = fix?.takeIf { it.hasAltitude() && time - it.time <= FIX_FRESH_MS }?.let { "▲ ${f.height(it.altitude.toFloat())}" },
            warn = (obdLive && now.obd.mil) || hot,
            road = map.road,
            area = map.area,
            puckFresh = fix != null && time - fix.time <= FIX_FRESH_MS,
        )
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        map.attach(surfaceContainer)
        applyStyle()
        map.northUp = now.settings.carNorthUp
        place()
        refreshOverlay()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        map.setVisibleArea(visibleArea)
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        map.detach()
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        val was = map.browsing
        map.scroll(distanceX, distanceY)
        if (!was && map.browsing) invalidate()
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        map.scale(focusX, focusY, scaleFactor)
    }

    private companion object {
        const val HOT_C = 105f
        /** Test drive: pace from the trip, within these speeds (m/s), looking this far ahead. */
        const val SIM_MIN_MS = 4.0
        const val SIM_MAX_MS = 30.0
        const val SIM_LOOK_M = 30.0
        /** Shorter trips are not offered for following. */
        const val MIN_FOLLOW_M = 1_000.0
        /** Guidance ends this long after arriving. */
        const val ARRIVED_END_MS = 15_000L
    }
}

private const val FIX_FRESH_MS = 10_000L

/**
 * Whether to use the position [l] after [last]. In and around tunnels the phone guesses from masts
 * and Wi-Fi, often hundreds of metres off; the recording leaves such positions out too. Without
 * any better one for [POOR_AFTER_MS], a poor one is still better than none.
 */
internal fun believable(l: Location, last: Location?): Boolean =
    last == null || !l.hasAccuracy() || l.accuracy <= TripProcessor.MAX_ACCURACY_M || l.time - last.time > POOR_AFTER_MS

private const val POOR_AFTER_MS = 180_000L

/** The three ways to look at the car map; one button goes round them. */
internal enum class CarView(val northUp: Boolean, /** Null: whatever it was. */ val tilt: Float?, val icon: Int) {
    TILTED(false, 50f, R.drawable.ic_car_heading),
    FLAT(false, 0f, R.drawable.ic_car_flat),
    NORTH(true, null, R.drawable.ic_car_north);

    fun next() = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(northUp: Boolean, tilt: Float) = if (northUp) NORTH else if (tilt < 10f) FLAT else TILTED
    }
}

/**
 * The speed the phone shows (GPS and motion sensors combined), or null while there is none to
 * trust: no recent fix, or GPS lost for too long to estimate one.
 */
internal fun carSpeed(live: LiveState, time: Long): Float? =
    live.speed.takeIf { live.hasFix && !live.gap && time - live.lastFixAt <= FIX_FRESH_MS && it.isFinite() && it >= 0f }
