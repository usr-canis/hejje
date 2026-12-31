package com.canis.hejje.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.canis.hejje.domain.ExtraSums
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.insights.GroundParts
import com.canis.hejje.ui.settings.Question
import com.canis.hejje.ui.stretch.ChartDrive
import com.canis.hejje.ui.stretch.byHour
import com.canis.hejje.ui.theme.HejjeTheme
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a page says: what was recorded, and nothing where nothing is known. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class FactsOnlyTest {
    @get:Rule val rule = createComposeRule()

    private fun ground(known: Int, waiting: Int) = rule.setContent {
        HejjeTheme { Column { GroundParts(ExtraSums(emptyMap(), emptyList(), emptyList(), known, waiting), Formatter(false), null, {}) {} } }
    }

    @Test fun nothingLookedUpYet_saysNothing() {
        ground(0, 4)
        rule.onAllNodesWithText("Known for", substring = true).assertCountEquals(0)
    }

    @Test fun partlyLookedUp_saysForHowManyTrips() {
        ground(2, 4)
        rule.onNodeWithText("Known for 2 of 6 trips", substring = true).assertIsDisplayed()
    }

    @Test fun deletedElsewhere_whatLosesNothingComesFirst() {
        var kept = 0
        rule.setContent { HejjeTheme { Question("Deleted on another device", "", "", true, "Delete here too", { kept = -1 }, "Keep", { kept = 1 }) } }
        fun left(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().left
        assertTrue(left("Keep") < left("Delete here too"))
        rule.onNodeWithText("Keep").performClick()
        assertEquals(1, kept)
    }

    @Test fun theHoursThatWereDriven_eachWithItsOwn_inOrder() {
        val zone = ZoneId.of("Asia/Kolkata")
        fun at(h: Int, m: Int, min: Int) = ChartDrive(LocalDateTime.of(2026, 1, 5, h, m).atZone(zone).toInstant().toEpochMilli(), min * 60_000L, false)
        val hours = byHour(listOf(at(18, 5, 50), at(9, 0, 30), at(9, 59, 40), at(0, 1, 20)), zone)
        assertEquals(listOf(0 to 1, 9 to 2, 18 to 1), hours.map { (h, l) -> h to l.size })
    }

    /** The engine says what was read, in its own way: never what to do about it, nor why it might be. */
    @Test fun theEnginesLines_giveNoAdvice() {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val said = com.canis.hejje.R.string::class.java.fields.filter { it.name.startsWith("engine_") }.associate { it.name to c.resources.getText(it.getInt(null)).toString() }
        assertTrue(said.size > 20)
        val advice = Regex("\\b(should|worth|try|avoid|better|please|soon|might|probably|recommend|needs?|consider|have it|look at it)\\b", RegexOption.IGNORE_CASE)
        assertEquals(emptyMap<String, String>(), said.filterValues { advice.containsMatchIn(it) })
    }
}
