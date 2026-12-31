package com.canis.hejje.data

import com.canis.hejje.AppContainer
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.DriveTime
import com.canis.hejje.domain.HejjeJson
import com.canis.hejje.domain.MyRoute
import com.canis.hejje.domain.MyRoutes
import com.canis.hejje.domain.RouteDrive
import com.canis.hejje.domain.RouteMark
import com.canis.hejje.domain.RouteRoad
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** The routes a person drives again and again, for the pages that show them; and what the person says about them. */
class RouteBook(private val container: AppContainer, /** What the roads are called, so that they need not be looked for again. */ private val file: File) {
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

    private val lock = Mutex()
    /** What was found last, and what it was found in: nothing is worked out again while nothing changed. */
    private var last: Pair<Any, List<MyRoute>>? = null

    /** All of them, also hidden ones; the most driven first. */
    suspend fun all(): List<MyRoute> = lock.withLock { withContext(Dispatchers.Default) {
        val there = trips.all()
        val ways = container.ways.now()
        val all = there.filter { !it.passenger }
        val byId = all.associateBy { it.id }
        val drives = all.map(::drive)
        val marks = marks()
        val zone = ZoneId.systemDefault()
        val of = listOf(drives.map { listOf(it.id, it.start, it.end, it.aLat, it.aLon, it.bLat, it.bLon, it.kind, it.distanceM, it.time.totalMs, it.time.standingMs, it.time.speed, it.fuel) }, all.map { ways.key(it).asList() }, marks, zone)
        last?.let { (was, found) -> if (was == of) return@withContext found }
        suspend fun find(of: List<RouteDrive>) = MyRoutes.find(of, marks, zone, { currentCoroutineContext().ensureActive() }, { ids -> ways.ahead(ids.map(byId::getValue)) }) { ways.of(byId.getValue(it)) }
        var found = find(drives)
        // A recording that cannot be read says nothing about the way it went.
        while (found.any { r -> r.drives.any { it.id in ways.unreadable } }) found = find(drives.filter { it.id !in ways.unreadable })
        ways.keep(there.mapTo(HashSet()) { it.id })
        found.also { last = of to it }
    } }

    /** Has the routes and the names of their roads at hand before the page asks for them. Asks nobody. */
    suspend fun ready() { for (r in all()) names(r, lookUp = false) }

    /** The route [tripId] is on, seen from that trip; null for one that is gone, or on which someone else drove. */
    suspend fun around(tripId: Long): MyRoute? = withContext(Dispatchers.Default) {
        val all = trips.all().filter { !it.passenger }
        val byId = all.associateBy { it.id }
        val trip = byId[tripId] ?: return@withContext null
        val ways = container.ways.now()
        MyRoutes.around(drive(trip), all.map(::drive), marks()) { ways.of(byId.getValue(it)) }
    }

    /** Every drive the other way, for "the way back too". */
    suspend fun back(route: MyRoute): Int = withContext(Dispatchers.Default) {
        trips.all().count { !it.passenger && trips.vehicleOf(it.vehicleId).kind == route.kind && MyRoutes.near(it.startLat, it.startLon, route.bLat, route.bLon) && MyRoutes.near(it.endLat, it.endLon, route.aLat, route.aLon) }
    }

    /** By the two ways held beside each other ([between]): the road only the first one took, or nothing where none is known. The newest last. */
    private val told = LinkedHashMap<String, String>()
    private var read = false
    private val nameLock = Mutex()

    /**
     * What tells each of a route's roads from the others: the road most of the way that only it takes lies on, else a place there.
     * Null where neither is known. [atOnce]: only what was found before, also for another drive on the same road.
     * [lookUp]: a place's name, and the piece of map it needs, may be asked for.
     */
    suspend fun names(route: MyRoute, lookUp: Boolean, atOnce: Boolean = false): List<Pair<String, Boolean>?> = withContext(Dispatchers.Default) {
        if (route.roads.size < 2) return@withContext route.roads.map { null }
        nameLock.withLock { if (!read) { withContext(Dispatchers.IO) { load() }; read = true } }
        val before = synchronized(told) { told.toMap() }
        val lately = if (atOnce) before.entries.filter { it.value.isNotEmpty() }.associate { leadOf(it.key) to it.value } else emptyMap()
        val new = LinkedHashMap<String, String>()
        val names = route.roads.mapIndexed { i, r ->
            currentCoroutineContext().ensureActive()
            val other = route.roads[if (i == 0) 1 else 0]
            val key = between(r, other)
            val road = before[key] ?: if (atOnce) r.drives.firstNotNullOfOrNull { lately[it.id] } else road(r.course.without(other.course), lookUp)?.also { new[key] = it }
            road?.ifEmpty { null }?.let { it to true }
                ?: (if (road == null && atOnce) null else r.course.apart(other.course))?.let { (la, lo) -> if (lookUp) container.places.name(la, lo) else container.places.cached(la, lo) }?.let { it.substringBefore(", ") to false }
        }
        if (new.isNotEmpty()) keep(new)
        // Two of one name are told apart by a place instead, or not at all.
        names.mapIndexed { i, n -> n?.takeIf { names.indexOf(it) == i } }
    }

    private fun between(r: RouteRoad, other: RouteRoad) = "${r.lead} ${r.course.mark} ${other.lead} ${other.course.mark}"
    private fun leadOf(key: String) = key.substringBefore(' ').toLong()

    private suspend fun keep(new: Map<String, String>) = nameLock.withLock {
        val there = trips.all().mapTo(HashSet()) { it.id }
        val all = synchronized(told) {
            told += new
            told.keys.removeAll { leadOf(it) !in there }
            while (told.size > NAMES_KEPT) told.remove(told.keys.first())
            told.toMap()
        }
        withContext(Dispatchers.IO) { file.replaceWith(HejjeJson.encodeToString(NAMES, all).toByteArray()) }
    }

    private fun load() {
        try {
            if (file.exists()) HejjeJson.decodeFromString(NAMES, file.readText()).let { l -> l.keys.forEach(::leadOf); synchronized(told) { told += l } }
        } catch (_: IOException) {
        } catch (_: RuntimeException) { file.delete() }
    }

    /** Forgets all that was worked out. */
    suspend fun delete() {
        lock.withLock { last = null }
        nameLock.withLock { synchronized(told) { told.clear() }; withContext(Dispatchers.IO) { file.delete() } }
    }

    /** The road most of [points] lie on; empty when they lie on none with a name, null when the map is not at hand. */
    private suspend fun road(points: List<Pair<Double, Double>>, lookUp: Boolean): String? {
        if (points.isEmpty()) return ""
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
        return names.maxByOrNull { it.value }?.key ?: ""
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
        /** Far more than anybody has: a new drive can bring a new pair, and the old ones go. */
        private const val NAMES_KEPT = 1_000
        private val NAMES = MapSerializer(String.serializer(), String.serializer())
    }
}
