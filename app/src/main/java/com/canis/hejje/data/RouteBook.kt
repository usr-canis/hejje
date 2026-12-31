package com.canis.hejje.data

import com.canis.hejje.AppContainer
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Course
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.DriveTime
import com.canis.hejje.domain.MyRoute
import com.canis.hejje.domain.MyRoutes
import com.canis.hejje.domain.RouteDrive
import com.canis.hejje.domain.RouteMark
import com.canis.hejje.domain.Went
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The way each trip went, read once and kept while the trip stays as it is. */
class Ways(private val trips: TripRepository) {
    private val known = ConcurrentHashMap<Long, Pair<List<Any>, Went>>()

    suspend fun of(t: TripEntity): Went {
        val key = listOf(t.startTime, t.endTime, t.distanceM, t.editedAt)
        known[t.id]?.let { (k, w) -> if (k == key) return w }
        val segments = trips.segments(t.id)
        return withContext(Dispatchers.Default) { Went(Course.of(segments), segments.isNotEmpty() && Coverage.of(segments, trips.raw(t.id)).patchy) }.also { known[t.id] = key to it }
    }
}

/** The routes a person drives again and again, for the pages that show them; and what the person says about them. */
class RouteBook(private val container: AppContainer) {
    private val trips get() = container.trips
    private val dao get() = container.db.routes()

    private fun drive(t: TripEntity): RouteDrive {
        val s = container.settings.current
        // Only where the adapter saw the whole drive: half a drive's fuel is no figure for the route.
        val fuel = t.fuel?.takeIf { (t.obdShare ?: 0.0) >= WHOLE }?.let { f -> s.fuelUnit(t.vehicleId, t.startTime)?.let { f to it } }
        return RouteDrive(
            t.id, t.endTime, t.startLat, t.startLon, t.endLat, t.endLon, trips.vehicleOf(t.vehicleId).kind, t.distanceM,
            DriveTime(t.id, t.startTime, t.driveMs, t.idleMs, t.avgMovingSpeed), fuel,
        )
    }

    private suspend fun marks() = dao.all().mapNotNull { it.toMark() }

    /** All of them, also hidden ones; the most driven first. */
    suspend fun all(): List<MyRoute> = withContext(Dispatchers.Default) {
        val all = trips.all().filter { !it.passenger }
        val byId = all.associateBy { it.id }
        MyRoutes.find(all.map(::drive), marks(), check = { currentCoroutineContext().ensureActive() }) { container.ways.of(byId.getValue(it)) }
    }

    /** The route [tripId] is on, seen from that trip; null for one that is gone, or on which someone else drove. */
    suspend fun around(tripId: Long): MyRoute? = withContext(Dispatchers.Default) {
        val all = trips.all().filter { !it.passenger }
        val byId = all.associateBy { it.id }
        val trip = byId[tripId] ?: return@withContext null
        MyRoutes.around(drive(trip), all.map(::drive), marks()) { container.ways.of(byId.getValue(it)) }
    }

    /** Every drive the other way, for "the way back too". */
    suspend fun back(route: MyRoute): Int = withContext(Dispatchers.Default) {
        trips.all().count { !it.passenger && trips.vehicleOf(it.vehicleId).kind == route.kind && MyRoutes.near(it.startLat, it.startLon, route.bLat, route.bLon) && MyRoutes.near(it.endLat, it.endLon, route.aLat, route.aLon) }
    }

    /**
     * What tells each of a route's roads from the others: the road most of the way that only it takes lies on, else a place there.
     * Null where neither is known. [lookUp]: a place's name, and the piece of map it needs, may be asked for.
     */
    suspend fun names(route: MyRoute, lookUp: Boolean): List<Pair<String, Boolean>?> = withContext(Dispatchers.Default) {
        if (route.roads.size < 2) return@withContext route.roads.map { null }
        val names = route.roads.mapIndexed { i, r ->
            currentCoroutineContext().ensureActive()
            val other = route.roads[if (i == 0) 1 else 0].course
            road(r.course.without(other), lookUp)?.let { it to true } ?: r.course.apart(other)?.let { (la, lo) -> if (lookUp) container.places.name(la, lo) else container.places.cached(la, lo) }?.let { it.substringBefore(", ") to false }
        }
        // Two of one name are told apart by a place instead, or not at all.
        names.mapIndexed { i, n -> n?.takeIf { names.indexOf(it) == i } }
    }

