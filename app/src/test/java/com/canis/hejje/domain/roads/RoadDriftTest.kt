package com.canis.hejje.domain.roads

import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Simplifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** Drives over real streets with GPS that drifts, as between buildings: the line must not go back and forth or hop off the road. */
class RoadDriftTest {
    private val key = TileKey(11724, 7599)
    private val net = RoadNet.build(
        mapOf(key to javaClass.getResource("/roads/14-11724-7599.pbf")!!.readBytes()), TileKey.lat(key.y + 0.5), TileKey.lon(key.x + 0.5), bicycle = false,
    )

    /** What 40 drives came to: turns back that were not driven, times it left the roads, and its length against the true one. */
    private class Result(val back: Int, val off: Int, val length: Double)

    private fun turnsBack(x: List<Double>, y: List<Double>): Int {
        var n = 0
        var last = Double.NaN
        for (i in 1 until x.size) {
            val dx = x[i] - x[i - 1]; val dy = y[i] - y[i - 1]
            if (hypot(dx, dy) < 0.5) continue
            val a = Math.toDegrees(atan2(dx, dy))
            if (!last.isNaN() && abs(((a - last) % 360 + 540) % 360 - 180) > 100) n++
            last = a
        }
        return n
    }

    private fun drives(drift: Double, acc: Float): Result {
        val r = Random(5)
        var drives = 0; var tries = 0; var back = 0; var off = 0; var driven = 0.0; var drawn = 0.0
        while (drives < 40 && tries++ < 3000) {
            val p = net.pieces[r.nextInt(net.pieces.size)]
            if (p.cls == "service" || p.length < 60) continue
            val at = net.pointAt(p, 30.0)
            val from = net.near(at.first, at.second, 0.5).firstOrNull { it.piece.id == p.id } ?: continue
            val goal = net.near(from.px + r.nextDouble() * 1800 - 900, from.py + r.nextDouble() * 1800 - 900, 40.0).firstOrNull { it.piece.cls != "service" } ?: continue
            val way = net.ways(from, listOf(goal), 3000.0)[0] ?: continue
            if (way.length < 700 || way.against > 0) continue
            drives++
            val path = way.legs.flatMap { listOf(net.pointAt(it.piece, it.from)) + net.shape(it.piece, it.from, it.to) + net.pointAt(it.piece, it.to) }
                .fold(ArrayList<Pair<Double, Double>>()) { o, q -> if (o.isEmpty() || hypot(o.last().first - q.first, o.last().second - q.second) > 1) o += q; o }
            // One fix a second at 9 m/s; the error wanders slowly, as real GPS does.
            val x = ArrayList<Double>(); val y = ArrayList<Double>()
            var ex = 0.0; var ey = 0.0; var d = 0.0
            val step = drift * sqrt(1 - 0.95 * 0.95)
            for (i in 0 until path.size - 1) {
                val (ax, ay) = path[i]; val (bx, by) = path[i + 1]
                val l = hypot(bx - ax, by - ay)
                while (d < l) {
                    ex = 0.95 * ex + step * r.nextGaussian(); ey = 0.95 * ey + step * r.nextGaussian()
                    x += ax + (bx - ax) * d / l + ex + r.nextGaussian(); y += ay + (by - ay) * d / l + ey + r.nextGaussian()
                    d += 9.0
                }
                d -= l
            }
            // Stored and matched the way a trip is: simplified, then a point every 20 m.
            val keep = Simplifier.simplify(x.toDoubleArray(), y.toDoubleArray(), 4.0)
            val pts = ArrayList<MatchPoint>()
            for (j in keep.indices) {
                val a = keep[j]; val b = keep.getOrNull(j + 1)
                val n = if (b == null) 0 else (hypot(x[b] - x[a], y[b] - y[a]) / 20).toInt()
                for (k in 0..n) {
                    val f = k / (n + 1.0)
                    val c = b ?: a
                    pts += MatchPoint(net.lat(y[a] + f * (y[c] - y[a])), net.lon(x[a] + f * (x[c] - x[a])), a + f * (c - a), 9f, acc)
                }
            }
            val m = RoadMatcher.match(pts, net)
            driven += way.length; drawn += m.lengths().first
            back += max(0, turnsBack(m.lon.map(net::x), m.lat.map(net::y)) - turnsBack(path.map { it.first }, path.map { it.second }))
            off += (1 until m.size).count { !m.onRoad[it] && m.onRoad[it - 1] }
        }
        assertEquals(40, drives)
        return Result(back, off, drawn / driven)
    }

    @Test
    fun driftingGps_drawsACleanLine() {
        val good = drives(7.0, 11f)
        println("drift 7 m: ${good.back} back, ${good.off} off, length ${good.length}")
        assertTrue("back ${good.back}", good.back <= 19)
        val vague = drives(12.0, 19f)
        println("drift 12 m: ${vague.back} back, ${vague.off} off, length ${vague.length}")
        assertTrue("back ${vague.back}", vague.back <= 24)
        assertTrue("off ${vague.off}", vague.off <= 7)
        assertEquals(1.0, vague.length, 0.02)
        val old = drives(12.0, Float.NaN) // trips from before the accuracy was kept
        println("drift 12 m, not known: ${old.back} back, ${old.off} off, length ${old.length}")
        assertTrue("back ${old.back}", old.back <= 38)
        assertTrue("off ${old.off}", old.off <= 32)
    }
}
