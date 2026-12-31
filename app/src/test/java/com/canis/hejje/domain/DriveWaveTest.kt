package com.canis.hejje.domain

import com.canis.hejje.domain.DriveWave.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveWaveTest {
    private fun of(sim: DriveSim): Segment {
        val pts = sim.points
        return TripProcessor.process(pts, pts.first().t, pts.last().t, ProcessorConfig())!!
    }

    @Test fun theLine_goesInTheOrderOfTheDrive() {
        val a = of(DriveSim().drive(300, 15f).drive(120, 0f).drive(300, 15f))
        val b = of(DriveSim(t = a.end + 3_600_000).drive(300, 15f))
        val wave = DriveWave.of(StatsCalculator.compute(listOf(a, b)))
        assertEquals(listOf(Kind.MOVING, Kind.STANDING, Kind.MOVING, Kind.PARKED, Kind.MOVING), wave.map { it.kind })
        assertEquals(b.end - a.start, wave.sumOf { it.ms })
        assertTrue(wave[1].ms in 90_000..140_000)
        assertTrue(wave[3].ms >= 3_590_000)
    }

    @Test fun aWayNobodyRecorded_isNotShownAsParked() {
        val a = of(DriveSim().drive(300, 15f))
        val b = of(DriveSim(t = a.end + 3_600_000).drive(300, 15f).let { sim -> DriveSim(lat = sim.points.last().lat + 1.0, t = a.end + 3_600_000).drive(300, 15f) })
        val wave = DriveWave.of(StatsCalculator.compute(listOf(a, b)), Coverage.of(listOf(a, b), emptyList()))
        assertEquals(listOf(Kind.MOVING, Kind.UNRECORDED, Kind.MOVING), wave.map { it.kind })
    }

    @Test fun everyPart_fitsAndCanBeSeen_howeverManyThereAre() {
        val parts = List(41) { DriveWave.Part(if (it % 4 == 3) Kind.PARKED else if (it % 2 == 1) Kind.STANDING else Kind.MOVING, if (it % 2 == 1) 1_000L else 600_000L) }
        val w = DriveWave.widths(parts, 350f, 34f, 7f)
        assertEquals(350f, w.sum(), .5f)
        assertTrue(w.all { it > 3f })
    }
}