    private suspend fun road(points: List<Pair<Double, Double>>, lookUp: Boolean): String? {
        if (points.isEmpty()) return null
        val keys = points.map { TileKey.of(it.first, it.second) }.distinct()
        val tiles = HashMap<TileKey, ByteArray>()
        for (k in keys) container.roadTiles.cached(k)?.let { tiles[k] = it }
        // Not one of them on the phone: the piece in the middle of the way is asked for, a whole square of the map as always.
        if (tiles.isEmpty() && lookUp && container.settings.current.followRoads) {
            val middle = TileKey.of(points[points.size / 2].first, points[points.size / 2].second)
            val hidden = container.db.zones().all().filter { it.hide }.map { com.canis.hejje.domain.Zone(it.lat, it.lon, it.radiusM) }
            try { tiles += container.roadTiles.get(listOf(middle), hidden) } catch (_: IOException) { return null }
        }
        if (tiles.isEmpty()) return null
        val net = RoadNet.build(tiles, points[0].first, points[0].second, false)
        val names = points.mapNotNull { (la, lo) -> net.nameAt(net.x(lo), net.y(la), null) }.groupingBy { it }.eachCount()
        return names.maxByOrNull { it.value }?.key
    }

    // ---- What the person says ----

    /** Changes what is said about [route], and gives back how to undo it. */
    private suspend fun say(route: MyRoute, change: (RouteMark) -> RouteMark): suspend () -> Unit {
        val now = System.currentTimeMillis()
        val rows = dao.all().filter { r -> route.marks.any { it.uuid == r.uuid } }
        if (rows.isEmpty()) {
            val via = MyRoutes.via(route)
            val new = change(RouteMark(UUID.randomUUID().toString(), "", route.kind, route.aLat, route.aLon, route.bLat, route.bLon, via?.first, via?.second, createdAt = now, editedAt = now))
            dao.upsert(new.entity())
            return { dao.all().firstOrNull { it.uuid == new.uuid }?.let { dao.upsert(it.copy(name = "", marked = false, hidden = false, editedAt = System.currentTimeMillis())) } }
        }
        for (r in rows) r.toMark()?.let { dao.upsert(change(it).copy(editedAt = now).entity(r.id)) }
        return { rows.forEach { r -> dao.upsert(r.copy(editedAt = System.currentTimeMillis())) } }
    }

    /** Marks it as the person's own, with [name] if it is not just the places at its ends; [back]: the way back as well. */
    suspend fun mark(route: MyRoute, name: String, back: Boolean): suspend () -> Unit {
        val undo = say(route) { it.copy(name = name.trim().take(NAME_MAX), marked = true, hidden = false) }
        if (!back) return undo
        val turned = MyRoute(route.bLat, route.bLon, route.aLat, route.aLon, route.kind, emptyList(), marks().filter { it.kind == route.kind && MyRoutes.near(it.aLat, it.aLon, route.bLat, route.bLon) && MyRoutes.near(it.bLat, it.bLon, route.aLat, route.aLon) })
        val also = say(turned) { it.copy(marked = true, hidden = false) }
        return { undo(); also() }
    }

    suspend fun unmark(route: MyRoute) = say(route) { it.copy(marked = false) }
    suspend fun rename(route: MyRoute, name: String) = say(route) { it.copy(name = name.trim().take(NAME_MAX)) }
    suspend fun hide(route: MyRoute, hidden: Boolean) = say(route) { it.copy(hidden = hidden) }

    companion object {
        const val NAME_MAX = 60
        private const val WHOLE = 0.9
    }
}
