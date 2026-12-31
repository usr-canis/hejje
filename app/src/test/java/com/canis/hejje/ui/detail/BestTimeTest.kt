package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.canis.hejje.domain.DriveTime
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.theme.HejjeTheme
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class BestTimeTest {
    @get:Rule val rule = createComposeRule()

    private fun at(hour: Int, minutes: Int, n: Int) = List(n) {
        DriveTime(hour * 100L + it, LocalDateTime.of(2026, 12, 1 + it, hour, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), minutes * 60_000L, 0, 10f)
    }

    private fun show(drives: List<DriveTime>) = rule.setContent { HejjeTheme { Surface { Column(Modifier.padding(20.dp)) { BestTime(drives, Formatter()) } } } }

    @Test fun oneHourAlone_saysWhatIsMissing() {
        show(at(9, 46, 8) + at(11, 30, 2))
        rule.onNodeWithText("Not known yet").assertExists()
        rule.onNodeWithText("8 drives set off around 09:00: usually 46 min. With 3 drives around another hour, the two can be compared.").assertExists()
        File("build/screens").mkdirs()
        File("build/screens/best-time.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun noHourWithEnough() { show(at(9, 46, 2) + at(11, 30, 1)); rule.onNodeWithText("It takes 3 drives around each of two different hours to compare them.").assertExists() }

    @Test fun twoHoursAlike() { show(at(9, 46, 4) + at(11, 46, 3)); rule.onNodeWithText("Hardly any difference").assertExists(); rule.onNodeWithText("Around 09:00 usually 46 min · Around 11:00 usually 46 min").assertExists() }

    @Test fun twoHoursApart() { show(at(9, 46, 4) + at(11, 30, 3)); rule.onNodeWithText("Around 11:00").assertExists() }
}
