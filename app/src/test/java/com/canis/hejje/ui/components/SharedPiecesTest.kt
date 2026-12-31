package com.canis.hejje.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.theme.HejjeTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class SharedPiecesTest {
    @get:Rule val rule = createComposeRule()

    /** Every sheet, not only a trip's: half way, the page alone, the map alone, and back. */
    @Test fun aTapOnTheHandle_goesThroughAllThreeHeights() {
        lateinit var sheet: PullSheet
        rule.setContent {
            HejjeTheme {
                sheet = rememberPullSheet()
                SheetPage(sheet, rememberLazyListState(), {}, MapCentre(), map = { Box(Modifier.fillMaxSize()) }, more = R.string.sheet_more_segment, head = { Text("Head") }) { item { Text("Body") } }
            }
        }
        val seen = mutableListOf(sheet.rest)
        for (words in listOf("Show more of the segment", "Show more of the map", "Show more of the segment")) {
            rule.onNodeWithContentDescription(words).performClick()
            rule.waitForIdle()
            seen += sheet.rest
        }
        assertEquals(listOf(PullSheet.Stop.MIDDLE, PullSheet.Stop.UP, PullSheet.Stop.DOWN, PullSheet.Stop.MIDDLE), seen)
    }

    /** The slider of a place goes in steps of 50 m: each says something else. */
    @Test fun everyRadiusOfAPlace_hasItsOwnFigure() {
        val f = Formatter(false, locale = Locale.UK)
        assertEquals(listOf("50 m", "100 m", "250 m", "300 m"), listOf(50.0, 100.0, 250.0, 300.0).map { metres(it, f) })
    }

    @Test fun largeFigures_areReadInThrees() {
        val f = Formatter(false, locale = Locale.UK)
        assertEquals(listOf("2,100 km", "20.7 km", "1,158 m", "930 m"), listOf(f.distance(2_100_000.0), f.distance(20_700.0), f.height(1_158f), f.height(930f)))
    }

    @Test fun aFigureAndItsUnit_stayTogether() = assertEquals("50\u00A0km/\u2060h", "50 km/h".together())
}
