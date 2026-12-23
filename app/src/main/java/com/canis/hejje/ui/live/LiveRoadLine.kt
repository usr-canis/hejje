package com.canis.hejje.ui.live

import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.roads.MatchPoint
import com.canis.hejje.domain.roads.Matched
import com.canis.hejje.domain.roads.RoadMatcher
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import kotlin.math.cos
import kotlin.math.sin

/**
 * The drive so far on the live map, along the roads: the recent part is matched again with each
 * new position, older parts are kept as matched. Where no road fits (or before the road tiles
 * are on the phone) the GPS line is drawn. Safe to use from two threads: the matching runs off the
 * main one.
 */
internal class LiveRoadLine {
    @Volatile private var net: RoadNet? = null
    /** The tiles [net] was built from. */
    @Volatile var keys: Set<TileKey> = emptySet()
        private set
    private val frozen = ArrayList<Pair<Double, Double>>()
    /** How many trace points [frozen] stands for. */
    private var frozenCount = 0
    /** The kind of road [frozen] ends on: the line goes on from exactly there. Null: off-road. */
    private var frozenKind: String? = null
    private var firstLat = Double.NaN
    private var firstLon = Double.NaN
    private var lastSize = 0

    /** The line to draw, and where the vehicle is on the road (null: off-road or not known). */
    class Line(
        val points: List<Pair<Double, Double>>, val onRoad: Pair<Double, Double>?,
        /** The road from [onRoad] on, the way the vehicle goes (empty when not known). */
        val ahead: List<Pair<Double, Double>> = emptyList(),
        /** The road ahead is, or soon goes into, a tunnel. */
        val tunnel: Boolean = false,
        /** The newest positions are weak GPS off the road: not to be believed. The line ends before them. */
        val held: Boolean = false,
    )

    /** The tiles around [lat], [lon] that the matching needs. */
    fun wanted(lat: Double, lon: Double): Set<TileKey> {
        val c = TileKey.of(lat, lon)
        return (-1..1).flatMap { dx -> (-1..1).map { dy -> TileKey(c.x + dx, c.y + dy) } }.toSet()
    }

    @Synchronized fun setNet(n: RoadNet, from: Set<TileKey>) {
        net = n
        keys = from
    }

    /** The road at this place, by its name or number; [keep], the one so far, unless another is clearly nearer. */
    fun nameAt(lat: Double, lon: Double, keep: String? = null): String? = net?.let { it.nameAt(it.x(lon), it.y(lat), null, keep) }

    /** Whether there are road shapes to tell a name from. */
    val known: Boolean get() = net != null

    @Synchronized fun reset() {
        frozen.clear(); frozenCount = 0; frozenKind = null; firstLat = Double.NaN; firstLon = Double.NaN; lastSize = 0
    }

    /** The line for the trace [lat], [lon] (a point every few metres) ending at the vehicle [now]. */
    @Synchronized fun update(lat: DoubleArray, lon: DoubleArray, now: Pair<Double, Double>?, acc: FloatArray = FloatArray(0), nowAcc: Float = Float.NaN): Line {
        val n = lat.size
        // The trace was thinned out (a long drive) or restarted: match it afresh.
        if (n < lastSize || (n > 0 && (lat[0] != firstLat || lon[0] != firstLon))) reset()
        if (n > 0) { firstLat = lat[0]; firstLon = lon[0] }
        lastSize = n
        val m = net
        val raw = ArrayList<Fix>(n + 1)
        for (i in 0 until n) raw += Fix(lat[i] to lon[i], if (acc.size == n) acc[i] else Float.NaN)
        now?.let { raw += Fix(it, nowAcc) }
        if (m == null || raw.size < 2) return Line(raw.map { it.at }, null)

        // Freeze all but the last [WINDOW] points once the window is long.
        if (raw.size - frozenCount > WINDOW * 2) {
            // Matched together with what follows, so that the cut is on the right road.
            val part = raw.subList(frozenCount, raw.size)
            val r = match(part, m)
            // Not into a stretch without believable GPS that has not come back on the road yet.
            val upto = minOf(raw.size - WINDOW, frozenCount + 1 + (heldAfter(part, r, m) ?: raw.size))
            val cut = (0 until r.size).lastOrNull { r.src[it] in 0..(upto - 1 - frozenCount) }
            if (cut != null && cut > 0) {
                for (k in (if (frozen.isEmpty()) 0 else 1)..cut) frozen += r.lat[k] to r.lon[k]
                frozenKind = r.pieceOf[r.src[cut]].takeIf { it >= 0 }?.let { m.pieces[it].kind }
                frozenCount += r.src[cut] // the last frozen point starts the next window
            }
        }
        val end = line(raw.subList(frozenCount, raw.size), m)
        val tail = end.points
        val out = ArrayList<Pair<Double, Double>>(frozen.size + tail.size)
        out += frozen
        out += if (frozen.isNotEmpty() && tail.isNotEmpty()) tail.drop(1) else tail
        return Line(out, end.onRoad, end.ahead, end.tunnel, end.held)
    }

