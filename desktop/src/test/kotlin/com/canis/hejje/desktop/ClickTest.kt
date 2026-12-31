package com.canis.hejje.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import com.canis.hejje.ui.theme.HejjeTheme
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pages used as a person would: what is clicked and typed must end up in the library. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ClickTest {
    private fun app(width: Int = 1280, height: Int = 900, use: SkikoComposeUiTest.(Desk, Keys) -> Unit) = onWindowThread {
        val dir = Files.createTempDirectory("clicks").toFile()
        val work = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val d = desk(File(dir, "desk"), demoHub(dir, 60))
            runBlocking { assertTrue(d.connect("me/backup", "")); assertTrue(d.state.value.error, d.sync()) }
            d.set { it.copy(tiles = false, theme = 1) }
            val keys = Keys()
            runSkikoComposeUiTest(Size(width.toFloat(), height.toFloat())) {
                setContent { HejjeTheme(1) { App(d, work, keys) } }
                use(d, keys)
            }
            d.close()
        } finally { work.cancel(); dir.deleteRecursively() }
    }

    private fun SkikoComposeUiTest.there(text: String) = waitUntil("\"$text\" on the page", 30_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun SkikoComposeUiTest.click(text: String) { there(text); onAllNodesWithText(text, substring = true).onFirst().performClick(); waitForIdle() }
    private fun SkikoComposeUiTest.shot(name: String) {
        waitForIdle()
        File("build/screens").apply { mkdirs() }
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File("build/screens/$name.png"))
    }

    @Test fun aNoteAndATagEndUpInTheLibrary() = app(height = 1200) { d, _ ->
        there("Add a note")
        val id = d.library.trips(Filter(twins = false), 1).single().id
        onNodeWithText("Add a note").performTextInput("Rain on the way")
        waitUntil("the note saved", 30_000) { d.library.open(id)!!.row.note == "Rain on the way" }
        click("New tag")
        onAllNodes(hasSetTextAction()).onLast().performTextInput("Seaside")
        click("Add")
        waitUntil("the tag saved", 30_000) { "Seaside" in d.library.open(id)!!.row.tags }
        assertEquals("Rain on the way", d.library.open(id)!!.row.note)
    }

    @Test fun insightsLeadToTheRoadsAndTheirTrips() = app { _, _ ->
        click("Insights"); click("All")
        there("When you drive"); shot("insights-all")
        onNodeWithText("All roads driven", substring = true).performScrollTo(); click("All roads driven")
        waitUntil("the roads", 20_000) { onAllNodesWithText("km of roads", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("roads")
    }

    @Test fun askEngineAnswersAndKeepsAPinnedQuery() = app { d, _ ->
        click("Ask"); there("As in Insights"); shot("ask-hello")
        click("As in Insights")
        onNodeWithContentDescription("Send").performClick()
        waitUntil("an answer", 20_000) { onAllNodesWithText("ms", substring = true).fetchSemanticsNodes().isNotEmpty() && onAllNodesWithText("Table").fetchSemanticsNodes().isNotEmpty() }
        shot("ask-answer")
        click("Pin")
        onAllNodes(hasSetTextAction()).onLast().performTextInput("My months")
        click("Save")
        waitUntil("the query kept", 30_000) { d.library.things(com.canis.hejje.sync.Things.VIEW, com.canis.hejje.domain.BackupView.serializer()).any { it.second.name == "My months" } }
        onNodeWithContentDescription("Pinned", substring = true).performClick()
        there("My months"); shot("ask-pinned")
    }

    @Test fun aPlaceIsAddedDeletedAndTakenBack() = app { d, _ ->
        val had = d.library.places().size
        click("Settings"); there("1 saved"); onAllNodesWithText("Places").onLast().performClick()
        there("Lighthouse"); shot("place-list")
        val id = d.library.places().single().id
        onNodeWithContentDescription("Delete", substring = true).performClick()
        waitUntil("the place gone", 30_000) { d.library.places().size == had - 1 }
        click("Undo")
        waitUntil("the place back", 30_000) { d.library.places().size == had }
        assertEquals(id, d.library.places().single().id)
        click("Lighthouse"); shot("place-edit")
    }

    @Test fun searchFindsAndTheNarrowWindowGoesBack() = app(420, 900) { d, _ ->
        there("Sync now")
        onNodeWithContentDescription("Search trips").performClick()
        there("Search places")
        val name = d.library.trips(Filter(twins = false), 1).single().to!!.substringBefore(",")
        onAllNodes(hasSetTextAction()).onFirst().performTextInput(name)
        waitUntil("found", 30_000) { onAllNodesWithText(name, substring = true).fetchSemanticsNodes().size > 1 }
        shot("narrow-search")
        onAllNodes(hasText(name, substring = true).and(hasSetTextAction().not())).onFirst().performClick()
        there("Avg moving")
        onNodeWithContentDescription("Back").performClick()
        there("Dates")
    }
}
