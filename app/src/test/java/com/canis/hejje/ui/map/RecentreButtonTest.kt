package com.canis.hejje.ui.map

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.theme.HejjeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class RecentreButtonTest {
    @get:Rule val rule = createComposeRule()

    @Test fun shownOnlyOnceTheMapWasMoved_aboveTheFullScreenButton() {
        val centre = MapCentre()
        val route = MapRoute(doubleArrayOf(12.93, 12.7, 12.1, 11.95, 12.4, 12.93), doubleArrayOf(77.62, 77.9, 78.1, 77.6, 77.1, 77.62), FloatArray(6))
        rule.setContent {
            HejjeTheme {
                SheetPage(
                    rememberPullSheet(), rememberLazyListState(), {}, centre,
                    map = { RouteSketch(listOf(route), listOf(MapMarker(12.93, 77.62, 0)), it, Modifier.fillMaxSize()) }, head = { Text("Home HSR") },
                ) { }
            }
        }
        rule.onNodeWithContentDescription("Recentre map").assertDoesNotExist()
        rule.runOnIdle { centre.moved = true }
        rule.waitForIdle()
        File("build/screens").mkdirs()
        File("build/screens/recentre.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val button = rule.onNodeWithContentDescription("Recentre map").fetchSemanticsNode().boundsInRoot
        val full = rule.onNodeWithContentDescription("Full screen map").fetchSemanticsNode().boundsInRoot
        assertEquals(full.center.x, button.center.x, 1f)
        assertEquals(true, button.bottom <= full.top)
        rule.onNodeWithContentDescription("Recentre map").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Recentre map").assertDoesNotExist()
        assertEquals(1, centre.asked)
    }
}
