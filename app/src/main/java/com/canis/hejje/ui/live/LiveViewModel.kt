package com.canis.hejje.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.data.RawBuffer
import com.canis.hejje.domain.ProcessorConfig
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.domain.Reserves
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.Timeline
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.TripProcessor
import com.canis.hejje.domain.TripStats
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import com.canis.hejje.recording.LiveState
import com.canis.hejje.recording.TraceState
import com.canis.hejje.ui.detail.ChartSeries
import com.canis.hejje.ui.detail.TimelineNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The drive until a moment ago, told as on a trip's page. */
internal class SoFar(
    /** When the drive it tells of began. */
    val drive: Long,
    val stats: TripStats, val chart: ChartSeries, val timeline: List<TimelineEntry>, val baro: Boolean)

/**
 * The drive being recorded, for the live page: its line on the roads and where the vehicle is on it.
 * The positions are the recording's own. Nothing is worked out unless [follow] runs: only while the
 * page is looked at.
 */
internal class LiveViewModel(private val container: AppContainer) : ViewModel() {
    val live: StateFlow<LiveState?> = container.controller.live
    val settings = container.settings.data
    val places = container.db.zones().observe().combine(settings) { zones, s ->
        zones.filter { it.id !in s.liveHiddenPlaces }.map { LivePlace(it.name, it.lat, it.lon) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val names = TimelineNames(container.places, viewModelScope)

    private val roadLine = LiveRoadLine()
    private var net: Job? = null
    private var last: RawPoint? = null
    private var drive: Long? = null
    private val _line = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())
    val line = _line.asStateFlow()
    private val _fix = MutableStateFlow<LiveFix?>(null)
    val fix = _fix.asStateFlow()
    /** The tiger reserve the vehicle is in. */
    private val _reserve = MutableStateFlow<String?>(null)
    val reserve = _reserve.asStateFlow()
    /** The road it is on, by the road shapes, and whether there are any to tell it from. */
    private val _roadKnown = MutableStateFlow(false)
    val roadKnown = _roadKnown.asStateFlow()
    private val _road = MutableStateFlow<String?>(null)
    val road = _road.asStateFlow()
    private var roadBefore: String? = null
    private val _soFar = MutableStateFlow<SoFar?>(null)
    val soFar = _soFar.asStateFlow()
    private val newRoads = MutableStateFlow(0)

    private class Now(val drive: Long?, val at: RawPoint?, val trace: TraceState, val roads: Boolean)

    suspend fun follow() = coroutineScope {
        val now = combine(live.map { it?.startedAt to it?.last }.distinctUntilChanged(), container.controller.trace.state, settings.map { it.followRoads }.distinctUntilChanged(), newRoads) { p, t, r, _ -> Now(p.first, p.second, t, r) }
        // One after another, always the newest: a slow phone falls behind by a moment, never further.
        now.conflate().collect { place(it, this) }
    }

    private suspend fun place(n: Now, scope: CoroutineScope) {
        if (n.drive != null && n.drive != drive) {
            // The next drive: nothing of the one before stays. What [tell] says knows its own drive, and may
            // have come before this.
            drive = n.drive
            last = null
            roadLine.reset()
            _line.value = emptyList(); _fix.value = null; _reserve.value = null; _road.value = null; roadBefore = null
        }
        val p = n.at ?: return
        if (believable(p, last)) last = p
        val at = last ?: return
        val t = n.trace
        if (n.roads) loadRoads(at, scope) else roadLine.reset()
        val here = at.lat to at.lon
        val (line, reserve) = withContext(Dispatchers.Default) {
            // Up to where the vehicle is now, so the line reaches the arrow.
            val line = if (n.roads) roadLine.update(t.lat, t.lon, here, t.acc, at.acc)
            else LiveRoadLine.Line(t.lat.indices.map { t.lat[it] to t.lon[it] } + here, null)
            line to runCatching { Reserves.at(at.lat, at.lon, container.reserves) }.getOrNull()?.name
        }
        _line.value = line.points
        _reserve.value = reserve
        // Crossing a road is not driving on it: a name counts once it comes twice.
        val road = (line.onRoad ?: here).let { (la, lo) -> roadLine.nameAt(la, lo, _road.value) }
        if (road == roadBefore || _road.value == null) _road.value = road
        roadBefore = road
        _roadKnown.value = n.roads && roadLine.known
        // GPS not to be believed: the vehicle drives on along the road meanwhile.
        if (!line.held) _fix.value = fixOf(at, t.heading, line)
        // Opened just then: where the line ends, or the map would have no vehicle at all.
        else if (_fix.value == null) _fix.value = whereHeld(line, t.heading, at.t)
    }

    private fun fixOf(p: RawPoint, heading: Float?, line: LiveRoadLine.Line): LiveFix {
        val now = System.currentTimeMillis()
        val gps = p.speed.takeUnless { it.isNaN() } ?: 0f
        val speed = live.value?.let { liveSpeed(it, now) } ?: gps
        val age = (now - p.t).coerceAtLeast(0) / 1000.0
        val path = line.ahead.ifEmpty { listOf(line.onRoad ?: (p.lat to p.lon)) }
        // An old position (the last before GPS went) says nothing about moving now.
        return LiveFix(p.lat, p.lon, p.bearing.takeIf { !it.isNaN() && gps > 1.5f } ?: heading, if (age * 1000 > FRESH_MS) 0f else speed, p.t, path, age, line.tunnel)
    }

    /** Keeps the road shapes around the vehicle loaded (from the phone's tile cache, or downloaded). */
    private fun loadRoads(at: RawPoint, scope: CoroutineScope) {
        if (net?.isActive == true) return
        val want = roadLine.wanted(at.lat, at.lon)
        if (TileKey.of(at.lat, at.lon) in roadLine.keys && roadLine.keys.containsAll(want)) return
        val bicycle = live.value?.let { container.settings.current.vehicle(it.vehicleId).kind } == VehicleKind.BICYCLE
        net = scope.launch(Dispatchers.IO) {
            try {
                roadLine.setNet(RoadNet.build(container.roadTiles.get(want), at.lat, at.lon, bicycle), want)
                newRoads.value++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline: the GPS line is drawn, and the next position tries again.
            }
        }
    }

    /** Tells the drive so far, again every [EVERY_MS] (less often once that takes long). */
    suspend fun tell() = withContext(Dispatchers.Default) {
        while (true) {
            val began = System.currentTimeMillis()
            runCatching { soFarNow() }.onSuccess { if (it != null) _soFar.value = it }.onFailure { if (it is CancellationException) throw it }
            delay(maxOf(EVERY_MS, (System.currentTimeMillis() - began) * 20))
        }
    }

    private suspend fun soFarNow(): SoFar? {
        val l = live.value ?: return null
        val session = container.controller.currentSession ?: return null
        val raw = container.db.raw().points(session).map(RawBuffer::toRaw)
        val vehicle = container.settings.current.vehicle(l.vehicleId)
        val end = raw.lastOrNull()?.t ?: return null
        val seg = TripProcessor.process(
            raw, l.startedAt, end, ProcessorConfig(vehicle.brakeThreshold, vehicle.accelThreshold, useSensors = !vehicle.kind.twoWheeler),
        ) ?: return null
        val all = listOf(seg)
        val stats = StatsCalculator.compute(all, vehicle)
        return SoFar(l.startedAt, stats, ChartSeries.of(all), Timeline.of(all, stats.stops), seg.data.baro)
    }

    fun update(change: (com.canis.hejje.data.SettingsData) -> com.canis.hejje.data.SettingsData) {
        container.scope.launch { container.settings.update(change) }
    }

    fun stopRecording() = container.controller.manualStop()

    fun continueRecording() = container.controller.continueDrive()

    companion object {
        const val FRESH_MS = 10_000L
        private const val EVERY_MS = 15_000L
        private const val POOR_AFTER_MS = 180_000L

        /** The vehicle at the end of a [line] that ends before positions not to be believed. */
        fun whereHeld(line: LiveRoadLine.Line, heading: Float?, t: Long): LiveFix? =
            line.points.lastOrNull()?.let { (la, lo) -> LiveFix(la, lo, heading, 0f, t) }

        /**
         * Whether to use the position [p] after [last]. In and around tunnels the phone guesses from
         * masts and Wi-Fi, often hundreds of metres off. Without any better one for [POOR_AFTER_MS], a
         * poor one is still better than none.
         */
        fun believable(p: RawPoint, last: RawPoint?): Boolean =
            last == null || p.t < last.t || p.acc.isNaN() || p.acc <= TripProcessor.MAX_ACCURACY_M || p.t - last.t > POOR_AFTER_MS

        /** The speed the phone shows, or null while there is none to trust: no recent fix, or GPS lost for too long to estimate one. */
        fun liveSpeed(live: LiveState, time: Long): Float? =
            live.speed.takeIf { live.hasFix && !live.gap && time - live.lastFixAt <= FRESH_MS && it.isFinite() && it >= 0f }
    }
}
