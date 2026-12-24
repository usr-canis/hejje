package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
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
import org.junit.Assert.assertTrue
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
                app.container.settings.update { it.copy(onboardingDone = true, showEngine = true, placeLookup = false, mapWeather = false, mapLand = false, mapWildlife = false) }
            }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        rule.mainClock.advanceTimeBy(1_500)
        try { rule.waitUntil("“$text” to show", 12_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (e: Throwable) { runCatching { shot("missing-" + text.filter { it.isLetterOrDigit() }) }; throw e }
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
        rule.onNodeWithText("Ask Engine").performClick()
        await("As in Insights")
    }

    private fun field() = rule.onNodeWithContentDescription("Query in SQL")
    private fun ask(sql: String) { field().performTextReplacement(sql); rule.mainClock.advanceTimeBy(500); icon("Send") }
    private fun toList(text: String) { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true)); rule.mainClock.advanceTimeBy(500) }
    private fun clear() { icon("More options"); tap("Clear chat"); await("The engine is asleep") }
    private fun written() = field().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text

    private fun walk(look: String) {
        open(); shot("open$look")
        tap("As in Insights"); shot("ready$look"); icon("Send"); await(": highest"); shot("chart$look")
        rule.onAllNodesWithContentDescription("chart with", substring = true).onFirst().performScrollTo().performTouchInput { click(center) }
        await("See trips"); into("See trips"); shot("trips-sheet$look")
        rule.onAllNodesWithText("\u00a0km", substring = true).onFirst().performClick(); rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle()
        assertEquals("the trip is open", 0, rule.onAllNodesWithText("Schema").fetchSemanticsNodes().size); back(); await(": highest")
        clear()
        // One row for each trip: three of them here, all on a page of their own.
        ask("select id, km, standing_min, top_kmh from trips order by standing_min desc"); await("40 rows"); shot("trips$look")
        into("Show all 40"); await("40 rows"); shot("all-trips$look"); tap("Table"); shot("all-table$look"); tap("Raw"); await("Exactly as the database answered"); shot("all-raw$look"); back()
        await("40 rows"); into("Table"); shot("table$look"); into("Raw"); shot("raw$look")
        clear()
        ask("select to_place, sum(km) as km, count(*) as trips from trips group by to_place order by km desc"); await("rows"); shot("bars$look")
        ask("select count(*) as trips, sum(km) as km, avg(standing_min) as avg_standing_min from trips"); await("See 40 trips"); shot("numbers$look")
        clear()
        // The numbers under a chart say what they are.
        ask("select cast(peak_coolant_c / 5 as int) * 5 as coolant_from_c, sum(obd_km) / sum(obd_fuel_l) as kmpl, count(*) as trips from trips where peak_coolant_c is not null group by 1 order by 1")
        await("Coolant, from"); shot("axis$look")
        clear()
        ask("select trip_id, at, g, lat, lon from hard_events order by g desc limit 30"); await("30 rows"); shot("map$look")
        clear()
        ask("select kmm from trips"); await("Did you mean “km”?"); ask("select id from trips where km > 9999"); await("nothing matches"); shot("wrong$look")
        ask("delete from trips"); await("can only read")
        assertEquals(40, runBlocking { app.container.trips.all().size })
    }

    @Test fun answers() = walk("")
    @Test @Config(qualifiers = "+night") fun answers_dark() = walk("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun answers_onASmallPhone() = walk("-small")

    private fun write(look: String) {
        open()
        tap("Schema"); await("Every table and column"); shot("schema$look")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("coolant"); shot("schema-find$look"); tap("peak_coolant_c")
        assertEquals("peak_coolant_c", written())
        icon("Undo"); assertEquals("", written()); icon("Redo"); assertEquals("peak_coolant_c", written())
        val q = "select month, avg(moving_min) as avg_moving_min\nfrom trips -- mine\nwhere passenger = 0\ngroup by month\n"
        field().performTextReplacement(q + "ord"); await("order by"); shot("keys$look"); tap("order by"); field().performTextInput("month\n-- end")
        icon("More room to write"); shot("large$look"); icon("Back to the chat")
        icon("Send"); await(": highest"); assertEquals("sent, so the field is empty", "", written())
        icon("Export"); await("Copy query"); shot("export$look"); tap("Copy query")
        into("Pin"); await("Pin this query"); rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("Moving"); shot("pin$look"); tap("Save")
        await("Moving")
        assertEquals("Moving", runBlocking { app.container.db.savedViews().all().single().name })
        icon("Pinned"); await("Examples"); shot("pinned$look")
        into("Weekday traffic"); icon("Send"); await("5 rows"); shot("traffic$look")
        // The answer is long enough: its question stands at the top.
        assertTrue(rule.onAllNodesWithText("day_no < 5", substring = true).onFirst().fetchSemanticsNode().boundsInRoot.top < rule.onNodeWithContentDescription("Pinned").fetchSemanticsNode().boundsInRoot.bottom + 200)
    }

    @Test fun writing() = write("")
    @Test @Config(qualifiers = "+night") fun writing_dark() = write("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun writing_onASmallPhone() = write("-small")

    @Test fun leavingThePage_endsTheChat_aVisitToATripDoesNot() {
        open()
        ask("select date, km from trips order by km desc limit 3"); await("3 rows"); into("Table"); await("date")
        rule.onAllNodes(hasText("km", substring = true) and androidx.compose.ui.test.hasClickAction() and !hasSetTextAction()).onLast().performClick()
        rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle(); shot("trip-page")
        rule.waitUntil("the trip to open", 10_000) { rule.onAllNodesWithText("Schema").fetchSemanticsNodes().isEmpty() }
        back(); await("3 rows")
        back(); await("Per trip")
        rule.onNodeWithText("Ask Engine").performClick(); await("The engine is asleep")
        assertEquals(0, rule.onAllNodesWithText("3 rows", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun backFromATrip_theChatIsWhereItWas() {
        open()
        ask("select month, count(*) as trips, sum(km) as km, sum(moving_min) as moving_min from trips group by month order by month"); await("Chart")
        ask("select id, km from trips order by km desc limit 7"); await("7 rows")
        fun top() = rule.onNodeWithText("order by km desc limit 7", substring = true).fetchSemanticsNode().positionInRoot.y
        // The question is brought up once its answer is drawn: where it stands counts only when it stands still.
        fun still(): Float { var y = top(); var same = 0; while (same < 3) { rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle(); Thread.sleep(100); val now = top(); same = if (now == y) same + 1 else 0; y = now }; return y }
        val before = still()
        rule.onAllNodes(hasText("km", substring = true) and androidx.compose.ui.test.hasClickAction() and !hasSetTextAction()).onLast().performClick()
        rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle()
        rule.waitUntil("the trip to open", 10_000) { rule.onAllNodesWithText("Schema").fetchSemanticsNodes().isEmpty() }
        back(); await("7 rows")
        assertEquals(before, still(), 2f)
    }

    @Test fun editing_aPinnedQuery_offersItsPlace() {
        runBlocking { app.container.db.savedViews().upsert(com.canis.hejje.data.db.SavedViewEntity(0, "p", "query", "Count", "select count(*) as trips from trips", 1, 1)) }
        open(); await("Count"); tap("Count"); assertEquals("select count(*) as trips from trips", written())
        field().performTextReplacement("select count(*) as trips, sum(km) as km from trips"); icon("Send"); await("1 row")
        into("Pin"); await("Replace"); tap("Replace"); rule.waitForIdle()
        rule.waitUntil("it to be written", 5_000) { runBlocking { app.container.db.savedViews().all().single().body.contains("sum(km)") } }
        into("Edit"); assertEquals("select count(*) as trips, sum(km) as km from trips", written())
        into("Count"); await("Unpinned"); assertEquals(0, runBlocking { app.container.db.savedViews().all().size })
        tap("Undo"); rule.waitUntil("it to be back", 5_000) { runBlocking { app.container.db.savedViews().all().size == 1 } }
    }

    @Test fun theEngine_asksTheDatabase_andTheArrowStopsIt() {
        open()
        tap("As in Insights")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Send").performClick()
        rule.mainClock.advanceTimeBy(300)
        File("build/screens/analyse-asking.png").outputStream().use { rule.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The first visit reads every drive, and says so.
        assertEquals("the answer waits for the engine", 1, listOf("Asking the database…", "Reading your drives…").sumOf { rule.onAllNodesWithText(it).fetchSemanticsNodes().size })
        rule.onNodeWithContentDescription("Stop").assertExists()
        rule.mainClock.autoAdvance = true
        await(": highest")
        // One that would never end.
        ask("with recursive n(i) as (select 1 union all select i + 1 from n) select count(*) as rows_read from n")
        icon("Stop"); await("Stopped before it was done")
        ask("select count(*) as trips from trips"); await("See 40 trips"); shot("stopped")
    }

    @Test fun theEngine_canBeHidden() {
        runBlocking { app.container.settings.update { it.copy(showEngine = false) } }
        open(); assertEquals(0, rule.onAllNodesWithText("The engine is asleep").fetchSemanticsNodes().size); shot("no-engine")
        ask("select count(*) as trips from trips"); await("1 row"); shot("no-engine-answer")
    }

    @Test fun aViewFrom147_opensAsAQuery() {
        runBlocking { app.container.db.savedViews().upsert(com.canis.hejje.data.db.SavedViewEntity(0, "old", "view", "Weekly", """{"show":[{"measure":"DISTANCE","way":"TOTAL"}],"split":"WEEK"}""", 1, 1)) }
        open()
        icon("Pinned"); await("Weekly"); tap("Weekly"); assertTrue(written().contains("group by t.week")); icon("Send"); await("rows"); shot("old-view")
        assertEquals("still there for a phone on 1.47", "view", runBlocking { app.container.db.savedViews().all().single().kind })
    }

    @Test fun nearASpot() {
        open()
        tap("Near a spot")
        await("Tap a junction"); shot("spot-start")
        // Read from the trips once they are unpacked.
        for (i in 1..20) if (runCatching { toList("Where you wait most") }.isSuccess) break else Thread.sleep(250)
        shot("spot-waits")
        rule.onAllNodesWithText("standing still", substring = true).onFirst().performClick()
        await("passed here"); toList("What happened here"); shot("spot-chosen")
        tap("What happened here")
        await("within 200 m"); icon("Send"); await(" ms"); shot("spot-result")
    }

    @Test fun theMapOfTheAnswer() {
        open()
        ask("select trip_id, at, g, lat, lon from hard_events order by g desc limit 30"); await("30 rows"); await("Open the map"); tap("Open the map")
        await("Tap a point"); shot("result-map")
    }
}
