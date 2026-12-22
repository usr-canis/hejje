package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Drives north from Bengaluru, where the sun rose at about 06:33 and set at about 17:55 on this day. */
class DriveLightTest {
    private fun at(h: Int, m: Int = 0, day: Int = 12) = LocalDateTime.of(2026, 12, day, h, m).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
    private val lat0 = 13.0
    private val lon0 = 77.6

    /** [fromKm] to [toKm] along the road north; [aside] moves it to another road, km east. */
    private fun leg(fromKm: Double, toKm: Double, start: Long, end: Long, aside: Double = 0.0, asideTo: Double = aside) = List(61) { i ->
        val f = i / 60.0
        DriveLight.At(lat0 + (fromKm + (toKm - fromKm) * f) / 110.54, lon0 + (aside + (asideTo - aside) * f) / 108.4, start + ((end - start) * f).toLong())
    }

    private fun names(s: DriveLight.Scene) = s.parts.map { (if (it.day) "Day " else "Night ") + it.number }

    @Test fun outInTheDark_backInDaylight_isANightAndADay() {
        val s = DriveLight.scene(listOf(leg(0.0, 60.0, at(5), at(6)), leg(60.0, 0.0, at(8), at(9))))!!
        assertEquals(listOf("Night 1", "Day 1"), names(s))
        assertEquals("cut at sunrise", at(6, 33).toDouble(), s.parts[0].to.toDouble(), 5 * 60_000.0)
        assertEquals(s.parts[0].to, s.parts[1].from)
        assertEquals(at(5), s.parts.first().from); assertEquals(at(9), s.parts.last().to)
        assertTrue("dark going out", s.field(1).shade(lat0 + 0.05, lon0) > 0.7f)
        assertTrue("bright coming back", s.field(2).shade(lat0 + 0.05, lon0) < 0.35f)
        assertEquals(listOf(DriveLight.Kind.SUNRISE), s.moments.map { it.kind })
        assertEquals(1, s.partAt(at(5, 30))); assertEquals(2, s.partAt(at(8, 30)))
    }

    /** A part's light is only worked out once somebody looks at it: opening a trip pays for the whole drive alone. */
    @Test fun aPartsLight_isMadeWhenAskedFor() {
        val s = DriveLight.scene(listOf(leg(0.0, 60.0, at(5), at(6)), leg(60.0, 0.0, at(8), at(9))))!!
        assertTrue(s.ready(0)); assertFalse(s.ready(1)); assertFalse(s.ready(2))
        s.field(2)
        assertFalse(s.ready(1)); assertTrue(s.ready(2))
    }

    @Test fun threeDays_areNumberedDaysAndNights() {
        val s = DriveLight.scene(listOf(leg(0.0, 300.0, at(9), at(20)), leg(300.0, 300.2, at(20, 5), at(23)), leg(300.2, 500.0, at(4, day = 13), at(21, day = 13)), leg(500.0, 0.0, at(3, day = 14), at(12, day = 14))))!!
        assertEquals(listOf("Day 1", "Night 1", "Day 2", "Night 2", "Day 3"), names(s))
        assertTrue(s.parts.zipWithNext().all { (a, b) -> a.to == b.from && a.to > a.from })
    }

    @Test fun oneLightAllAlong_hasNoParts() {
        assertTrue("dark", names(DriveLight.scene(listOf(leg(0.0, 60.0, at(1), at(2))))!!).isEmpty())
        assertTrue("bright", names(DriveLight.scene(listOf(leg(0.0, 60.0, at(9), at(10)), leg(60.0, 0.0, at(14), at(15))))!!).isEmpty())
    }

    @Test fun lessThanHalfAnHour_joinsItsNeighbour() {
        // Off 20 minutes before sunrise: a day's drive. Off 40 minutes before it: a night, then a day.
        assertTrue(names(DriveLight.scene(listOf(leg(0.0, 100.0, at(6, 13), at(9))))!!).isEmpty())
        assertEquals(listOf("Night 1", "Day 1"), names(DriveLight.scene(listOf(leg(0.0, 100.0, at(5, 53), at(9))))!!))
        // Home 20 minutes after sunset.
        assertTrue(names(DriveLight.scene(listOf(leg(0.0, 100.0, at(15), at(18, 15))))!!).isEmpty())
        assertEquals(listOf("Day 1", "Night 1"), names(DriveLight.scene(listOf(leg(0.0, 150.0, at(16, 30), at(19, 30))))!!))
    }

    @Test fun wholeDrive_changesAlongTheRoute() {
        val s = DriveLight.scene(listOf(leg(0.0, 150.0, at(16, 30), at(19, 30))))!!
        assertTrue(s.field(0).shade(lat0 + 10 / 110.54, lon0) < 0.4f)
        assertTrue(s.field(0).shade(lat0 + 140 / 110.54, lon0) > 0.7f)
        val sunset = s.moments.single()
        assertEquals(DriveLight.Kind.SUNSET, sunset.kind)
        // Seen at the end of the day and the start of the night.
        assertTrue(s.within(1, sunset.from, sunset.to) && s.within(2, sunset.from, sunset.to))
    }

    @Test fun rainAndMist_showWhereTheyWere_onlyWithWeather() {
        val legs = listOf(leg(0.0, 120.0, at(10), at(14)))
        val sky = (9..15).map { DriveLight.Sky(at(it), 95.0, if (it in 12..13) 3.0 else 0.0, if (it <= 10) 0.4 else 15.0) }
        val s = DriveLight.scene(legs, sky)!!
        val rain = s.moments.single { it.kind == DriveLight.Kind.RAIN }
        assertEquals(at(11).toDouble(), rain.from.toDouble(), 3 * 60_000.0)
        assertEquals(at(13).toDouble(), rain.to.toDouble(), 3 * 60_000.0)
        assertTrue(DriveLight.scene(legs)!!.moments.isEmpty())
    }

