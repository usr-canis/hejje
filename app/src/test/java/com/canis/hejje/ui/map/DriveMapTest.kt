package com.canis.hejje.ui.map

import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Replay
import com.canis.hejje.replay.Weather
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import java.time.LocalDateTime
import java.time.ZoneId

class DriveMapTest {
    @get:Rule val folder = TemporaryFolder()

    private fun at(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 12, h, m).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()

    /** [fromKm] to [toKm] along a road north of Bengaluru, [aside] km east of it. */
    private fun leg(fromKm: Double, toKm: Double, start: Long, end: Long, aside: Double = 0.0) = MapRoute(
        DoubleArray(201) { 13.0 + (fromKm + (toKm - fromKm) * it / 200) / 110.54 }, DoubleArray(201) { 77.6 + aside / 108.4 },
        FloatArray(201) { 15f }, time = LongArray(201) { start + (end - start) * it / 200 },
    )

    private fun scene(routes: List<MapRoute>) = DriveLight.scene(routes.map { r -> List(r.size) { DriveLight.At(r.lat[it], r.lon[it], r.time!![it]) } })!!

    @Test fun sharedRoadShowsOneWay_theRestOfTheOtherIsFaint() {
        // Out on the road; back on it only from km 20, after a parallel road 3 km east.
        val routes = listOf(leg(0.0, 40.0, at(5), at(6)), leg(40.0, 20.0, at(8), at(8, 30), 3.0), leg(20.0, 0.0, at(8, 31), at(9)))
        val s = scene(routes)
        assertNotNull(s.ways)
        val parts = litRoutes(routes, s)
        fun shownAt(km: Double, aside: Double, way: Int) = parts.filter { p ->
            (0 until p.size).any { Geo.distance(p.lat[it], p.lon[it], 13.0 + km / 110.54, 77.6 + aside / 108.4) < 150 }
        }.map { it.strength(way) }.sortedDescending()
        assertEquals("only the way chosen on the shared road", listOf(1f, 0f), shownAt(10.0, 0.0, 0))
        assertEquals(listOf(1f, 0f), shownAt(10.0, 0.0, 1))
        assertEquals("the other way's own road stays, faint", listOf(0.4f), shownAt(30.0, 3.0, 0))
        assertEquals(listOf(1f), shownAt(30.0, 3.0, 1))
        // Cut into parts without gaps or loss.
        assertEquals(routes.sumOf { it.length() }, parts.sumOf { it.length() }, 1.0)
        assertTrue(parts.filter { it.way == 0 }.all { it.dark!!.all { d -> d } })
        assertFalse(parts.last().dark!!.any { it })
    }

    private fun MapRoute.length() = (1 until size).sumOf { Geo.distance(lat[it - 1], lon[it - 1], lat[it], lon[it]) }

