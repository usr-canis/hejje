package com.canis.hejje.auto

import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import org.junit.Assert.assertEquals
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
        assertTrue(net.x(north.ahead.last().second) > 100)
        // Driven the other way, the way ahead is back down.
        val south = line((12 downTo 5).map { it * 20.0 })
        assertEquals(0.0, net.y(south.ahead.last().first), 0.1)
    }

    @Test fun offRoad_thereIsNoRoadAhead() {
        val l = LiveRoadLine().apply { setNet(net, emptySet()) }
        val r = l.update(DoubleArray(5) { net.lat(it * 20.0) }, DoubleArray(5) { net.lon(-90.0) }, net.lat(100.0) to net.lon(-90.0))
        assertTrue(r.onRoad == null && r.ahead.isEmpty())
    }
}
