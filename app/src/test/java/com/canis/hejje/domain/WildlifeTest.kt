package com.canis.hejje.domain

import com.canis.hejje.data.WildlifeRecords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WildlifeTest {
    private val reserves = Reserves.load { File("src/main/assets/${Reserves.FILE}").readText() }

    /** North along 76.5 E, a point every 100 m, a minute per km. */
    private fun drive(from: Double, to: Double, lon: Double = 76.5, start: Long = 0) =
        List(((to - from) * 1105.7).toInt()) { i -> DriveLight.At(from + i / 1105.7, lon, start + i * 6_000L) }

    private fun record(sci: String, lat: Double, lon: Double, hidden: Boolean = false, group: Char = 'M') = Wildlife.Record(sci, sci, group, lat, lon, hidden, 2020)

    @Test fun reserves_holdTheRoadsThroughThem_andNotTheTownsAround() {
        fun at(lat: Double, lon: Double) = Reserves.at(lat, lon, reserves)?.name
        assertEquals(12, reserves.size)
        assertEquals("Bandipur", at(11.665, 76.628)); assertEquals("Mudumalai", at(11.570, 76.560)); assertEquals("Nagarahole", at(12.045, 76.12))
        assertEquals("Periyar", at(9.48, 77.20)); assertEquals("Kali", at(15.00, 74.45))
        assertNull(at(12.30, 76.65)); assertNull(at(12.97, 77.59)); assertNull(at(11.41, 76.70))
    }

    @Test fun onlyWildLandCounts_neverTownsOrFields() {
        val d = listOf(drive(13.0, 13.3, 77.0))
        fun kinds(k: (Double) -> LandCover.Kind?) = Wildlife.stretches(d, reserves) { lat, _ -> k(lat) }
        assertTrue(kinds { LandCover.Kind.TOWN }.isEmpty()); assertTrue(kinds { LandCover.Kind.CROPS }.isEmpty()); assertTrue(kinds { null }.isEmpty())
        val s = kinds { if (it in 13.1..13.2) LandCover.Kind.DECIDUOUS else LandCover.Kind.CROPS }.single()
        assertEquals(11.0, s.km, 0.6); assertEquals(13.15, s.lat, 0.01); assertNull(s.reserve)
        // Fields for a moment do not cut a forest in two; a small wood is not worth a mark.
        assertEquals(1, kinds { if (it in 13.14..13.15) LandCover.Kind.CROPS else LandCover.Kind.MIXED }.size)
        assertTrue(kinds { if (it in 13.1..13.112) LandCover.Kind.MIXED else LandCover.Kind.CROPS }.isEmpty())
    }

    @Test fun aReserveIsOneStretch_alsoOnTheWayBack() {
        val out = drive(11.60, 11.75, 76.63)
        val back = out.reversed().mapIndexed { i, p -> DriveLight.At(p.lat, p.lon, 90_000_000L + i * 6_000L) }
        val s = Wildlife.stretches(listOf(out, back), reserves) { _, _ -> LandCover.Kind.DECIDUOUS }
        assertEquals(1, s.count { it.reserve == "Bandipur" })
        assertTrue(s.first { it.reserve == "Bandipur" }.km > 15)
        assertEquals("the forest outside it, once", s.count { it.reserve == null }, s.filter { it.reserve == null }.map { (it.lat * 20).toInt() }.toSet().size)
    }

    @Test fun rareAnimals_areOfTheForest_andNeverPinnedToWhereTheyWere() {
        val s = Wildlife.stretches(listOf(drive(11.62, 11.70, 76.63)), reserves) { _, _ -> LandCover.Kind.DECIDUOUS }
        val tiger = record("Panthera tigris", 11.75, 76.70, hidden = true)
        val found = Wildlife.found(
            s, listOf(tiger, record("Axis axis", 11.66, 76.64), record("Axis axis", 11.66, 76.64), record("Rusa unicolor", 11.66, 76.70), record("Panthera tigris", 11.95, 76.70, hidden = true)),
        ).single { it.stretch.reserve == "Bandipur" }
        // Within 2 km of the road, or in the same blurred square; not 7 km off, nor in the next square.
        assertEquals(listOf("Spotted deer" to 2), found.near.map { it.name to it.count })
        assertEquals(listOf("Tiger" to 1), found.hidden.map { it.name to it.count })
        // In a reserve the tiger is the mark; it stands on the road driven, not where the record says.
        assertEquals(Animal.TIGER, found.mark)
        assertTrue(found.stretch.points.any { it.lat == found.stretch.lat && it.lon == found.stretch.lon })
        assertTrue(Geo.distance(found.stretch.lat, found.stretch.lon, tiger.lat, tiger.lon) > 5_000)
    }

    @Test fun marks_standLooselyInTheForest_whereverTheRecordsAre() {
        val s = Wildlife.stretches(listOf(drive(11.62, 11.70, 76.63)), reserves) { _, _ -> LandCover.Kind.DECIDUOUS }.first { it.reserve == "Bandipur" }
        val forest = Forest.of(s, reserves) { _, _ -> null }!!
        val spots = forest.places(5, emptyList())
        assertEquals(5, spots.size)
        assertEquals("the same each time", spots, forest.places(5, emptyList()))
        for ((lat, lon) in spots) {
            assertEquals("Bandipur", Reserves.at(lat, lon, reserves)?.name)
            assertTrue("off the road", s.points.minOf { Geo.distance(it.lat, it.lon, lat, lon) } > 700)
        }
        for (a in spots) for (b in spots) if (a !== b) assertTrue("apart", Geo.distance(a.first, a.second, b.first, b.second) > 1_000)
    }

    @Test fun theForestAroundTheRoad_isWildLandOnly_andStripedWithSoftEdges() {
        val s = Wildlife.stretches(listOf(drive(13.0, 13.2, 77.0)), reserves) { _, _ -> LandCover.Kind.SAVANNA }.single()
        // Fields east of the road.
        val f = Forest.of(s, reserves) { _, lon -> if (lon > 77.02) LandCover.Kind.CROPS else LandCover.Kind.SAVANNA }!!
        assertTrue(f.at(13.1, 76.98) > 0.95f); assertEquals(0f, f.at(13.1, 77.04), 0f); assertEquals("too far off", 0f, f.at(13.1, 76.93), 0.01f)
        assertTrue(f.places(5, emptyList()).all { it.second < 77.02 })
        val p = f.stripes(dark = false)
        val seen = p.argb.filter { it ushr 24 > 60 }
        assertTrue("stripes", seen.count { it shr 16 and 255 < 60 } > seen.size / 12); assertTrue("and fur between", seen.count { it shr 16 and 255 > 200 } > seen.size / 4)
        assertTrue("no hard edge", (0 until p.width).all { p.argb[it] ushr 24 < 40 })
        assertNull(Forest.of(s, reserves) { _, _ -> LandCover.Kind.CROPS })
    }

    @Test fun theTigerIsTheMark_whereverOneWasRecorded_andItsForestIsStriped() {
        val s = Wildlife.stretches(listOf(drive(13.0, 13.1, 77.0)), reserves) { _, _ -> LandCover.Kind.MIXED }
        val with = Wildlife.found(s, List(4) { record("Elephas maximus", 13.05, 77.0) } + record("Panthera tigris", 13.05, 77.0, hidden = true)).single()
        assertEquals(Animal.TIGER, with.mark); assertEquals(listOf(Animal.TIGER, Animal.ELEPHANT), Wildlife.shown(with)); assertTrue(Wildlife.tigers(with))
        assertFalse(Wildlife.tigers(Wildlife.found(s, listOf(record("Elephas maximus", 13.05, 77.0))).single()))
    }

    @Test fun marksDiffer_whereTheRecordsAllowIt() {
        val s = Wildlife.stretches(listOf(drive(13.0, 13.1, 77.0), drive(13.5, 13.6, 77.0, 9_000_000)), reserves) { _, _ -> LandCover.Kind.GRASS }
        val r = listOf(13.05, 13.55).flatMap { la -> List(3) { record("Elephas maximus", la, 77.0) } + record("Melursus ursinus", la, 77.0) + List(9) { record("Pavo cristatus", la, 77.0, group = 'A') } }
        assertEquals("birds are always the most recorded: they come last", listOf(Animal.ELEPHANT, Animal.BEAR), Wildlife.found(s, r).map { it.mark })
        assertTrue(Wildlife.found(s, emptyList()).isEmpty())
    }

    @Test fun months_wrapAroundTheYear() {
        assertEquals(listOf(12, 1, 2), Wildlife.months(1)); assertEquals(listOf(11, 12, 1), Wildlife.months(12)); assertEquals(listOf(5, 6, 7), Wildlife.months(6))
    }

    @Test fun recordsWithoutALicence_ADateOrAGoodPlace_areLeftOut() {
        fun inat(extra: String = "", licence: String = "\"cc-by-nc\"", accuracy: String = "30", hidden: Boolean = false, name: String = "Axis axis", day: String = "\"2020-11-02\"") =
            WildlifeRecords.inatRecord(Json.parseToJsonElement("""{"location":"11.6,76.6","public_positional_accuracy":$accuracy,"obscured":$hidden,"license_code":$licence,"observed_on":$day,"taxon":{"name":"$name","preferred_common_name":"Chital","iconic_taxon_name":"Mammalia"}$extra}""").jsonObject)
        assertNotNull(inat()); assertNull(inat(licence = "null")); assertNull(inat(accuracy = "null")); assertNull(inat(accuracy = "1500")); assertNull(inat(day = "null"))
        assertNull("only the genus", inat(name = "Axis")); assertNull(inat(name = "Canis familiaris"))
        // A blurred place needs no accuracy, and is marked so.
        assertTrue(inat(hidden = true, accuracy = "28000")!!.hidden)
        assertEquals("Elephas maximus", inat(name = "Elephas maximus indicus")!!.sci)
        fun gbif(dataset: String = "x", licence: String = "http://creativecommons.org/licenses/by/4.0/legalcode", more: String = "") =
            WildlifeRecords.gbifRecord(Json.parseToJsonElement("""{"datasetKey":"$dataset","license":"$licence","species":"Bos gaurus","decimalLatitude":11.6,"decimalLongitude":76.6,"coordinateUncertaintyInMeters":100.0,"year":2019$more}""").jsonObject)
        assertFalse(gbif()!!.hidden); assertNull(gbif(licence = "UNSPECIFIED")); assertNull("had from iNaturalist", gbif("50c9509d-22c7-4a22-a47d-8c48425ef4a7"))
        assertTrue(gbif(more = ""","dataGeneralizations":"rounded"""")!!.hidden)
    }
}
