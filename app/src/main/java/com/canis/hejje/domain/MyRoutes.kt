package com.canis.hejje.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** A trip as [MyRoutes] sees it: where it began and ended, and how it went. Never one as a passenger. */
class RouteDrive(
    val id: Long, val end: Long, val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double, val kind: VehicleKind, val distanceM: Double,
    val time: DriveTime, /** With its unit; null where the adapter did not tell. */ val fuel: Pair<Double, String>? = null,
) {
    val start get() = time.start
}

/**
 * What the person said about a route: its [name] (empty: the places at its ends), that it is theirs ([marked]) or that they do not want to see it.
 * [viaLat], [viaLon]: on a way that ends where it began, the point farthest from there; without it every round trip from home would be the same.
 */
data class RouteMark(
    val uuid: String, val name: String, val kind: VehicleKind, val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double,
    val viaLat: Double? = null, val viaLon: Double? = null, val marked: Boolean = false, val hidden: Boolean = false, val createdAt: Long = 0, val editedAt: Long = 0,
)

/** The way a trip went, and whether so much of it is missing that its times say nothing ([Coverage.patchy]). */
class Went(val course: Course, val patchy: Boolean = false)

/**
 * One of the roads between the two ends: its [drives], latest first, and how it went, told by [whole]: those that were not [patchy].
 * Nothing is ever worked out over two roads together.
 */
class RouteRoad(val drives: List<RouteDrive>, val course: Course, val patchy: Set<Long> = emptySet(), /** The drive whose way [course] is. */ val lead: Long = 0) {
    val n get() = drives.size
    val latest get() = drives.first()
    val whole: List<RouteDrive> = drives.filter { it.id !in patchy }
    private fun middle(of: List<Long>) = if (of.isEmpty()) null else Usual.quartile(of, 0.5)
    /** Null where every drive misses a good part, as all below. */
    val usualMs: Long? = middle(whole.map { it.time.totalMs })
    /** Half of the drives took this long; from eight drives. */
    val half: LongRange? = if (whole.size >= Usual.RANGE_FROM) Usual.quartile(whole.map { it.time.totalMs }, 0.25)..Usual.quartile(whole.map { it.time.totalMs }, 0.75) else null
    val standingMs: Long? = middle(whole.map { it.time.standingMs })
    val speed: Float? = middle(whole.map { (it.time.speed * 1000).toLong() })?.let { it / 1000f }
    val distanceM: Double? = middle(whole.map { it.distanceM.toLong() })?.toDouble()

    /** What the drives used that said so, those with the unit of the latest one: litres and kilograms are never one figure. The number: how many said it. */
    val fuel: Triple<Double, String, Int>? = whole.mapNotNull { it.fuel }.let { all ->
        val unit = all.firstOrNull()?.second ?: return@let null
        val same = all.filter { it.second == unit }
        Triple(Usual.quartile(same.map { (it.first * 1000).toLong() }, 0.5) / 1000.0, unit, same.size)
    }
}

/** Two places driven between again and again, in one direction, and every road taken, the one driven most first. */
class MyRoute(val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double, val kind: VehicleKind, val roads: List<RouteRoad>, /** Every one that means this route, the first made first. */ val marks: List<RouteMark> = emptyList()) {
    val mark get() = marks.firstOrNull()
    val marked get() = marks.any { it.marked }
    val hidden get() = marks.any { it.hidden }
    val name get() = marks.firstOrNull { it.name.isNotBlank() }?.name
    val drives: List<RouteDrive> = roads.flatMap { it.drives }.sortedByDescending { it.start }
    val round get() = MyRoutes.near(aLat, aLon, bLat, bLon)
}

/** Finds the routes a person drives again and again. What was driven is counted; nothing is foretold. */
object MyRoutes {
    /** Driven on this many days within [MONTHS], it is a route by itself. */
    const val DAYS = 5
    const val MONTHS = 2L
    /** Shorter than this, a trip is no route by itself: the car was moved. */
    private const val MIN_M = 1_000.0

    // Most trips begin nowhere near each other: that is seen by the latitude alone.
    internal fun near(aLat: Double, aLon: Double, bLat: Double, bLon: Double) = abs(aLat - bLat) * DEG_M <= Course.ENDS_M && Geo.distance(aLat, aLon, bLat, bLon) <= Course.ENDS_M
    /** Less than a degree of latitude is on [Geo]'s earth, m. */
    private const val DEG_M = 111_000.0

