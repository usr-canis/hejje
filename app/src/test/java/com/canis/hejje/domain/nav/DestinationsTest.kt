package com.canis.hejje.domain.nav

import com.canis.hejje.domain.nav.Destinations.Candidate
import com.canis.hejje.domain.nav.Destinations.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationsTest {
    private val home = 12.9116 to 77.6474
    private val office = 12.9352 to 77.6245
    private val nandi = 13.3702 to 77.6835

    private fun trip(id: Long, from: Pair<Double, Double>, to: Pair<Double, Double>, days: Int, fromName: String? = null, toName: String? = null) =
        Candidate(id, 1_700_000_000_000L + days * 86_400_000L, from.first, from.second, to.first, to.second, fromName, toName)

    private val trips = listOf(
        trip(1, home, office, 1, "HSR Layout, Bengaluru", "Koramangala, Bengaluru"),
        trip(2, office, home, 2, "Koramangala, Bengaluru", "HSR Layout, Bengaluru"),
        trip(3, home, nandi, 3, "HSR Layout, Bengaluru", "Nandi Hills, Chikkaballapur"),
    )
    private val places = listOf(Place("Home", home.first, home.second, 200.0), Place("Office", office.first, office.second, 200.0))

    @Test fun parse_readsPointsNamesAndLabelledPoints() {
        assertEquals(Destinations.Wanted(12.9, 77.6, null), Destinations.parse("geo:12.9,77.6"))
        assertEquals(Destinations.Wanted(null, null, "Nandi Hills"), Destinations.parse("geo:0,0?q=Nandi%20Hills"))
        assertEquals(Destinations.Wanted(12.93, 77.62, "Office"), Destinations.parse("geo:0,0?q=12.93,77.62(Office)"))
        assertEquals(Destinations.Wanted(null, null, "home"), Destinations.parse("geo:0,0?q=home"))
        assertNull(Destinations.parse("geo:0,0"))
        assertNull(Destinations.parse("https://example.com"))
        assertNull(Destinations.parse(null))
    }

    @Test fun aPoint_followsATripEndingThere_startingNearestToHere() {
        val c = Destinations.pick(Destinations.Wanted(office.first + 0.001, office.second, null), places, trips, home)!!
        assertEquals(1L, c.tripId)
        assertFalse(c.reversed)
    }

    @Test fun onlyATripFromThere_isDrivenTheOtherWay() {
        // No trip ends at Nandi Hills' start... but one starts at home: going home from Nandi Hills reverses trip 3
        // when that is the only one starting near here.
        val c = Destinations.pick(Destinations.Wanted(home.first, home.second, null), places, trips.filter { it.id == 3L }, nandi)!!
        assertEquals(3L, c.tripId)
        assertTrue(c.reversed)
    }

    @Test fun names_matchSavedPlaces_thenTripPlaces_ignoringCase() {
        assertEquals(2L, Destinations.pick(Destinations.Wanted(null, null, "home"), places, trips, office)!!.tripId)
        val nandiTrip = Destinations.pick(Destinations.Wanted(null, null, "nandi hills"), places, trips, home)!!
        assertEquals(3L, nandiTrip.tripId)
        assertEquals("Nandi Hills, Chikkaballapur", nandiTrip.name)
    }

    @Test fun nowhereDriven_givesNoTrip() {
        assertNull(Destinations.pick(Destinations.Wanted(12.2958, 76.6394, null), places, trips, home)) // Mysuru
        assertNull(Destinations.pick(Destinations.Wanted(null, null, "Goa"), places, trips, home))
    }

    @Test fun from_listsOnlyPlacesDrivenToFromHere_mostDrivenFirst() {
        val mall = 12.9900 to 77.7000
        val all = trips + listOf(
            trip(4, home, mall, 10, "HSR Layout, Bengaluru", "Mall"),
            trip(5, home, office.first + 0.0008 to office.second, 5, "HSR Layout, Bengaluru", "Koramangala, Bengaluru"),
            trip(6, home, home, 11), // round trip
        )
        val r = Destinations.from(home, places, all)
        // Office twice; then the mall (day 10) before Nandi Hills (day 3). Trip 2 starts at the office: not from here.
        assertEquals(listOf("Office", "Mall", "Nandi Hills, Chikkaballapur"), r.map { it.name })
        assertEquals(listOf(2, 1, 1), r.map { it.trips })
        assertEquals(5L, r[0].last.id) // the last time it was driven
        assertEquals(listOf("Home"), Destinations.from(office, places, all).map { it.name })
        assertTrue(Destinations.from(12.3 to 76.6, places, all).isEmpty())
    }

    @Test fun from_joinsEndsWithTheSameNameNearby() {
        val a = 12.99 to 77.70
        val b = 12.995 to 77.70 // 550 m away
        assertEquals(1, Destinations.from(home, emptyList(), listOf(trip(1, home, a, 1, null, "Mall"), trip(2, home, b, 2, null, "Mall"))).size)
        assertEquals(2, Destinations.from(home, emptyList(), listOf(trip(1, home, a, 1, null, "Mall"), trip(2, home, b, 2, null, "Park"))).size)
    }
}
