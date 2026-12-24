package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.MainActivity
import com.canis.hejje.analyse.AnalyseWorld
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Walks through Analyse in the real app on invented drives; pictures in build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class AnalyseScreensTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule(order = 0)
    val seed = object : ExternalResource() {
        override fun before() {
            WorkManagerTestInitHelper.initializeTestWorkManager(app)
            runBlocking {
                AnalyseWorld.fill(app.container.db, app.container.trips, 40)
                app.container.settings.update { it.copy(onboardingDone = true, placeLookup = false, mapWeather = false, mapLand = false, mapWildlife = false) }
            }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitUntil("“$text” to show", 30_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_500)
    }

    private fun tap(text: String) { rule.onAllNodesWithText(text).onLast().performClick(); rule.mainClock.advanceTimeBy(1_500) }
    private fun into(text: String) { rule.onAllNodesWithText(text).onLast().performScrollTo().performClick(); rule.mainClock.advanceTimeBy(800) }
    private fun icon(name: String) { rule.onNodeWithContentDescription(name).performClick(); rule.mainClock.advanceTimeBy(1_500) }
    private fun back() { rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(1_500); rule.waitForIdle() }

    /** The page, and what lies over it (a sheet is a window of its own). */
    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val dir = File("build/screens").apply { mkdirs() }
        val roots = rule.onAllNodes(isRoot())
        val n = roots.fetchSemanticsNodes().size
        for (i in 0 until n) {
            // A sheet's own window is not what captureToImage reads here: its view is drawn instead.
            val bitmap = if (i == 0) roots[i].captureToImage().asAndroidBitmap() else {
                val view = (roots[i].fetchSemanticsNode().root as androidx.compose.ui.node.RootForTest as androidx.compose.ui.platform.ViewRootForTest).view
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { view.draw(android.graphics.Canvas(b).apply { drawColor(android.graphics.Color.GRAY) }) } }
            }
            File(dir, if (n == 1) "analyse-$name.png" else "analyse-$name-window$i.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun open() {
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitUntil("the trip list to load", 20_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag(com.canis.hejje.ui.trips.TRIPS_READY)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("Insights").performClick()
        await("Per trip")
        shot("insights")
        tap("All")
        rule.onNodeWithText("Analyse").performClick()
        await("rows  ·")
    }

    private fun field() = rule.onNode(hasSetTextAction())
    private fun ask(sql: String) { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasSetTextAction()); field().performTextReplacement(sql); rule.mainClock.advanceTimeBy(500); tap("Run") }
    private fun toList(text: String) { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true)); rule.mainClock.advanceTimeBy(500) }

    private fun walk(look: String) {
        open()
        shot("open$look")
        rule.onAllNodesWithContentDescription("chart with", substring = true).onFirst().performScrollTo().performTouchInput { click(center) }
        await("See trips"); shot("picked$look")
        tap("See trips"); shot("trips-sheet$look")
        rule.onAllNodesWithText(" km", substring = true).onLast().performClick(); rule.mainClock.advanceTimeBy(2_000); back(); await("rows  ·")
        // One row for each trip: as in the trip list, and a tap opens it.
        ask("select id, km, standing_min, top_kmh from trips order by standing_min desc"); await("40 rows"); shot("trips$look")
        toList("40 rows"); tap("Table"); shot("table$look")
        tap("Raw"); await("Exactly as the database answered"); shot("raw$look")
        ask("select to_place, sum(km) as km, count(*) as trips from trips group by to_place order by km desc"); await("rows  ·"); rule.onAllNodesWithText("Chart").onLast().performClick(); shot("bars$look")
        ask("select count(*) as trips, sum(km) as km, avg(standing_min) as avg_standing_min from trips"); await("1 row"); await("See 40 trips"); shot("numbers$look")
        ask("select trip_id, at, g, lat, lon from hard_events order by g desc limit 30"); await("30 rows"); shot("map$look")
        ask("select kmm from trips"); await("Did you mean “km”?"); shot("error$look")
        ask("delete from trips"); await("can only read")
        assertEquals(40, runBlocking { app.container.trips.all().size })
        ask("select id from trips where km > 9999"); await("nothing matches"); shot("none$look")
    }

    @Test fun answers() = walk("")
    @Test @Config(qualifiers = "+night") fun answers_dark() = walk("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun answers_onASmallPhone() = walk("-small")

    private fun write(look: String) {
        open()
        tap("Schema"); await("Every table and column"); shot("schema$look")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("coolant"); shot("schema-find$look"); tap("peak_coolant_c")
        rule.onNodeWithText("peak_coolant_c", substring = true).assertIsDisplayed()
        icon("Undo"); icon("Redo")
        field().performTextReplacement("select month, avg(moving_min) as avg_moving_min\nfrom trips -- mine\nwhere passenger = 0\ngroup by month"); tap("Run"); await("rows  ·")
        field().performTextReplacement("select month, avg(moving_min) as avg_moving_min\nfrom trips -- mine\nwhere passenger = 0\ngroup by month ord"); await("order by"); shot("keys$look")
        icon("Export"); await("Copy query"); shot("export$look"); tap("Copy query")
        field().performTextReplacement("select month, avg(moving_min) as avg_moving_min\nfrom trips -- mine\nwhere passenger = 0\ngroup by month ord"); await("order by"); tap("order by"); field().performTextInput("month"); tap("Run"); await("rows  ·")
        tap("Save"); await("Save this query"); rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("Moving"); shot("save$look"); tap("Save")
        await("Moving"); icon("Saved"); await("Examples"); shot("saved$look")
        into("Weekday traffic"); await("5 rows"); shot("traffic$look")
    }

    @Test fun writing() = write("")
    @Test @Config(qualifiers = "+night") fun writing_dark() = write("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun writing_onASmallPhone() = write("-small")

    @Test fun aRow_opensItsTrip() {
        open()
        ask("select date, km from trips order by km desc limit 3"); await("3 rows"); tap("Table"); await("Tap a row to see its trips")
        rule.onAllNodes(hasText("km", substring = true) and androidx.compose.ui.test.hasClickAction() and !hasSetTextAction()).onLast().performClick()
        rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle(); shot("trip-page")
        rule.waitUntil("the trip to open", 10_000) { rule.onAllNodesWithText("Schema").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun aViewFrom147_opensAsAQuery() {
        runBlocking { app.container.db.savedViews().upsert(com.canis.hejje.data.db.SavedViewEntity(0, "old", "view", "Weekly", """{"show":[{"measure":"DISTANCE","way":"TOTAL"}],"split":"WEEK"}""", 1, 1)) }
        open()
        icon("Saved"); await("Weekly"); tap("Weekly"); await("rows  ·")
        rule.onNodeWithText("group by t.week", substring = true).assertIsDisplayed(); shot("old-view")
        assertEquals("still there for a phone on 1.47", "view", runBlocking { app.container.db.savedViews().all().single().kind })
    }

    @Test fun nearASpot() {
        open()
        tap("Near a spot")
        await("Tap a junction"); shot("spot-start")
        toList("Where you wait most"); shot("spot-waits")
        rule.onAllNodesWithText("standing still", substring = true).onFirst().performClick()
        await("passed here"); toList("What happened here"); shot("spot-chosen")
        tap("What happened here")
        await("within 200 m"); await(" ms"); shot("spot-result")
    }

    @Test fun theMapOfTheAnswer() {
        open()
        ask("select trip_id, at, g, lat, lon from hard_events order by g desc limit 30"); await("30 rows"); shot("map-look"); await("Open the map"); tap("Open the map")
        await("Tap a point"); shot("result-map")
    }
}
