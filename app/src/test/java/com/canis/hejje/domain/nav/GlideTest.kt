package com.canis.hejje.domain.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

class GlideTest {
    private val lat0 = 12.9
    private val lon0 = 77.6
    private val kx = 110_540.0 * cos(Math.toRadians(lat0))
    private fun p(x: Double, y: Double) = lat0 + y / 110_540.0 to lon0 + x / kx
    private fun Glide.x() = (lon - lon0) * kx
    private fun Glide.y() = (lat - lat0) * 110_540.0
    private val frame = 1.0 / 60

    /** Runs [seconds] of frames; returns the longest and shortest move north per frame. */
    private fun Glide.run(seconds: Double, each: () -> Unit = {}): Pair<Double, Double> {
        var hi = -1e9; var lo = 1e9
        repeat((seconds / frame).toInt()) {
            val y0 = y(); step(frame); val d = y() - y0
            hi = maxOf(hi, d); lo = minOf(lo, d); each()
        }
        return hi to lo
    }

    @Test fun steadyDriving_movesTheSameEveryFrame() {
        val g = Glide()
        g.fix(listOf(p(0.0, 0.0)), 0f, 15f)
        for (s in 1..10) {
            val (hi, lo) = g.run(1.0)
            assertEquals(15 * frame, hi, 0.01); assertEquals(15 * frame, lo, 0.01)
            g.fix(listOf(p(0.0, 15.0 * s)), 0f, 15f)
        }
        assertEquals(150.0, g.y(), 1.0)
    }

    @Test fun gpsNoise_neverJumpsNorSlidesBack() {
        val g = Glide()
        g.fix(listOf(p(0.0, 0.0)), 0f, 10f)
        val noise = listOf(6.0, -7.0, 4.0, -8.0, 7.0, -5.0, 0.0, 8.0)
        noise.forEachIndexed { i, n ->
            val (hi, lo) = g.run(1.0)
            assertTrue("back by $lo", lo >= -1e-6)
            // 15 m between good and bad positions, yet no frame moves more than half a metre.
            assertTrue("jumped $hi", hi < 0.7)
            g.fix(listOf(p(-n / 2, 10.0 * (i + 1) + n)), 0f, 10f)
        }
    }

    @Test fun theRoadAhead_isFollowedRoundACorner() {
        val g = Glide()
        // North 20 m, then right.
        g.fix(listOf(p(0.0, 0.0), p(0.0, 20.0), p(100.0, 20.0)), 0f, 15f)
        var worst = 0.0
        var h = g.heading
        g.run(2.0) {
            worst = maxOf(worst, minOf(abs(g.x()), abs(g.y() - 20)))
            assertTrue("heading jumped", abs(Glide.angle(h, g.heading)) < 8); h = g.heading
        }
        assertTrue("left the road by $worst", worst < 1.0)
        assertEquals(10.0, g.x(), 1.0)
        assertTrue(g.heading > 80)
    }

    @Test fun standingStill_itStaysPut_andRests() {
        val g = Glide()
        g.fix(listOf(p(0.0, 0.0)), 30f, 0f)
        for (n in listOf(4.0, -6.0, 5.0)) { g.fix(listOf(p(n, n)), null, 0.2f); assertFalse(g.step(frame)) }
        assertEquals(0.0, hypot(g.x(), g.y()), 0.01)
        assertEquals(30.0, g.heading, 0.1)
    }

    @Test fun gpsLost_itDrivesOnBriefly_thenWaits() {
        val g = Glide()
        g.fix(listOf(p(0.0, 0.0)), 0f, 20f)
        g.run(10.0)
        assertEquals(60.0, g.y(), 1.0)
        assertFalse(g.step(frame))
        // Far away when it comes back: taken at once.
        g.fix(listOf(p(0.0, 400.0)), 0f, 20f)
        assertEquals(400.0, g.y(), 0.1)
    }

    @Test fun tip_endsAtTheVehicle() {
        val tail = listOf(p(0.0, 0.0), p(0.0, 30.0), p(0.0, 60.0))
        // Behind the newest position: cut there. Past it: drawn on.
        assertEquals(listOf(p(0.0, 0.0), p(0.0, 30.0), p(0.0, 45.0)), Glide.tip(tail, p(0.0, 45.0).first, lon0))
        assertEquals(tail + p(0.0, 70.0), Glide.tip(tail, p(0.0, 70.0).first, lon0))
        assertTrue(Glide.tip(emptyList(), lat0, lon0).isEmpty())
    }

    @Test fun inATunnel_itDrivesOnToTheOtherEnd_andNoFurther() {
        val g = Glide()
        g.fix(listOf(p(0.0, 0.0), p(0.0, 300.0), p(200.0, 300.0)), 0f, 20f, tunnel = true)
        g.run(20.0)
        assertEquals(100.0, g.x(), 2.0); assertEquals(300.0, g.y(), 1.0)
        g.run(20.0)
        assertEquals(200.0, g.x(), 2.0)
        assertFalse(g.step(frame))
    }

    @Test fun inATunnel_theCarsSpeed_stopsAndRestartsIt() {
        val g = Glide()
        g.fix(listOf(p(0.0, 0.0), p(0.0, 500.0)), 0f, 20f, tunnel = true)
        g.run(5.0)
        g.speed(0f); g.run(20.0)
        assertEquals(100.0, g.y(), 2.0)
        g.speed(10f); g.run(5.0)
        assertEquals(150.0, g.y(), 3.0)
    }
}
