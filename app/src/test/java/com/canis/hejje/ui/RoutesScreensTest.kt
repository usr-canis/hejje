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

/** My routes: the ones driven again and again, those marked, and what each of their roads says. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class RoutesScreensTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule(order = 0)
    val seed = object : ExternalResource() {
        override fun before() { WorkManagerTestInitHelper.initializeTestWorkManager(app); runBlocking { seed() } }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val day = LocalDate.now()
    private fun at(daysAgo: Int, hour: Int, minute: Int) = day.minusDays(daysAgo.toLong()).atTime(LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** To the office: straight on, or by a detour further north, with [stand] seconds at the lights. */
    private fun toOffice(t: Long, stand: Int, far: Boolean, back: Boolean = false): DriveSim {
        val sim = DriveSim(t = t, lat = 12.93, lon = if (back) 77.62 + EAST else 77.62)
        val east = if (back) 270.0 else 90.0; val sign = if (back) 1 else -1
        if (!far) { sim.heading = east; repeat(4) { sim.drive(250, 15f, 1.5f).idle(stand / 4) }; return sim }
        sim.heading = (east + sign * 45 + 360) % 360; sim.drive(425, 25f, 2f).idle(stand)
        sim.heading = (east - sign * 45 + 360) % 360; sim.drive(425, 25f, 2f)
        return sim
    }

    private suspend fun seed() {
        val c = app.container
        c.settings.update { it.copy(onboardingDone = true, placeLookup = false, mapWeather = false, followRoads = false, obdEnabled = true) }
        var n = 0
        suspend fun drive(sim: DriveSim, from: String, to: String, obd: Boolean = false, id: String = "d${n++}") {
            val s = sim.segment()
            val track = if (!obd) null else ObdTrack.build(sim.points.map { p -> ObdSample(p.t, 0, p.speed * 3.6f, 900f + p.speed * 90, 88f, 40f, maf = 9f, volts = 14f) }, s.start, s.data.profile.stepMs, s.data.profile.size, FuelType.PETROL, 1200, ObdHealth(false, emptyList()))
            c.trips.insertTrip(id, listOf(if (track == null) s else Segment(s.start, s.end, s.data.let { d -> SegmentData(d.route, d.profile, d.events, d.baro, track) })), "", from, to, emptyList())
        }
        for (i in 0 until 11) drive(toOffice(at(2 + i * 4, 8 + i % 3, i * 5), 240 + (i * 97) % 600, false), "Koramangala", "Whitefield", obd = i < 7)
        for (i in 0 until 4) drive(toOffice(at(3 + i * 9, 9, 10), 60 * i, true), "Koramangala", "Whitefield")
        for (i in 0 until 6) drive(toOffice(at(2 + i * 5, 18, i * 7), 300 + 50 * i, false, back = true), "Whitefield", "Koramangala")
        // Out once, and back.
        drive(DriveSim(t = at(9, 7, 0), lat = 12.40, lon = 76.60).apply { heading = 45.0 }.drive(1500, 22f), "Mysuru", "Maddur", id = "once")
        drive(DriveSim(t = at(8, 7, 0), lat = 13.40, lon = 77.60).apply { heading = 0.0 }.drive(600, 12f), "Hebbal", "Yelahanka")
        c.db.roadSegments().upsert(com.canis.hejje.data.db.RoadSegmentEntity(0, "Past the market", 12.93, 77.65, 12.93, 77.72, 0))
    }

    private fun wait(what: String = "", ready: () -> Boolean) = try {
        rule.waitUntil(20_000) { rule.mainClock.advanceTimeBy(200); runCatching(ready).getOrDefault(false) }
    } catch (e: Throwable) { shot("routes-stuck"); throw AssertionError("waited for $what", e) }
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
    private fun openRoutes() { rule.home(); there("Koramangala"); rule.onNodeWithContentDescription("My routes").performClick(); there("6 drives") }
    private fun routes(): List<MyRoute> = runBlocking { app.container.routes.all() }

    private fun walk(look: String) {
        openRoutes()
        there("2 routes")
        rule.onNodeWithText("Koramangala → Whitefield").assertExists(); rule.onNodeWithText("Whitefield → Koramangala").assertExists()
        shot("routes$look")
        scrollTo("Pick two points"); shot("routes-segments$look")
        scrollTo("Koramangala → Whitefield")
        rule.onNodeWithText("Koramangala → Whitefield").performClick()
        there("Usually")
        shot("route$look")
        scrollTo("All drives, by time"); shot("route-times$look")
        scrollTo("By month"); shot("route-months$look")
        scrollTo("Every drive"); shot("route-drives$look")
    }

    @Test fun theList_andARoute_withEachOfItsRoads() {
        walk("")
        val office = routes().first()
        assertEquals(listOf(11, 4), office.roads.map { it.n })
        // The other road has its own figures.
        scrollTo("Usually")
        rule.onAllNodesWithText("Road 2").onFirst().performClick()
        there("4\u00A0drives")
        shot("route-other")
    }

    @Test @Config(qualifiers = "+night") fun dark() = walk("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun onASmallPhone() = walk("-small")

    @Test fun aTripIsMarked_named_andTakenBack() {
        openRoutes()
        rule.onNodeWithText("Mark a trip as my route").performClick()
        there("Choose a trip"); shot("route-choose")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Maddur")
        there("Mysuru → Maddur")
        rule.onAllNodesWithText("Mysuru → Maddur").onLast().performClick()
        there("The way back too"); shot("route-mark")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Home from Mysuru")
        rule.onAllNodesWithText("Mark as my route").onLast().performClick()
        there("Home from Mysuru"); there("Marked by you"); shot("routes-marked")
        val mark = runBlocking { app.container.db.routes().all() }.single()
        assertEquals("Home from Mysuru", mark.name); assertTrue(mark.marked)
        rule.onNodeWithText("Undo").performClick()
        wait("undone") { routes().none { it.marked } }
        assertEquals(1, runBlocking { app.container.db.routes().all() }.size)
    }

    @Test fun fromATrip_everyDriveOfItsRouteIsShown_andThatDriveIsMarked() {
        openRoutes()
        rule.onNodeWithText("Whitefield → Koramangala").performClick()
        there("6 drives"); scrollTo("Every drive")
        scrollTo("Standing still 5 min")
        rule.onAllNodesWithText("Standing still 5 min", substring = true).onLast().performClick()
        there("Avg moving"); scrollTo("Compared to usual"); scrollTo("All similar drives")
        rule.onNodeWithText("All similar drives").performClick()
        there("6 drives"); scrollTo("All drives, by time"); there("This drive,"); shot("route-mine")
        rule.onNodeWithContentDescription("Back").performClick()
        there("Compared to usual")
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Mark as my route").performClick()
        there("The way back too"); shot("route-mark-trip")
    }

    @Test fun aRouteCanBeHidden() {
        openRoutes()
        rule.onNodeWithText("Whitefield → Koramangala").performClick()
        there("6 drives")
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Hide this route").performClick()
        wait("hidden") { routes().single { it.hidden }.drives.size == 6 }
        rule.onNodeWithContentDescription("Back").performClick()
        there("1 route"); scrollTo("Hidden"); rule.onNodeWithText("Hidden").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); scrollTo("Whitefield → Koramangala"); shot("routes-hidden")
    }

    private companion object { const val EAST = 0.1355 }
}
