package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.MainActivity
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SegmentData
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdHealth
import com.canis.hejje.obd.ObdSample
import com.canis.hejje.obd.ObdTrack
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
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

/** What is said once, and only when it is so: trips without a second copy, and a fault that was not there before. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class NoticeScreensTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule(order = 0)
    val seed = object : ExternalResource() {
        override fun before() { WorkManagerTestInitHelper.initializeTestWorkManager(app); runBlocking { app.container.settings.update { it.copy(onboardingDone = true, placeLookup = false, mapWeather = false, followRoads = false, obdEnabled = true) } } }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun drive(daysAgo: Int, health: ObdHealth? = null): Segment {
        val t = LocalDate.now().minusDays(daysAgo.toLong()).atTime(LocalTime.of(0, 5)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val sim = DriveSim(t = t, lat = 12.93, lon = 77.62, seed = 9 + daysAgo).drive(700, 12f).idle(90)
        val s = sim.segment()
        val track = ObdTrack.build(sim.points.map { p -> ObdSample(p.t, 0, p.speed * 3.6f, 900f + p.speed * 90, 88f, 40f, maf = 4f + p.speed / 3, volts = 14f) }, s.start, s.data.profile.stepMs, s.data.profile.size, FuelType.PETROL, 1200, health)
        return Segment(s.start, s.end, s.data.let { d -> SegmentData(d.route, d.profile, d.events, d.baro, track) })
    }
    private suspend fun add(daysAgo: Int, health: ObdHealth? = null) = app.container.trips.insertTrip("n$daysAgo", listOf(drive(daysAgo, health)), "", "Home", "Town $daysAgo", emptyList())

    private fun wait(what: String = "", ready: () -> Boolean) = try {
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); runCatching(ready).getOrDefault(false) }
    } catch (e: Throwable) { shot("notice-stuck"); throw AssertionError("waited for $what", e) }
    private fun seen(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun there(text: String) = wait(text) { seen(text) }
    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(3_000); rule.waitForIdle()
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        File(File("build/screens").apply { mkdirs() }, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun nothingYet_offersToBringTripsBack() {
        rule.home(); there("No trips yet"); shot("notice-empty")
        assertTrue(!seen("only on this phone"))
        rule.onNodeWithText("Bring your trips back", substring = true).performClick()
        there("Export everything")
    }

    @Test fun tenTripsWithoutACopy_areSaidOnce() {
        runBlocking { for (i in 0 until 9) add(i) }
        rule.home(); there("Town 0"); assertTrue(!seen("only on this phone"))
        runBlocking { add(9) }
        there("Your 10 trips are only on this phone"); shot("notice-copy")
        rule.onNodeWithText("Your 10 trips are only on this phone").performClick()
        there("Export everything")
        rule.onNodeWithContentDescription("Back").performClick()
        there("Your 10 trips are only on this phone")
        rule.onNodeWithContentDescription("Dismiss").performClick()
        wait("the row to go") { !seen("only on this phone") }
        assertTrue(app.container.settings.current.copyAsked)
    }

    @Test fun aFaultThatIsNew_isSaidUnderTheFigures() {
        val lit = ObdHealth(true, listOf("P0301"))
        runBlocking {
            add(4, ObdHealth(false, emptyList())); add(3, lit); add(2, lit); add(1, ObdHealth(true, listOf("P0301", "P1234")))
            val faults = com.canis.hejje.data.NewFaults(app.container.trips)
            val told = app.container.trips.all().sortedBy { it.startTime }.map { faults.of(it) }
            assertEquals(listOf(null, com.canis.hejje.domain.NewFault(true, listOf("P0301")), null, com.canis.hejje.domain.NewFault(false, listOf("P1234"))), told)
        }
        rule.home(); there("Town 3")
        rule.onAllNodesWithText("Town 3", substring = true).onFirst().performClick()
        there("Check engine light on: P0301"); shot("notice-fault")
        rule.onNodeWithText("Check engine light on: P0301", substring = true).performClick()
        there("Fault codes"); shot("notice-fault-below")
    }
}
