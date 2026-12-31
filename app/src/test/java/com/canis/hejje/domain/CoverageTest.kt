package com.canis.hejje.domain

import com.canis.hejje.data.db.ObdPointEntity
import com.canis.hejje.obd.ObdTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a trip says about the parts of it that nobody measured. */
class CoverageTest {
    private fun raw(p: List<RawPoint>, o: List<ObdPointEntity> = emptyList()) = TripRaw.pieces(p, o)
    private fun near(want: Long, got: Long, by: Long = 3_000) = assertTrue("$want but $got", got in want - by..want + by)

    @Test fun gpsThatNeverComesBack_isNotStandingStill() {
        val sim = DriveSim().drive(30 * 60, 14f)
        val end = sim.t + 90 * 60_000L
        val s = TripProcessor.process(sim.points, sim.points.first().t, end)!!
        val stats = StatsCalculator.compute(listOf(s))
        near(90 * 60_000L, stats.idleMs, 10_000)
        for (r in listOf(raw(sim.points), emptyList())) {
            val c = Coverage.of(listOf(s), r)
            near(90 * 60_000L, c.noGpsMs)
            near(0L, c.noGpsMovingMs)
            assertFalse("only at the end: no line there", c.between)
            assertTrue(c.patchy)
        }
    }

    @Test fun aLongGapOnTheWay_isKnown_andATunnelIsNone() {
        val sim = DriveSim().drive(600, 14f).tunnel(25 * 60).drive(600, 14f)
        for (r in listOf(raw(sim.points), emptyList())) {
            val c = Coverage.of(listOf(sim.segment()), r)
            near(25 * 60_000L, c.noGpsMs)
            near(25 * 60_000L, c.noGpsMovingMs)
            assertTrue(c.between)
        }
        val tunnel = DriveSim().drive(600, 14f).tunnel(50).drive(600, 14f)
        val c = Coverage.of(listOf(tunnel.segment()), raw(tunnel.points))
        assertEquals(0L, c.noGpsMs)
        assertFalse(c.patchy)
    }

    @Test fun standingWithGps_isNoGap() {
        val sim = DriveSim(positionNoiseM = 3.0).drive(300, 14f).drive(10, 0f, accel = 2f).idle(20 * 60).drive(300, 14f)
        for (r in listOf(raw(sim.points), emptyList())) assertEquals(0L, Coverage.of(listOf(sim.segment()), r).noGpsMs)
    }

    @Test fun partsWhoseEndsLieApart_wereDrivenBetween_notParked() {
        val a = DriveSim().drive(600, 14f)
        fun next(m: Double, wait: Long, late: Int = 0) = DriveSim(t = a.t + wait, lat = a.lat + m / 110_540.0, lon = a.lon).drive(600, 14f).let { d ->
            TripProcessor.process(d.points.drop(late), d.points.first().t, d.points.last().t)!!
        }
        val hour = 3_600_000L
        val driven = listOf(a.segment(), next(20_000.0, hour))
        val c = Coverage.of(driven, emptyList())
        near(hour, c.unrecordedMs)
        val stats = StatsCalculator.compute(driven)
        assertEquals(1, stats.stops.size)
        assertTrue(c.parked(stats.stops).isEmpty())
        assertEquals(TimelineEntry.Kind.UNRECORDED, Timeline.of(driven, stats.stops).filterIsInstance<TimelineEntry.Point>()[1].kind)
        val parked = listOf(a.segment(), next(100.0, hour))
        assertEquals(0L, Coverage.of(parked, emptyList()).unrecordedMs)
        assertEquals(TimelineEntry.Kind.PARKED, Timeline.of(parked, StatsCalculator.compute(parked).stops).filterIsInstance<TimelineEntry.Point>()[1].kind)
        // Set off from the same place, and the first position came two minutes late.
        assertEquals(0L, Coverage.of(listOf(a.segment(), next(0.0, hour, late = 120)), emptyList()).unrecordedMs)
    }

    @Test fun hardBraking_isOnlyDeniedWhereItCouldBeSeen() {
        fun seen(p: List<RawPoint>, kept: Boolean = true) = Coverage.of(listOf(TripProcessor.process(p, p.first().t, p.last().t)!!), if (kept) raw(p) else emptyList()).hardSeen
        val drive = DriveSim().idle(5).drive(600, 14f).points
        assertEquals(true, seen(drive))
        assertEquals(true, seen(drive, kept = false))
        val saver = DriveSim(stepMs = 5_000).drive(900, 14f, turnPerSec = 1.0).points
        assertEquals("battery saver", false, seen(saver))
        assertNull("its positions are gone", seen(saver, kept = false))
        val gpx = DriveSim().drive(600, 14f).points.map { RawPoint(it.t, it.lat, it.lon) }
        assertEquals("an imported track has no speeds", false, seen(gpx, kept = false))
        // What is kept with each trip, for the figures over many.
        fun kept(vararg p: List<RawPoint>) = Coverage.tellsHard(p.map { TripProcessor.process(it, it.first().t, it.last().t)!! })
        assertEquals(listOf(true, null, false, false), listOf(kept(drive), kept(saver), kept(gpx), kept(drive, gpx)))
    }

    @Test fun fluidity_isEstimatedWhereOnlyHardBrakingCouldNotBeSeen() {
        fun score(p: List<RawPoint>, kept: Boolean = true, old: Boolean = false): Coverage.Score {
            val s = TripProcessor.process(p, p.first().t, p.last().t)!!
            val r = s.data.route
            val seg = if (old) Segment(s.start, s.end, SegmentData(Route(r.lat, r.lon, r.t, r.v), s.data.profile)) else s
            return Coverage.of(listOf(seg), if (kept) raw(p) else emptyList()).fluidity
        }
        fun town(sim: DriveSim) = sim.also { repeat(12) { _ -> it.drive(60, 14f, turnPerSec = 1.0).drive(40, 6f).idle(20) } }.points
        assertEquals(Coverage.Score.MEASURED, score(town(DriveSim())))
        assertEquals("battery saver", Coverage.Score.ABOUT, score(town(DriveSim(stepMs = 5_000))))
        val old = town(DriveSim()).map { RawPoint(it.t, it.lat + Math.sin(it.t / 900.0) * 1e-6, it.lon) }
        assertEquals("from before the precision of a position was kept", Coverage.Score.ABOUT, score(old, kept = false, old = true))
        val far = town(DriveSim(stepMs = 30_000))
        assertEquals("a position every half minute", Coverage.Score.NOT, score(far))
        assertEquals("an imported track with one", Coverage.Score.NOT, score(far.map { RawPoint(it.t, it.lat, it.lon) }, kept = false, old = true))
    }

    @Test fun theCarsHealth_isReadNotReadOrUnknown() {
        val sim = DriveSim().drive(60, 14f)
        val s = sim.segment()
        val row = ObdPointEntity(session = "", t = sim.t - 5_000, rpm = 900f)
        assertNull("kept without its readings", Coverage.of(listOf(s), emptyList()).healthRead)
        assertEquals(false, Coverage.of(listOf(s), raw(sim.points, listOf(row))).healthRead)
        assertEquals(true, Coverage.of(listOf(s), raw(sim.points, listOf(row, ObdPointEntity(session = "", t = sim.t, mil = false, codes = "")))).healthRead)
        val lit = Segment(s.start, s.end, SegmentData(s.data.route, s.data.profile, obd = ObdTrack(mil = true)))
        assertEquals(true, Coverage.of(listOf(lit), emptyList()).healthRead)
    }
}
