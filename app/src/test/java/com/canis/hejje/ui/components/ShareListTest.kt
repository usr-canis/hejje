package com.canis.hejje.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import com.canis.hejje.domain.Parts
import com.canis.hejje.ui.theme.DarkPalette
import com.canis.hejje.ui.theme.HejjeTheme
import com.canis.hejje.ui.theme.LightPalette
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
class ShareListTest {
    @get:Rule val rule = createComposeRule()

    private fun parts(vararg n: Int) = n.mapIndexed { i, v -> SharePart("p$i", if (i == 0) "Home" else "Place $i", v.toDouble(), "$v trips") }

    @Test fun partsStandAlone_untilTheyAreSlivers() {
        fun alone(vararg v: Int) = Parts.alone(v.map { it.toDouble() })
        assertEquals("nothing", 0, alone())
        assertEquals(1, alone(5))
        assertEquals("four of four", 4, alone(49, 16, 11, 6))
        assertEquals("one sliver has its own name", 5, alone(49, 16, 11, 6, 1))
        assertEquals("two are others", 4, alone(49, 16, 11, 6, 1, 1))
        assertEquals("sixty even ones are all told", 60, alone(*IntArray(60) { 1 }))
    }

    @Test fun everyColourIsItsOwn_howeverMany() {
        for (p in listOf(LightPalette, DarkPalette)) for (n in listOf(1, 4, 12, 40)) assertEquals(n, p.kinds(n).distinct().size)
    }

    private fun shown(list: List<SharePart>) = rule.setContent {
        HejjeTheme {
            Surface {
                var open by remember { mutableStateOf<String?>(null) }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                    ShareList("place", list, { l -> "${l.sumOf { it.size }.toInt()} trips" }, open, { open = if (open == it) null else it }) { Text("The trips to ${it.name}") }
                }
            }
        }
    }

    private fun shot(name: String) { File("build/screens").mkdirs(); File("build/screens/$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }

    private fun many(look: String) {
        shown(parts(49, 24, 16, 11, 9, 8, 7, 6, 6, 5, 1, 1, 1, 1) + SharePart("", "Not named", 4.0, "4 trips", blank = true))
        shot("shares$look")
        rule.onNodeWithText("4 others").assertExists()
        rule.onNodeWithText("Place 12").assertDoesNotExist()
        rule.onNodeWithText("Place 2").performClick()
        rule.onNodeWithText("The trips to Place 2").assertExists()
        rule.onNodeWithText("4 others").performScrollTo().performClick()
        rule.onNodeWithText("Place 12").performScrollTo().performClick()
        rule.onNodeWithText("The trips to Place 12").assertExists()
        rule.onNodeWithText("The trips to Place 2").assertDoesNotExist()
        shot("shares-open$look")
    }

    @Test fun manyParts() = many("")
    @Test @Config(qualifiers = "+night") fun manyParts_dark() = many("-dark")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun manyParts_onASmallPhone() = many("-small")

    @Test fun onePart_isTheWholeBar() {
        shown(parts(3))
        rule.onNodeWithText("100%").assertExists()
    }
}
