package com.canis.hejje.ui.routes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.data.SegmentFigures
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.toPlace
import com.canis.hejje.domain.MyRoute
import com.canis.hejje.domain.MyRoutes
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.Zone
import com.canis.hejje.ui.insights.WHO_MINE
import com.canis.hejje.ui.insights.WHO_PASSENGER
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.stretch.SegmentNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/** A road's name, or the place it goes through; null where neither is known. */
class RoadName(val text: String, val road: Boolean)

/** A route with what it takes to show it: its latest [trip] (null when there is none any more), the [names] of its roads, and where a round trip goes. */
class RouteShown(val route: MyRoute, val trip: TripEntity?, val names: List<RoadName?>, val via: String? = null)

/** A saved segment and how long it usually takes. */
data class SavedSegment(val id: Long, val name: String, val drives: Int, val typicalMs: Long?, val bestMs: Long?, val distanceM: Double? = null)

/** A segment found in the drives, not saved yet: its two points, the places at its ends (if known) and its number. */
class FoundRow(val points: DoubleArray, val from: String?, val to: String?, val number: Int, val drives: Int, val typicalMs: Long, val bestMs: Long, val distanceM: Double)

/** What changes a route: trips that came, went or were cut, the vehicles, and what the person said. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun changes(c: AppContainer): Flow<Any> = combine(
    c.trips.trips.map { l -> l.map { t -> t.trip.let { listOf(it.id, it.startTime, it.endTime, it.distanceM, it.passenger, it.vehicleId, it.startPlace, it.endPlace, it.fuel) } } }.distinctUntilChanged(),
    c.settings.data.map { it.vehiclesJson to it.obdEnabled }.distinctUntilChanged(), c.db.routes().observe(),
) { a, b, m -> Triple(a, b, m) }.distinctUntilChanged()

/** [route] with its names: those known already, or with [lookUp] also those that must be looked for. */
internal suspend fun shown(c: AppContainer, route: MyRoute, lookUp: Boolean): RouteShown {
    val via = MyRoutes.via(route)?.let { (la, lo) -> if (lookUp) c.places.name(la, lo) else c.places.cached(la, lo) }?.substringBefore(", ")
    return RouteShown(route, route.drives.firstOrNull()?.let { c.trips.trip(it.id) }, c.routes.names(route, lookUp, atOnce = !lookUp).map { n -> n?.let { RoadName(it.first, it.second) } }, via)
}

class RoutesViewModel(private val container: AppContainer) : ViewModel() {
    class State(val loading: Boolean = true, val routes: List<RouteShown> = emptyList(), val hidden: List<RouteShown> = emptyList(), /** No trip at all yet. */ val none: Boolean = false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<State> = changes(container).transformLatest {
        val all = container.routes.all()
        val none = all.isEmpty() && container.trips.latest() == null
        var rows = all.map { shown(container, it, false) }
        fun state() = State(false, rows.filter { !it.route.hidden }, rows.filter { it.route.hidden }, none)
        emit(state())
        // The names not known yet, one route after the other.
        for (i in rows.indices) {
            val row = shown(container, rows[i].route, true)
            if (row.via != rows[i].via || row.names.map { it?.text } != rows[i].names.map { it?.text }) { rows = rows.toMutableList().also { it[i] = row }; emit(state()) }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    /** Whose drives the segments are worked out from, as chosen above them: each vehicle has its own times. */
    val who = MutableStateFlow(WHO_MINE)
    /** The vehicles that drove, and whether someone else did. */
    val used: StateFlow<Pair<Set<Long>, Boolean>> = container.trips.trips.map { l -> l.filter { !it.trip.passenger }.mapTo(HashSet<Long>()) { container.trips.vehicleOf(it.trip.vehicleId).id } to l.any { it.trip.passenger } }
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet<Long>() to false)
    private val own = combine(container.trips.trips, who) { l, w ->
        l.map { it.trip }.filter { t -> if (w == WHO_PASSENGER) t.passenger else !t.passenger && (w == WHO_MINE || container.trips.vehicleOf(t.vehicleId).id == w.drop(1).toLongOrNull()) }.mapTo(HashSet()) { it.id }.let { w to it }
    }.distinctUntilChanged()

    /** Saved segments, each with its usual and best time over every drive that went through it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val segments: StateFlow<List<SavedSegment>> = combine(container.db.roadSegments().observe(), own) { saved, of -> saved to of }
        .transformLatest { (saved, of) ->
            if (saved.isEmpty()) { emit(emptyList()); return@transformLatest }
            container.segments.saved(of.first, of.second, saved.map { doubleArrayOf(it.aLat, it.aLon, it.bLat, it.bLon) }) { seen ->
                emit(saved.zip(seen.rows) { s, r -> SavedSegment(s.id, s.name, r.drives, r.typicalMs, r.bestMs, r.distanceM) })
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The stretches driven most, found on the phone: first named from saved places and names already known, then looked up. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val found: StateFlow<List<FoundRow>> = combine(container.db.roadSegments().observe(), own) { saved, of -> saved to of }
        .transformLatest { (saved, of) ->
            val places = container.db.zones().all().map { it.toPlace() }
            suspend fun rows(of: List<SegmentFigures>, lookUp: Boolean) = of.mapIndexedNotNull { i, s ->
                suspend fun name(lat: Double, lon: Double) = SegmentNames.end(lat, lon, places, container.places, lookUp)
                FoundRow(s.points, name(s.aLat, s.aLon), name(s.bLat, s.bLon), i + 1, s.drives, s.typicalMs ?: return@mapIndexedNotNull null, s.bestMs ?: return@mapIndexedNotNull null, s.distanceM ?: 0.0)
            }
            container.segments.found(of.first, of.second, saved.map { doubleArrayOf(it.aLat, it.aLon, it.bLat, it.bLon) }) { seen ->
                emit(rows(seen.rows, lookUp = false))
                if (seen.now && seen.rows.isNotEmpty()) emit(rows(seen.rows, lookUp = true))
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/** One route. Seen from [tripId]: with [mine] that very trip and the roads it took first, else the route in My routes this trip is on. */
class RouteViewModel(private val container: AppContainer, private val tripId: Long, private val mine: Boolean) : ViewModel() {
    class State(val loading: Boolean = true, val shown: RouteShown? = null, /** The line of each of its roads, without the hidden places the maps hide. */ val lines: List<List<MapRoute>> = emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<State> = changes(container).transformLatest {
        val route = (if (mine) null else container.routes.all().firstOrNull { r -> r.drives.any { it.id == tripId } }) ?: container.routes.around(tripId)
        if (route == null) { emit(State(false)); return@transformLatest }
        val hidden = if (container.settings.current.zonesInApp) container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) } else emptyList()
        val few = Dispatchers.Default.limitedParallelism(3)
        val lines = coroutineScope { route.roads.mapIndexed { i, r -> async(few) {
            val lead = r.drives.firstOrNull { mine && i == 0 && it.id == tripId } ?: r.whole.firstOrNull() ?: r.latest
            runCatching { container.trips.segments(lead.id) }.getOrDefault(emptyList()).sortedBy { it.start }.flatMap { PrivacyZones.trim(it.data.route, hidden) }.map(MapRoute::of).filter { it.size > 1 }
        } }.awaitAll() }
        emit(State(false, shown(container, route, false), lines))
        emit(State(false, shown(container, route, true), lines))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    val book get() = container.routes
}