    private class Fix(val at: Pair<Double, Double>, val acc: Float)

    private fun match(pts: List<Fix>, net: RoadNet): Matched {
        // The trace has no times: a steady pace stands in (the matcher only needs their order and spacing).
        var t = 0.0
        val mp = ArrayList<MatchPoint>(pts.size)
        for (i in pts.indices) {
            // The first point is where the older part of the line ended.
            val (lat, lon) = if (i == 0) frozen.lastOrNull() ?: pts[0].at else pts[i].at
            if (i > 0) t += Geo.distance(mp[i - 1].lat, mp[i - 1].lon, lat, lon) / PACE
            mp += MatchPoint(lat, lon, t, PACE.toFloat(), pts[i].acc)
        }
        return RoadMatcher.match(mp, net, frozenKind)
    }

    private fun line(pts: List<Fix>, net: RoadNet): Line {
        if (pts.size < 2) return Line(pts.map { it.at }, null)
        val r = match(pts, net)
        heldAfter(pts, r, net)?.let { k ->
            val upto = (0 until r.size).last { r.src[it] == k }
            return Line((0..upto).map { r.lat[it] to r.lon[it] }, null, held = true)
        }
        val line = (0 until r.size).map { r.lat[it] to r.lon[it] }
        val last = r.size - 1
        val on = if (last >= 0 && r.pieceOf.last() >= 0 && r.src[last] == pts.size - 1) line[last] else null
        if (on == null) return Line(line, null)
        val (ahead, tunnel) = ahead(net, r.pieceOf.last(), line) ?: return Line(line, on)
        return Line(line, on, ahead, tunnel)
    }

    /**
     * The last point on a road when everything after it is off the road and not to be believed: weak
     * GPS for a short while, or any but good GPS where that road goes into a tunnel. Else null.
     */
    private fun heldAfter(pts: List<Fix>, r: Matched, net: RoadNet): Int? {
        val k = r.pieceOf.indexOfLast { it >= 0 }
        if (k < 1 || k == pts.size - 1 || (0 until r.size).none { r.src[it] == k }) return null
        val off = pts.subList(k + 1, pts.size)
        val metres = (k + 1 until pts.size).sumOf { Geo.distance(pts[it - 1].at.first, pts[it - 1].at.second, pts[it].at.first, pts[it].at.second) }
        if (metres < RoadMatcher.MAX_WEAK_RUN && off.all { it.acc >= RoadMatcher.WEAK_ACC }) return k
        if (metres > MAX_TUNNEL_RUN || off.any { it.acc <= RoadMatcher.GOOD_ACC }) return null
        val line = (0..(0 until r.size).last { r.src[it] == k }).map { r.lat[it] to r.lon[it] }
        return k.takeIf { ahead(net, r.pieceOf[k], line)?.second == true }
    }

    /** The road the line ends on, from there on for [AHEAD_M] and through any tunnel, and whether there is one. */
    private fun ahead(net: RoadNet, piece: Int, line: List<Pair<Double, Double>>): Pair<List<Pair<Double, Double>>, Boolean>? {
        val end = line.last()
        val x = net.x(end.second); val y = net.y(end.first)
        val hit = net.near(x, y, 3.0).firstOrNull { it.piece.id == piece } ?: return null
        // Which way along it: as the line came, or the only way allowed.
        val from = line.lastOrNull { Geo.distance(it.first, it.second, end.first, end.second) > 5.0 } ?: return null
        val b = Math.toRadians(hit.bearing)
        val up = if (hit.piece.oneway != 0) hit.piece.oneway > 0 else (x - net.x(from.second)) * sin(b) + (y - net.y(from.first)) * cos(b) >= 0
        val way = net.ahead(hit, up, AHEAD_M)
        val metres = (1 until way.size).sumOf { kotlin.math.hypot(way[it].first - way[it - 1].first, way[it].second - way[it - 1].second) }
        val tunnel = hit.piece.tunnel || metres > AHEAD_M + 5 // tunnels come on top
        return way.map { (px, py) -> net.lat(py) to net.lon(px) } to tunnel
    }

    private companion object {
        /** Trace points matched again with each update (about 600 m). */
        const val WINDOW = 40
        const val PACE = 10.0
        const val AHEAD_M = 150.0
        const val MAX_TUNNEL_RUN = 3_000.0
    }
}
