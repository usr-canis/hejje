package com.canis.hejje.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.obd.HandshakeFailure
import com.canis.hejje.obd.HandshakeStep
import com.canis.hejje.obd.ObdTransport
import com.canis.hejje.replay.ReplayJobs
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.replay.ReplayPip
import com.canis.hejje.ui.theme.HejjeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The adapter check's stepper in each state, and the replay window once done (saved under build/screens). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class CheckStepsTest {
    @get:Rule val rule = createComposeRule()
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    private val running = mapOf(
        HandshakeStep.CONNECT to StepState.Passed(""),
        HandshakeStep.ADAPTER to StepState.Passed("ELM327 v2.2 · 12.6 V"),
        HandshakeStep.PROTOCOL to StepState.Passed("CAN 11-bit, 500 kbit/s"),
        HandshakeStep.ENGINE to StepState.Running("Speed and RPM"),
        HandshakeStep.TEST to StepState.Waiting,
    )
    private val passed = mapOf(
        HandshakeStep.CONNECT to StepState.Passed(""),
        HandshakeStep.ADAPTER to StepState.Passed("ELM327 v2.2 · 12.6 V"),
        HandshakeStep.PROTOCOL to StepState.Passed("CAN 11-bit, 500 kbit/s"),
        HandshakeStep.ENGINE to StepState.Passed("12 readings"),
        HandshakeStep.TEST to StepState.Passed("6.4 readings/s · no errors"),
    )
    private val failed = mapOf(
        HandshakeStep.CONNECT to StepState.Passed(""),
        HandshakeStep.ADAPTER to StepState.Passed("ELM327 v2.2 · 12.6 V"),
        HandshakeStep.PROTOCOL to StepState.Failed(HandshakeFailure.NO_CAR, ""),
        HandshakeStep.ENGINE to StepState.Waiting,
        HandshakeStep.TEST to StepState.Waiting,
    )

    private fun shoot(name: String, steps: Map<HandshakeStep, StepState>, dark: Boolean = false) {
        rule.setContent {
            HejjeTheme(if (dark) 2 else 1) {
                Box(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    HejjeCard(Modifier.fillMaxWidth()) { CheckSteps(steps, ObdTransport.BLE) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(600)
        save(name)
    }

    private fun save(name: String) {
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun running() {
        shoot("obd-steps-running", running)
        rule.onNodeWithText("Speed and RPM").assertExists()
    }

    @Test fun allPassed() = shoot("obd-steps-passed", passed)

    @Test @Config(qualifiers = "+night") fun allPassed_dark() = shoot("obd-steps-passed-dark", passed, dark = true)

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun failed_smallPhone_largeText() = shoot("obd-steps-failed-small", failed)

    @Test fun replayWindow_done_showsADrawnCheck() {
        app.container.replays.show(
            ReplayJobs.Job(1, 7, ReplayJobs.Phase.DONE, progress = 1f, outline = null, title = "Trip", json = "{}", startedAt = 0, videoStartedAt = 0),
        )
        rule.setContent {
            HejjeTheme(2) {
                CompositionLocalProvider(LocalContainer provides app.container) { Box(Modifier.size(200.dp, 160.dp)) { ReplayPip(app.container.replays) } }
            }
        }
        rule.mainClock.advanceTimeBy(1_500)
        save("replay-pip-done")
    }
}
