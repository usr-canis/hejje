package com.canis.hejje.domain

import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable

/**
 * What is known of a drive beyond its recording: the kinds of road, the landscapes, what others recorded along it,
 * the weather and the land's colours. Worked out or fetched once after the trip is saved and kept with it for good,
 * so it is there in ten years too, without internet and without the services it came from.
 */
object Extras {
    const val ROAD = "road"
    const val LAND = "land"
    const val WILD = "wild"
    const val WEATHER = "weather"
    const val GROUND = "ground"
    val KINDS = listOf(ROAD, LAND, WILD, WEATHER, GROUND)

    /** Raise when any of them is worked out better: every trip is then done again, and keeps what it has until then. */
    const val VERSION = 1

    /** Not looked at yet: not the same as [NOTHING]. */
    const val WAITING = 0
    const val DONE = 1
    /** Looked at, and there was nothing. */
    const val NOTHING = 2
    /** This trip's drive cannot be read, so nothing can be worked out. */
    const val UNREADABLE = 3

    /** A part of a drive, by the time of the recording, of which [v] is known. [m]: metres driven in it. */
    @Serializable
    data class Span(val from: Long, val to: Long, val v: String, val m: Double)

    const val CITY = "city"
    const val HIGHWAY = "highway"
    const val MAIN = "main"
    const val SMALL = "small"
    val ROADS = listOf(CITY, HIGHWAY, MAIN, SMALL)
    /** Driven, but not known where on: private places, no road near, or no GPS. */
    const val UNKNOWN = ""

    /** Only what lies from [from] to [to]: a trip that was cut shows its own part of what was found before. */
    fun clip(spans: List<Span>, from: Long, to: Long): List<Span> = spans.mapNotNull { s ->
        val a = max(s.from, from); val b = min(s.to, to)
        if (b <= a) null else if (a == s.from && b == s.to) s else Span(a, b, s.v, s.m * (b - a) / (s.to - s.from))
    }

    /** Metres of each value, in the order of [ROADS] or of first appearance. */
    fun sums(spans: List<Span>): Map<String, Double> = LinkedHashMap<String, Double>().also { out -> spans.forEach { out.merge(it.v, it.m, Double::plus) } }

    /** Neighbours with the same value are one. */
    fun joined(spans: List<Span>): List<Span> {
        val out = ArrayList<Span>()
        for (s in spans.sortedBy { it.from }) {
            val last = out.lastOrNull()
            if (last != null && last.v == s.v) out[out.size - 1] = Span(last.from, max(last.to, s.to), s.v, last.m + s.m) else out += s
        }
        return out
    }

    /** A place on the drive, with the metres driven since the one before, at [t]. */
    private class Step(val t: Long, val lat: Double, val lon: Double, val m: Double)

    /** The drive in steps of about [every] metres; their metres add up to the trip's own distance. */
    private fun steps(s: Segment, every: Double): List<Step> {
        val r = s.data.route
        val p = s.data.profile
        if (r.size < 2) return emptyList()
        val sum = DoubleArray(p.size + 1)
        for (i in 0 until p.size) sum[i + 1] = sum[i] + p.dist[i]
        fun driven(ms: Double): Double {
            if (p.size == 0) return 0.0
            val w = (ms / p.stepMs).coerceIn(0.0, p.size.toDouble())
            val i = w.toInt().coerceAtMost(p.size - 1)
            return sum[i] + (w - i) * p.dist[i]
        }
        val out = ArrayList<Step>()
        var before = 0.0
        for (i in 0 until r.size) {
            if (i > 0) {
                val n = (Geo.distance(r.lat[i - 1], r.lon[i - 1], r.lat[i], r.lon[i]) / every).toInt().coerceAtMost(400)
                for (k in 1..n) {
                    val f = k.toDouble() / (n + 1)
                    val t = (r.t[i - 1] + f * (r.t[i] - r.t[i - 1])) * 1000
                    val d = driven(t)
                    out += Step(s.start + t.toLong(), r.lat[i - 1] + f * (r.lat[i] - r.lat[i - 1]), r.lon[i - 1] + f * (r.lon[i] - r.lon[i - 1]), d - before)
                    before = d
                }
            }
            val d = if (i == r.size - 1) sum[p.size] else driven(r.t[i] * 1000.0)
            out += Step(s.start + r.t[i] * 1000L, r.lat[i], r.lon[i], d - before)
            before = d
        }
        return out
    }

    /** Each step's value, made into parts that follow on each other. A step stands for the way that led to it. */
    private fun spans(s: Segment, steps: List<Step>, value: List<String>): List<Span> {
        if (steps.isEmpty()) return emptyList()
        val out = ArrayList<Span>()
        var from = s.start
        var m = 0.0
        for (i in steps.indices) {
            m += steps[i].m
            if (i < steps.size - 1 && value[i + 1] == value[i]) continue
            val to = if (i == steps.size - 1) max(s.end, from + 1) else max(steps[i].t, from + 1)
            out += Span(from, to, value[i], m)
            from = to; m = 0.0
        }
        return out
    }

