package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.activity.BackEventCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.MainActivity
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Segment
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Runs the real app (activity, navigation, database) on the JVM with sample trips and walks
 * through its screens. Each screen is also saved as an image under build/screens for review.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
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

    private fun drive(startMsAgo: Long, shape: Int): List<Segment> {
        val sim = DriveSim(t = System.currentTimeMillis() - startMsAgo, pressureAtStart = 915f)
        sim.drive(240, 14f).drive(30, 9f, turnPerSec = 3.0).drive(300, 22f, climbPerSec = 0.1f).drive(8, 0f, accel = 4.2f).idle(70)
            .drive(200, 16f, turnPerSec = -0.4 * shape).drive(25, 8f, turnPerSec = -3.0).drive(260, 27f, climbPerSec = -0.05f).drive(20, 0f, accel = 1.6f)
        val first = sim.segment()
        if (shape != 2) return listOf(first)
        // A second segment after a 25-minute stop with the engine off.
        val again = DriveSim(t = sim.t + 25 * 60_000L, lat = sim.lat, lon = sim.lon, pressureAtStart = 915f)
        again.heading = 200.0
        again.drive(400, 18f, turnPerSec = 0.2).drive(20, 0f, accel = 1.5f)
        return listOf(first, again.segment())
    }

    private suspend fun seedTrips() {
        val c = app.container
        val hour = 3_600_000L
        val trips = c.trips
        trips.insertTrip("t1", drive(2 * hour, 1), "Picked up the cake", "Indiranagar, Bengaluru", "MG Road, Bengaluru", listOf("Errand"))
        trips.insertTrip("t2", drive(7 * hour, 2), "", "Koramangala, Bengaluru", "Indiranagar, Bengaluru", listOf("Commute", "Work"))
        trips.insertTrip("t3", drive(27 * hour, 3), "", null, null, emptyList())
        trips.insertTrip("t4", drive(4 * 24 * hour, 1), "", "Hebbal, Bengaluru", "MG Road, Bengaluru", listOf("Work"))
        trips.insertTrip("t5", drive(9 * 24 * hour, 2), "", "MG Road, Bengaluru", "Nandi Hills", listOf("Road trip"))
        trips.insertTrip("t6", drive(10 * 24 * hour, 3), "", "Nandi Hills", "MG Road, Bengaluru", listOf("Road trip"))
        c.db.zones().upsert(ZoneEntity(0, "Home", 12.9716, 77.5946, 300.0, icon = "home"))
        c.db.zones().upsert(ZoneEntity(0, "Office", 12.99, 77.61, 250.0, icon = "work", hide = false, tag = "Work"))
        val h = System.currentTimeMillis() - 2 * hour
        listOf(
            com.canis.hejje.data.db.LogEntity(0, h - 1_800_000, "CAR_CONNECTED", "companion"),
            com.canis.hejje.data.db.LogEntity(0, h - 1_799_000, "REC_STARTED", "auto"),
            com.canis.hejje.data.db.LogEntity(0, h - 1_793_000, "FIRST_FIX", "6"),
            com.canis.hejje.data.db.LogEntity(0, h - 1_200_000, "GPS_LOST", ""),
            com.canis.hejje.data.db.LogEntity(0, h - 1_170_000, "GPS_REGAINED", "30"),
            com.canis.hejje.data.db.LogEntity(0, h - 1_000, "CAR_DISCONNECTED", "companion"),
            com.canis.hejje.data.db.LogEntity(0, h, "TRIP_SAVED", "20700", c.trips.all().last().id),
        ).forEach { c.db.log().insert(it) }
        c.settings.update {
            // No place-name or weather lookups over the internet in tests.
            it.copy(onboardingDone = true, placeLookup = false, mapWeather = false, mapLand = false, mapWildlife = false, parkedLat = 12.975, parkedLon = 77.605, parkedAt = System.currentTimeMillis() - 2 * hour, carName = "My Car", carAddress = "00:11:22:33:44:55", obdEnabled = false, zonesInApp = false, miles = false)
        }
    }

    /** "Today" or "Yesterday": the newest seeded trip started 2 hours ago, which is yesterday just after midnight. */
    private fun newestDay(): String {
        val zone = java.time.ZoneId.systemDefault()
        val newest = runBlocking { app.container.trips.all().maxOf { it.startTime } }
        return if (com.canis.hejje.domain.Insights.dayOf(newest, zone) == java.time.LocalDate.now(zone)) "Today" else "Yesterday"
    }

    /** Waits until [text] is on screen (also lets the splash fade and transitions finish). */
    /** Waits for the Trips tab with its list fully loaded, so taps and navigation don't race the list. */
    private fun awaitTrips() {
        rule.home()
        rule.waitUntil("the trip list to load", 20_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasTestTag(com.canis.hejje.ui.trips.TRIPS_READY)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    private fun await(text: String) {
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitUntil(20_000) { rule.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_500)
    }

    private fun scrollTo(text: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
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

    @Test fun tripsList_showsSummaryAndGroupedTrips() {
        awaitTrips()
        // The heading alone: on a Monday the card also says "No drives yet this week".
        rule.onNodeWithContentDescription("Start drive").assertIsDisplayed()
        rule.onNodeWithText(newestDay()).assertIsDisplayed()
        rule.onNodeWithText("Parked", substring = true).assertIsDisplayed()
        assertEquals(6, runBlocking { app.container.trips.all().size })
        shot("trips-light")
    }

    @Test @Config(qualifiers = "+night") fun tripsList_dark() {
        awaitTrips()
        shot("trips-dark")
    }

    /** A small phone with large text (130%): where layouts clip or wrap badly first. */
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun smallPhone_largeText_staysTidy() {
        awaitTrips()
        shot("small-trips")
        // Below the week's card, which fills most of a phone this small.
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeUp() }
        rule.onAllNodesWithText("Home", substring = true).onFirst().performClick()
        await("Distance")
        shot("small-detail")
        scrollTo("Timeline")
        shot("small-timeline")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        // The list is where it was left.
        rule.waitUntil(20_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag(com.canis.hejje.ui.trips.TRIPS_READY)).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeDown() }
        awaitTrips()
        rule.onNodeWithContentDescription("Insights").performClick()
        await("Per trip")
        shot("small-insights")
        rule.onNodeWithContentDescription("Trips").performClick()
        awaitTrips()
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Places and privacy")
        shot("small-settings")
        // The live cluster, recording.
        rule.onNodeWithContentDescription("Back").performClick()
        awaitTrips()
        val controller = app.container.controller
        rule.runOnUiThread { controller.manualStart() }
        fromLiveToTrips()
        val sim = DriveSim(t = System.currentTimeMillis(), lat = 13.05, lon = 77.7).apply { heading = 30.0 }.drive(60, 14f)
        rule.runOnUiThread { sim.points.forEach { controller.onLocation(it) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("GPS signal good").fetchSemanticsNodes().isNotEmpty() }
        shot("small-live")
        rule.runOnUiThread { controller.manualStop() }
    }

    @Test fun tripShare_showsWhatGoesOut() {
        awaitTrips()
        rule.onAllNodesWithText("Home → Indiranagar").onFirst().performClick()
        await("Distance")
        rule.onNodeWithContentDescription("Share trip").performClick()
        await("Share trip")
        // There is no map engine here: the page says so, and the drive can go out all the same.
        rule.waitUntil(60_000) { rule.mainClock.advanceTimeBy(1_000); rule.onAllNodesWithText("could not be fetched", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("share-picture")
        rule.onNodeWithText("Share picture").performScrollTo().assertIsEnabled()
        shot("share-picture-2")
        rule.onNodeWithText("PDF").performClick()
        rule.waitUntil(60_000) { rule.mainClock.advanceTimeBy(1_000); rule.onAllNodesWithText("could not be fetched", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // Its first page is drawn off the main thread.
        repeat(30) { Thread.sleep(100); rule.mainClock.advanceTimeBy(100) }
        shot("share-pdf")
        rule.onNodeWithText("Save PDF").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("GPX").performClick()
        await("Save GPX file")
        shot("share-gpx")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        await("Timeline")
    }

    @Test fun logbook_followsTheDatesAndTag() {
        awaitTrips()
        rule.onNodeWithContentDescription("Insights").performClick()
        await("Per trip")
        rule.onNodeWithText("All").performClick()
        scrollTo("Logbook")
        rule.onNodeWithText("Logbook").performClick()
        await("Save CSV")
        shot("logbook-page")
        val all = runBlocking { app.container.trips.all() }.size
        rule.onAllNodesWithText("$all").onFirst().assertExists()
        rule.onAllNodesWithText("Road trip").onFirst().performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1_000)
        shot("logbook-page-tag")
        rule.onNodeWithText("From").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test fun tripNote_typedThenBackAtOnce_isSaved() {
        awaitTrips()
        rule.onAllNodesWithText("Home → Indiranagar").onFirst().performClick()
        await("Distance")
        scrollTo("Add a note")
        rule.mainClock.autoAdvance = false
        rule.onNode(hasSetTextAction()).performTextInput("Fuel at Hebbal")
        rule.mainClock.advanceTimeByFrame()
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.autoAdvance = true
        rule.waitUntil(20_000) { runBlocking { app.container.trips.all().any { it.note == "Fuel at Hebbal" } } }
    }

    @Test fun motionStartedTrip_saysWhatWasntRecorded() {
        // A drive started by motion: recording began 700 m after where it was parked.
        val segs = listOf(
            com.canis.hejje.domain.DriveSim(t = System.currentTimeMillis() - 26 * 3_600_000L, lat = 12.97, lon = 77.75)
                .drive(300, 14f).drive(200, 20f, turnPerSec = 0.3).drive(8, 0f, accel = 3f).segment(),
        )
        val r = segs.first().data.route
        val gap = com.canis.hejje.domain.StartGap(r.lat[0] - 700.0 / 111_320, r.lon[0], com.canis.hejje.domain.StartGap.PARKED)
        val withGap = segs.mapIndexed { i, s -> if (i == 0) Segment(s.start, s.end, com.canis.hejje.domain.SegmentData(s.data.route, s.data.profile, s.data.events, s.data.baro, s.data.obd, s.data.lean, gap)) else s }
        runBlocking { app.container.trips.insertTrip("motion", withGap, "", "Whitefield, Bengaluru", "Marathahalli, Bengaluru", emptyList()) }
        awaitTrips()
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Whitefield", substring = true))
        rule.onAllNodesWithText("Whitefield", substring = true).onFirst().performClick()
        await("Distance")
        rule.onNodeWithText("wasn’t recorded and isn’t in these figures", substring = true).assertExists()
        shot("detail-motion-gap")
    }

    @Test fun tripDetail_showsStats_andEditsCanBeUndone() {
        awaitTrips()
        rule.onAllNodesWithText("Home → Indiranagar").onFirst().performClick()
        await("Distance")
        shot("detail-light-1")
        scrollTo("Timeline")
        await("Parked")
        shot("detail-timeline")
        rule.onNodeWithContentDescription("Show more of the trip").performClick()
        rule.mainClock.advanceTimeBy(2_000)
        // Say what the parked stop was, in one's own word: it is a moment on the timeline, and the word is there the next time.
        scrollTo("Name")
        rule.onNodeWithText("Name").performClick()
        await("What was this?")
        shot("moment-sheet")
        rule.onNodeWithText("Other").performClick()
        rule.onNodeWithText("Your word for it").performTextInput("Temple")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.waitUntil(20_000) { runBlocking { app.container.db.moments().all().any { it.kind == "Temple" } } }
        await("Temple")
        assertTrue(runBlocking { app.container.moments.ownKinds.first() }.contains("Temple"))
        shot("detail-timeline-moment")
        scrollTo("Time by speed")
        shot("detail-light-2")
        scrollTo("Elevation")
        shot("detail-light-3")
        // Delete from the menu, then bring it back with Undo.
        rule.onNodeWithContentDescription("More options").performClick()
        shot("detail-menu")
        await("Delete")
        rule.onNodeWithText("Delete").performClick()
        rule.waitUntil(5_000) { runBlocking { app.container.trips.all().size } == 5 }
        await("Undo")
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { runBlocking { app.container.trips.all().size } == 6 }
        val restored = runBlocking { app.container.trips.all().first { it.uuid == "t2" } }
        assertEquals(2, restored.segmentCount)
        assertEquals(listOf("Commute", "Work"), runBlocking { app.container.trips.tagNames(restored.id) }.sorted())
    }

    /** A road north driven from [out], and back on it from [back] (hours, India time, a few days ago). */
    private fun thereAndBack(out: Int, back: Int?): List<Segment> {
        val day = java.time.LocalDate.now().minusDays(5).atStartOfDay(java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        val a = DriveSim(t = day + out * 3_600_000L, lat = 13.03, lon = 77.65)
        a.heading = 10.0
        a.drive(900, 20f).drive(20, 0f, accel = 2f)
        if (back == null) return listOf(a.segment())
        val b = DriveSim(t = day + back * 3_600_000L, lat = a.lat, lon = a.lon)
        b.heading = 190.0
        b.drive(900, 20f).drive(20, 0f, accel = 2f)
        return listOf(a.segment(), b.segment())
    }

    /** Waits until the map shows [part] of the drive. */
    private fun shows(part: String) = rule.waitUntil(part, 20_000) { rule.onAllNodes(hasText(part) and isSelected()).fetchSemanticsNodes().isNotEmpty() }

    private fun openDrive(segments: List<Segment>) {
        runBlocking {
            val c = app.container
            val id = c.trips.insertTrip("light", segments, "", "Sadashivanagar", "Yelahanka", emptyList())
            // What the worker does after a trip was saved; the page only shows what was kept.
            if (c.settings.current.mapWildlife) c.trips.trip(id)!!.let { t -> assertTrue(c.extras.put(id, t.startTime, t.endTime, com.canis.hejje.data.ExtrasMaker(c).make(id, com.canis.hejje.domain.Extras.WILD, t.startTime, t.endTime)!!)) }
        }
        awaitTrips()
        // The list may still show the drives from before this one.
        rule.waitUntil("the drive in the list", 20_000) { runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Yelahanka", substring = true)) }.isSuccess }
        rule.onAllNodesWithText("Yelahanka", substring = true).onFirst().performClick()
        await("Distance")
    }

    @Test fun driveThroughNightAndDay_hasItsParts_andTheMapFillsTheScreen() {
        openDrive(thereAndBack(4, 9))
        shows("Whole trip")
        shot("detail-parts")
        rule.onNodeWithText("Day 1").performClick()
        shows("Day 1")
        await("The map shows it in the light it had")
        shot("detail-day")
        rule.onNodeWithText("Night 1").performClick()
        shows("Night 1")
        rule.onNodeWithContentDescription("Full screen map").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Shrink map").assertExists()
        shot("detail-full")
        // The trip stays named at the bottom; its figures are off the screen.
        rule.onAllNodesWithText("Yelahanka", substring = true).onFirst().assertIsDisplayed()
        rule.onNodeWithText("Total time").assertIsNotDisplayed()
        // The back gesture shrinks the map first; the page is still there.
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Full screen map").assertExists()
        rule.onNodeWithContentDescription("More options").assertExists()
        await("Distance")
    }

    /** [n] mornings of the same drive north, the last one 12 minutes slower, for the newest. */
    private fun commute(n: Int, slow: Int = 12): List<Segment> {
        fun drive(daysAgo: Int, extra: Int, hour: Int = 9, east: Boolean = false): List<Segment> {
            val day = java.time.LocalDate.now().minusDays(daysAgo.toLong()).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val s = DriveSim(t = day + hour * 3_600_000L + (daysAgo % 7) * 240_000L, lat = 13.03, lon = 77.65)
            s.heading = if (east) 60.0 else 0.0
            s.drive(600, 14f).drive(60 + extra * 60, 0f, accel = 2f)
            s.heading = if (east) -60.0 else 0.0
            s.drive(600, 14f).drive(20, 0f, accel = 2f)
            return listOf(s.segment())
        }
        runBlocking {
            for (i in 0 until n) app.container.trips.insertTrip("c$i", drive(12 + i, listOf(0, 3, 1, 5, 2)[i % 5]), "", "Sadashivanagar", "Hebbal", emptyList())
            if (n >= 8) for (i in 0..3) app.container.trips.insertTrip("e$i", drive(13 + i, 15 + i, hour = 18), "", "Sadashivanagar", "Hebbal", emptyList())
        }
        val r = drive(12, 0).first().data.route
        runBlocking { app.container.db.roadSegments().upsert(com.canis.hejje.data.db.RoadSegmentEntity(name = "Outer Ring Road", aLat = r.latAt(r.indexAt(100f)), aLon = r.lonAt(r.indexAt(100f)), bLat = r.latAt(r.indexAt(500f)), bLon = r.lonAt(r.indexAt(500f)), createdAt = 0)) }
        return drive(5, slow)
    }

    @Test fun usualDrive_isComparedWithTheOnesBefore() {
        openDrive(commute(11))
        await("Distance")
        scrollTo("Timeline")
        rule.waitUntil(20_000) { runCatching { scrollTo("Compared to usual") }.isSuccess }
        rule.onNodeWithText("longer than usual", substring = true).assertExists()
        rule.onNodeWithText("Faster than 0 of 11", substring = true).assertExists()
        shot("detail-usual")
        scrollTo("Saved segments on this drive")
        rule.waitUntil(20_000) { rule.onAllNodesWithText("Outer Ring Road").fetchSemanticsNodes().isNotEmpty() }
        shot("detail-usual-2")
        scrollTo("All similar drives")
        rule.onNodeWithText("All similar drives").performClick()
        await("By hour you set off")
        rule.onAllNodesWithText("Best time", substring = true).assertCountEquals(0)
        shot("similar")
    }

    @Test @Config(qualifiers = "+night") fun usualDrive_dark() {
        openDrive(commute(4, slow = 0))
        rule.waitUntil(20_000) { runCatching { scrollTo("Compared to usual") }.isSuccess }
        rule.onNodeWithText("Faster than", substring = true).assertDoesNotExist()
        shot("detail-usual-dark")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun lastTwoDrives_onASmallPhone() {
        openDrive(commute(2))
        rule.waitUntil(20_000) { runCatching { scrollTo("Compared to the last two") }.isSuccess }
        shot("small-usual")
    }

    @Test fun tripPage_isPulledUpAndDownOverTheMap() {
        openDrive(thereAndBack(4, 9))
        shows("Whole trip")
        val name = rule.onAllNodesWithText("Yelahanka", substring = true).onFirst()
        fun top() = name.fetchSemanticsNode().boundsInRoot.top
        fun pull(up: Boolean) {
            val from = top()
            rule.onRoot().performTouchInput { if (up) swipeUp(height * 0.9f, height * 0.75f, 300) else swipeDown(from, height * 0.98f, 300) }
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
        }
        val middle = top()
        pull(up = true)
        val up = top()
        assertTrue("$up above $middle", up < middle - 100)
        shot("detail-up")
        // Its handle goes on through the three views: the page, the map, and both.
        rule.onNodeWithContentDescription("Show more of the map").performClick()
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue(top() > middle + 100)
        shot("detail-down")
        rule.onNodeWithContentDescription("Show more of the trip").performClick()
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(middle, top(), 2f)
        pull(up = false)
        assertTrue(top() > middle + 100)
        rule.onNodeWithContentDescription("Shrink map").assertExists()
    }

    /** Through Bandipur, with what others recorded there already on the phone, and an elephant seen on an earlier drive. */
    private fun throughBandipur(): List<Segment> {
        val c = app.container
        val day = java.time.LocalDate.now().minusDays(5).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s = DriveSim(t = day + 8 * 3_600_000L, lat = 11.63, lon = 76.63)
        s.heading = 0.0
        s.drive(900, 14f).drive(60, 0f, accel = 2f).drive(300, 14f)
        val segments = listOf(s.segment())
        val month = com.canis.hejje.domain.Wildlife.month(day)
        val dir = File(app.filesDir, "wildlife").apply { mkdirs() }
        val all = listOf("Panthera tigris" to true, "Elephas maximus" to true, "Axis axis" to false, "Axis axis" to false, "Bos gaurus" to false, "Pavo cristatus" to false, "Rusa unicolor" to false)
            .map { (n, hidden) -> com.canis.hejje.domain.Wildlife.Record(n, n, if (n.startsWith("Pavo")) 'A' else 'M', 11.65, 76.635, hidden, 2019) }
        val json = kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.canis.hejje.domain.Wildlife.Record.serializer()), all)
        for (row in 57..60) for (col in 382..384) File(dir, "${row}_$col-$month.json").writeText(if (row == 58 && col == 383) json else "[]")
        runBlocking {
            c.settings.update { it.copy(mapWildlife = true) }
            c.db.sightings().upsert(com.canis.hejje.data.db.SightingEntity(0, "ELEPHANT", null, 3, 11.66, 76.631, day - 40 * 86_400_000L, 1))
        }
        return segments
    }

    @Test fun wildlife_isListedForTheReserveDrivenThrough_andASightingIsAdded() {
        openDrive(throughBandipur())
        rule.waitUntil(20_000) { runCatching { scrollTo("Wildlife") }.isSuccess && rule.onAllNodesWithText("through Bandipur Tiger Reserve", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Tiger, Spotted deer", substring = true).assertExists()
        rule.onNodeWithText("Seen here,", substring = true).assertExists()
        shot("detail-wild")
        rule.onNodeWithText("Bandipur Tiger Reserve").performClick()
        await("Recorded in this forest")
        shot("wild-place")
        // The sheet closes with a pull down.
        rule.onNodeWithText("Recorded in this forest").performTouchInput { swipeDown(0f, 2_000f, 200) }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        scrollTo("Add a sighting")
        rule.onNodeWithText("Add a sighting").performClick()
        await("Drag the mark along your route")
        rule.onNodeWithText("Tiger").performClick()
        shot("sighting")
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(20_000) { runBlocking { app.container.db.sightings().all().any { it.kind == "TIGER" } } }
        val seen = runBlocking { app.container.db.sightings().all().first { it.kind == "TIGER" } }
        assertTrue("on the road driven", seen.lat in 11.60..11.80 && kotlin.math.abs(seen.lon - 76.63) < 0.01)
        await("Seen by me")
        shot("detail-wild-mine")
        // Its row opens it again; removed, it can be brought back.
        rule.onAllNodesWithText("Tiger").onFirst().performClick()
        await("Edit sighting")
        await("Delete")
        rule.onNodeWithText("Delete").performClick()
        rule.waitUntil(20_000) { runBlocking { app.container.db.sightings().all().size == 1 } }
        await("Undo")
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(20_000) { runBlocking { app.container.db.sightings().all().size == 2 } }
    }

    @Test @Config(qualifiers = "+night") fun wildlife_dark() {
        openDrive(throughBandipur())
        rule.waitUntil(20_000) { runCatching { scrollTo("Wildlife") }.isSuccess && rule.onAllNodesWithText("through Bandipur Tiger Reserve", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("detail-wild-dark")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun sighting_onASmallPhone() {
        openDrive(throughBandipur())
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Add a sighting").performClick()
        await("Drag the mark along your route")
        shot("small-sighting")
    }

    @Test fun cityDrive_hasNoWildlife() {
        runBlocking { app.container.settings.update { it.copy(mapWildlife = true) } }
        openDrive(thereAndBack(10, 14))
        rule.mainClock.advanceTimeBy(5_000)
        scrollTo("Speed")
        rule.onNodeWithText("Wildlife").assertDoesNotExist()
    }

    @Test fun oneLightAllAlong_canBeSeenInIt() {
        openDrive(thereAndBack(10, 14))
        shows("Whole trip")
        rule.onNodeWithText("By day").performClick()
        await("in the light it had")
        rule.onNodeWithText("Day 1").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "+night") fun tripDetail_dark() {
        awaitTrips()
        rule.onAllNodesWithText("Home → MG Road").onFirst().performClick()
        await("Distance")
        shot("detail-dark-1")
        scrollTo("Elevation")
        shot("detail-dark-2")
        // The elevation chart sits under the speed chart.
        scrollTo("Lowest point")
        shot("detail-dark-elevation")
    }

    @Test fun allRoads_openFromInsights_andARoadListsItsDrives() = allRoads("roads")

    @Test @Config(qualifiers = "+night") fun allRoads_dark() = allRoads("roads-dark")

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun allRoads_onASmallPhone() = allRoads("roads-small")

    private fun allRoads(name: String) {
        awaitTrips()
        rule.onNodeWithContentDescription("Insights").performClick()
        await("Per trip")
        rule.onNodeWithText("All").performClick()
        await("Since")
        scrollTo("All roads driven")
        rule.waitUntil(15_000) { rule.mainClock.advanceTimeBy(200); rule.onAllNodesWithText(" of roads", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("insights-$name")
        rule.onNodeWithText("All roads driven").performClick()
        await("How often")
        shot(name)
        rule.onNodeWithContentDescription("Show more about the roads").performClick()
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        shot("$name-up")
        if (name != "roads") return
        // Every seeded drive leaves Home on the same road.
        rule.onNodeWithContentDescription("Show more of the map").performClick()
        rule.mainClock.advanceTimeBy(1_500)
        val map = rule.onNodeWithContentDescription("Map of all roads driven", substring = true)
        val drive = runBlocking { app.container.trips.segments(app.container.trips.all().first().id) }.first().data.route
        val at = mapPoint(runBlocking { app.container.trips.tracks() }.flatMap { t -> t.segments.map { it.data.route } }, "Map of all roads driven")(drive.lat[drive.size / 4], drive.lon[drive.size / 4])
        map.performTouchInput { click(at) }
        await("This road")
        shot("$name-picked")
        rule.onNodeWithText("Clear").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("This road").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun insights_showsTotalsCalendarAndTags() {
        awaitTrips()
        rule.onNodeWithContentDescription("Insights").performClick()
        await("Per trip")
        shot("insights-light-1")
        // Every section follows the period: all time has every tag.
        rule.onNodeWithText("All").performClick()
        await("Since")
        scrollTo("By tag")
        shot("insights-light-2")
        scrollTo("Shape of the roads"); shot("insights-tags")
        // A tag opens to its trips, and closes again.
        val errands = { rule.onAllNodesWithText("Errand").fetchSemanticsNodes().size }
        val closed = errands()
        rule.onAllNodesWithText("Errand").onFirst().performClick(); rule.waitForIdle(); shot("insights-tag-open")
        assertTrue("its trips carry the tag", errands() > closed)
        rule.onAllNodesWithText("Errand").onFirst().performClick(); rule.waitForIdle()
        assertEquals(closed, errands())
        assertEquals("they are in My routes", 0, rule.onAllNodesWithText("Segments").fetchSemanticsNodes().size)
        shot("insights-light-3")
        // Step back a week, then a month.
        scrollTo("Week")
        rule.onNodeWithText("Week").performClick()
        rule.onNodeWithContentDescription("Earlier period").performClick()
        await("Last week")
        rule.onNodeWithText("Month").performClick()
        shot("insights-month")
    }

    @Test @Config(qualifiers = "+night") fun insights_dark() {
        awaitTrips()
        rule.onNodeWithContentDescription("Insights").performClick()
        await("Per trip")
        shot("insights-dark")
    }

    @Test fun settings_andRecordingHealth() {
        awaitTrips()
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Places and privacy")
        shot("settings-light-1")
        rule.onNodeWithText("Backup").performScrollTo().performClick()
        await("Delete all data")
        shot("settings-light-2")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Recording").performScrollTo().performClick()
        scrollTo("Recording health")
        rule.onNodeWithText("Recording health").performClick()
        await("Battery: unrestricted")
        shot("health-light")
        scrollTo("Share log")
        shot("health-activity")
    }

    @Test @Config(qualifiers = "+night") fun githubBackup_dark() = githubPage("-dark")

    @Test fun githubBackup_sendAndBring_andDeletionsToConfirm() = githubPage("")

    private fun githubPage(look: String) {
        // Set as if connected (the phone's key store is not there in tests), with two trips deleted on another phone.
        app.getSharedPreferences("github-backup", android.content.Context.MODE_PRIVATE).edit()
            .putString("repo", "me/hejje-backup").putString("token", "sealed").putInt("pull", com.canis.hejje.data.PullFrequency.DAILY.ordinal)
            .putLong("at", System.currentTimeMillis() - 3_600_000).putBoolean("ok", true).putInt("count", 6)
            .putString("pending", """{"trips":{"t5":"MG Road → Nandi Hills","t6":"Nandi Hills → MG Road"}}""").commit()
        app.container.github.reload()
        awaitTrips()
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Places and privacy")
        rule.onNodeWithText("Backup").performScrollTo().performClick()
        await("GitHub backup")
        rule.onNodeWithText("GitHub backup").performClick()
        rule.onNodeWithText("Deleted on another device").performScrollTo()
        await("2 items were deleted on another device")
        shot("github-pending$look")
        rule.onNodeWithText("Bring changes from GitHub to this device.").performScrollTo()
        rule.onNodeWithText("Daily").assertExists()
        rule.onNodeWithText("Turn off and forget the token").performScrollTo()
        shot("github-sync$look")
        rule.onNodeWithText("After each trip").performScrollTo().performClick()
        await("Monthly")
        shot("github-push-choices$look")
        rule.onNodeWithText("Monthly").performClick()
        // Its other states: something kept and commits to show, a failure, and a big first push.
        val now = System.currentTimeMillis()
        val prefs = app.getSharedPreferences("github-backup", android.content.Context.MODE_PRIVATE)
        prefs.edit().remove("pending").putLong("pushed", now).putLong("pulled", now - 90 * 60_000).putInt("toPull", 2)
            .putString("kept", """[{"name":"MG Road → Nandi Hills","part":"NOTE","mine":true}]""")
            .putString("history", """[{"message":"Add 2 trips, edit 1","at":$now,"here":true,"device":"Phone"},{"message":"Merge 1 trip","at":${now - 7_200_000},"here":false,"device":"Tablet"}]""").commit()
        app.container.github.reload()
        await("Merged changes from your other device")
        rule.onNodeWithText("Connected", substring = true).performScrollTo()
        shot("github-merged$look")
        rule.onNodeWithText("See all on GitHub").performScrollTo()
        shot("github-history$look")
        rule.onNodeWithText("Got it").performScrollTo().performClick()
        prefs.edit().putBoolean("ok", false).putString("msg", "BAD_TOKEN").commit()
        app.container.github.reload()
        await("Push failed: token expired")
        rule.onAllNodesWithText("me/hejje-backup").onLast().performScrollTo()
        shot("github-expired$look")
        prefs.edit().putBoolean("ok", true).putString("msg", "PARTIAL:450").putInt("count", 1000).commit()
        app.container.github.reload()
        await("Goes on by itself · about 3 hours left")
        shot("github-part$look")
        app.getSharedPreferences("github-backup", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        app.container.github.reload()
    }

    @Test fun settings_fuelColours_pickingAValueTurnsAutoAdjustOff() {
        runBlocking { app.container.settings.update { it.copy(obdEnabled = true, fuelLearned = true) } }
        awaitTrips()
        rule.onNodeWithContentDescription("Settings").performClick()
        // Each car has its own fuel colours, on its page in the Garage.
        await("Garage")
        rule.onNodeWithText("Garage").performClick()
        await("My car")
        rule.onNodeWithText("My car").performClick()
        scrollTo("Fuel colour red")
        // Auto-adjust is on: the values set by hand say when they apply.
        rule.onNodeWithText("25 km/L and better · when auto-adjust is off").assertIsDisplayed()
        rule.onNodeWithText("7 km/L and worse · when auto-adjust is off").assertIsDisplayed()
        shot("settings-fuel-colours")
        rule.onNodeWithText("Fuel colour green").performClick()
        await("25 km/L (default)")
        rule.onNodeWithText("30 km/L").performScrollTo().performClick()
        rule.waitUntil(5_000) { app.container.settings.data.value.car(1).fuelGreen == 30 }
        val s = app.container.settings.data.value.car(1)
        assertEquals(7, s.fuelRed)
        assertEquals(false, s.fuelLearned)
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("30 km/L and better").assertIsDisplayed()
        shot("settings-fuel-colours-set")
    }

    @Test fun places_listAndEditor() {
        awaitTrips()
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Places and privacy")
        rule.onNodeWithText("Places and privacy").performClick()
        await("Places")
        rule.onNodeWithText("Places").performClick()
        await("Name the places you drive to")
        shot("places")
        rule.onNodeWithText("Office").performClick()
        await("Tag trips that end here")
        shot("place-editor")
    }

    @Test fun stretch_comparesEveryDriveBetweenTwoPoints() {
        awaitTrips()
        rule.onNodeWithContentDescription("My routes").performClick()
        // New segments start from the Segments section of My routes.
        await("Segments")
        scrollTo("Pick two points on a road")
        rule.onNodeWithText("Pick two points on a road").performClick()
        await("Tap where the segment starts")
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription("Map of the roads", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        // Without the map engine (as in tests) the map is drawn on a canvas that frames the latest drives.
        val tracks = runBlocking { app.container.trips.tracks() }
        val at = mapPoint(tracks.take(15).flatMap { t -> t.segments.map { it.data.route } })
        val map = rule.onNodeWithContentDescription("Map of the roads", substring = true)
        // Every seeded drive starts with the same straight road: measure from 1 to 3 minutes into it.
        val r = tracks.last().segments.first().data.route
        val i1 = r.t.indexOfFirst { it >= 60 }
        val i2 = r.t.indexOfFirst { it >= 180 }
        map.performTouchInput { click(at(r.lat[i1], r.lon[i1])) }
        await("Now tap where it ends")
        map.performTouchInput { click(at(r.lat[i2], r.lon[i2])) }
        await("6 drives")
        rule.onNodeWithText("Usually").assertExists()
        rule.onNodeWithText("Vs straight line").assertExists()
        shot("stretch")
        // A stray tap leaves the segment as it is.
        map.performTouchInput { click(at(r.lat[0], r.lon[0])) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Drag either flag along the road", substring = true).assertExists()
        rule.onNodeWithText("Usually").assertExists()
        // Save it; it is listed in My routes with its usual time.
        rule.onNodeWithContentDescription("Save segment").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Gate to junction")
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(20_000) { runBlocking { app.container.db.roadSegments().all().any { it.name == "Gate to junction" } } }
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription("Remove from saved", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // The page now goes by its name, which can be changed; removing it can be undone.
        rule.onNodeWithText("Gate to junction").assertExists()
        rule.onNodeWithContentDescription("Rename").performClick()
        rule.waitUntil(20_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performTextReplacement("Gate to signal")
        rule.onNodeWithText("Save").performClick()
        await("Gate to signal")
        assertEquals(listOf("Gate to signal"), runBlocking { app.container.db.roadSegments().all().map { it.name } })
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithContentDescription("Remove from saved", substring = true).performClick()
        await("Undo")
        assertTrue(runBlocking { app.container.db.roadSegments().all().isEmpty() })
        rule.onNodeWithText("Undo").performClick()
        await("Gate to signal")
        assertEquals(listOf("Gate to signal"), runBlocking { app.container.db.roadSegments().all().map { it.name } })
        // Each drive opens that part of its trip, with the full set of stats.
        scrollTo("Every drive")
        rule.onNodeWithText("Usually").performTouchInput { swipeUp(startY = 0f, endY = -1_500f) }
        rule.mainClock.advanceTimeBy(1_500)
        shot("stretch-each")
        rule.onAllNodesWithText(newestDay() + ",", substring = true).onFirst().performClick()
        await("Open the whole trip")
        shot("section")
        scrollTo("Route")
        shot("section-2")
    }

    @Test fun dashboard_whileRecording_isAnInstrumentCluster() = liveCluster("dashboard-live")

    @Test @Config(qualifiers = "+night") fun dashboard_whileRecording_dark() = liveCluster("dashboard-live-dark")

    @Test fun livePage_opensFromTheCard_andTellsTheDriveSoFar() = livePage("live")

    @Test @Config(qualifiers = "+night") fun livePage_dark() = livePage("live-dark")

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun livePage_onASmallPhone() = livePage("live-small")

    /** Recording inside Nagarahole : the page's three heights, and Stop with a way back. */
    private fun livePage(name: String) {
        awaitTrips()
        val controller = app.container.controller
        rule.runOnUiThread { controller.manualStart() }
        val sim = DriveSim(t = System.currentTimeMillis(), lat = 12.03, lon = 76.12).apply { heading = 20.0 }.drive(60, 9f).idle(100).drive(60, 9f, turnPerSec = 1.0)
        rule.runOnUiThread { sim.points.forEach { controller.onLocation(it) } }
        // The drive brought its map up by itself. Back goes to the trips and stays there; the card opens it again.
        fromLiveToTrips()
        rule.mainClock.advanceTimeBy(2_000)
        rule.onAllNodesWithContentDescription("Live map").onFirst().performClick()
        await("Tiger Reserve")
        rule.onNodeWithContentDescription("GPS signal", substring = true).assertIsDisplayed()
        shot(name)
        rule.onNodeWithContentDescription("Show more of the drive").performClick()
        await("Now")
        shot("$name-up")
        scrollTo("Elevation")
        shot("$name-end")
        if (name == "live") {
            // With the page all the way up there is no room for the map's buttons, as on a trip: its handle brings the map.
            rule.onNodeWithContentDescription("Full screen map").assertDoesNotExist()
            rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToIndex(0)
            rule.onNodeWithContentDescription("Show more of the map").performClick()
            rule.waitUntil("the map to be shown whole", 20_000) { rule.mainClock.advanceTimeBy(200); rule.onAllNodesWithContentDescription("Shrink map").fetchSemanticsNodes().isNotEmpty() }
            shot("$name-down")
            // Also from the full map, back is the trips.
            rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); rule.onAllNodesWithContentDescription("Live map").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithContentDescription("Live map").onFirst().performClick()
            await("Tiger Reserve")
        }
        // The drive ends: the page closes by itself.
        rule.runOnUiThread { controller.manualStop() }
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription("Start drive").fetchSemanticsNodes().isNotEmpty() }
    }

    /** A drive that starts brings up its live map; back goes to the trips, with the recording card on top. */
    private fun fromLiveToTrips() {
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); rule.onAllNodesWithContentDescription("Full screen map").fetchSemanticsNodes().isNotEmpty() }
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); rule.onAllNodesWithContentDescription("Live map").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theDriveSoFar_staysWhenThePositionComesAfterIt() {
        awaitTrips()
        val controller = app.container.controller
        rule.runOnUiThread { controller.manualStart() }
        val sim = DriveSim(t = System.currentTimeMillis(), lat = 13.05, lon = 77.7).drive(120, 14f)
        rule.runOnUiThread { sim.points.forEach { controller.onLocation(it) } }
        val vm = com.canis.hejje.ui.live.LiveViewModel(app.container)
        fun until(work: suspend () -> Unit, done: () -> Boolean) {
            val job = app.container.scope.launch { work() }
            rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(100); done() }
            runBlocking { job.cancel(); job.join() }
        }
        until({ vm.tell() }) { vm.soFar.value != null }
        until({ vm.follow() }) { vm.fix.value != null }
        assertEquals(controller.live.value!!.startedAt, vm.soFar.value?.drive)
        rule.runOnUiThread { controller.manualStop() }
    }

    @Test fun openingTheAppDuringADrive_bringsTheMapUpAgain() {
        awaitTrips()
        rule.runOnUiThread { app.container.controller.manualStart() }
        fromLiveToTrips()
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        fromLiveToTrips()
        rule.runOnUiThread { app.container.controller.manualStop() }
    }

    @Test fun about_endsInTheGraveyard() = graveyard("graveyard")

    @Test @Config(qualifiers = "+night") fun graveyard_dark() = graveyard("graveyard-dark")

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun graveyard_onASmallPhone() = graveyard("graveyard-small")

    private fun graveyard(name: String) {
        awaitTrips()
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Places and privacy")
        scrollTo("About")
        rule.onNodeWithText("About").performClick()
        await("Graveyard")
        rule.onNodeWithText("Ask").performScrollTo()
        shot(name)
    }

    @Test fun stoppingByMistake_isTakenBackWithOneTap() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        awaitTrips()
        rule.onNodeWithContentDescription("Start drive").performClick()
        rule.waitUntil(5_000) { app.container.controller.live.value != null }
        await("Stop")
        rule.onNodeWithText("Stop").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Continue").fetchSemanticsNodes().isNotEmpty() }
        shot("drive-stopped")
        assertEquals(null, app.container.controller.live.value)
        rule.onNodeWithText("Continue").performClick()
        rule.waitUntil(5_000) { app.container.controller.live.value != null }
        rule.runOnUiThread { app.container.controller.manualStop() }
    }

    @Test fun theDate_opensTheMonths_andOneGoesThere() {
        runBlocking { app.container.trips.insertTrip("old", drive(70 * 24 * 3_600_000L, 1), "", "Hampi", "Badami", emptyList()) }
        awaitTrips()
        rule.onAllNodesWithText("Badami", substring = true).assertCountEquals(0)
        rule.onNodeWithText(newestDay()).performClick()
        await("Go to a month")
        val old = runBlocking { app.container.trips.all().minOf { it.startTime } }
        val name = java.time.Instant.ofEpochMilli(old).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("LLLL yyyy", java.util.Locale.getDefault()))
        rule.onNodeWithText(name).performClick()
        await("Badami")
        shot("trips-month")
        rule.onAllNodesWithText("Badami", substring = true).onFirst().assertIsDisplayed()
    }

    /** The Trips card grows into the live cluster, and its trip odometer counts the drive straight away. */
    private fun liveCluster(name: String) {
        awaitTrips()
        val controller = app.container.controller
        rule.runOnUiThread { controller.manualStart() }
        fromLiveToTrips()
        val sim = DriveSim(t = System.currentTimeMillis(), lat = 13.05, lon = 77.7).apply { heading = 10.0 }.drive(60, 15f)
            .apply { heading = 40.0 }.drive(60, 24f, turnPerSec = 0.4)
        rule.runOnUiThread { sim.points.forEach { controller.onLocation(it) } }
        fun trip() = rule.onAllNodesWithText("Distance").fetchSemanticsNodes().firstOrNull()?.config?.get(androidx.compose.ui.semantics.SemanticsProperties.Text)?.last()?.text.orEmpty()
        rule.waitUntil(5_000) { trip().endsWith(" km") && !trip().startsWith("0") }
        val km = trip().substringBefore(" ").toDouble()
        assertEquals(controller.live.value!!.distanceM / 1000, km, 0.1)
        rule.onNodeWithContentDescription("GPS signal", substring = true).assertExists()
        rule.waitForIdle()
        shot(name)
        rule.runOnUiThread { controller.manualStop() }
    }

    @Test fun myRoutes_findSegmentsInTheDrives_andStarringOneSavesIt() {
        awaitTrips()
        rule.onNodeWithContentDescription("My routes").performClick()
        await("Segments")
        // Every seeded drive leaves Home on the same road: that stretch is found on the phone.
        rule.waitUntil(30_000) { rule.mainClock.advanceTimeBy(500); rule.onAllNodesWithText("Suggested").fetchSemanticsNodes().isNotEmpty() }
        scrollTo("Suggested")
        rule.onAllNodesWithText("Home", substring = true).onFirst().assertExists()
        shot("routes-found-segments")
        rule.onAllNodesWithText("fastest", substring = true).onFirst().performClick()
        await("Usually")
        shot("found-segment")
        rule.onNodeWithContentDescription("Save segment").performClick()
        await("Save segment")
        // The name is suggested from the places at its ends.
        val name = rule.onNode(hasSetTextAction()).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        assertTrue("suggested name: $name", name.contains("Home"))
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(20_000) { runBlocking { app.container.db.roadSegments().all().any { it.name == name } } }
    }

    @Test fun tripSearch_ranksMatches_withTypos_andSaysWhy() {
        awaitTrips()
        rule.onNodeWithContentDescription("Search trips").performClick()
        // Before typing: the places driven to most.
        awaitAny("Places")
        shot("search-start")
        rule.onNode(hasSetTextAction()).performTextInput("nandi hils")
        awaitAny("2 trips")
        rule.onAllNodesWithText("Nandi Hills", substring = true).onFirst().assertExists()
        shot("search-typo")
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("cake")
        awaitAny("Note: Picked up the cake")
        shot("search-note")
        // Keyboard Search also looks on the map; there is no internet in tests, which it says plainly.
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(300); rule.onAllNodesWithText("On the map").fetchSemanticsNodes().isNotEmpty() &&
            rule.onAllNodesWithText("Looking for", substring = true).fetchSemanticsNodes().isEmpty() }
        shot("search-map")
        // Filters work without typing: a distance range.
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNodeWithText("Any distance").performClick()
        rule.onAllNodesWithText("Under 5 km").onFirst().performClick()
        awaitAny("Under 5 km")
        shot("search-filter")
        // Nothing left: one tap takes the filters off again.
        rule.onNodeWithText("Any date").performClick()
        rule.onAllNodesWithText("Today").onFirst().performClick()
        awaitAny("No trips match")
        shot("search-none")
        rule.onNodeWithText("Clear filters").performClick()
        awaitAny("Any distance")
        // A moment is found by its name, and leads to its trip.
        runBlocking { app.container.db.trips().all().first().let { app.container.moments.add(it.startTime + 60_000, it.startLat, it.startLon, "coffee", "Third Wave") } }
        rule.onNode(hasSetTextAction()).performTextInput("third wave")
        awaitAny("1 moment")
        shot("search-moment")
        rule.onAllNodesWithText("Third Wave", substring = true).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(300); rule.onAllNodesWithContentDescription("Share trip").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun awaitAny(text: String) {
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun tripMenu_aPartAcrossAStopWithTheEngineOff_isFound() {
        awaitTrips()
        rule.onAllNodesWithText("Home → Indiranagar").onFirst().performClick()
        await("Distance")
        rule.onNodeWithContentDescription("More options").performClick()
        await("Select a segment")
        rule.onNodeWithText("Select a segment").performClick()
        await("Tap where the segment starts")
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription("Map of the roads", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        // This trip was recorded in two pieces, 25 minutes apart: start in the first, end in the second.
        val trip = runBlocking { app.container.trips.all().first { it.uuid == "t2" } }
        val segments = runBlocking { app.container.trips.segments(trip.id) }
        assertEquals(2, segments.size)
        val at = mapPoint(segments.map { it.data.route })
        val map = rule.onNodeWithContentDescription("Map of the roads", substring = true)
        val r1 = segments[0].data.route
        val r2 = segments[1].data.route
        val p = r1.t.indexOfFirst { it >= 700 }
        val q = r2.t.indexOfFirst { it >= 250 }
        map.performTouchInput { click(at(r1.lat[p], r1.lon[p])) }
        await("Now tap where it ends")
        map.performTouchInput { click(at(r2.lat[q], r2.lon[q])) }
        await("Speed over time")
        shot("part-across-stop")
    }

    /** Minutes from one clock time to another nearby, also past midnight; negative when [to] is the earlier one. */
    private fun minutes(from: String, to: String): Int {
        fun of(clock: String) = clock.trim().split(":").let { it[0].toInt() * 60 + it[1].take(2).toInt() }
        return Math.floorMod(of(to) - of(from) + 720, 1440) - 720
    }

    @Test fun tripMenu_statsForAPartPickedOnTheMap() {
        awaitTrips()
        rule.onAllNodesWithText("Home → Indiranagar").onFirst().performClick()
        await("Distance")
        rule.onNodeWithContentDescription("More options").performClick()
        await("Select a segment")
        rule.onNodeWithText("Select a segment").performClick()
        await("Tap where the segment starts")
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription("Map of the roads", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        val trip = runBlocking { app.container.trips.all().first { it.uuid == "t2" } }
        val segments = runBlocking { app.container.trips.segments(trip.id) }
        val at = mapPoint(segments.map { it.data.route })
        val map = rule.onNodeWithContentDescription("Map of the roads", substring = true)
        val r = segments.first().data.route
        val early = r.t.indexOfFirst { it >= 60 }
        val later = r.t.indexOfFirst { it >= 200 }
        // Tapped end first: the order does not matter within one trip.
        map.performTouchInput { click(at(r.lat[later], r.lon[later])) }
        await("Now tap where it ends")
        map.performTouchInput { click(at(r.lat[early], r.lon[early])) }
        await("Speed over time")
        shot("part-picked")
        fun span() = rule.onAllNodesWithText(" – ", substring = true).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text
        // The end dragged back along the route on the map: the start stays, and the part gets shorter.
        val picked = span()
        val nearer = r.t.indexOfFirst { it >= 130 }
        map.performTouchInput { down(at(r.lat[later], r.lon[later])); moveTo(at(r.lat[(later + nearer) / 2], r.lon[(later + nearer) / 2])); moveTo(at(r.lat[nearer], r.lon[nearer])) }
        rule.mainClock.advanceTimeBy(500)
        shot("part-dragging")
        // What is usual for the old ends says nothing about the new ones.
        assertTrue(rule.onAllNodesWithText("than usual", substring = true).fetchSemanticsNodes().isEmpty())
        map.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(picked.substringBefore(" –"), span().substringBefore(" –"))
        assertTrue("end moved earlier: $picked → ${span()}", minutes(span().substringAfter("– "), picked.substringAfter("– ")) > 0)
        // Fine-tune: drag the start back as far as the slider goes (the part as long again before it, or 5 min, within the trip).
        rule.onNodeWithText("Drag either end", substring = true).assertExists()
        val before = rule.onAllNodesWithText(" – ", substring = true).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).onFirst().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        rule.mainClock.advanceTimeBy(1_000)
        val after = rule.onAllNodesWithText(" – ", substring = true).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text
        assertTrue("start moved earlier: $before → $after", minutes(after.substringBefore(" –"), before.substringBefore(" –")) > 0 || after.substringBefore(" –") == app.formatter().time(segments.first().start))
        shot("part-fine-tuned")
        // The same two points on every drive.
        rule.onNodeWithText("All drives", substring = true).performClick()
        // Every drive is searched off the main thread, a moment after the points settle.
        rule.waitUntil(60_000) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle(); rule.onAllNodesWithText("Usually").fetchSemanticsNodes().isNotEmpty() }
        shot("segment-all-drives")
        scrollTo("Every drive")
        scrollTo("This drive")
        rule.onNodeWithText("This drive").performClick()
        rule.onNodeWithText("Part of", substring = true).assertExists()
        // The stats follow on the same page.
        scrollTo("Route")
        shot("part-stats")
    }

    /**
     * Where a point is drawn on the plain map canvas (used when the map engine is unavailable, as
     * in tests), which frames [routes] the same way.
     */
    private fun mapPoint(routes: List<com.canis.hejje.domain.Route>, map: String = "Map of the roads"): (Double, Double) -> Offset {
        val lats = routes.flatMap { it.lat.asList() }
        val lons = routes.flatMap { it.lon.asList() }
        val lat0 = (lats.min() + lats.max()) / 2
        val lon0 = (lons.min() + lons.max()) / 2
        val spanX = maxOf(1.0, Geo.x(lons.max(), lon0, lat0) - Geo.x(lons.min(), lon0, lat0))
        val spanY = maxOf(1.0, Geo.y(lats.max(), lat0) - Geo.y(lats.min(), lat0))
        val size = rule.onNodeWithContentDescription(map, substring = true).fetchSemanticsNode().size
        // Touches are measured from the part of the map on the screen; its top is above it.
        val hidden = rule.onNodeWithContentDescription(map, substring = true).fetchSemanticsNode().let { it.boundsInRoot.top - it.positionInRoot.y }
        val pad = with(rule.density) { 40.dp.toPx() }
        // The sheet covers 45% of the map, which is framed in what is left.
        val padY = with(rule.density) { 72.dp.toPx() } + size.height * 0.225f
        val scale = minOf((size.width - 2 * pad) / spanX, (size.height - 2 * padY) / spanY)
        return { lat, lon ->
            Offset((size.width / 2 + Geo.x(lon, lon0, lat0) * scale).toFloat(), (size.height / 2 - Geo.y(lat, lat0) * scale).toFloat() - hidden)
        }
    }

    @Test fun backGesture_looksLikeAndroidsOwn() {
        awaitTrips()
        rule.onAllNodesWithText("Home → Indiranagar").onFirst().performClick()
        await("Distance")
        // Midway through the back swipe: the trip shrinks, with the list waiting behind it under a scrim.
        rule.runOnUiThread {
            val back = rule.activity.onBackPressedDispatcher
            back.dispatchOnBackStarted(BackEventCompat(0f, 900f, 0f, BackEventCompat.EDGE_LEFT))
            back.dispatchOnBackProgressed(BackEventCompat(160f, 900f, 0.22f, BackEventCompat.EDGE_LEFT))
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File("build/screens").apply { mkdirs() }.resolve("back-gesture.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        awaitTrips()
    }

    @Test fun parkedCar_offersNavigation() {
        awaitTrips()
        rule.onNodeWithText("Parked", substring = true).performClick()
        await("Take me back")
        shot("parked-light")
    }
}

/** First launch: the permission guide is shown instead of the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class OnboardingTest {
    @get:Rule(order = 0)
    val fresh = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<HejjeApp>()
            WorkManagerTestInitHelper.initializeTestWorkManager(app)
            // Settings are kept in one store for the whole test run, so start from a clean slate.
            runBlocking { app.container.settings.reset() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test fun firstLaunch_showsGuide_andCanBeSkippedThrough() {
        val dir = File("build/screens").apply { mkdirs() }
        fun await(text: String) {
            rule.mainClock.advanceTimeBy(1_500)
            rule.waitUntil(20_000) { rule.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
            rule.mainClock.advanceTimeBy(1_500)
            rule.waitForIdle()
        }
        fun shot(name: String) = File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        await("Every drive, recorded for you")
        shot("onboarding-1")
        rule.onNodeWithText("Get started").performClick()
        await("Allow location")
        shot("onboarding-2")
        // Skip every step; the app must still be usable without any permission.
        var guard = 0
        while (rule.onAllNodesWithContentDescription("Start drive").fetchSemanticsNodes().isEmpty() && guard++ < 12) {
            // The background-location notice Play reviews, shot so its wording can be checked.
            if (rule.onAllNodesWithText("Allow it all the time").fetchSemanticsNodes().isNotEmpty()) shot("onboarding-background")
            if (rule.onAllNodesWithText("Add your vehicle").fetchSemanticsNodes().isNotEmpty()) shot("onboarding-vehicle")
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            val skip = listOf("Skip for now", "Choose later", "Continue", "Open the app").firstOrNull { rule.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
            // On a busy machine the step may slide away between seeing its button and the tap: then look again.
            try {
                rule.onAllNodesWithText(skip ?: break).onFirst().performClick()
            } catch (e: AssertionError) {
                if (rule.onAllNodesWithText(skip!!).fetchSemanticsNodes().isNotEmpty()) throw e
            }
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
        }
        rule.home()
        rule.waitUntil(20_000) { rule.onAllNodesWithText("No trips yet", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("trips-empty")
        rule.onNodeWithText("Set up your vehicle").performClick()
        await("Garage")
    }
}
