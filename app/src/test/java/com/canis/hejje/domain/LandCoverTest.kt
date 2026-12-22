package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class LandCoverTest {
    private val box = DriveLight.Box(11.3, 75.6, 13.3, 78.0)
    private fun at(date: String) = Instant.parse(date + "T06:00:00Z").toEpochMilli()
    private fun opaque(rgb: Int) = 0xFF000000.toInt() or rgb
    private val evergreen = opaque(0x31CC31)
    private val deciduous = opaque(0x96FA96)

    @Test fun theTilesColours_areRead() {
        assertEquals(LandCover.Kind.EVERGREEN, LandCover.kind(evergreen))
        assertEquals(LandCover.Kind.CROPS, LandCover.kind(opaque(0xFAEF73)))
        assertNull(LandCover.kind(0))
        assertEquals(0.28, LandCover.greenness(opaque(0x9A6E59))!!, 0.001)
        assertEquals(0.99, LandCover.greenness(opaque(0x001801))!!, 0.001)
        assertNull(LandCover.greenness(0x00E1E1E1))
    }

    @Test fun tilesCoverTheBox_andStayFew() {
        val a = LandCover.area(box, 12)
        assertEquals(LandCover.Area(8, 181, 118, 183, 119), a)
        assertTrue(LandCover.area(DriveLight.Box(0.7, 65.0, 23.7, 88.5), 9).count <= 9)
        assertTrue(LandCover.area(DriveLight.Box(-85.0, -180.0, 85.0, 180.0), 9).count <= 9)
    }

    /** Evergreen in the west and leaf-shedding forest in the east, all measured as [green]. */
    private fun forest(green: Int?, usual: Double, soft: Boolean = false): LandCover.Picture {
        val a = LandCover.area(box, 12)
        val w = a.across * 256
        val types = IntArray(a.count * 65536) { if (it % w < w / 2) evergreen else deciduous }
        return LandCover.picture(box, a, types, green?.let { g -> IntArray(types.size) { opaque(g) } }, usual, soft)
    }

    private fun LandCover.Picture.at(fx: Double, fy: Double) = argb[(fy * height).toInt() * width + (fx * width).toInt()] and 0xFFFFFF
    private fun green(rgb: Int) = (rgb shr 8 and 255) - (rgb shr 16 and 255)

    @Test fun beforeTheRains_evergreenForestStaysGreen_andTheOtherTurnsBrown() {
        for (p in listOf(forest(0x9A6E59, 1.0), forest(null, 0.0))) {
            assertTrue(green(p.at(0.1, 0.5)) > 30)
            assertTrue(green(p.at(0.9, 0.5)) < 0)
        }
        // The measurement counts, not the usual year.
        assertTrue(green(forest(0x001801, 0.0).at(0.9, 0.5)) > 30)
    }

    @Test fun theSharperPicture_fadesIntoTheWiderOne() {
        val p = forest(null, 0.5, soft = true)
        assertEquals(0, p.argb[0] ushr 24)
        assertEquals(255, p.argb[p.height / 2 * p.width + p.width / 2] ushr 24)
        assertTrue(forest(null, 0.5).argb.all { it ushr 24 == 255 })
    }

    @Test fun periods_startEvery16Days_andGoBackOverNewYear() {
        assertEquals(listOf("2026-11-17", "2026-11-01", "2026-10-16", "2026-09-30"), LandCover.periods(at("2026-11-20")).map { it.toString() })
        assertEquals(listOf("2026-01-01", "2025-12-19", "2025-12-03", "2025-11-17"), LandCover.periods(at("2026-01-05")).map { it.toString() })
        assertEquals(2024, LandCover.year(at("2026-01-05")))
        assertEquals(2015, LandCover.year(at("2015-01-05")))
    }

    @Test fun textures_areLightAndShadeOnly_andAlwaysTheSame() {
        for (k in LandTexture.Kind.entries) {
            val t = LandTexture.of(k, 128)
            assertTrue(t.contentEquals(LandTexture.of(k, 128)))
            assertTrue("$k", t.any { it ushr 24 > 0 } && t.all { it ushr 24 < 150 })
        }
    }
}