    private fun RouteDrive.goes(aLat: Double, aLon: Double, bLat: Double, bLon: Double) = near(this.aLat, this.aLon, aLat, aLon) && near(this.bLat, this.bLon, bLat, bLon)

    /** Whether [days] has [DAYS] different ones within [MONTHS]. */
    fun often(days: Collection<LocalDate>): Boolean = days.toSortedSet().toList().let { l -> (0..l.size - DAYS).any { l[it + DAYS - 1] <= l[it].plusMonths(MONTHS) } }

    /**
     * Every route in [all]: those the person marked, however rarely driven, and those driven often enough. Hidden ones come too, marked as such.
     * The most driven first. [way] reads the way a trip went; it is asked only where the ends already fit, and [ahead] is told which ones those are.
     */
    suspend fun find(all: List<RouteDrive>, marks: List<RouteMark>, zone: ZoneId = ZoneId.systemDefault(), check: suspend () -> Unit = {}, ahead: suspend (Collection<Long>) -> Unit = {}, way: suspend (Long) -> Went): List<MyRoute> {
        val out = ArrayList<MyRoute>()
        val alike = Alike(way)
        val left = LinkedHashMap<Long, RouteDrive>()
        all.sortedByDescending { it.start }.forEach { left[it.id] = it }
        for (same in together(marks)) {
            val m = same.first()
            val fits = left.values.filter { it.kind == m.kind && it.goes(m.aLat, m.aLon, m.bLat, m.bLon) }
            ahead(fits.map { it.id })
            val mine = if (m.viaLat == null || m.viaLon == null) fits else fits.filter { way(it.id).course.passes(m.viaLat, m.viaLon, Course.ENDS_M) }
            check()
            val roads = roads(mine, alike)
            if (same.none { it.marked } && !same.any { it.hidden } && !often(mine.map { Insights.dayOf(it.start, zone) })) continue
            mine.forEach { left.remove(it.id) }
            out += MyRoute(m.aLat, m.aLon, m.bLat, m.bLon, m.kind, roads, same)
        }
        for ((kind, drives) in left.values.filter { it.distanceM >= MIN_M }.groupBy { it.kind }) {
            // The trip most others agree with is the middle of its route.
            val around = drives.associateWith { d -> drives.filter { it.goes(d.aLat, d.aLon, d.bLat, d.bLon) }.toMutableSet() }
            val open = around.filterValues { it.size >= DAYS }.keys.toMutableSet()
            ahead(open.flatMapTo(HashSet()) { d -> around.getValue(d).map { it.id } })
            while (true) {
                check()
                val d = open.maxWithOrNull(compareBy({ around.getValue(it).size }, { it.start })) ?: break
                val mine = around.getValue(d)
                open -= d
                if (mine.size < DAYS) break
                if (!often(mine.map { Insights.dayOf(it.start, zone) })) continue
                val round = near(d.aLat, d.aLon, d.bLat, d.bLon)
                // Years of errands from home and back: where no drive has [DAYS] like it, there is no road to look for.
                if (round && mine.none { a -> alike.to(a, drives).count { it in mine } >= DAYS }) { around.values.forEach { it -= d }; continue }
                val roads = roads(mine.sortedByDescending { it.start }, alike)
                // From home and back again, only the road says which way it was.
                val found = if (round) roads.filter { r -> often(r.drives.map { Insights.dayOf(it.start, zone) }) }.map { listOf(it) } else listOf(roads)
                found.forEach { out += MyRoute(d.aLat, d.aLon, d.bLat, d.bLon, kind, it) }
                val gone = if (round && found.isEmpty()) setOf(d) else found.flatten().flatMap { it.drives }.toSet()
                open -= gone
                around.values.forEach { it -= gone }
            }
        }
        return out.sortedWith(compareByDescending<MyRoute> { it.drives.size }.thenByDescending { it.drives.firstOrNull()?.start ?: 0 })
    }

