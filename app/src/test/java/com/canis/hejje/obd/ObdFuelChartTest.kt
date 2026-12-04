package com.canis.hejje.obd

import com.canis.hejje.domain.Profile
import com.canis.hejje.domain.Route
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SegmentData
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.theme.LightPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trip page's fuel figures over time: fuel used per hour for the chart, and economy along the route for the map. */
class ObdFuelChartTest {
    private val step = 5_000

    /** A minute at 40 km/h and 2,000 rpm, a reading every 0.5 s, with [maf] g/s of air. */
    private fun minute(maf: Float = 8f) = (0 until 120).map { k -> ObdSample(k * 500L, 0, speed = 40f, rpm = 2000f, maf = maf) }
    private fun profile(metres: Float) = Profile(step, FloatArray(12) { metres }, IntArray(12) { step }, FloatArray(12), FloatArray(12) { Float.NaN }, FloatArray(12))
    private fun segment(track: ObdTrack?, p: Profile) = Segment(0, 60_000, SegmentData(Route.EMPTY, p, obd = track))
    private val perHour = ObdFuel.perHour(ObdSample(0, 0, speed = 40f, rpm = 2000f, maf = 8f), FuelType.PETROL, 1200)

    @Test fun fuelPerHour_eachWindow_fromTheFuelUsedThere() {
        val track = ObdTrack.build(minute(), 0, step, 12, FuelType.PETROL, 1200, null)!!
        val s = ObdStats.compute(listOf(segment(track, profile(55f))))!!
        assertEquals(12, s.fuelSeries.size)
        // 8 g/s of air on petrol is about 2.6 L/h, in every window.
        assertEquals(2.63f, perHour, .02f)
        for (v in s.fuelSeries) assertEquals(perHour, v, .01f)
    }

    @Test fun fuelPerHour_unknownWhereTheAdapterSawLittle_orNoFuelFigures() {
        // Readings only in the first 20 s: later windows have none.
        val part = ObdTrack.build(minute().filter { it.t < 20_000 }, 0, step, 12, FuelType.PETROL, 1200, null)!!
        val s = ObdStats.compute(listOf(segment(part, profile(55f))))!!
        assertTrue(s.fuelSeries.drop(4).all { it.isNaN() })
        // No air flow or manifold pressure: no fuel figures at all.
        val none = ObdTrack.build((0 until 120).map { ObdSample(it * 500L, 0, speed = 40f, rpm = 2000f) }, 0, step, 12, FuelType.PETROL, 1200, null)!!
        val n = ObdStats.compute(listOf(segment(none, profile(55f))))!!
        assertNull(n.fuel)
        assertTrue(n.fuelSeries.all { it.isNaN() })
    }

    @Test fun economyAround_isDistancePerFuel_unknownWhenStoppedOrWithoutFuel() {
        val track = ObdTrack.build(minute(), 0, step, 12, FuelType.PETROL, 1200, null)!!
        // 55 m every 5 s on 2.63 L/h: 0.055 km for 0.00365 L, about 15 km/L.
        val e = track.economyAround(profile(55f))
        assertEquals(.055f / (perHour * 5f / 3600f), e[6], .1f)
        // Standing still: under 50 m around each point, so no economy (grey on the map).
        assertTrue(track.economyAround(profile(3f)).all { it.isNaN() })
        val none = ObdTrack.build((0 until 120).map { ObdSample(it * 500L, 0, speed = 40f, rpm = 2000f) }, 0, step, 12, FuelType.PETROL, 1200, null)!!
        assertTrue(none.economyAround(profile(55f)).all { it.isNaN() })
    }

    @Test fun routePoints_takeTheirWindowsEconomy() {
        val economy = FloatArray(12) { it.toFloat() }
        val route = Route(doubleArrayOf(12.9, 12.91, 12.92, 12.93), doubleArrayOf(77.6, 77.6, 77.6, 77.6), intArrayOf(0, 5, 12, 59), FloatArray(4) { 10f })
        val r = MapRoute.of(route, economy, step)
        assertEquals(listOf(0f, 1f, 2f, 11f), r.fuel!!.toList())
        assertNull(MapRoute.of(route, null, step).fuel)
    }

    @Test fun fuelColours_greenWhenFrugal_redWhenThirsty_greyUnknown() {
        val p = LightPalette
        val fixed = FuelScale.FIXED
        assertEquals(25f, fixed.frugal)
        assertEquals(7f, fixed.thirsty)
        assertEquals(p.fuelColor(fixed.frugal), p.fuelColor(40f))
        assertEquals(p.fuelColor(fixed.thirsty), p.fuelColor(3f))
        assertTrue(p.fuelColor(fixed.frugal) != p.fuelColor(fixed.thirsty))
        assertTrue(p.fuelColor(Float.NaN) != p.fuelColor(fixed.frugal) && p.fuelColor(Float.NaN) != p.fuelColor(fixed.thirsty))
    }
}
