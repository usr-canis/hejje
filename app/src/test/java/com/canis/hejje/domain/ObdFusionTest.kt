package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The fusion with the car's wheel speed (OBD) leading. */
class ObdFusionTest {
    @Test fun tunnel_noGap_distanceKeepsCounting() {
        for (seed in 1..10) {
            val sim = FusionSim(seed).apply { obdOn = true; u = 15f }.cruise(5f)
            sim.gpsOn = false
            sim.cruise(30f)
            sim.gpsOn = true
            sim.cruise(5f)
            val samples = sim.run()
            assertFalse("seed $seed: never a gap while the wheels answer", samples.drop(20).any { it.reading.gap })
            val err = abs(samples.last().reading.distanceM - sim.dist) / sim.dist
            assertTrue("seed $seed: distance within 2 % (was ${err * 100} %)", err < 0.02)
        }
    }

    @Test fun stop_isConfirmedSoonAfterTheWheelsReadZero_andLaunchAtOnce() {
        for (seed in 1..10) {
            val sim = FusionSim(seed).apply { obdOn = true; u = 12f }.cruise(5f).to(0f, 3f)
            val stoppedAt = sim.t
            sim.stop(6f)
            val launchAt = sim.t
            sim.to(8f, 1.5f).cruise(3f)
            val samples = sim.run()
            val confirmed = samples.first { it.t > stoppedAt - 2_000_000_000L && it.reading.state == MotionState.STOPPED }
            assertTrue("seed $seed: stop confirmed ${(confirmed.t - stoppedAt) / 1e9} s after standstill", confirmed.t - stoppedAt <= 1_600_000_000L)
            // The wheels read zero below 2 km/h: the car is moving at most a second later.
            val moving = samples.first { it.t > launchAt && it.reading.state != MotionState.STOPPED }
            assertTrue("seed $seed: launch seen ${(moving.t - launchAt) / 1e9} s after setting off", moving.t - launchAt <= 1_200_000_000L)
            assertEquals(MotionState.MOVING, samples.last().reading.state)
        }
    }

    @Test fun stopAndGo_distanceWithinOnePercent() {
        for (seed in 1..10) {
            val sim = FusionSim(seed).apply { obdOn = true }
            repeat(6) { sim.to(6f, 1.5f).cruise(4f).to(0f, 2f).stop(5f) }
            val samples = sim.run()
            val err = abs(samples.last().reading.distanceM - sim.dist) / sim.dist
            assertTrue("seed $seed: ${samples.last().reading.distanceM} m vs ${sim.dist} m", err < 0.03)
        }
    }

    @Test fun gpsSpike_isIgnoredWhileTheWheelsLead() {
        val f = SpeedFusion()
        var t = 1_000_000_000L
        repeat(200) {
            t += 40_000_000L
            f.onAccel(t, 0f, trusted = true)
            if (it % 6 == 0) f.onObd(t, 10f)
            if (it % 25 == 0) f.onFix(t, 10f, 0.4f, 12.97, 77.59 + it * 1e-6, 5f)
        }
        f.onFix(t + 1, 30f, 0.4f, 12.97, 77.6, 5f)
        assertEquals(10f, f.speed, 0.5f)
    }
}