    /** Runs shorter than [least] metres between two longer ones are noise (a flyover crossed, a dot of the picture). */
    private fun settled(steps: List<Step>, value: List<String>, least: Double): List<String> {
        class Run(val a: Int, var b: Int, var v: String, var m: Double)
        val runs = ArrayList<Run>()
        for (i in value.indices) {
            val last = runs.lastOrNull()
            if (last != null && last.v == value[i]) { last.b = i; last.m += steps[i].m } else runs += Run(i, i, value[i], steps[i].m)
        }
        for (i in 1 until runs.size - 1) if (runs[i].m < least && runs[i].v != UNKNOWN) {
            val a = runs[i - 1]; val b = runs[i + 1]
            // Taken for what it lies between; between two different ones, for the first.
            if (a.v != UNKNOWN || b.v != UNKNOWN) runs[i].v = if (a.v != UNKNOWN) a.v else b.v
        }
        return ArrayList<String>(value.size).also { out -> runs.forEach { r -> repeat(r.b - r.a + 1) { out += r.v } } }
    }

    /**
     * The kinds of road of [s]: the city wherever [town] says so, outside it by the class of the road under
     * the wheels. Where no road is near it is [UNKNOWN], as it is in [hidden] places: nothing is asked for there.
     */
    fun roads(s: Segment, net: RoadNet, hidden: List<Zone>, town: (Double, Double) -> Boolean): List<Span> {
        val steps = steps(s, STEP_M)
        if (steps.isEmpty()) return emptyList()
        var kind: String? = null
        val value = steps.map { p ->
            if (PrivacyZones.inside(p.lat, p.lon, hidden)) { kind = null; return@map UNKNOWN }
            val near = net.near(net.x(p.lon), net.y(p.lat), NEAR_M)
            // The road it was on, as long as that one is about as near: others cross it.
            val best = near.firstOrNull()
            val hit = near.firstOrNull { it.piece.kind == kind && it.d <= (best?.d ?: 0.0) + SAME_M } ?: best
            kind = hit?.piece?.kind
            when {
                hit == null -> UNKNOWN
                town(p.lat, p.lon) -> CITY
                hit.piece.cls in setOf("motorway", "trunk", "primary") -> HIGHWAY
                hit.piece.cls in setOf("secondary", "tertiary") -> MAIN
                else -> SMALL
            }
        }
        return spans(s, steps, settled(steps, value, SHORT_M))
    }

    /** The landscapes [s] crossed. Between two of them the map often names nothing: that stays [UNKNOWN]. */
    fun landscapes(s: Segment, all: List<Reserve>): List<Span> {
        val steps = steps(s, 250.0)
        if (steps.isEmpty()) return emptyList()
        val r = s.data.route
        val box = DriveLight.Box(r.lat.min(), r.lon.min(), r.lat.max(), r.lon.max())
        val near = all.filter { it.bounds.let { b -> b.south <= box.north && b.north >= box.south && b.west <= box.east && b.east >= box.west } }
        return spans(s, steps, settled(steps, steps.map { p -> Reserves.at(p.lat, p.lon, near)?.name ?: UNKNOWN }, 1_000.0))
    }

    /** One of them as the trip page lists it: from [fromM] to [toM] metres into the drive. */
    class Crossed(val name: String, val fromM: Double, val toM: Double)

    /** The landscapes in the order they were crossed. Leaving one for a moment does not make it two. */
    fun crossed(spans: List<Span>): List<Crossed> {
        val out = ArrayList<Crossed>()
        var at = 0.0
        for (s in joined(spans)) {
            val to = at + s.m
            val last = out.lastOrNull()
            if (s.v != UNKNOWN) {
                if (last != null && last.name == s.v && at - last.toM < GAP_M) out[out.size - 1] = Crossed(s.v, last.fromM, to)
                else if (s.m >= LEAST_M) out += Crossed(s.v, at, to)
            }
            at = to
        }
        return out
    }

    /** Whether a trip is long enough for its landscapes to be worth a section. */
    fun long(distanceM: Double) = distanceM >= LONG_M

    /** The squares of the road map that hold a private place: never asked for. */
    fun isPrivate(k: TileKey, hidden: List<Zone>): Boolean {
        if (hidden.isEmpty()) return false
        val west = TileKey.lon(k.x.toDouble()); val east = TileKey.lon(k.x + 1.0)
        val north = TileKey.lat(k.y.toDouble()); val south = TileKey.lat(k.y + 1.0)
        return hidden.any { z ->
            val dy = (z.lat - z.lat.coerceIn(south, north)) * 110_540.0
            val dx = (z.lon - z.lon.coerceIn(west, east)) * 111_320.0 * cos(Math.toRadians(z.lat))
            dx * dx + dy * dy <= z.radiusM * z.radiusM
        }
    }

