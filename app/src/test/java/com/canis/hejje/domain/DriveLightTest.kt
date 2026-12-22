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

    @Test fun outInTheDark_backInDaylight_splitsAtTheStop() {
        val s = DriveLight.scene(listOf(leg(0.0, 60.0, at(5), at(6)), leg(60.0, 0.0, at(8), at(9))))!!
        val w = s.ways!!
        assertEquals(at(7).toDouble(), w.split.toDouble(), 10 * 60_000.0)
        assertEquals(60.0, w.km, 6.0)
        assertEquals(2, s.fields.size)
        assertTrue("dark going out", s.fields[0].shade(lat0 + 0.05, lon0) > 0.7f)
        assertTrue("bright coming back", s.fields[1].shade(lat0 + 0.05, lon0) < 0.35f)
        assertEquals(listOf(DriveLight.Kind.SUNRISE), s.moments.map { it.kind })
    }

    @Test fun sameRoadInTheSameLight_hasNoSwitch() {
        assertNull("both dark", DriveLight.scene(listOf(leg(0.0, 60.0, at(1), at(2)), leg(60.0, 0.0, at(22), at(23))))!!.ways)
        assertNull("both bright", DriveLight.scene(listOf(leg(0.0, 60.0, at(9), at(10)), leg(60.0, 0.0, at(14), at(15))))!!.ways)
    }

    @Test fun oneWayIntoTheNight_changesAlongTheRoute() {
        val s = DriveLight.scene(listOf(leg(0.0, 150.0, at(16, 30), at(19, 30))))!!
        assertNull(s.ways)
        assertTrue(s.fields.single().shade(lat0 + 10 / 110.54, lon0) < 0.4f)
        assertTrue(s.fields.single().shade(lat0 + 140 / 110.54, lon0) > 0.7f)
        assertEquals(DriveLight.Kind.SUNSET, s.moments.single().kind)
    }

    @Test fun differentEnds_sharingARoad_stillHasTwoWays() {
        // From km 20 up to km 60 by day, back past the start to km 0 in the dark.
        val s = DriveLight.scene(listOf(leg(20.0, 60.0, at(16), at(17)), leg(60.0, 0.0, at(19), at(20, 30))))!!
        assertEquals(40.0, s.ways!!.km, 5.0)
    }

    @Test fun aLoop_andAShortSharedBit_haveNoSwitch() {
        // Out at dawn on one road, back on another 5 km east.
        assertNull(DriveLight.scene(listOf(leg(0.0, 50.0, at(5), at(6)) + leg(50.0, 0.0, at(8), at(9), 5.0)))!!.ways)
        // Only the first 1.5 km near home is shared.
        val out = leg(0.0, 1.5, at(5), at(5, 5)) + leg(1.5, 40.0, at(5, 6), at(6), 0.0, 9.0)
        val back = leg(40.0, 1.5, at(8), at(9), 9.0, 18.0) + leg(1.5, 1.5, at(9, 1), at(9, 20), 18.0, 0.0) + leg(1.5, 0.0, at(9, 21), at(9, 25))
        assertNull(DriveLight.scene(listOf(out, back))!!.ways)
    }

    @Test fun threePasses_splitOnceBetweenDarkAndLight() {
        val s = DriveLight.scene(listOf(leg(0.0, 30.0, at(4), at(4, 40)), leg(30.0, 0.0, at(5), at(5, 40)), leg(0.0, 30.0, at(9), at(9, 40))))!!
        assertNotNull(s.ways)
        assertTrue(s.ways!!.split in at(5)..at(9))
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
        val f = DriveLight.scene(listOf(leg(0.0, 100.0, at(18), at(18, 20))))!!.fields.single()
        fun el(lon: Double) = Sun.position(lat0 + 0.45, lon, at(18, 10)).first
        for (lon in listOf(lon0 - 5, lon0 - 2, lon0, lon0 + 2, lon0 + 5)) {
            assertEquals("at $lon", DriveLight.light(el(lon), 30.0, 0.0, 20.0)[3].toFloat(), f.shade(lat0 + 0.45, lon), 0.05f)
        }
        assertTrue(f.shade(lat0, lon0 + 5) > f.shade(lat0, lon0 - 5) + 0.15f)
    }

    @Test fun zoomedOutAndDraggedToACorner_theMapShowsOnlyLitPlaces() {
        for (km in listOf(2.0, 150.0, 900.0)) for ((w, h) in listOf(360.0 to 340.0, 412.0 to 915.0, 915.0 to 412.0)) {
            val b = DriveLight.scene(listOf(leg(0.0, km, at(1), at(4))))!!.fields.single().box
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
            val f = DriveLight.scene(listOf(leg(0.0, km, at(1), at(4))))!!.fields.single()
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
        for (f in s.fields) {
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

    @Test fun shared_marksOnlyTheRoadUsedByTheOtherHalf() {
        val out = leg(0.0, 40.0, at(5), at(6))
        val back = leg(40.0, 20.0, at(8), at(8, 30)) + leg(20.0, 0.0, at(8, 31), at(9), 3.0)
        val (a, b) = DriveLight.shared(listOf(out, back), at(7))
        assertTrue(a.last()); assertFalse(a.first())
        assertTrue(b.first()); assertFalse(b.last())
    }

    @Test fun emptyAndTinyTrips_areHarmless() {
        assertNull(DriveLight.scene(emptyList()))
        assertNull(DriveLight.scene(listOf(listOf(DriveLight.At(lat0, lon0, at(5))))))
        assertNotNull(DriveLight.scene(listOf(leg(0.0, 0.2, at(12), at(12, 2)))))
    }
}
