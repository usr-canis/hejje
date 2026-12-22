package com.canis.hejje.ui.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundTripTest {
    private val route = MapRoute(doubleArrayOf(12.9, 12.0, 11.9, 12.901), doubleArrayOf(77.6, 78.1, 77.2, 77.601), FloatArray(4))

    @Test fun backWhereItBegan_theFlagsLeanApart() {
        assertTrue(roundTrip(listOf(route), listOf(MapMarker(12.9, 77.6, 0), MapMarker(12.901, 77.601, 1))))
        assertFalse(roundTrip(listOf(route), listOf(MapMarker(12.9, 77.6, 0), MapMarker(11.9, 77.2, 1))))
        assertFalse(roundTrip(listOf(route), listOf(MapMarker(12.9, 77.6, 3))))
    }

    @Test fun recentring_asksOnce_andTheButtonGoes() {
        val c = MapCentre()
        c.moved = true
        c.recentre()
        assertFalse(c.moved)
        assertTrue(c.asked == 1)
    }
}