    /** The route [trip] is on, whether or not it is one yet: every drive between its two ends, its own road first. */
    suspend fun around(trip: RouteDrive, all: List<RouteDrive>, marks: List<RouteMark>, way: suspend (Long) -> Went): MyRoute {
        val near = all.filter { it.kind == trip.kind && it.goes(trip.aLat, trip.aLon, trip.bLat, trip.bLon) }.sortedByDescending { it.start }
        val alike = Alike(way)
        val mine = way(trip.id).course
        val (same, other) = near.partition { alike.same(trip, it) }
        val round = near(trip.aLat, trip.aLon, trip.bLat, trip.bLon)
        val said = together(marks).firstOrNull { l ->
            l.first().let { m -> m.kind == trip.kind && trip.goes(m.aLat, m.aLon, m.bLat, m.bLon) && (m.viaLat == null || m.viaLon == null || mine.passes(m.viaLat, m.viaLon, Course.ENDS_M)) }
        }.orEmpty()
        return MyRoute(trip.aLat, trip.aLon, trip.bLat, trip.bLon, trip.kind, listOf(road(same, mine, trip.id, way)) + if (round) emptyList() else roads(other, alike), said)
    }

    /** The point that tells [route] from other round trips; null for a way from one place to another. */
    fun via(route: MyRoute): Pair<Double, Double>? = if (route.round) route.roads.firstOrNull()?.course?.farthest(route.aLat, route.aLon) else null

    /** The same route marked on two devices before they met is one. */
    private fun together(marks: List<RouteMark>): List<List<RouteMark>> {
        val out = ArrayList<MutableList<RouteMark>>()
        for (m in marks.sortedWith(compareBy({ it.createdAt }, { it.uuid }))) {
            val same = out.firstOrNull { l ->
                val o = l.first()
                o.kind == m.kind && near(o.aLat, o.aLon, m.aLat, m.aLon) && near(o.bLat, o.bLon, m.bLat, m.bLon) &&
                    if (o.viaLat == null || o.viaLon == null || m.viaLat == null || m.viaLon == null) o.viaLat == null && m.viaLat == null else near(o.viaLat, o.viaLon, m.viaLat, m.viaLon)
            }
            if (same != null) same += m else out += mutableListOf(m)
        }
        return out
    }

    /** Which drives took the same roads. Every two are held against each other once, however often it is asked. */
    private class Alike(val way: suspend (Long) -> Went) {
        private val number = HashMap<Long, Int>()
        private val told = HashMap<Long, Boolean>()
        private val like = HashMap<Long, List<RouteDrive>>()

        suspend fun same(a: RouteDrive, b: RouteDrive): Boolean {
            if (a.id == b.id) return true
            val i = number.getOrPut(a.id) { number.size }
            val j = number.getOrPut(b.id) { number.size }
            val key = (minOf(i, j).toLong() shl 32) or maxOf(i, j).toLong()
            return told[key] ?: way(a.id).course.same(way(b.id).course).also { told[key] = it }
        }

        /** Those of [all] on the roads of [d], itself too: any two drives of one route begin, and end, within twice [Course.ENDS_M] of each other. */
        suspend fun to(d: RouteDrive, all: List<RouteDrive>): List<RouteDrive> = like[d.id] ?: all.filter {
            Geo.distance(it.aLat, it.aLon, d.aLat, d.aLon) <= 2 * Course.ENDS_M && Geo.distance(it.bLat, it.bLon, d.bLat, d.bLon) <= 2 * Course.ENDS_M && same(d, it)
        }.also { like[d.id] = it }
    }

    private suspend fun road(drives: List<RouteDrive>, course: Course, lead: Long, way: suspend (Long) -> Went) =
        RouteRoad(drives, course, drives.filter { way(it.id).patchy }.mapTo(HashSet()) { it.id }, lead)

    /** [drives] by the roads they took. Each road is told by a drive of middling length, so that one with a detour does not stand for the others. */
    private suspend fun roads(drives: List<RouteDrive>, alike: Alike): List<RouteRoad> {
        val left = drives.toMutableList()
        val out = ArrayList<RouteRoad>()
        while (left.isNotEmpty()) {
            val lead = left.sortedWith(compareBy({ it.distanceM }, { it.start })).let { it[it.size / 2] }
            val same = left.filter { alike.same(lead, it) }
            out += road(same, alike.way(lead.id).course, lead.id, alike.way)
            left -= same.toSet()
        }
        return out.sortedWith(compareByDescending<RouteRoad> { it.n }.thenByDescending { it.latest.start })
    }
}
