package com.canis.hejje.ui.map

import com.canis.hejje.data.Weather
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.DrivePoints
import com.canis.hejje.domain.Geo
import java.time.LocalDateTime
import java.time.ZoneId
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds

class DriveMapTest {
    @get:Rule val folder = TemporaryFolder()

    private fun at(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 12, h, m).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()

    /** [fromKm] to [toKm] along a road north of Bengaluru, [aside] km east of it. */
    private fun leg(fromKm: Double, toKm: Double, start: Long, end: Long, aside: Double = 0.0) = MapRoute(
        DoubleArray(201) { 13.0 + (fromKm + (toKm - fromKm) * it / 200) / 110.54 }, DoubleArray(201) { 77.6 + aside / 108.4 },
        FloatArray(201) { 15f }, time = LongArray(201) { start + (end - start) * it / 200 },
    )

    private fun scene(routes: List<MapRoute>) = DriveLight.scene(routes.map { r -> List(r.size) { DriveLight.At(r.lat[it], r.lon[it], r.time!![it]) } })!!

    @Test fun theLineIsCut_atSunriseAndSunset_withTheFirstPassOnTop() {
        val routes = listOf(leg(0.0, 40.0, at(5), at(7)), leg(40.0, 0.0, at(8), at(9)))
        val s = scene(routes)
        val lines = litRoutes(routes, s)
        assertEquals("drawn last, so on top", listOf(2, 2, 1), lines.map { it.part })
        // Cut without gaps or loss.
        assertEquals(routes.sumOf { it.length() }, lines.sumOf { it.length() }, 1.0)
        assertTrue(lines.last().dark!!.first()); assertFalse(lines.first().dark!!.any { it })
        assertEquals(lines[2].lat.last(), lines[1].lat.first(), 0.0)
        // One light all along: one line, as recorded.
        val day = listOf(leg(0.0, 40.0, at(9), at(10)))
        assertEquals(listOf(0), litRoutes(day, scene(day)).map { it.part })
    }

    @Test fun aChosenDayOrNight_isWhereTheMapGoes() {
        // Before sunrise 20 km north, then by day 20 km on and all the way back.
        val routes = listOf(leg(0.0, 40.0, at(5), at(8)), leg(40.0, 0.0, at(9), at(10)))
        val s = scene(routes)
        assertEquals(2, s.parts.size)
        assertEquals("the whole drive is no part", emptyList<Pair<Double, Double>>(), placesOf(routes, s, 0))
        val night = placesOf(routes, s, 1); val day = placesOf(routes, s, 2)
        assertEquals("every point is in one of them", routes.sumOf { it.size }, night.size + day.size)
        assertEquals(13.0, night.minOf { it.first }, 1e-9)
        assertTrue("the night ends on the way", night.maxOf { it.first } < 13.0 + 30 / 110.54)
        assertEquals("the day has the far end", 13.0 + 40 / 110.54, day.maxOf { it.first }, 1e-9)
        val one = listOf(leg(0.0, 40.0, at(9), at(10)))
        assertEquals("all by day: as the whole", emptyList<Pair<Double, Double>>(), placesOf(one, scene(one), 1))
    }

    private fun MapRoute.length() = (1 until size).sumOf { Geo.distance(lat[it - 1], lon[it - 1], lat[it], lon[it]) }

    @Test fun aDrivesMap_hasItsSeason_andFetchesNoHillsWhileItOpens() {
        val land = com.canis.hejje.domain.Season.of(12.9, at(9))
        val night = MapStyle.Night(7.4, emptyList())
        val style = Json.parseToJsonElement(MapStyle.json(false, night = night, land = land)).jsonObject
        val layers = style["layers"]!!.jsonArray.map { it.jsonObject }
        val ids = layers.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.containsAll(MapStyle.SHADOWS.map { it.first }))
        // Colour alone: nothing drawn by hand on the street map, which ends in straight lines.
        assertTrue(ids.none { it in listOf("town", "landcover", "farmland", "wood", "park") })
        // The hills lie under the water, the roads and the light, and are off until the drive is drawn.
        assertTrue(ids.indexOf(MapStyle.HILLS) in ids.indexOf("background")..ids.indexOf("water"))
        assertEquals("none", layers[ids.indexOf(MapStyle.HILLS)]["layout"]!!.jsonObject["visibility"]!!.jsonPrimitive.content)
        assertEquals("#%06X".format(land.ground), layers[0]["paint"]!!.jsonObject["background-color"]!!.jsonPrimitive.content)
        // Other maps stay plain and never ask for heights.
        assertTrue("dem" in style["sources"]!!.jsonObject)
    }

    @Test fun inDarkMode_theDayIsDimmed_andTheNightStaysAsItWas() {
        val s = scene(listOf(leg(0.0, 40.0, at(4), at(5)), leg(60.0, 150.0, at(10), at(12))))
        val f = s.field(0)
        val dim = f.dimmed()
        fun alpha(c: Int) = c ushr 24
        assertTrue(f.argb.any { alpha(it) < 60 } && f.argb.any { alpha(it) > 140 }) // both day and night on it
        assertTrue(dim.all { alpha(it) >= 130 })
        assertTrue(f.argb.indices.filter { alpha(f.argb[it]) >= 134 }.all { dim[it] == f.argb[it] })
        // Names are light by day too, and so is the route's outline dark.
        val night = MapStyle.Night(7.4, s.field(0).night, true)
        assertFalse("#4D4843" in MapStyle.json(true, night = night))
        assertTrue("#4D4843" in MapStyle.json(false, night = night))
        val day = MapRoute(doubleArrayOf(12.9, 13.0), doubleArrayOf(77.6, 77.6), FloatArray(2), dark = booleanArrayOf(false, false))
        assertEquals(com.canis.hejje.ui.theme.DarkPalette, day.at(com.canis.hejje.ui.theme.DarkPalette, 0))
        assertEquals(com.canis.hejje.ui.theme.LightPalette, day.at(com.canis.hejje.ui.theme.LightPalette, 0))
    }

    @Test fun nightStyle_isValid_andHidesNothingWithoutNight() {
        val s = scene(listOf(leg(0.0, 40.0, at(5), at(6)), leg(40.0, 0.0, at(8), at(9))))
        val layers = Json.parseToJsonElement(MapStyle.json(false, night = MapStyle.Night(7.4, s.field(0).night, true))).jsonObject["layers"]!!.jsonArray.map { it.jsonObject }
        val ids = layers.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(MapStyle.LIGHT_TOP in ids)
        // Street lights for the whole drive and its nights, none by day; names for all three.
        assertEquals(listOf(true, false, true), (0..2).map { "road-lit-$it" in ids })
        assertTrue((0..2).all { "place-city-$it" in ids })
        // A drive in one light needs no others.
        assertFalse("place-city-1" in MapStyle.json(false, night = MapStyle.Night(7.4, s.field(0).night)))
        // Zoom stops rise for any size of trip, or the map engine refuses the style.
        for (from in listOf(0.0, 3.2, 5.9, 8.8, 9.5, 11.0, 13.0, 15.0)) {
            val text = MapStyle.json(false, night = MapStyle.Night(from, s.field(0).night, true))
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
        val pts = listOf(DrivePoints.Pt(12.97161, 77.59462, at(5, 35), Float.NaN, 0, 0.0), DrivePoints.Pt(12.98, 77.6, at(6, 10), Float.NaN, 0, 900.0))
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
