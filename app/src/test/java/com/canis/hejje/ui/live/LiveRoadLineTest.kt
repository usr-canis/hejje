package com.canis.hejje.ui.live

import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRoadLineTest {
    /** A road north for 300 m that bends east. */
    private val net = RoadNet(
        12.9, 77.6,
        listOf(RoadNet.Piece(0, "primary", "primary", 0, false, doubleArrayOf(0.0, 0.0, 200.0), doubleArrayOf(0.0, 300.0, 300.0))), emptyList(),
    )

    private fun line(ys: List<Double>): LiveRoadLine.Line {
        val l = LiveRoadLine().apply { setNet(net, setOf(TileKey.of(12.9, 77.6))) }
        val pts = ys.map { net.lat(it) to net.lon(4.0) } // 4 m beside the road
        return l.update(DoubleArray(pts.size - 1) { pts[it].first }, DoubleArray(pts.size - 1) { pts[it].second }, pts.last())
    }

    @Test fun theRoadAhead_startsAtTheVehicle_andGoesItsWay() {
        val north = line((0..12).map { it * 20.0 })
        assertEquals(north.onRoad, north.ahead.first())
        assertEquals(0.0, net.x(north.onRoad!!.second), 0.1)
        // Up to the bend, then round it.
        assertEquals(listOf(240.0, 300.0, 300.0), north.ahead.map { net.y(it.first) }.map { Math.round(it).toDouble() })
        assertEquals(90.0, net.x(north.ahead.last().second), 1.0) // 150 m on in all
        // Driven the other way, the way ahead is back down.
        val south = line((12 downTo 5).map { it * 20.0 })
        assertEquals(0.0, net.y(south.ahead.last().first), 0.1)
    }

    @Test fun offRoad_thereIsNoRoadAhead() {
        val l = LiveRoadLine().apply { setNet(net, emptySet()) }
        val r = l.update(DoubleArray(5) { net.lat(it * 20.0) }, DoubleArray(5) { net.lon(-90.0) }, net.lat(100.0) to net.lon(-90.0))
        assertTrue(r.onRoad == null && r.ahead.isEmpty())
    }

    /** The whole drive, position by position: the line only ever runs on the roads, also where its older part ends. */
    @Test fun aLongDrive_staysOnTheRoads_atEveryMoment() {
        val roads = RoadNet(
            12.9, 77.6,
            listOf(
                RoadNet.Piece(0, "primary", "primary", 0, false, doubleArrayOf(0.0, 1000.0), doubleArrayOf(0.0, 0.0)),
                RoadNet.Piece(1, "minor", "minor", 0, false, doubleArrayOf(1000.0, 1000.0), doubleArrayOf(0.0, 1500.0)),
                RoadNet.Piece(2, "service", "service", 0, false, doubleArrayOf(0.0, 980.0), doubleArrayOf(12.0, 12.0)),
            ), emptyList(),
        )
        val l = LiveRoadLine().apply { setNet(roads, emptySet()) }
        val r = kotlin.random.Random(4)
        val path = (0..160).map { val s = it * 15.0; if (s < 1000) s to 0.0 else 1000.0 to s - 1000 }
            .map { (x, y) -> roads.lat(y + r.nextDouble(-4.0, 4.0)) to roads.lon(x + r.nextDouble(-4.0, 4.0)) }
        for (n in 10..path.size) {
            val pts = path.take(n)
            val out = l.update(DoubleArray(n) { pts[it].first }, DoubleArray(n) { pts[it].second }, null).points
            for (i in 1 until out.size) for (k in 0..4) {
                val x = roads.x(out[i - 1].second + (out[i].second - out[i - 1].second) * k / 4)
                val y = roads.y(out[i - 1].first + (out[i].first - out[i - 1].first) * k / 4)
                assertTrue("after $n points: off the roads at $x, $y", roads.near(x, y, 1.0).isNotEmpty())
            }
        }
    }

    /** At the end of a piece of road, the way ahead is the road that goes on straightest. */
    @Test fun theRoadAhead_goesOnOverTheNextPiece() {
        val roads = RoadNet(
            12.9, 77.6,
            listOf(
                RoadNet.Piece(0, "a", "primary", 0, false, doubleArrayOf(0.0, 0.0), doubleArrayOf(0.0, 100.0)),
                RoadNet.Piece(1, "side", "minor", 0, false, doubleArrayOf(0.0, 200.0), doubleArrayOf(100.0, 100.0)),
                RoadNet.Piece(2, "b", "primary", 0, false, doubleArrayOf(10.0, 0.0), doubleArrayOf(300.0, 100.0)),
            ), emptyList(),
        )
        val l = LiveRoadLine().apply { setNet(roads, emptySet()) }
        val r = l.update(DoubleArray(5) { roads.lat(it * 20.0) }, DoubleArray(5) { roads.lon(0.0) }, null)
        assertEquals(230.0, roads.y(r.ahead.last().first), 2.0)
    }

    /** Drifting GPS at a tunnel: the line waits at the last good place, then is drawn through the tunnel. */
    @Test fun driftAtATunnel_isLeftOut_andTheWayAheadComesOutOfIt() {
        val roads = RoadNet(
            12.9, 77.6,
            listOf(
                RoadNet.Piece(0, "primary", "primary", 0, false, doubleArrayOf(0.0, 500.0), doubleArrayOf(0.0, 0.0)),
                RoadNet.Piece(1, "primary|tunnel|", "primary", 0, false, doubleArrayOf(500.0, 1300.0), doubleArrayOf(0.0, 0.0), -1),
                RoadNet.Piece(2, "primary", "primary", 0, false, doubleArrayOf(1300.0, 2500.0), doubleArrayOf(0.0, 0.0)),
            ), emptyList(),
        )
        val road = (0..32).map { it * 15.0 to 0.0 }
        val drift = (1..45).map { 480 + it * 8.0 to -30 - it * 4.0 }
        val out = (0..60).map { 1320 + it * 15.0 to 0.0 }
        fun at(pts: List<Pair<Double, Double>>, l: LiveRoadLine) = l.update(
            DoubleArray(pts.size) { roads.lat(pts[it].second) }, DoubleArray(pts.size) { roads.lon(pts[it].first) }, null, FloatArray(pts.size) { if (pts[it].second == 0.0) 6f else 35f },
        )
        val l = LiveRoadLine().apply { setNet(roads, emptySet()) }
        val before = at(road, l)
        assertTrue(before.tunnel && !before.held)
        assertEquals(1430.0, roads.x(before.ahead.last().second), 3.0)
        val all = road + drift + out
        for (n in road.size + 1..all.size) {
            val r = at(all.take(n), l)
            assertTrue("after $n: drew the drift", r.points.all { kotlin.math.abs(roads.y(it.first)) < 1 })
            // Close to the road the first drifting ones still count as on it.
            if (n in road.size + 12..road.size + drift.size) {
                assertTrue("after $n: not held", r.held)
                // The map opened just now still has a vehicle to show, and it is on the road.
                val shown = LiveViewModel.whereHeld(r, null, 0)!!
                assertEquals(r.points.last(), shown.lat to shown.lon)
            }
        }
        val end = at(all, l)
        assertFalse(end.held)
        assertEquals(2220.0, roads.x(end.points.last().second), 1.0)
    }
}
