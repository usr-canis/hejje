package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.MainActivity
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.MyRoute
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

/** A trip over several days: what its card, its page, Search and Insights say of it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class LongTripScreensTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule(order = 0)
    val seed = object : ExternalResource() {
        override fun before() { WorkManagerTestInitHelper.initializeTestWorkManager(app); runBlocking { seed() } }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val day = LocalDate.now()
    private fun at(daysAgo: Int, hour: Int, minute: Int) = day.minusDays(daysAgo.toLong()).atTime(LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun obd(sim: DriveSim): Segment {
        val s = sim.segment()
        val track = ObdTrack.build(sim.points.map { p -> ObdSample(p.t, 0, p.speed * 3.6f, 900f + p.speed * 90, 88f, 40f, maf = 4f + p.speed / 3, volts = 14f) }, s.start, s.data.profile.stepMs, s.data.profile.size, FuelType.PETROL, 1200, null)
        return Segment(s.start, s.end, s.data.let { d -> SegmentData(d.route, d.profile, d.events, d.baro, track) })
    }

    /** Four days ago in the evening, past midnight, a day by the sea, and home. */
    private suspend fun seed() {
        val c = app.container
        c.settings.update { it.copy(onboardingDone = true, placeLookup = false, mapWeather = false, followRoads = false, obdEnabled = true) }
        val out = DriveSim(t = at(4, 22, 30), lat = 12.97, lon = 77.59).apply { heading = 250.0 }.drive(4_000, 21f).idle(240).drive(3_600, 18f, turnPerSec = .01)
        val there = DriveSim(t = at(3, 11, 0), lat = out.lat, lon = out.lon, seed = 2).apply { heading = 330.0 }.drive(1_500, 12f).idle(60).drive(900, 10f)
        val home = DriveSim(t = at(2, 6, 10), lat = there.lat, lon = there.lon, seed = 3).apply { heading = 80.0 }.drive(5_200, 20f).idle(120).drive(3_000, 17f)
        c.trips.insertTrip("long", listOf(obd(out), obd(there), obd(home)), "", "Koramangala", "Koramangala", listOf("Road trip"))
        for (i in 0 until 3) c.trips.insertTrip("short$i", listOf(DriveSim(t = at(6 + i * 2, 9, 0), lat = 12.93, lon = 77.62, seed = 9 + i).drive(700 + i * 100, 12f).idle(90).segment()), "", "Koramangala", "Whitefield", listOf("Commute"))
    }

    private fun wait(what: String = "", ready: () -> Boolean) = try {
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); runCatching(ready).getOrDefault(false) }
    } catch (e: Throwable) { shot("long-stuck"); throw AssertionError("waited for $what", e) }
    private fun there(text: String) = wait(text) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(3_000); rule.waitForIdle()
        val roots = rule.onAllNodes(isRoot()); val n = roots.fetchSemanticsNodes().size
        // A sheet's own window is not what captureToImage reads here: its view is drawn instead.
        val bitmap = if (n == 1) roots[0].captureToImage().asAndroidBitmap() else {
            val view = (roots[n - 1].fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { view.draw(android.graphics.Canvas(b).apply { drawColor(android.graphics.Color.GRAY) }) } }
        }
        File(File("build/screens").apply { mkdirs() }, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun scrollTo(text: String, list: Int = 0) = wait("scroll to $text") { rule.onAllNodes(hasScrollToNodeAction())[list].performScrollToNode(hasText(text, substring = true)); true }
    private fun dated(d: LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.ENGLISH))

    @Test fun aTripOverDays_saysItsDays() {
        rule.home(); there("Whitefield")
        // Both dates, on the card and above the figures.
        there(dated(day.minusDays(4))); there("–"); shot("long-card")
        rule.onAllNodesWithText("Koramangala", substring = true)[0].performClick()
        there("Time / parked"); shot("long-trip")
        // Under the drive's line each day has its heading, with how far it went on it.
        val last = dated(day.minusDays(2)) + ","
        wait("the page's list") { val n = rule.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().size; (0 until n).any { i -> runCatching { rule.onAllNodes(hasScrollToNodeAction())[i].performScrollToNode(hasText("At night", substring = true)) }.isSuccess } }
        shot("long-timeline"); there(last)
    }

    @Test fun insights_countTheDaysDriven_andTheFuel() {
        rule.home(); there("Whitefield")
        rule.onNodeWithContentDescription("Insights").performClick(); there("This week")
        rule.onNodeWithText("All").performClick(); there("Days driven"); shot("long-insights")
        // Four trips, six days with driving: the long one took three of them.
        there("6 of 11")
        scrollTo("When you drive"); shot("long-calendar")
        scrollTo("Fuel standing still"); there("Known for"); shot("long-fuel")
    }
}
