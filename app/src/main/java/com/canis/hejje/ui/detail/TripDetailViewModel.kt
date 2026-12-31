package com.canis.hejje.ui.detail

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.data.ExtraForm
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.Undo
import com.canis.hejje.data.db.TagEntity
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.data.held
import com.canis.hejje.data.toMoment
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Moment
import com.canis.hejje.domain.Moments
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.Timeline
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.TripStats
import com.canis.hejje.domain.Zone
import com.canis.hejje.obd.FuelScale
import com.canis.hejje.ui.map.DriveSky
import com.canis.hejje.ui.map.MapMarker
import com.canis.hejje.ui.map.MapRoute
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One note write at a time, across trips and screens. */
private val noteLock = Mutex()

/** What "Compared to usual" shows; nothing when both are empty. */
class UsualState(val drive: com.canis.hejje.domain.Usual? = null, val segments: List<com.canis.hejje.data.SimilarDrives.OnTheWay> = emptyList())

data class DetailState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val item: TripWithTags? = null,
    val segments: List<Segment> = emptyList(),
    val stats: TripStats? = null,
    val chart: ChartSeries = ChartSeries.EMPTY,
    val routes: List<MapRoute> = emptyList(),
    /** Started by motion: the start wasn't recorded ([StartGap]); its estimated length, and the dashed line to draw. */
    val startGap: com.canis.hejje.domain.StartGap? = null,
    val startGapM: Double? = null,
    val startGapLine: List<MapRoute> = emptyList(),
    val markers: List<MapMarker> = emptyList(),
    val allTags: List<TagEntity> = emptyList(),
    val settings: SettingsData = SettingsData(),
    val previous: TripEntity? = null,
    val next: TripEntity? = null,
    val timeline: List<TimelineEntry> = emptyList(),
    /** The car's figures from the OBD adapter, null when the trip has none. */
    val obd: com.canis.hejje.obd.ObdStats? = null,
    /** Altitude in metres per profile window over the trip (NaN where unknown), for the chart. */
    val elevation: FloatArray = FloatArray(0),
    /** The fuel colours' ends: fixed, or learned from the car's own trips. */
    val fuelScale: FuelScale = FuelScale.FIXED,
    /** What the engine remembers of the drive (OBD only). */
    val engine: com.canis.hejje.engine.EngineTrip? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TripDetailViewModel(private val container: AppContainer, private val tripId: Long) : ViewModel() {
    private val trips = container.trips

    private class Loaded(
        val start: Long, val end: Long, val segments: List<Segment>, val stats: TripStats?, val chart: ChartSeries, val previous: TripEntity?, val next: TripEntity?,
        val timeline: List<TimelineEntry>,
        val obd: com.canis.hejje.obd.ObdStats?,
        /** Fuel economy around each window, per segment (null without OBD fuel figures), for the map. */
        val economy: List<FloatArray?>,
        val elevation: FloatArray,
        val fuelScale: FuelScale,
        /** What the engine remembers of the drive; null when the adapter saw none of it. */
        val engine: com.canis.hejje.engine.EngineTrip?,
        /** What was not measured, as far as the parts themselves tell. */
        val cover: Coverage?,
    )

    /** Place names for the timeline's stops. */
    val timelineNames = TimelineNames(container.places, viewModelScope)

    private val item = trips.observeTrip(tripId)

    /**
     * Segments are decoded again only when the trip itself changed, not for a new note or tag (or
     * when the engine's highest RPM changed, which decides the RPM readings believed, or the fuel
     * colours were switched between fixed and learned).
     */
    private val loaded = combine(
        item.distinctUntilChangedBy { t -> t?.trip?.let { listOf(it.startTime, it.endTime, it.distanceM, it.segmentCount, it.vehicleId, it.passenger) } },
        // The garage holds each car's engine settings; the rest are the values set before cars had their own.
        container.settings.data.distinctUntilChangedBy { listOf(it.vehicles, it.maxRpm, it.fuelLearned, it.fuelGreen, it.fuelRed) },
    ) { t, s -> t to s }
        .mapLatest { (t, s) ->
            if (t == null) null else withContext(Dispatchers.Default) {
                val car = s.car(t.trip.vehicleId)
                val segments = trips.segments(tripId)
                val unit = segments.firstNotNullOfOrNull { seg -> seg.data.obd?.takeIf { it.hasFuel }?.fuelUnit }
                // Auto-adjusted: the car's own scale once its trips hold enough driving with fuel figures;
                // the green and red set for the car until then, and when auto-adjust is off.
                val fuelScale = (if (car.fuelLearned && unit != null) trips.learnedFuelScale(unit, s.vehicle(t.trip.vehicleId).id) else null) ?: car.fuelScale
                val (previous, next) = trips.neighbours(tripId)
                // The trip's own vehicle decides its speed bands and which hard events count.
                val vehicle = trips.vehicleOf(t.trip.vehicleId)
                val stats = if (segments.isEmpty()) null else StatsCalculator.compute(segments, vehicle)
                val obd = com.canis.hejje.obd.ObdStats.compute(segments, car.rpmLimit, car.rpmTop)
                Loaded(
                    t.trip.startTime, t.trip.endTime, segments, stats, ChartSeries.of(segments), previous, next, if (stats == null) emptyList() else Timeline.of(segments, stats.stops),
                    obd,
                    segments.map { s -> s.data.obd?.takeIf { it.hasFuel }?.economyAround(s.data.profile) },
                    segments.flatMap { it.data.profile.alt.asList() }.toFloatArray(),
                    fuelScale,
                    com.canis.hejje.engine.EngineTrip.of(segments, obd, car.maxRpm),
                    if (segments.isEmpty()) null else Coverage.of(segments, emptyList()),
                )
            }
        }

    @Volatile private var hiddenNow: List<Zone> = emptyList()

    /** Where the drive went between [from] and [to] (wall clock), outside hidden places, to show a moment on the map. */
    fun pointsBetween(from: Long, to: Long): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var nearest: Pair<Double, Double>? = null
        var gap = Long.MAX_VALUE
        val mid = (from + to) / 2
        for (s in state.value.segments) {
            val r = s.data.route
            for (i in 0 until r.size) {
                if (PrivacyZones.inside(r.lat[i], r.lon[i], hiddenNow)) continue
                val at = s.start + r.t[i] * 1000L
                if (at in from..to) out += r.lat[i] to r.lon[i]
                val d = kotlin.math.abs(at - mid)
                if (d < gap) { gap = d; nearest = r.lat[i] to r.lon[i] }
            }
        }
        return out.ifEmpty { listOfNotNull(nearest) }
    }

    val state: StateFlow<DetailState> = combine(
        item, loaded, trips.tags, container.settings.data, container.db.zones().observe(),
    ) { item, loaded, tags, settings, zones ->
        if (item == null) return@combine DetailState(loading = false, missing = true)
        if (loaded == null) return@combine DetailState(item = item, allTags = tags, settings = settings)
        val hidden = if (settings.zonesInApp) zones.filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) } else emptyList()
        hiddenNow = hidden
        val routes = loaded.segments.withIndex().flatMap { (k, s) ->
            PrivacyZones.trim(s.data.route, hidden).map { MapRoute.of(it, loaded.economy[k], s.data.profile.stepMs, loaded.fuelScale, s.start) }
        }.filter { it.size > 0 }
        val markers = ArrayList<MapMarker>()
        routes.firstOrNull()?.let { markers += MapMarker(it.lat.first(), it.lon.first(), 0) }
        loaded.stats?.let { loaded.cover?.parked(it.stops) }?.filter { !PrivacyZones.inside(it.lat, it.lon, hidden) }?.forEach { markers += MapMarker(it.lat, it.lon, 2) }
        routes.lastOrNull()?.let { markers += MapMarker(it.lat.last(), it.lon.last(), 1) }
        // Started by motion: what wasn't recorded, said so. The dashed line is drawn only when neither end is
        // in a hidden place, so it never points at one.
        val first = loaded.segments.firstOrNull()
        val gap = first?.data?.startGap
        val firstRoute = first?.data?.route?.takeIf { it.size > 0 }
        val gapM = if (gap != null && firstRoute != null) gap.estimatedM(firstRoute.lat[0], firstRoute.lon[0]) else null
        val gapLine = if (gap?.lat != null && gap.lon != null && firstRoute != null &&
            !PrivacyZones.inside(gap.lat, gap.lon, hidden) && !PrivacyZones.inside(firstRoute.lat[0], firstRoute.lon[0], hidden)
        ) {
            listOf(MapRoute(doubleArrayOf(gap.lat, firstRoute.lat[0]), doubleArrayOf(gap.lon, firstRoute.lon[0]), floatArrayOf(0f, 0f)))
        } else {
            emptyList()
        }
        gapLine.firstOrNull()?.let { markers += MapMarker(it.lat[0], it.lon[0], 4) }
        DetailState(
            loading = false, item = item, segments = loaded.segments, stats = loaded.stats, chart = loaded.chart,
            routes = routes, markers = markers, allTags = tags, settings = settings, previous = loaded.previous, next = loaded.next,
            timeline = loaded.timeline, obd = loaded.obd, elevation = loaded.elevation, fuelScale = loaded.fuelScale,
            startGap = gap, startGapM = gapM, startGapLine = gapLine, engine = loaded.engine,
        )
    }.flowOn(Dispatchers.Default) // trimming the route to hidden places stays off the main thread
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState())

    /** The light of the drive for its map: worked out again only when the trip, the hidden places or the weather switch change. */
    val sky: StateFlow<DriveSky> = combine(
        combine(loaded, container.extras.observe(tripId, listOf(Extras.WEATHER, Extras.GROUND))) { l, x -> l to x }, container.settings.data.map { Triple(it.zonesInApp, it.mapWeather, it.mapLand) }.distinctUntilChanged(), container.db.zones().observe(),
    ) { (loaded, known), (hide, weather, land), zones -> Triple(loaded to known, if (hide) zones.filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) } else emptyList(), weather to land) }
        .transformLatest { (trip, hidden, online) ->
            val (loaded, known) = trip
            if (loaded != null && loaded.segments.isNotEmpty()) emitAll(DriveSky.of(loaded.segments, hidden, known, loaded.start, loaded.end, online.first, online.second))
            else if (loaded != null) emit(DriveSky(true))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DriveSky())

    /** What of the drive was not measured; from the positions and readings kept with it once the page has settled. */
    val cover: StateFlow<Coverage?> = loaded.transformLatest { l ->
        emit(l?.cover)
        if (l == null || l.segments.isEmpty()) return@transformLatest
        kotlinx.coroutines.delay(600)
        runCatching { Coverage.of(l.segments, trips.raw(tripId)) }.getOrNull()?.let { emit(it) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** How the drive compares with the similar ones before it; looked up once the page has settled. */
    val usual: StateFlow<UsualState> = combine(
        state.map { it.stats != null }.distinctUntilChanged(), container.trips.trips.map { l -> l.map { listOf(it.trip.id, it.trip.startTime, it.trip.endTime, it.trip.distanceM, it.trip.passenger, it.trip.vehicleId) } }.distinctUntilChanged(),
        container.db.roadSegments().observe(),
    ) { ready, _, saved -> if (ready) saved else null }
        .transformLatest { saved ->
            if (saved == null) return@transformLatest
            kotlinx.coroutines.delay(600)
            // A drive with a good part of it missing has no time of its own to compare.
            val patchy = runCatching { withContext(Dispatchers.Default) { trips.segments(tripId).let { it.isNotEmpty() && Coverage.of(it, trips.raw(tripId)).patchy } } }.getOrDefault(false)
            val whole = runCatching { container.similar.of(tripId) }.getOrNull()
            val usual = whole?.usual.takeUnless { patchy }
            emit(UsualState(usual))
            if (whole != null && saved.isNotEmpty()) emit(UsualState(usual, runCatching { container.similar.segments(tripId, saved) }.getOrDefault(emptyList())))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UsualState())

    /**
     * The air going into the engine over the drive, one value per sample of the chart; empty without any.
     * Read from the raw readings kept with the trip, once the page has settled.
     */
    val intake: StateFlow<FloatArray> = loaded.transformLatest { l ->
        if (l?.obd == null) { emit(FloatArray(0)); return@transformLatest }
        kotlinx.coroutines.delay(600)
        emit(runCatching { com.canis.hejje.obd.IntakeTrend.of(trips.raw(tripId), l.chart.times, l.chart.spanMs) }.getOrDefault(FloatArray(0)))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FloatArray(0))

    /** What others recorded along the wild parts of the drive, as it is kept with the trip. */
    val wild: StateFlow<WildState> = combine(loaded, container.settings.data.map { it.mapWildlife }.distinctUntilChanged(), container.extras.observe(tripId, listOf(Extras.WILD))) { l, on, known ->
        if (l == null || !on) WildState() else WildState.of(known.held(Extras.WILD, l.start, l.end, ExtraForm::wild), l.start, l.end)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WildState())

    /** The kinds of road and the landscapes, as they are kept with the trip. */
    val ground: StateFlow<GroundState> = combine(loaded, container.extras.observe(tripId, listOf(Extras.ROAD, Extras.LAND))) { l, known -> if (l == null) GroundState() else GroundState.of(known, l.start, l.end, l.stats?.distanceM ?: 0.0) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroundState())

    /** What the car's fault codes mean, read only for a trip that has some. */
    val codes: StateFlow<com.canis.hejje.domain.FaultCodes?> = loaded.mapLatest { l -> if (l?.obd?.codes.isNullOrEmpty()) null else runCatching { container.faultCodes }.getOrNull() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What the car's own check said on this drive for the first time. */
    val fault: StateFlow<com.canis.hejje.domain.NewFault?> = loaded.mapLatest { l ->
        if (l?.obd?.let { it.mil || it.codes.isNotEmpty() } != true) null
        else runCatching { trips.trip(tripId)?.let { com.canis.hejje.data.NewFaults(trips).of(it) } }.getOrNull()
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // What still waits for this trip is looked up now, not when its turn comes.
        viewModelScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(1_500)
            runCatching { container.lookUp(tripId) }
        }
    }

    /** The user's own sightings: on this drive, and from others through the same places. */
    val mine: StateFlow<List<MySighting>> = combine(loaded, container.db.sightings().observe()) { l, all -> l?.let { MySighting.on(all, it.segments) }.orEmpty() }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether the map hides what lies in hidden places, and so an own sighting there. */
    val hiding: StateFlow<List<Zone>> = combine(container.settings.data.map { it.zonesInApp }.distinctUntilChanged(), container.db.zones().observe()) { hide, zones ->
        if (hide) zones.filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) } else emptyList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setTag(name: String, on: Boolean) = viewModelScope.launch { trips.setTag(tripId, name, on) }

    /** Which vehicle the trip was in, and whether you were a passenger: the stats are worked out again. */
    fun setVehicle(vehicleId: Long, passenger: Boolean) = container.scope.launch {
        runCatching { container.assignVehicle(tripId, vehicleId, passenger) }
    }

    /**
     * Saves the note in the app's scope, so leaving the trip does not cancel the write. Writes run
     * one at a time in the order asked (each takes the lock before its first suspension), so an
     * older text never lands after a newer one.
     */
    fun setNote(note: String) {
        container.scope.launch(start = CoroutineStart.UNDISPATCHED) { noteLock.withLock { trips.setNote(tripId, note) } }
    }

    /** What the user marked during this trip. */
    val moments: StateFlow<List<Moment>> = combine(container.db.moments().observe(), item) { all, t -> if (t == null) emptyList() else Moments.during(all.map { it.toMoment() }, t.trip.startTime, t.trip.endTime) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val ownKinds: StateFlow<List<String>> = container.moments.ownKinds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Says what [moment] was, or keeps a parked stop as one, at its time. */
    fun saveMoment(moment: Moment?, stop: TimelineEntry.Point?, kind: String, name: String, note: String, done: (Boolean) -> Unit) = container.scope.launch {
        val ok = runCatching {
            if (moment != null) container.moments.edit(moment.uuid, kind, name, note)
            else if (stop != null) container.moments.add(stop.time, stop.lat, stop.lon, kind, name, note)
        }.isSuccess
        withContext(Dispatchers.Main) { done(ok) }
    }

    fun deleteMoment(moment: Moment, done: ((suspend () -> Unit)?) -> Unit) = container.scope.launch {
        val back = runCatching { container.moments.delete(moment.uuid) }.getOrNull()
        withContext(Dispatchers.Main) { done(back) }
    }

    /** The route's colouring: by speed, by fuel economy (wins), or neither (plain). */
    fun setRouteColour(bySpeed: Boolean, byFuel: Boolean) =
        viewModelScope.launch { container.settings.update { it.copy(routeBySpeed = bySpeed, routeByFuel = byFuel) } }

    // Edits run outside the screen's lifetime so they finish even if the screen closes meanwhile.
    fun delete(done: (Undo?) -> Unit) = edit(done) { trips.delete(tripId) }

    fun trim(start: Long, end: Long, done: (Undo?) -> Unit) = edit(done) { trips.trim(tripId, start, end) }

    fun split(at: Long, done: (Undo?) -> Unit) = edit(done) { trips.split(tripId, at) }

    fun merge(otherId: Long, done: (Undo?) -> Unit) = edit(done) { trips.merge(tripId, otherId) }

    private fun edit(done: (Undo?) -> Unit, block: suspend () -> Undo?) {
        container.scope.launch {
            val undo = runCatching { block() }.getOrNull()
            if (undo != null) {
                container.places.forgetVia(tripId) // the route changed: names on the way are looked up again
                com.canis.hejje.work.PlaceWorker.enqueue(container.app)
                com.canis.hejje.widget.HejjeWidget.refresh(container.app)
            }
            withContext(Dispatchers.Main) { done(undo) }
        }
    }

    fun exportGpx(uri: Uri, done: (Boolean) -> Unit) {
        container.scope.launch {
            val ok = runCatching { container.backup.exportGpx(tripId, uri) }.isSuccess
            withContext(Dispatchers.Main) { done(ok) }
        }
    }

    /** Hidden places, which share cards leave out. */
    suspend fun zones(): List<Zone> = container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }
}
