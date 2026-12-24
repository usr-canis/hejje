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
        await("Split by")
        await("trips")
    }

    private fun walk(look: String) {
        open()
        shot("open$look")
        tap("Show")
        await("What to show")
        shot("show$look")
        // Another four figures: six at most.
        rule.onAllNodesWithText("Average").onFirst().performScrollTo().performClick()
        shot("show-more$look")
        tap("Done")
        tap("When"); await("Exact dates"); shot("when$look"); into("All"); tap("Done")
        tap("Split by"); await("Hour of the day"); shot("split$look"); into("Week")
        shot("charts$look")
        rule.onNodeWithText("Table").performClick()
        shot("table$look")
        rule.onNodeWithText("Chart").performClick()
        tap("Split by"); into("Place")
        shot("bars$look")
        tap("Split by"); into("Nothing")
        shot("numbers$look")
        tap("Only"); await("Near a spot"); shot("only$look"); into("Mon"); tap("Done")
        rule.onAllNodesWithText("Mon", substring = true).onFirst().assertIsDisplayed()
        tap("Save"); await("Save this view"); rule.onNode(hasSetTextAction()).performTextInput("Mondays"); shot("save$look"); tap("Save")
        await("Mondays")
        icon("Saved views"); await("Ready-made"); shot("saved$look")
        tap("Weekday traffic"); await("Moving"); shot("traffic$look")
        icon("Download CSV"); await("The trips behind them"); shot("csv$look"); back()
    }

    @Test fun picksChartsTableAndSaving() = walk("")
    @Test @Config(qualifiers = "+night") fun picksChartsTableAndSaving_dark() = walk("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun picksChartsTableAndSaving_onASmallPhone() = walk("-small")

    private fun picked(look: String) {
        open()
        rule.onAllNodesWithContentDescription("chart with", substring = true).onFirst().performTouchInput { click(center) }
        await("See trips"); shot("picked$look")
        rule.onAllNodesWithText("October 2026").onLast().assertIsDisplayed()
        tap("See trips"); shot("trips$look")
    }

    @Test fun aColumn_saysItsNameAndTrips() = picked("")
    @Test @Config(qualifiers = "+night") fun aColumn_dark() = picked("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun aColumn_onASmallPhone() = picked("-small")

    private fun query(look: String) {
        open()
        icon("More options"); tap("See as a query")
        await("Run"); shot("query-from-view$look")
        tap("Examples"); await("Ten longest trips"); shot("query-examples$look"); tap("Economy by month")
        await("rows"); shot("query-chart$look")
        tap("Table"); shot("query-table$look")
        tap("Raw"); await("Exactly as the database answered"); shot("query-raw$look")
        tap("Tables"); await("Tap a name"); shot("query-tables$look"); tap("trips")
        rule.onNode(hasSetTextAction()).performTextReplacement("select kmm from trips"); tap("Run")
        await("Did you mean “km”?"); shot("query-error$look")
        rule.onNode(hasSetTextAction()).performTextReplacement("delete from trips"); tap("Run")
        await("can only read")
        assertEquals(40, runBlocking { app.container.trips.all().size })
        rule.onNode(hasSetTextAction()).performTextReplacement("select count(*) as trips, sum(km) as km from trips"); tap("Run")
        await("1 row"); shot("query-numbers$look")
    }

    @Test fun queries() = query("")
    @Test @Config(qualifiers = "+night") fun queries_dark() = query("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun queries_onASmallPhone() = query("-small")

    @Test fun nearASpot() {
        open()
        tap("Only"); await("Near a spot"); into("Near a spot")
        await("Tap a junction"); shot("spot-start")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Where you wait most"))
        shot("spot-waits")
        rule.onAllNodesWithText("standing still", substring = true).onFirst().performClick()
        await("passed here"); shot("spot-chosen")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Use this spot"))
        tap("Use this spot")
        await("Only what happened at the spot"); shot("spot-result")
    }
}
