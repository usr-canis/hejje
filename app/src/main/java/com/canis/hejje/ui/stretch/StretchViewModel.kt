package com.canis.hejje.ui.stretch

import com.canis.hejje.data.db.RoadSegmentEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.StretchPass
import com.canis.hejje.domain.StretchSummary
import com.canis.hejje.ui.detail.TimelineNames
import com.canis.hejje.data.toPlace
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.canis.hejje.domain.Stretches
import com.canis.hejje.domain.TripTrack
import com.canis.hejje.domain.Zone
import com.canis.hejje.ui.map.MapRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StretchState(
    val loading: Boolean = true,
    /** Every drive, drawn faintly so the roads you use show up. */
    val lines: List<MapRoute> = emptyList(),
    /** What the map frames first: the trip it was opened from, or the latest drives. */
    val frame: List<MapRoute> = emptyList(),
    val a: Pair<Double, Double>? = null,
    val b: Pair<Double, Double>? = null,
    val summary: StretchSummary? = null,
    val searching: Boolean = false,
    /** A short message for the last tap, e.g. that it was not on a road you drove. */
    val message: Int? = null,
    val fromTrip: Long? = null,
    /** Part of one trip: when the trip starts and ends (epoch ms), the range the part can be fine-tuned in. */
    val span: Pair<Long, Long>? = null,
    /** The range the fine-tune slider covers: the picked part with room either side, within the trip. */
    val window: Pair<Long, Long>? = null,
    /** A segment of one trip: every drive, of any trip, through the same two points. */
    val others: StretchSummary? = null,
    val othersSearching: Boolean = false,
    /** The saved segment these points belong to, if saved. */
    val saved: RoadSegmentEntity? = null,
    /** The names of the places at the start and the end, when known. */
    val from: String? = null,
    val to: String? = null,
    /** The end being dragged on the map: 0 the start, 1 the end, -1 none. */
    val dragging: Int = -1,
    /** The segment on the drive it is dragged along, until its drives are found again. */
    val preview: StretchPass? = null,
    /** The ends were set by dragging: the map stays where it is. */
    val hold: Boolean = false,
) {
    /** The drive whose line the map shows. */
    val shown: StretchPass? get() = preview ?: summary?.let { s -> s.passes.firstOrNull { it.tripId == fromTrip } ?: s.passes.first() }
}

/**
 * Pick a start and an end on roads you drove; every drive from the first to the second is compared.
 * With [onlyTrip], only the trip [fromTrip] is used (choosing a part of one trip), and the two
 * points may be tapped in either order.
 */
