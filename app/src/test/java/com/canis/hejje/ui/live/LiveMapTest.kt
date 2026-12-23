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
    @Test fun dayAndNight_areValidStyles_withTheDriveOverEverythingButNames() {
        val out = File("build/screens/live-styles").apply { mkdirs() }
        for (dark in listOf(false, true)) for (threeD in listOf(false, true)) {
            val json = LiveMapStyle.json(LiveColors.of(dark), threeD)
            val style = JSONObject(json)
            val layers = (0 until style.getJSONArray("layers").length()).map { style.getJSONArray("layers").getJSONObject(it) }
            val ids = layers.map { it.getString("id") }
            assertEquals("ids unique", ids.size, ids.toSet().size)
            val drive = listOf("route-casing", "tip-casing", "route", "tip", "old-stripes", "stripes")
            for (id in drive + listOf("place-dot", LiveMapStyle.PLACE_NAME, LiveMapStyle.ROAD_QUERY, LiveMapStyle.AREA_QUERY, LiveMapStyle.ROAD_NAME)) assertTrue(id, id in ids)
            // In this order, over the roads and the buildings; places last, so their names are never hidden.
            assertEquals(drive, ids.filter { it in drive })
            assertTrue(ids.indexOf("route-casing") > maxOf(ids.indexOf("motorway"), ids.indexOf("building")))
            assertTrue(ids.indexOf(LiveMapStyle.ROAD_NAME) > ids.indexOf("stripes"))
            assertEquals(LiveMapStyle.PLACE_NAME, ids.last())
            assertEquals(threeD, layers.single { it.getString("id") == "building" }.getString("type") == "fill-extrusion")
            val sources = style.getJSONObject("sources")
            for (l in layers) if (l.has("source")) assertTrue(l.getString("source"), sources.has(l.getString("source")))
            if (threeD) File(out, "tiger${if (dark) "-dark" else ""}.json").writeText(json)
        }
    }

    @Test fun theNameOfTheRoadBeingDriven_isLeftOut() {
        for (street in listOf(false, true)) {
            assertEquals("in", org.json.JSONArray(LiveMapStyle.namesBut(emptyList(), street)).getString(0))
            // Nor the flyover above it.
            val but = org.json.JSONArray(LiveMapStyle.namesBut(listOf("80\" Road", "The Flyover"), street))
            assertEquals("all", but.getString(0))
            assertEquals("!", but.getJSONArray(2).getString(0))
            val names = but.getJSONArray(2).getJSONArray(1).getJSONArray(2).getJSONArray(1)
            assertEquals(listOf("80\" Road", "The Flyover"), listOf(names.getString(0), names.getString(1)))
        }
    }

    @Test fun theMap_isDarkFromSunsetToSunrise_whereTheVehicleIs() {
        fun at(time: String) = java.time.ZonedDateTime.parse("2026-12-23T$time:00+05:30[Asia/Kolkata]").toInstant().toEpochMilli()
        // Bengaluru that day: the sun rises at about 6:37 and sets at about 17:59.
        assertEquals(listOf(true, false, false, true, true), listOf("06:20", "06:50", "17:45", "18:15", "23:00").map { LiveColors.night(12.97, 77.59, at(it)) })
        // The same moment is night in Bengaluru and day in Madrid.
        assertFalse(LiveColors.night(40.4, -3.7, at("18:15")))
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

    @Test fun theVehicle_staysInTheFreePart() {
        for (free in listOf(Rect(0, 200, 1000, 900), Rect(0, 200, 1000, 1700), Rect(0, 100, 1000, 180))) {
            val (above, below) = framing(free, 2.5f)
            val y = (free.top + above + free.bottom - below) / 2
            assertTrue("$free: $y", y > free.top && y <= free.bottom)
            assertTrue("more of the road ahead", y >= free.exactCenterY())
        }
    }

    @Test fun theLongLine_seldomStartsAnew_andBothPartsMeet() {
        // 3 km north, a point every 10 m, growing one point at a time.
        val all = (0..300).map { 12.0 + it * 10 / 110_540.0 to 76.0 }
        var changes = 0
        var was = -1
        for (n in 20..all.size) {
            val pts = all.subList(0, n)
            val at = tailStart(along(pts))
            if (at != was) { changes++; was = at }
            val tail = Geo.distance(pts[at].first, pts[at].second, pts.last().first, pts.last().second)
            assertTrue("$tail m", tail in 80.0..300.0)
        }
        assertTrue("$changes changes over 3 km", changes <= 31)
        assertEquals(0, tailStart(DoubleArray(0)))
        assertEquals(0, tailStart(along(all.take(3))))
    }

    @Test fun theLine_endsBehindTheTiger_howeverFarOutTheMapIs() {
        val all = (0..300).map { 12.0 + it * 10 / 110_540.0 to 76.0 }
        for (behind in listOf(8.0, 90.0, 640.0)) {
            val step = tailStep(behind)
            assertTrue(step >= behind)
            val cut = cutEnd(all, behind)
            assertEquals(along(all).last() - behind, along(cut).last(), .5)
            // What is left out lies in the last stretch: the long line before it is never too long.
            assertTrue(along(all)[tailStart(along(all), step)] <= along(cut).last())
        }
        assertEquals(emptyList<Any>(), cutEnd(all.take(3), 90.0))
    }

    @Test fun theLine_neverReachesTheTiger_whenItIsNewerThanThePosition() {
        fun at(m: Double) = 12.0 + m / 110_540.0 to 76.0
        // The line already has the new position at 212 m; the way ahead is still that of the one before, at 200 m.
        val line = (0..20).map { at(it * 10.0) } + at(212.0)
        val old = listOf(at(200.0), at(260.0), at(350.0))
        for (vehicle in listOf(203.0, 211.0, 218.0)) {
            val tip = cutEnd(com.canis.hejje.domain.Glide.tip(onward(line, old), at(vehicle).first, 76.0), 26.0)
            assertEquals("$vehicle", vehicle - 26, (tip.last().first - 12.0) * 110_540, .5)
        }
        assertEquals(line, onward(line, emptyList()))
        assertEquals("past its end", line, onward(line, listOf(at(150.0), at(205.0))))
        assertEquals("another road", line, onward(line, listOf(12.0 to 76.01, 12.001 to 76.01)))
    }

    @Test fun stripes_stayWhereTheyAre_asTheDriveGoesOn() {
        // A bend halfway, and a point every 7 m.
        val all = (0..100).map { if (it <= 50) 12.0 + it * 7 / 110_540.0 to 76.0 else 12.0 + 350 / 110_540.0 to 76.0 + (it - 50) * 7 / 108_900.0 }
        val at = along(all)
        val gap = LiveMap.stripeGap(LiveMap.DEFAULT_ZOOM)
        val whole = stripes(all, 0.0, gap)
        val before = stripes(all.subList(0, 60), 0.0, gap)
        fun same(a: List<Pair<Double, Double>>, b: List<Pair<Double, Double>>) = assertTrue(Geo.distance(a[0].first, a[0].second, b[0].first, b[0].second) < .05)
        before.forEachIndexed { i, s -> same(s, whole[i]) }
        // Also when only the last part of the line is drawn anew.
        val from = 40
        val first = kotlin.math.ceil(at[from] / gap).toInt()
        stripes(all.subList(from, all.size), at[from], gap).forEachIndexed { i, s -> same(s, whole[first + i]) }
        for (s in whole) assertEquals(gap * LiveMapStyle.STRIPE, along(s).last(), .2)
        // Farther out they are farther apart, so there are never too many.
        assertTrue(LiveMap.stripeGap(12.0) > 10 * gap)
    }

    @Test fun theTilt_belongsToTheZoom() {
        assertEquals(LiveMap.MAX_TILT, LiveMap.tiltAt(LiveMap.DEFAULT_ZOOM), 0.0)
        assertEquals(0.0, LiveMap.tiltAt(12.0), 0.0)
        assertTrue(LiveMap.tiltAt(14.0) in 5.0..45.0)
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