    /** Something saved on another device or in a backup is worth taking instead of what is [here] for a trip from [start] to [end]. */
    fun better(new: Saved, here: Saved?, start: Long, end: Long): Boolean {
        if (new.state == WAITING) return false
        if (here == null || here.state == WAITING || here.state == UNREADABLE && new.state != UNREADABLE) return true
        val a = new.fits(start, end); val b = here.fits(start, end)
        // What was found is worth more than that nothing was.
        if (a && b && setOf(new.state, here.state) == setOf(DONE, NOTHING)) return if (new.state == DONE) new.version >= here.version else new.version > here.version
        return if (a != b) a else if (new.version != here.version) new.version > here.version else here.again > 0 && new.again == 0L
    }

    private const val STEP_M = 25.0
    private const val NEAR_M = 25.0
    private const val SAME_M = 6.0
    private const val SHORT_M = 250.0
    private const val GAP_M = 5_000.0
    private const val LEAST_M = 1_000.0
    const val LONG_M = 100_000.0
}

/**
 * What is saved of one kind for a trip. [from] and [to]: the times of the drive it was worked out for. [again]: when to
 * look once more, for what was not final yet (0: never). [body] is JSON, null when there is none.
 */
@Serializable
data class Saved(
    val kind: String, val state: Int, val source: String = "", val fetchedAt: Long = 0, val version: Int = 0,
    val from: Long = 0, val to: Long = 0, val again: Long = 0, val body: String? = null,
) {
    /** Whether it speaks of the whole drive as it is now. The wild parts are measured, so those must fit exactly. */
    fun fits(start: Long, end: Long) = if (kind == Extras.WILD) from == start && to == end else from <= start && to >= end

    fun due(start: Long, end: Long, now: Long) = state == Extras.WAITING || version < Extras.VERSION || again in 1..now || !fits(start, end)
}

/** The wild parts of a drive as they are kept. */
@Serializable
class SavedWild(val month: Int, val places: List<Place>) {
    @Serializable
    class Kind(val name: String, val sci: String, val animal: String, val count: Int)

    @Serializable
    class Place(
        val t: List<Long>, val lat: List<Double>, val lon: List<Double>, val km: Double, val land: String, val reserve: String? = null,
        val near: List<Kind> = emptyList(), val hidden: List<Kind> = emptyList(), val years: List<Int> = emptyList(), val mark: String? = null,
        val name: String? = null, val spotLat: List<Double> = emptyList(), val spotLon: List<Double> = emptyList(),
    )
}

/** How kinds of road, landscapes and wild land add up over many drives, for Insights. */
class ExtraSums(
    /** Metres of each of [Extras.ROADS]. */ val roads: Map<String, Double>,
    /** With what has no name on that map ([Extras.UNKNOWN]), if anything has one. */ val lands: List<Entry>, val wild: List<Entry>,
    /** Trips whose roads are known, and those still waiting. */ val known: Int, val waiting: Int,
) {
    /** A landscape, a reserve or a kind of wild land ([reserve] false), with the drives through it. */
    class Entry(val name: String, val m: Double, val ids: Set<Long>, val reserve: Boolean = true)

    companion object {
        /** One drive's part in it. */
        class Trip(val id: Long, val roads: List<Extras.Span>?, val lands: List<Extras.Span>, val wild: List<SavedWild.Place>)

        fun of(trips: List<Trip>): ExtraSums {
            val roads = LinkedHashMap<String, Double>()
            Extras.ROADS.forEach { roads[it] = 0.0 }
            trips.forEach { t -> t.roads?.forEach { if (it.v in roads) roads.merge(it.v, it.m, Double::plus) } }
            fun entries(all: List<Triple<Pair<String, Boolean>, Double, Long>>) = all.groupBy { it.first }.map { (k, l) -> Entry(k.first, l.sumOf { it.second }, l.map { it.third }.toSet(), k.second) }.sortedByDescending { it.m }
            return ExtraSums(
                roads, entries(trips.flatMap { t -> t.lands.map { Triple(it.v to true, it.m, t.id) } }).takeIf { l -> l.any { it.name != Extras.UNKNOWN } }.orEmpty(),
                entries(trips.flatMap { t -> t.wild.map { p -> Triple((p.reserve ?: p.land) to (p.reserve != null), p.km * 1000, t.id) } }),
                trips.count { it.roads != null }, trips.count { it.roads == null },
            )
        }
    }
}