    @Test fun everyPlaceIsLit_byTheSunThereAtTheNearestMoment() {
        // The sun's direction gives the same height as the full formula, anywhere.
        for ((la, lo, h) in listOf(Triple(13.0, 77.6, 5), Triple(60.0, 10.0, 17), Triple(-33.0, 151.0, 22))) {
            val v = Sun.direction(at(h))
            val a = Math.toRadians(la); val o = Math.toRadians(lo)
            val el = Math.toDegrees(Math.asin(Math.cos(a) * Math.cos(o) * v[0] + Math.cos(a) * Math.sin(o) * v[1] + Math.sin(a) * v[2]))
            assertEquals(Sun.position(la, lo, at(h)).first, el, 0.01)
        }
        // A short drive just after sunset: night falls from the east, across the whole picture.
        val f = DriveLight.scene(listOf(leg(0.0, 100.0, at(18), at(18, 20))))!!.field(0)
        fun el(lon: Double) = Sun.position(lat0 + 0.45, lon, at(18, 10)).first
        for (lon in listOf(lon0 - 5, lon0 - 2, lon0, lon0 + 2, lon0 + 5)) {
            assertEquals("at $lon", DriveLight.light(el(lon), 30.0, 0.0, 20.0)[3].toFloat(), f.shade(lat0 + 0.45, lon), 0.05f)
        }
        assertTrue(f.shade(lat0, lon0 + 5) > f.shade(lat0, lon0 - 5) + 0.15f)
    }

    @Test fun zoomedOutAndDraggedToACorner_theMapShowsOnlyLitPlaces() {
        for (km in listOf(2.0, 150.0, 900.0)) for ((w, h) in listOf(360.0 to 340.0, 412.0 to 915.0, 915.0 to 412.0)) {
            val b = DriveLight.scene(listOf(leg(0.0, km, at(1), at(4))))!!.field(0).box
            val d = maxOf(km / 110.54, 0.23)
            val middle = DriveLight.Box(lat0 - d, lon0 - 0.23, lat0 + km / 110.54 + d, lon0 + 0.23)
            val z = DriveLight.coverZoom(b, middle, w, h)
            val world = 512 * Math.pow(2.0, z)
            assertTrue(middle.east + w / 2 / world * 360 <= b.east + 1e-6 && middle.west - w / 2 / world * 360 >= b.west - 1e-6)
            fun merc(l: Double) = Math.log(Math.tan(Math.PI / 4 + Math.toRadians(l) / 2))
            assertTrue(merc(middle.north) + h / 2 / world * 2 * Math.PI <= merc(b.north) + 1e-9)
        }
    }

    @Test fun nightHasAnOutline_andNoEdge() {
        for (km in listOf(3.0, 60.0, 500.0)) {
            val f = DriveLight.scene(listOf(leg(0.0, km, at(1), at(4))))!!.field(0)
            assertTrue("$km km: dark all over", f.argb.all { it ushr 24 > 190 })
            assertTrue("night has an outline", f.night.isNotEmpty())
            assertTrue(f.night.flatten().all { r -> r[0] == r[r.size - 2] && r[1] == r[r.size - 1] })
            assertTrue(DriveLight.contains(f.night.first().first(), lon0, lat0 + km / 2 / 110.54))
        }
    }

    @Test fun outlines_keepHolesWithTheirArea() {
        val ring = DriveLight.outlines(9) { x, y -> x in 1..5 && y in 1..5 && !(x == 3 && y == 3) || x == 7 && y == 7 }
        assertEquals(listOf(1, 2), ring.map { it.size }.sorted())
    }

    /** The map tests every road and name against the night's outline: thousands of corners made it slow to open. */
    @Test fun nightOutline_hasFewCorners_andStillFollowsTheNight() {
        val s = DriveLight.scene(listOf(leg(0.0, 60.0, at(5), at(6)), leg(60.0, 0.0, at(8), at(9)), leg(0.0, 90.0, at(16), at(19, 30), 0.0, 60.0)))!!
        for (f in (0..s.parts.size).map(s::field).filter { it.night.isNotEmpty() }) {
            val corners = f.night.sumOf { a -> a.sumOf { it.size / 2 } }
            assertTrue("$corners corners", corners in 4..400)
            var wrong = 0
            for (y in 0 until f.size step 4) for (x in 0 until f.size step 4) {
                val lon = f.box.west + (f.box.east - f.box.west) * (x + 0.5) / f.size
                val top = DriveLight.merc(f.box.north)
                val lat = DriveLight.unmerc(top - (top - DriveLight.merc(f.box.south)) * (y + 0.5) / f.size)
                val inside = f.night.any { a -> DriveLight.contains(a[0], lon, lat) && a.drop(1).none { DriveLight.contains(it, lon, lat) } }
                if (inside != (f.argb[y * f.size + x] ushr 24 > 143)) wrong++
            }
            assertTrue("$wrong of 6400 places wrong", wrong < 64)
        }
    }

    @Test fun emptyAndTinyTrips_areHarmless() {
        assertNull(DriveLight.scene(emptyList()))
        assertNull(DriveLight.scene(listOf(listOf(DriveLight.At(lat0, lon0, at(5))))))
        assertNotNull(DriveLight.scene(listOf(leg(0.0, 0.2, at(12), at(12, 2)))))
    }
}