class StretchViewModel(
    private val container: AppContainer, fromTrip: Long?, private val onlyTrip: Boolean = false, private val savedId: Long? = null,
    private val preset: DoubleArray? = null,
) : ViewModel() {
    private var tracks: List<TripTrack> = emptyList()
    /** Every trip, to compare a segment of one trip with all drives through it. */
    private var allTracks: List<TripTrack> = emptyList()
    private var othersJob: Job? = null
    private val _state = MutableStateFlow(StretchState(fromTrip = fromTrip))
    val state: StateFlow<StretchState> = _state
    private var namesJob: Job? = null

    /** The stats of the chosen part of one trip; the last ones stay until the next are worked out. */
    private val _part = MutableStateFlow<SectionState?>(null)
    val part: StateFlow<SectionState?> = _part
    val timelineNames = TimelineNames(container.places, viewModelScope)

    init {
        if (onlyTrip) viewModelScope.launch {
            _state.map { s -> s.summary?.passes?.singleOrNull()?.let { Triple(it.tripId, it.start, it.end) } }.distinctUntilChanged().collectLatest { p ->
                if (p == null) { _part.value = null; return@collectLatest }
                // Once the ends rest: this is too much work for every step of a drag.
                delay(SETTLE_MS)
                _part.value = loadSection(container, p.first, p.second, p.third).state
            }
        }
        viewModelScope.launch {
            val everything = container.trips.tracks()
            val loaded = if (onlyTrip) everything.filter { it.tripId == fromTrip } else everything
            val settings = container.settings.current
            val hidden = if (settings.zonesInApp) {
                container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }
            } else emptyList()
            val (lines, frame) = withContext(Dispatchers.Default) {
                fun draw(t: TripTrack) = t.segments.flatMap { s -> PrivacyZones.trim(s.data.route, hidden).map(MapRoute::of) }.filter { it.size > 1 }
                val lines = loaded.flatMap(::draw)
                val focus = loaded.firstOrNull { it.tripId == fromTrip }
                lines to (focus?.let(::draw) ?: loaded.take(FRAME_TRIPS).flatMap(::draw))
            }
            tracks = loaded
            allTracks = everything
            val span = if (onlyTrip) loaded.firstOrNull()?.let(Stretches::span) else null
            _state.update { it.copy(loading = false, lines = lines, frame = frame, span = span) }
            // A saved segment opens with its two points set.
            val saved = savedId?.let { id -> container.db.roadSegments().all().firstOrNull { it.id == id } }
            if (saved != null) {
                _state.update { it.copy(a = saved.aLat to saved.aLon, b = saved.bLat to saved.bLon, saved = saved) }
                search()
            } else if (preset != null && preset.size == 4) {
                // A segment found in the drives opens with its two points set.
                _state.update { it.copy(a = preset[0] to preset[1], b = preset[2] to preset[3]) }
                search()
            }
        }
    }

    /** A tap on the map; [reachM] is how far from a road a tap may land and still count. */
    fun tap(lat: Double, lon: Double, reachM: Double) {
        if (_state.value.loading) return
        val point = Stretches.snap(lat, lon, tracks, reachM)
        if (point == null) {
            _state.update { it.copy(message = R.string.stretch_not_on_road) }
            return
        }
        val s = _state.value
        when {
            // Both ends are set: they are dragged, or cleared. A stray tap changes nothing.
            s.a != null && s.b != null -> return
            s.a == null -> _state.update { it.copy(a = point, message = null, hold = false) }
            Geo.distance(s.a.first, s.a.second, point.first, point.second) < Stretches.MIN_GAP_M ->
                _state.update { it.copy(message = R.string.stretch_too_close) }
            else -> {
                _state.update { it.copy(b = point, message = null) }
                search()
            }
        }
    }

    /** An end ([end] 0 the start, 1 the end) dragged to [lat], [lon]: it follows the road of the drive shown. */
    fun drag(end: Int, lat: Double, lon: Double) {
        val s = _state.value
        val shown = s.shown ?: return
        if (s.a == null || s.b == null) return
        val whole = allTracks.firstOrNull { it.tripId == shown.tripId } ?: return
        // Drives are compared within one recording, so only a part of one trip may reach across a stop.
        val track = if (onlyTrip) whole else TripTrack(whole.tripId, whole.segments.filter { shown.start < it.end && shown.end > it.start }.take(1))
        val at = Stretches.timeAlong(track, lat, lon, if (end == 0) shown.start else shown.end) ?: return
        val from = if (end == 0) minOf(at, shown.end - MIN_PART_MS) else shown.start
        val to = if (end == 1) maxOf(at, shown.start + MIN_PART_MS) else shown.end
        val pass = Stretches.slice(track, from, to) ?: return
        val a = pass.lat.first() to pass.lon.first()
        val b = pass.lat.last() to pass.lon.last()
        if (!onlyTrip && Geo.distance(a.first, a.second, b.first, b.second) < Stretches.MIN_GAP_M) return
        val summary = if (onlyTrip) Stretches.summarize(listOf(pass)) else s.summary
        _state.update { it.copy(a = a, b = b, preview = pass, summary = summary, dragging = end, hold = true, message = null, saved = null, othersSearching = onlyTrip) }
    }

    /** Let go: the drives through the new ends are found. */
    fun dragEnd() {
        val s = _state.value
        if (s.dragging < 0) return
        _state.update { it.copy(dragging = -1) }
        if (onlyTrip) {
            _state.update { it.copy(preview = null, window = windowFor(it.summary, it.span)) }
            compareAll()
            nameEnds()
        } else search()
    }

    /** The names of the ends: those already known at once, the others looked up when the ends have rested. */
    private fun nameEnds() {
        namesJob?.cancel()
        val s = _state.value
        val a = s.a ?: return
        val b = s.b ?: return
        namesJob = viewModelScope.launch {
            val places = container.db.zones().all().map { it.toPlace() }
            for (lookUp in listOf(false, true)) {
                if (lookUp) delay(SETTLE_MS * 2)
                val from = SegmentNames.end(a.first, a.second, places, container.places, lookUp)
                val to = SegmentNames.end(b.first, b.second, places, container.places, lookUp)
                _state.update { if (it.a == a && it.b == b) it.copy(from = from, to = to) else it }
                if (from != null && to != null) return@launch
            }
        }
    }

    /** Part of one trip: the part set exactly to [from]..[to] (epoch ms), e.g. while dragging its ends. */
    fun fineTune(from: Long, to: Long) {
        val track = tracks.singleOrNull()?.takeIf { onlyTrip } ?: return
        if (to - from < MIN_PART_MS) return
        val pass = Stretches.slice(track, from, to) ?: return
        val summary = Stretches.summarize(listOf(pass)) ?: return
        _state.update {
            it.copy(
                a = pass.lat.first() to pass.lon.first(), b = pass.lat.last() to pass.lon.last(),
                summary = summary, searching = false, message = null, saved = null, hold = false,
            )
        }
        compareAll()
        nameEnds()
    }

    fun swap() {
        val s = _state.value
        if (s.a == null || s.b == null) return
        _state.update { it.copy(a = s.b, b = s.a, from = s.to, to = s.from, summary = null, preview = null, others = null, saved = null, hold = false) }
        search()
    }

    fun clear() {
        namesJob?.cancel()
        othersJob?.cancel()
        _state.update {
            it.copy(
                a = null, b = null, from = null, to = null, summary = null, preview = null, dragging = -1, hold = false,
                message = null, searching = false, others = null, othersSearching = false, saved = null,
            )
        }
    }

    /** Saves these two points as a segment, to follow it from Insights. */
    fun save(name: String) {
        val s = _state.value
        val a = s.a ?: return
        val b = s.b ?: return
        val segment = RoadSegmentEntity(name = name.trim(), aLat = a.first, aLon = a.second, bLat = b.first, bLon = b.second, createdAt = System.currentTimeMillis())
        viewModelScope.launch { put(segment) }
    }

    fun rename(name: String) {
        val saved = _state.value.saved ?: return
        viewModelScope.launch { put(saved.copy(name = name.trim())) }
    }

    /** Stores [segment], new, renamed or brought back; the page shows it as saved while it is still at its ends. */
    suspend fun put(segment: RoadSegmentEntity) {
        val stored = segment.copy(id = container.db.roadSegments().upsert(segment))
        _state.update { if (it.a == stored.aLat to stored.aLon && it.b == stored.bLat to stored.bLon) it.copy(saved = stored) else it }
    }

    /** Removes it from the saved segments; returns it, to be [put] back. */
    suspend fun unsave(): RoadSegmentEntity? {
        val saved = _state.value.saved ?: return null
        container.db.roadSegments().delete(saved.id)
        _state.update { if (it.saved?.id == saved.id) it.copy(saved = null) else it }
        return saved
    }

    /** A segment of one trip: find every drive through the same points, a moment after they stop changing. */
    private fun compareAll() {
        if (!onlyTrip) return
        othersJob?.cancel()
        val s = _state.value
        val a = s.a ?: return
        val b = s.b ?: return
        _state.update { it.copy(othersSearching = true) }
        othersJob = viewModelScope.launch(Dispatchers.Default) {
            delay(400)
            // This drive always counts, even where it set off from the very first point.
            val own = s.summary?.passes?.singleOrNull()
            val summary = try {
                val found = Stretches.find(a.first, a.second, b.first, b.second, allTracks)
                Stretches.summarize(if (own != null && found.none { it.tripId == own.tripId }) found + own else found)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                own?.let { Stretches.summarize(listOf(it)) }
            }
            _state.update { if (it.a == a && it.b == b) it.copy(others = summary, othersSearching = false) else it }
        }
    }

    private fun search() {
        val s = _state.value
        val a = s.a ?: return
        val b = s.b ?: return
        _state.update { it.copy(searching = true) }
        nameEnds()
        viewModelScope.launch {
            val (passes, reversed) = withContext(Dispatchers.Default) {
                val forward = Stretches.find(a.first, a.second, b.first, b.second, tracks)
                if (forward.isNotEmpty() || !onlyTrip) return@withContext forward to false
                // Within one trip the order of the taps does not matter: use the order it was driven.
                val backward = Stretches.find(b.first, b.second, a.first, a.second, tracks)
                if (backward.isNotEmpty()) return@withContext backward to true
                // A trip recorded in pieces (the car switched off at a stop on the way): cut the part by time.
                val track = tracks.singleOrNull() ?: return@withContext forward to false
                val ta = Stretches.timeNear(track, a.first, a.second)
                val tb = Stretches.timeNear(track, b.first, b.second)
                if (ta == null || tb == null || kotlin.math.abs(tb - ta) < MIN_PART_MS) return@withContext forward to false
                listOfNotNull(Stretches.slice(track, minOf(ta, tb), maxOf(ta, tb))) to (ta > tb)
            }
            val summary = Stretches.summarize(passes)
            // Ignore a result for points that changed meanwhile.
            _state.update {
                if (it.a != a || it.b != b) it
                else if (reversed && summary != null) it.copy(a = b, b = a, from = it.to, to = it.from, summary = summary, preview = null, searching = false, window = windowFor(summary, it.span))
                else it.copy(summary = summary, preview = null, searching = false, window = windowFor(summary, it.span))
            }
            if (reversed) nameEnds()
            compareAll()
        }
    }

    /** Part of one trip: the slider covers the part and as long again (at least 5 min) either side. */
    private fun windowFor(summary: StretchSummary?, span: Pair<Long, Long>?): Pair<Long, Long>? {
        val p = summary?.passes?.singleOrNull() ?: return null
        val (t0, t1) = span ?: return null
        val pad = maxOf(p.durationMs, 5 * 60_000L)
        return maxOf(t0, p.start - pad) to minOf(t1, p.end + pad)
    }

    private companion object {
        const val FRAME_TRIPS = 15
        /** How long the ends rest before the slower work starts. */
        const val SETTLE_MS = 300L
        /** The shortest part that can be fine-tuned to. */
        const val MIN_PART_MS = 20_000L
    }
}
