package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.MainActivity
import com.canis.hejje.domain.BtDevice
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The garage: several vehicles, a motorbike ride with its honest (approximate) figures, a passenger
 * trip, and the vehicle chooser. Each screen is saved under build/screens for review.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class GarageScreensTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule(order = 0)
    val seed = object : ExternalResource() {
        override fun before() {
            WorkManagerTestInitHelper.initializeTestWorkManager(app)
            runBlocking { seedTrips() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @org.junit.After fun clean() = runBlocking { app.container.settings.reset() }

    private val hour = 3_600_000L

    /** A twisty ride with a hard start and a hard stop. */
    private fun ride(startMsAgo: Long): List<Segment> {
        val sim = DriveSim(t = System.currentTimeMillis() - startMsAgo)
        sim.drive(20, 12f, accel = 4f).drive(120, 16f).drive(40, 14f, turnPerSec = 14.0).drive(60, 18f)
            .drive(30, 13f, turnPerSec = -16.0).drive(8, 0f, accel = 5f).idle(20).drive(200, 15f).drive(10, 0f, accel = 2f)
        return listOf(sim.segment())
    }

    private fun drive(startMsAgo: Long): List<Segment> {
        val sim = DriveSim(t = System.currentTimeMillis() - startMsAgo, lat = 13.0, lon = 77.62)
        sim.drive(300, 15f).drive(30, 9f, turnPerSec = 3.0).drive(300, 20f).drive(15, 0f, accel = 2f)
        return listOf(sim.segment())
    }

    private suspend fun seedTrips() {
        val c = app.container
        c.settings.update {
            it.copy(
                onboardingDone = true, placeLookup = false, obdEnabled = false, zonesInApp = false, miles = false,
                vehiclesJson = Garage.encode(
                    listOf(
                        Vehicle(1, "Swift", VehicleKind.CAR, listOf(BtDevice("00:11:22:33:44:55", "Swift Audio"))),
                        Vehicle(2, "Pulsar", VehicleKind.MOTORBIKE, listOf(BtDevice("66:77:88:99:AA:BB", "Helmet")), stillMin = 15),
                        Vehicle(3, "", VehicleKind.BICYCLE),
                    ),
                ),
                lastVehicleId = 2,
            )
        }
        val trips = c.trips
        trips.insertTrip("b1", ride(3 * hour), "", "Hosur, Bengaluru", "Sarjapur, Bengaluru", emptyList(), vehicleId = 2)
        trips.insertTrip("c1", drive(26 * hour), "", "Koramangala, Bengaluru", "Indiranagar, Bengaluru", listOf("Work"), vehicleId = 1)
        trips.insertTrip("p1", drive(50 * hour), "", "Whitefield, Bengaluru", "Hebbal, Bengaluru", emptyList(), vehicleId = 1, passenger = true)
    }

    /** Waits for the Trips tab with its list fully loaded, so taps and navigation don't race the list. */
    private fun awaitTrips() {
        rule.home()
        rule.waitUntil("the trip list to load", 20_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasTestTag(com.canis.hejje.ui.trips.TRIPS_READY)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    private fun await(text: String, limit: Long = 20_000) {
        rule.mainClock.advanceTimeBy(1_500)
        // Generous for slower build machines; a failure names the text that never showed.
        rule.waitUntil("\"$text\" to show", limit) { rule.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_500)
    }

    private fun scrollTo(text: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true))
        // The trip page comes up over its map with the list.
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun back() = rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test fun garage_listsVehicles_andEachHasItsOwnSettings() {
        awaitTrips()
        shot("garage-trips")
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Garage")
        rule.onNodeWithText("Garage").performClick()
        await("Pulsar")
        rule.onAllNodesWithText("My bicycle", substring = true).onFirst().assertExists()
        rule.onAllNodesWithText("Helmet", substring = true).onFirst().assertExists()
        shot("garage-list")
        rule.onNodeWithText("Pulsar").performClick()
        await("End after standing still")
        rule.onAllNodesWithText("15 min", substring = true).onFirst().assertExists()
        shot("garage-vehicle")
        scrollTo("Archive")
        shot("garage-vehicle-2")
        // No OBD switch for a motorbike.
        assert(rule.onAllNodesWithText("Use the OBD adapter").fetchSemanticsNodes().isEmpty())
    }

    @Test fun bikeTrip_showsApproximateFigures_andTheVehicleCanBeChanged() {
        await("Sarjapur")
        rule.onAllNodesWithText("Sarjapur", substring = true).onFirst().performClick()
        await("Pulsar")
        shot("garage-bike-trip")
        scrollTo("Lean in turns")
        await("≈")
        shot("garage-bike-style")
        scrollTo("Pulsar")
        rule.onAllNodesWithText("Pulsar").onFirst().performClick()
        await("I was a passenger")
        shot("garage-chooser")
        rule.onNodeWithText("Swift").performClick()
        rule.onNodeWithText("Done").performClick()
        await("Swift")
        rule.waitUntil(10_000) {
            runBlocking { app.container.trips.all().first { it.startPlace?.startsWith("Hosur") == true }.vehicleId } == 1L
        }
    }

    @Test fun passengerTrip_hidesDrivingStyle_andInsightsLeavesItOut() {
        // The first test here also waits for the app itself to start, which takes long on a busy machine.
        await("Hebbal", 60_000)
        // A tap while the list still loads would be lost.
        awaitTrips()
        rule.onAllNodesWithText("Hebbal", substring = true).onFirst().performClick()
        await("Passenger")
        scrollTo("You were a passenger")
        shot("garage-passenger-trip")
        back()
        awaitTrips()
        rule.onNodeWithContentDescription("Insights").performClick()
        await("My vehicles")
        shot("garage-insights")
    }

    @Test fun parked_tellsWhereEachVehicleIs() {
        runBlocking { app.container.settings.update { it.copy(parkedLat = 12.9, parkedLon = 77.6, parkedAt = System.currentTimeMillis() - 2 * hour) } }
        awaitTrips()
        rule.onAllNodesWithText("Parked", substring = true).onFirst().performClick()
        await("Your other vehicles")
        rule.onNodeWithText("Swift").assertExists()
        // Where the Swift's own last drive ended, not the later one as a passenger; the bicycle was never driven.
        rule.onNodeWithText("Near Indiranagar", substring = true).assertExists()
        rule.onAllNodesWithText("Hebbal", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Bicycle", substring = true).assertCountEquals(0)
        shot("parked-others")
    }

    @Test fun segments_followTheVehicleChosenInInsights() {
        runBlocking {
            val r = app.container.trips.segments(app.container.trips.trips.first().first { it.trip.vehicleId == 2L }.trip.id).first().data.route
            app.container.db.roadSegments().upsert(com.canis.hejje.data.db.RoadSegmentEntity(name = "Mine", aLat = r.latAt(r.indexAt(30f)), aLon = r.lonAt(r.indexAt(30f)), bLat = r.latAt(r.indexAt(130f)), bLon = r.lonAt(r.indexAt(130f)), createdAt = 1))
        }
        val vm = com.canis.hejje.ui.insights.InsightsViewModel(app.container)
        // As the page does: it is worked out only while somebody looks.
        val looking = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        looking.launch { vm.segments.collect {} }
        for ((who, n) in listOf("v2" to 1, "v1" to 0, "mine" to 1, "passenger" to 0)) {
            vm.who.value = who
            val until = System.currentTimeMillis() + 15_000
            while (vm.segments.value.singleOrNull()?.drives != n && System.currentTimeMillis() < until) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(20) }
            org.junit.Assert.assertEquals("drives for $who", listOf(n), vm.segments.value.map { it.drives })
        }
        looking.cancel()
    }

    @Test fun severalTrips_areJoinedFromTheList() {
        runBlocking { for (i in 1..2) app.container.trips.insertTrip("m$i", drive((100 + i * 4) * hour), "", "Place $i", "Place ${i + 1}", emptyList(), vehicleId = 1) }
        awaitTrips()
        val list = rule.onNode(androidx.compose.ui.test.hasTestTag(com.canis.hejje.ui.trips.TRIPS_READY))
        fun card(text: String): androidx.compose.ui.test.SemanticsNodeInteraction { list.performScrollToNode(hasText(text, substring = true)); return rule.onAllNodesWithText(text, substring = true).onFirst() }
        card("Koramangala").performTouchInput { longClick() }
        await("1 selected")
        card("Place 3").performClick()
        await("2 selected")
        await("1 drive in between is not selected")
        shot("join-between")
        rule.onNodeWithText("Select it too").performClick()
        await("3 selected"); await("They become one trip")
        shot("join-ready")
        val before = runBlocking { app.container.trips.all().size }
        rule.onNodeWithText("Join 3 trips").performClick()
        rule.waitUntil("the trips to be one", 20_000) { runBlocking { app.container.trips.all().size } == before - 2 }
        rule.onAllNodesWithText("selected", substring = true).assertCountEquals(0)
    }
}
