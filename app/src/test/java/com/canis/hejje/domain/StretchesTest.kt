package com.canis.hejje.domain

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StretchesTest {
    private val lat0 = 12.9716
    private val lon0 = 77.5946
    private fun north(m: Double) = lat0 + m / 110_540.0

    /** Drives north from the start for [seconds] at [speed]. */
    private fun northbound(id: Long, t: Long = DriveSim.T0, speed: Float = 15f, seconds: Int = 150, idleFirst: Int = 0) =
        TripTrack(id, listOf(DriveSim(t = t).apply { heading = 0.0 }.idle(idleFirst.coerceAtLeast(1)).drive(seconds, speed).segment()))

    @Test fun straightDrive_givesTimeAndDistanceBetweenThePoints() {
        val passes = Stretches.find(north(300.0), lon0, north(1_300.0), lon0, listOf(northbound(1)))
        val p = passes.single()
        assertEquals(1_000.0, p.distanceM, 15.0)
        assertEquals(1_000 / 15.0, p.durationMs / 1000.0, 2.5)
        assertEquals(15f, p.maxSpeed, 0.5f)
        assertTrue(p.lat.size >= 2)
        // A straight road: the drive is as long as the straight line, and does not turn.
        assertEquals(1.0, p.shape.circuity, 0.03)
        assertTrue(p.shape.twistiness < RouteShape.STRAIGHT_MAX)
    }

    @Test fun direction_matters() {
        val tracks = listOf(northbound(1))
        assertTrue(Stretches.find(north(1_300.0), lon0, north(300.0), lon0, tracks).isEmpty())
    }

    @Test fun outAndBack_countsEachDirectionOnce() {
        val sim = DriveSim().apply { heading = 0.0 }.drive(120, 15f).drive(10, 0f, accel = 3f).idle(30)
        sim.heading = 180.0
        sim.drive(130, 15f)
        val tracks = listOf(TripTrack(1, listOf(sim.segment())))
        assertEquals(1, Stretches.find(north(300.0), lon0, north(1_300.0), lon0, tracks).size)
        assertEquals(1, Stretches.find(north(1_300.0), lon0, north(300.0), lon0, tracks).size)
    }

    @Test fun waitingAtTheStart_isNotCounted() {
        // Parked at A for a minute before setting off: the time starts when the car leaves.
        val p = Stretches.find(lat0, lon0, north(600.0), lon0, listOf(northbound(1, idleFirst = 60))).single()
        assertTrue("took ${p.durationMs} ms", p.durationMs in 40_000L..50_000L)
    }

    @Test fun summary_findsTypicalFastestSlowest_andBestHour() {
        val day = 86_400_000L
        // 07:00 UTC drives are quick, 18:00 UTC drives are slow.
        val tracks = listOf(
            northbound(1, t = DriveSim.T0 - DriveSim.T0 % day + 7 * 3_600_000L, speed = 20f),
            northbound(2, t = DriveSim.T0 - DriveSim.T0 % day + day + 7 * 3_600_000L, speed = 19f),
            northbound(3, t = DriveSim.T0 - DriveSim.T0 % day + 18 * 3_600_000L, speed = 8f, seconds = 260),
            northbound(4, t = DriveSim.T0 - DriveSim.T0 % day + day + 18 * 3_600_000L, speed = 7f, seconds = 280),
        )
        val passes = Stretches.find(north(300.0), lon0, north(1_300.0), lon0, tracks)
        assertEquals(4, passes.size)
        val s = Stretches.summarize(passes, ZoneOffset.UTC)!!
        assertEquals(1L, s.fastest.tripId)
        assertEquals(4L, s.slowest.tripId)
        assertTrue(s.passes.first().start > s.passes.last().start) // newest first
    }

    @Test fun aDraggedEnd_followsTheRoad_andStaysOnItsOwnPass() {
        // North, a stop, and back south on the same road.
        val sim = DriveSim().apply { heading = 0.0 }.drive(120, 15f).drive(10, 0f, accel = 3f).idle(30)
        sim.heading = 180.0
        sim.drive(130, 15f)
        val track = TripTrack(1, listOf(sim.segment()))
        val out = Stretches.find(north(300.0), lon0, north(1_300.0), lon0, listOf(track)).single()
        val back = Stretches.find(north(1_300.0), lon0, north(300.0), lon0, listOf(track)).single()
        // Held beside the road, 100 m before the end: the drive was there 100 m earlier, on its way out.
        val beside = lon0 + 60 / 108_000.0
        assertEquals(out.end - 6_700.0, Stretches.timeAlong(track, north(1_200.0), beside, out.end)!!.toDouble(), 1_500.0)
        // The same place held while dragging the start of the way back is the way back.
        assertEquals(back.start + 6_700.0, Stretches.timeAlong(track, north(1_200.0), beside, back.start)!!.toDouble(), 1_500.0)
        assertNull(Stretches.timeAlong(TripTrack(2, emptyList()), lat0, lon0, 0))
    }

    @Test fun snap_findsTheNearestDrivenRoad_withinReach() {
        val tracks = listOf(northbound(1))
        val off = lon0 + 20 / (111_320.0 * Math.cos(Math.toRadians(lat0))) // 20 m east of the road
        val snapped = Stretches.snap(north(500.0), off, tracks, 50.0)
        assertNotNull(snapped)
        assertEquals(lon0, snapped!!.second, 1e-5)
        assertNull(Stretches.snap(north(500.0), lon0 + 0.01, tracks, 50.0)) // about 1 km away
    }

    @Test fun slice_followsTheRouteBetweenTwoTimes() {
        val t0 = 1_700_000_000_000L
        val sim = DriveSim(t = t0).apply { heading = 0.0 }
        sim.drive(600, 15f)
        val seg = sim.segment()
        val track = TripTrack(9, listOf(seg))
        assertEquals(seg.start to seg.end, Stretches.span(track))
        val p = Stretches.slice(track, t0 + 100_000, t0 + 400_000)!!
        assertEquals(300_000L, p.durationMs)
        // About 300 s at 15 m/s, measured along the simplified route line.
        assertEquals(4_500.0, p.distanceM, 4_500.0 * .05)
        assertEquals(0L, p.stoppedMs)
        assertTrue("goes north", p.lat.last() > p.lat.first())
        assertNull(Stretches.slice(track, t0 + 400_000, t0 + 100_000))
        assertNull(Stretches.slice(track, seg.end + 1_000, seg.end + 60_000))
    }

    @Test fun slice_leavesAParkedStopOut_butNotAWayNobodyRecorded() {
        val t0 = 1_700_000_000_000L
        val a = DriveSim(t = t0).apply { heading = 90.0 }
        a.drive(300, 12f).drive(10, 0f, accel = 2f)
        val first = a.segment()
        fun on(lat: Double) = DriveSim(t = first.end + 120_000, lat = lat, lon = a.lon).apply { heading = 90.0 }.drive(300, 12f).segment()
        for ((second, parked) in listOf(on(a.lat + 0.001) to true, on(a.lat + 0.01) to false)) {
            val p = Stretches.slice(TripTrack(3, listOf(second, first)), first.start + 200_000, second.start + 100_000)!!
            val gap = second.start - first.end
            assertEquals(if (parked) gap else 0L, p.parkedMs)
            assertEquals(second.start + 100_000 - first.start - 200_000 - p.parkedMs, p.durationMs)
            assertEquals(second.start + 100_000, p.end)
            // ~100 s + ~100 s of driving at 12 m/s; the jump between the segments isn't counted.
            assertTrue("distance ${p.distanceM}", p.distanceM in 1_900.0..2_600.0)
        }
    }

    /** North for 150 s, switched off for 20 min, then north again from [moved] metres further on. */
    private fun withStop(id: Long, moved: Double = 0.0): TripTrack {
        val first = DriveSim().apply { heading = 0.0 }.drive(150, 15f)
        val second = DriveSim(t = first.t + 20 * 60_000L, lat = first.lat + moved / 110_540.0, lon = first.lon).apply { heading = 0.0 }.drive(150, 15f)
        return TripTrack(id, listOf(first.segment(), second.segment()))
    }

    @Test fun aStopWithTheEngineOff_stillCounts_andItsTimeDoesNot() {
        val a = north(1_000.0)
        val b = north(3_500.0)
        val whole = Stretches.find(a, lon0, b, lon0, listOf(northbound(2, seconds = 300))).single()
        val p = Stretches.find(a, lon0, b, lon0, listOf(withStop(1))).single()
        assertEquals(2_500.0, p.distanceM, 60.0)
        // Only slowing down and setting off again is slower than driving through.
        assertTrue("${p.durationMs} and ${whole.durationMs}", p.durationMs - whole.durationMs in -2_000L..30_000L)
        assertTrue("parked ${p.parkedMs}", p.parkedMs in 19 * 60_000L..21 * 60_000L)
        assertEquals(p.start + p.durationMs + p.parkedMs, p.end)
        assertEquals(0.0, Geo.distance(b, lon0, p.lat.last(), p.lon.last()), 1.0)
        // The other way it was not driven; and the part of one trip says the same.
        assertTrue(Stretches.find(b, lon0, a, lon0, listOf(withStop(1))).isEmpty())
        val part = Stretches.slice(withStop(1), p.start, p.end)!!
        assertEquals(p.durationMs, part.durationMs)
        assertEquals(p.distanceM, part.distanceM, 5.0)
    }

    @Test fun aWayNobodyRecorded_isNoDriveFromEndToEnd() {
        assertEquals(1, Stretches.find(north(1_000.0), lon0, north(4_000.0), lon0, listOf(withStop(1, moved = 300.0))).size)
        assertTrue(Stretches.find(north(1_000.0), lon0, north(4_000.0), lon0, listOf(withStop(1, moved = 900.0))).isEmpty())
    }

    @Test fun parkedAtTheStart_theTimeBeginsWhenItMovesOn() {
        // Parked at 2.2 km with the engine off: a stretch from there has no stop in it.
        val stop = withStop(1)
        val at = stop.segments[0].data.route.let { it.lat[it.size - 1] }
        val p = Stretches.find(at, lon0, at + 1_000 / 110_540.0, lon0, listOf(stop)).single()
        assertEquals(0L, p.parkedMs)
        assertTrue(p.start >= stop.segments[1].start)
    }

    @Test fun aTripInTwoRecordings_isFoundByTime_acrossTheStop() {
        val track = withStop(1)
        val ta = Stretches.timeNear(track, north(1_000.0), lon0)!!
        val tb = Stretches.timeNear(track, north(3_500.0), lon0)!!
        assertTrue(ta < track.segments[0].end && tb > track.segments[1].start)
        val part = Stretches.slice(track, ta, tb)!!
        assertEquals(2_500.0, part.distanceM, 150.0)
        assertTrue("parked ${part.parkedMs}", part.parkedMs >= 19 * 60_000L)
    }

    /** A fast road: points 10 m apart at 30 m/s, so three share each whole second. */
    private fun fast() = Route(
        DoubleArray(100) { north(it * 10.0) }, DoubleArray(100) { lon0 }, IntArray(100) { it / 3 }, FloatArray(100) { 30f },
    )

    @Test fun anEndDraggedOnAFastRoad_staysWhereItIsPut() {
        val s = northbound(1).segments.single()
        val track = TripTrack(1, listOf(Segment(DriveSim.T0, DriveSim.T0 + 40_000, s.data.copy(route = fast()))))
        for (m in listOf(303.0, 311.0, 318.0, 327.0)) {
            val at = Stretches.timeAlong(track, north(m), lon0, DriveSim.T0 + 10_000)!!
            val pass = Stretches.slice(track, at, DriveSim.T0 + 30_000)!!
            assertEquals("$m m", 0.0, Geo.distance(north(m), lon0, pass.lat[0], pass.lon[0]), 0.5)
        }
    }

    @Test fun theLineBeginsAndEndsAtThePointsPicked() {
        val p = Stretches.find(north(300.0), lon0, north(1_300.0), lon0, listOf(northbound(1))).single()
        assertEquals(0.0, Geo.distance(north(300.0), lon0, p.lat.first(), p.lon.first()), 1.0)
        assertEquals(0.0, Geo.distance(north(1_300.0), lon0, p.lat.last(), p.lon.last()), 1.0)
    }

    @Test fun aLongStretch_countsDrivesThatMissItsEndsByMore() {
        assertEquals(40.0, Stretches.reach(north(0.0), lon0, north(500.0), lon0), 0.1)
        assertEquals(50.0, Stretches.reach(north(0.0), lon0, north(1_000.0), lon0), 0.5)
        assertEquals(120.0, Stretches.reach(north(0.0), lon0, north(9_000.0), lon0), 0.1)
        // Picked 70 m beside the road: near enough to 2 km of it, too far for 600 m.
        val beside = lon0 + 70 / (111_320.0 * kotlin.math.cos(Math.toRadians(lat0)))
        assertEquals(1, Stretches.find(north(100.0), beside, north(2_050.0), beside, listOf(northbound(1))).size)
        assertEquals(0, Stretches.find(north(100.0), beside, north(700.0), beside, listOf(northbound(1))).size)
    }
}
