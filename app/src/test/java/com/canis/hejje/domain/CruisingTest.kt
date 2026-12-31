package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CruisingTest {
    private fun steps(vararg minutesAt: Pair<Int, Int>) = LongArray(80).also { a ->
        for ((kmh, min) in minutesAt) a[kmh / StatsCalculator.CRUISE_STEP_KMH] += min * 60_000L
    }

    @Test fun theSpeedReallyHeldWins() {
        // 26 min at 55 to 70 km/h beat a short burst at 100 and a longer spread of slower speeds: their middle, by time.
        val v = StatsCalculator.cruising(steps(55 to 4, 60 to 20, 65 to 2, 100 to 3, 30 to 12, 45 to 6))
        assertEquals((57.5 * 4 + 62.5 * 20 + 67.5 * 2) / 26, v * 3.6, 0.01)
    }

    @Test fun inChangingTraffic_noSpeedWasHeld() {
        // As long at every speed from 10 to 60 km/h.
        assertTrue(StatsCalculator.cruising(steps(*(10 until 60 step 5).map { it to 3 }.toTypedArray())).isNaN())
        // Held for a while, but in a small part of all the driving.
        assertTrue(StatsCalculator.cruising(steps(60 to 20), 100 * 60_000L).isNaN())
    }

    @Test fun tooLittleDrivingHasNoCruisingSpeed() {
        assertTrue(StatsCalculator.cruising(steps(60 to 1)).isNaN())
    }
}
