package com.canis.hejje.ui.live

import android.graphics.Rect
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Geo
import com.canis.hejje.recording.LiveState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveMapTest {
    @Test fun everySkin_isAValidStyle_withTheRouteAndPlaces() {
        val out = File("build/screens/live-styles").apply { mkdirs() }
        for (skin in MapSkin.entries) for (dark in listOf(false, true)) for (threeD in listOf(false, true)) {
            val json = LiveMapStyle.json(skin.colors(dark), threeD)
            val style = JSONObject(json)
            val layers = (0 until style.getJSONArray("layers").length()).map { style.getJSONArray("layers").getJSONObject(it) }
            val ids = layers.map { it.getString("id") }
            assertEquals("${skin.key}: ids unique", ids.size, ids.toSet().size)
            for (id in listOf("route", "route-casing", "tip", "tip-casing", "place-dot", LiveMapStyle.PLACE_NAME, LiveMapStyle.ROAD_QUERY, LiveMapStyle.AREA_QUERY, "road-name")) {
                assertTrue("${skin.key} has $id", id in ids)
            }
            // The drive and the places draw over the roads; places last, so their names are never hidden.
            assertTrue(ids.indexOf("route") > ids.indexOf("motorway"))
            assertEquals(LiveMapStyle.PLACE_NAME, ids.last())
            assertEquals(threeD, layers.single { it.getString("id") == "building" }.getString("type") == "fill-extrusion")
            val sources = style.getJSONObject("sources")
            assertTrue(sources.has(LiveMapStyle.ROUTE) && sources.has(LiveMapStyle.PLACES) && sources.has("ofm"))
            assertEquals(skin == MapSkin.TERRAIN, sources.has("dem"))
            // Only the tiger has stripes, over both parts of the line.
            assertEquals(skin == MapSkin.TIGER, "stripes" in ids)
            if (skin == MapSkin.TIGER) assertTrue(ids.indexOf("stripes") > ids.indexOf("route") && ids.indexOf("tip-stripes") > ids.indexOf("tip"))
            assertEquals(dark, skin.colors(dark).dark)
            if (threeD) File(out, "${skin.key}${if (dark) "-dark" else ""}.json").writeText(json)
        }
        assertEquals(MapSkin.HEJJE, MapSkin.of("gone"))
    }

    @Test fun nearestArea_prefersTheLocalName_thenTownThenCity() {
        val areas = listOf(
            MapArea("HSR Layout", "suburb", 12.9116, 77.6474), MapArea("Bengaluru", "city", 12.9716, 77.5946), MapArea("Far suburb", "suburb", 13.1, 77.7),
        )
        assertEquals("HSR Layout", nearestArea(areas, 12.9121, 77.6446))
        assertEquals("Bengaluru", nearestArea(areas.filter { it.kind == "city" }, 12.9121, 77.6446))
        assertNull(nearestArea(listOf(MapArea("Mysuru", "city", 12.29, 76.64)), 12.9121, 77.6446))
    }

    @Test fun speed_isBlankWithoutGps() {
        val now = 1_000_000L
        val live = LiveState(startedAt = 0, manual = false, hasFix = true, lastFixAt = now - 1_000, speed = 12f)
        assertEquals(12f, LiveViewModel.liveSpeed(live, now))
        assertNull(LiveViewModel.liveSpeed(live.copy(gap = true), now))
        assertNull(LiveViewModel.liveSpeed(live.copy(hasFix = false), now))
        assertNull(LiveViewModel.liveSpeed(live, now + 20_000))
    }

    @Test fun guessesNearTunnels_areNotBelieved_unlessNothingBetterComes() {
        val good = DriveSim(lat = 13.05, lon = 77.7).drive(2, 20f).points.last().copy(acc = 6f)
        val guess = good.copy(t = good.t + 5_000, acc = 400f)
        assertTrue(LiveViewModel.believable(guess, null))
        assertFalse(LiveViewModel.believable(guess, good))
        assertTrue(LiveViewModel.believable(guess.copy(acc = 12f), good))
        assertTrue(LiveViewModel.believable(guess.copy(t = good.t + 200_000), good))
    }

    @Test fun viewButton_goesRoundTiltedFlatNorth() {
        assertEquals(LiveView.TILTED, LiveView.of(false, 50f))
        assertEquals(LiveView.FLAT, LiveView.of(false, 0f))
        assertEquals(LiveView.NORTH, LiveView.of(true, 50f))
        assertEquals(listOf(LiveView.FLAT, LiveView.NORTH, LiveView.TILTED), LiveView.entries.map { it.next() })
    }

    @Test fun theVehicle_staysInTheFreePart() {
        for (free in listOf(Rect(0, 200, 1000, 900), Rect(0, 200, 1000, 1700), Rect(0, 100, 1000, 180))) for (north in listOf(false, true)) {
            val (above, below) = framing(free, 2.5f, north)
            val y = (free.top + above + free.bottom - below) / 2
            assertTrue("$free: $y", y > free.top && y <= free.bottom)
            if (!north) assertTrue("more of the road ahead", y >= free.exactCenterY())
        }
    }

    @Test fun theLongLine_seldomStartsAnew_andBothPartsMeet() {
        // 3 km north, a point every 10 m, growing one point at a time.
        val all = (0..300).map { 12.0 + it * 10 / 110_540.0 to 76.0 }
        var changes = 0
        var was = -1
        for (n in 20..all.size) {
            val pts = all.subList(0, n)
            val at = tailStart(pts)
            if (at != was) { changes++; was = at }
            val tail = Geo.distance(pts[at].first, pts[at].second, pts.last().first, pts.last().second)
            assertTrue("$tail m", tail in 60.0..200.0)
        }
        assertTrue("$changes changes over 3 km", changes <= 31)
        assertEquals(0, tailStart(emptyList()))
        assertEquals(0, tailStart(all.take(3)))
    }

    @Test fun theSmallPicture_holdsTheWholeDrive() {
        for (line in listOf(listOf(12.97 to 77.59, 12.31 to 76.65, 11.41 to 76.70), listOf(12.90 to 77.64, 12.9004 to 77.6403))) {
            val w = 320f; val h = 168f
            val v = Overview.of(Overview.box(line)!!, w, h)!!
            val world = 512 * Math.pow(2.0, v[2])
            fun y(lat: Double) = .5 - Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)) / (2 * Math.PI)
            for ((lat, lon) in line) {
                org.junit.Assert.assertTrue(Math.abs((lon + 180) / 360 - v[0]) * world <= w / 2 - 27)
                org.junit.Assert.assertTrue(Math.abs(y(lat) - v[1]) * world <= h / 2 - 27)
            }
            org.junit.Assert.assertEquals(v[1], y(Overview.lat(v[1])), 1e-9)
        }
        org.junit.Assert.assertNull(Overview.of(Overview.with(null, 12.9, 77.6), 0f, 0f))
    }
}
