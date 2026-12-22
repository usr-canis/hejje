package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DrivenRoadsTest {
    private val kx = 111_320.0 * Math.cos(Math.toRadians(13.0))

    /** A line through places given in metres east and north of one point, a point every 30 m, [wobble] m to the sides. */
    private fun line(vararg at: Pair<Double, Double>, wobble: Double = 0.0, seed: Int = 1): DrivenRoads.Line {
        val r = Random(seed)
        val pts = at.toList().zipWithNext().flatMap { (a, b) ->
            val n = (Math.hypot(b.first - a.first, b.second - a.second) / 30).toInt()
            List(n) { i -> a.first + (b.first - a.first) * i / n to a.second + (b.second - a.second) * i / n }
        } + at.last()
        fun off() = (r.nextDouble() * 2 - 1) * wobble
        return DrivenRoads.Line(DoubleArray(pts.size) { 13.0 + (pts[it].second + off()) / 110_540 }, DoubleArray(pts.size) { 77.0 + (pts[it].first + off()) / kx })
    }

    private fun drive(id: Long, vararg l: DrivenRoads.Line) = DrivenRoads.Drive(id, l.toList())

    @Test fun aRoad_isDrawnOnce_andKnowsHowOftenItWasDriven() {
        val once = DrivenRoads.of(listOf(drive(1, line(0.0 to 0.0, 5_000.0 to 0.0))))
        assertEquals(5_000.0, once.meters, 40.0); assertEquals(5_000.0, once.meters(0), 40.0)
        // Six drives with GPS a few metres off, half of them the other way.
        val six = (1L..6).map { drive(it, if (it % 2 == 0L) line(0.0 to 0.0, 5_000.0 to 0.0, wobble = 8.0, seed = it.toInt()) else line(5_000.0 to 0.0, 0.0 to 0.0, wobble = 8.0, seed = it.toInt())) }
        val r = DrivenRoads.of(six)
        assertEquals("wobbles make it a little longer", 5_000.0, r.meters, 500.0); assertEquals(1, r.roads.size); assertEquals(2, r.roads[0].level); assertEquals(6, r.drives)
    }

    @Test fun thereAndBack_isOneRoad_drivenOnce() {
        val r = DrivenRoads.of(listOf(drive(1, line(0.0 to 0.0, 4_000.0 to 0.0, 4_000.0 to 1_000.0, 4_010.0 to 0.0, 0.0 to 8.0))))
        assertEquals(5_000.0, r.meters, 260.0)
        assertTrue(r.roads.all { it.level == 0 })
    }

    @Test fun whereDrivesPart_eachRoadHasItsOwnCount_andTheyMeet() {
        val r = DrivenRoads.of(listOf(
            drive(1, line(0.0 to 0.0, 3_000.0 to 0.0, 3_000.0 to 2_000.0)), drive(2, line(0.0 to 0.0, 3_000.0 to 0.0, 3_000.0 to -2_000.0)),
        ))
        assertEquals("shared", 3_000.0, r.meters(1), 160.0); assertEquals("apart", 4_000.0, r.meters(0), 160.0)
        // No hole where the second drive leaves the first one's road.
        val branch = r.roads.single { it.lat.last() < 12.99 || it.lat.first() < 12.99 }
        assertTrue(Geo.distance(branch.lat[0], branch.lon[0], 13.0, 77.0 + 3_000 / kx) < 80)
    }

    @Test fun aCrossing_doesNotCountForTheRoadCrossed_andHairpinsStayWhole() {
        val cross = DrivenRoads.of(listOf(drive(1, line(0.0 to 0.0, 4_000.0 to 0.0)), drive(2, line(2_000.0 to -2_000.0, 2_000.0 to 2_000.0))))
        assertTrue(cross.roads.all { it.level == 0 }); assertEquals(8_000.0, cross.meters, 200.0); assertEquals(2, cross.roads.size)
        val pins = DrivenRoads.of(listOf(drive(1, line(0.0 to 0.0, 250.0 to 0.0, 250.0 to 40.0, 0.0 to 40.0, 0.0 to 80.0, 250.0 to 80.0, 1_500.0 to 80.0))))
        assertEquals("one unbroken line", 1, pins.roads.size)
    }

    @Test fun aRoadTouched_tellsWhoDroveThere() {
        val d = listOf(drive(7, line(0.0 to 0.0, 3_000.0 to 0.0)), drive(8, line(0.0 to 0.0, 3_000.0 to 0.0, 3_000.0 to 2_000.0)), drive(9, line(0.0 to 900.0, 2_000.0 to 900.0)))
        val roads = DrivenRoads.of(d)
        val s = DrivenRoads.touch(13.0 + 60 / 110_540.0, 77.0 + 1_000 / kx, 100.0, roads, d)!!
        assertEquals(listOf(7L, 8L), s.drives); assertEquals("on the road", 13.0, s.lat, 2e-4)
        assertNull(DrivenRoads.touch(13.0 + 400 / 110_540.0, 77.0 + 1_000 / kx, 100.0, roads, d))
    }

    @Test fun yearsOfDrives_areDoneInAMoment() {
        // 600 drives of 20 km over the same few roads.
        val d = (1L..600).map { drive(it, line(0.0 to (it % 12) * 700.0, 10_000.0 to (it % 12) * 700.0, 10_000.0 to 10_000.0, wobble = 6.0, seed = it.toInt())) }
        DrivenRoads.of(d.take(50))
        val t = System.nanoTime()
        val r = DrivenRoads.of(d)
        val ms = (System.nanoTime() - t) / 1_000_000
        println("roads of 600 drives: $ms ms, ${r.roads.size} pieces, ${r.roads.sumOf { it.lat.size }} points")
        assertTrue("$ms ms", ms < 8_000)
        assertTrue(r.meters < 170_000)
    }
}