    @Test fun aDrivesMap_hasItsSeason_andFetchesNoHillsWhileItOpens() {
        val land = com.canis.hejje.domain.Season.of(12.9, at(9))
        val night = MapStyle.Night(7.4, listOf(emptyList()))
        val style = Json.parseToJsonElement(MapStyle.json(false, night = night, land = land)).jsonObject
        val layers = style["layers"]!!.jsonArray.map { it.jsonObject }
        val ids = layers.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.containsAll(MapStyle.SHADOWS.map { it.first } + listOf("town", "farmland", "wood")))
        // The hills lie under the water, the roads and the light, and are off until the drive is drawn.
        assertTrue(ids.indexOf(MapStyle.HILLS) in ids.indexOf("wood")..ids.indexOf("water"))
        assertEquals("none", layers[ids.indexOf(MapStyle.HILLS)]["layout"]!!.jsonObject["visibility"]!!.jsonPrimitive.content)
        assertEquals("#%06X".format(land.ground), layers[0]["paint"]!!.jsonObject["background-color"]!!.jsonPrimitive.content)
        // Other maps stay plain and never ask for heights.
        assertTrue("dem" in style["sources"]!!.jsonObject)
        assertFalse("dem" in MapStyle.json(false))
    }

    @Test fun inDarkMode_theDayIsDimmed_andTheNightStaysAsItWas() {
        val s = scene(listOf(leg(0.0, 40.0, at(4), at(5)), leg(60.0, 150.0, at(10), at(12))))
        val f = s.fields[0]
        val dim = f.dimmed()
        fun alpha(c: Int) = c ushr 24
        assertTrue(f.argb.any { alpha(it) < 60 } && f.argb.any { alpha(it) > 140 }) // both day and night on it
        assertTrue(dim.all { alpha(it) >= 130 })
        assertTrue(f.argb.indices.filter { alpha(f.argb[it]) >= 134 }.all { dim[it] == f.argb[it] })
        // Names are light by day too, and so is the route's outline dark.
        val night = MapStyle.Night(7.4, s.fields.map { it.night })
        assertFalse("#4D4843" in MapStyle.json(true, night = night))
        assertTrue("#4D4843" in MapStyle.json(false, night = night))
        val day = MapRoute(doubleArrayOf(12.9, 13.0), doubleArrayOf(77.6, 77.6), FloatArray(2), dark = booleanArrayOf(false, false))
        assertEquals(com.canis.hejje.ui.theme.DarkPalette, day.at(com.canis.hejje.ui.theme.DarkPalette, 0))
        assertEquals(com.canis.hejje.ui.theme.LightPalette, day.at(com.canis.hejje.ui.theme.LightPalette, 0))
    }

    @Test fun nightStyle_isValid_andHidesNothingWithoutNight() {
        val s = scene(listOf(leg(0.0, 40.0, at(5), at(6)), leg(40.0, 0.0, at(8), at(9))))
        val layers = Json.parseToJsonElement(MapStyle.json(false, night = MapStyle.Night(7.4, s.fields.map { it.night }))).jsonObject["layers"]!!.jsonArray.map { it.jsonObject }
        val ids = layers.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(MapStyle.LIGHT_TOP in ids)
        // Street lights only on the way that was dark; names on both.
        assertTrue("road-lit-0" in ids && "road-lit-1" !in ids)
        assertTrue("place-city-0" in ids && "place-city-1" in ids)
        // Zoom stops rise for any size of trip, or the map engine refuses the style.
        for (from in listOf(0.0, 3.2, 5.9, 8.8, 9.5, 11.0, 13.0, 15.0)) {
            val text = MapStyle.json(false, night = MapStyle.Night(from, s.fields.map { it.night }))
            Regex("""\["interpolate",\["linear"],\["zoom"],([-0-9.,E]+)]""").findAll(text).forEach { m ->
                val zooms = m.groupValues[1].split(",").filterIndexed { i, _ -> i % 2 == 0 }.map { it.toDouble() }
                assertTrue("$from: $zooms", zooms.zipWithNext().all { (a, b) -> b > a })
            }
        }
    }

    @Test fun everyCornerCanBeDraggedToTheMiddle_butNotFarBeyond() {
        for (box in listOf(LatLngBounds.from(13.4, 77.8, 12.9, 77.5), LatLngBounds.from(12.93, 77.61, 12.92, 77.6))) {
            val area = dragArea(box)
            for (p in listOf(box.northWest, box.northEast, box.southWest, box.southEast)) assertTrue(area.contains(p))
            assertTrue("room past the corner", area.latitudeNorth - box.latitudeNorth >= 0.22 && area.longitudeEast - box.longitudeEast >= 0.22)
            assertFalse(area.contains(LatLng(20.0, 77.6)))
        }
    }

    @Test fun weatherIsAskedForOnce_andKept() = runBlocking {
        var asked = 0
        var online = false
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            if (!online) throw java.io.IOException("offline")
            val body = """{"hourly":{"time":["2026-12-12T00:00"],"weather_code":[45],"cloud_cover":[90],"precipitation":[2.5],"visibility":[null]}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val pts = listOf(Replay.Pt(12.97161, 77.59462, at(5, 35), Float.NaN, 0, 0.0), Replay.Pt(12.98, 77.6, at(6, 10), Float.NaN, 0, 900.0))
        val dir = folder.newFolder()
        assertNull(Weather.saved(dir, pts))
        assertNull("offline is not an error", Weather.keep(http, dir, pts))
        online = true
        // The test's day lies ahead of a clock before it; the lookup is only kept once the drive is over.
        val hours = Weather.keep(http, dir, pts)!!
        assertEquals(0.8, DriveSky.sky(hours.first()).visKm, 0.01)
        if (System.currentTimeMillis() > at(12)) assertEquals(2.5, Weather.saved(dir, pts)!!.first().rain, 0.0)
        assertEquals(2, asked)
    }
}
