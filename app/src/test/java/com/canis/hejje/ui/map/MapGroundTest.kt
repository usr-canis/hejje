package com.canis.hejje.ui.map

import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.LandCover
import com.canis.hejje.ui.live.LiveColors
import com.canis.hejje.ui.live.LiveMapStyle
import com.canis.hejje.ui.share.PaperFrame
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MapGroundTest {
    private fun green(rgb: Int) = (rgb shr 8 and 255) - ((rgb shr 16 and 255) + (rgb and 255)) / 2
    private fun bright(rgb: Int) = (rgb shr 16 and 255) + (rgb shr 8 and 255) + (rgb and 255)

    @Test fun woodsAreGreenerThanTowns_inEveryLook() {
        for (t in listOf(MapGround.LIGHT, MapGround.DARK, MapGround.LIVE_DAY, MapGround.LIVE_NIGHT)) {
            assertTrue(green(t.of(LandCover.Kind.EVERGREEN.lush)) > green(t.of(LandCover.Kind.TOWN.lush)))
            assertTrue(bright(t.of(LandCover.Kind.EVERGREEN.lush)) < bright(t.of(LandCover.Kind.CROPS.lush)))
        }
        assertTrue("dark stays dark", bright(MapGround.DARK.of(0xFAFAFC)) < 230)
    }

    @Test fun theBox_holdsThePlaces_andSeldomChanges() {
        val b = MapGround.box(sequenceOf(12.93 to 77.61, 13.04 to 77.52))!!
        assertTrue(b.south <= 12.93 && b.north >= 13.04 && b.west <= 77.52 && b.east >= 77.61)
        val c = MapGround.box(sequenceOf(12.94 to 77.62, 13.03 to 77.53))!!
        assertEquals(listOf(b.south, b.west, b.north, b.east), listOf(c.south, c.west, c.north, c.east))
        assertNull(MapGround.box(emptySequence()))
    }

    @Test fun thePictureFadesAtItsEdges() {
        val p = LandCover.Picture(100, 100, IntArray(10_000) { 0xFF3F7443.toInt() }, DriveLight.Box(12.0, 77.0, 13.0, 78.0))
        val b = MapGround.bitmaps(listOf(p), MapGround.LIGHT).single()
        assertEquals(0, b.getPixel(0, 50) ushr 24)
        assertEquals(255, b.getPixel(50, 50) ushr 24)
    }

    @Test fun thePaperFrame_knowsItsLand() {
        val f = PaperFrame(12.9, 77.6, 11.0, 360, 296)
        val b = f.box()
        assertEquals(0f, f.x(b.west), .01f); assertEquals(360f, f.x(b.east), .01f)
        assertEquals(0f, f.y(b.north), .01f); assertEquals(296f, f.y(b.south), .01f)
    }

    /** A map made anew somewhere cannot be forgotten: whoever loads a style lays the land under it. */
    @Test fun everyMapHasItsLandAndHills() {
        for (dark in listOf(false, true)) assertTrue("\"${MapStyle.HILLS}\"" in LiveMapStyle.json(LiveColors.of(dark), false))
        val makers = File("src/main/java").walk().filter { it.extension == "kt" }.map { it.name to it.readText() }.filter { (_, t) -> "MapView(context" in t.replace(Regex("\\s+"), "") || "MapSnapshotter(" in t }.toList()
        assertTrue(makers.map { it.first }.toString(), makers.size >= 4)
        for ((name, text) in makers) assertTrue(name, "MapLand(" in text || "MapGround.bitmaps(" in text)
    }
}
