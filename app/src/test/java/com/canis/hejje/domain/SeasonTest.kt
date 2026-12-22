package com.canis.hejje.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SeasonTest {
    private fun at(date: String) = Instant.parse(date + "T06:00:00Z").toEpochMilli()

    /** How much greener than red a colour is. */
    private fun green(rgb: Int) = (rgb shr 8 and 255) - (rgb shr 16 and 255)

    @Test fun karnataka_isBrownBeforeTheRains_andLushAfter() {
        val april = Season.of(12.3, at("2026-04-15"))
        val september = Season.of(12.3, at("2026-09-15"))
        val december = Season.of(12.3, at("2026-12-13"))
        for (part in listOf(Season.Land::ground, Season.Land::grass, Season.Land::farm, Season.Land::wood)) {
            assertTrue(green(part.get(april)) < green(part.get(december)))
            assertTrue(green(part.get(december)) < green(part.get(september)))
        }
    }

    @Test fun whereThereIsAWinter_woodsTurnGold_andTheSouthIsHalfAYearLater() {
        assertTrue(green(Season.of(50.0, at("2026-10-15")).wood) < -20)
        assertTrue(green(Season.of(50.0, at("2026-06-15")).wood) > 30)
        assertTrue(green(Season.of(-42.0, at("2026-04-15")).wood) < -20)
    }

    @Test fun theYearHasNoJump() {
        val day = 86_400_000L
        for (lat in listOf(12.0, 33.0, 50.0, -30.0)) {
            var last = Season.of(lat, at("2026-01-01"))
            for (i in 1..730) {
                val now = Season.of(lat, at("2026-01-01") + i * day)
                for (s in listOf(0, 8, 16)) assertEquals("$lat, day $i", (last.wood shr s and 255).toDouble(), (now.wood shr s and 255).toDouble(), 6.0)
                last = now
            }
        }
    }

    @Test fun hillsAreLitFromTheSunsSide_butNeverFromBelow() {
        assertEquals(70.0, Season.hillLight(120.0), 0.01)
        assertEquals(290.0, Season.hillLight(240.0), 0.01)
        for (az in -10..370) assertTrue(Season.hillLight(az.toDouble()).let { it in 25.0..70.0 || it in 290.0..335.0 })
    }

    @Test fun treetops_coverTheWood_andAreAlwaysTheSame() {
        val a = Season.treetops(0x6E9A58, 128)
        assertArrayEquals(a, Season.treetops(0x6E9A58, 128))
        assertTrue(a.count { it != 0 } > a.size * 0.9)
    }
}
