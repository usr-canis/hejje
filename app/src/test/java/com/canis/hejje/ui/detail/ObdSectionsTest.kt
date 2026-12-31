package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.canis.hejje.domain.Formatter
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.theme.HejjeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The trip page's engine section: figures and time by RPM band (no fuel graph). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ObdSectionsTest {
    @get:Rule val rule = createComposeRule()

    private fun stats(fuel: Float?, series: FloatArray) = ObdStats(
        fuel = fuel, fuelUnit = "L", economy = 10.5f, idleMs = 480_000, idleFuel = .1f, rpmAvg = 1407f, rpmMax = 3127f,
        warmUpMs = 300_000, coolantMax = 89f, voltStart = 14.3f, voltEnd = 14.2f, share = .9f, mil = false, codes = emptyList(),
        rpmSeries = FloatArray(series.size) { 1500f }, stepMs = 5_000, fuelSeries = series,
    )

    private fun show(s: ObdStats) = rule.setContent { HejjeTheme { Column(Modifier.verticalScroll(rememberScrollState())) { ObdSections(s, Formatter()) } } }

    @Test fun noFuelGraph_averageAndTopRpmStay() {
        show(stats(.8f, FloatArray(40) { 1.5f + it % 7 * .4f }))
        rule.onNodeWithText("Fuel use over time · est.").assertDoesNotExist()
        rule.onNodeWithText("1,407 / 3,127").assertExists()
    }

    @Test fun timeByRpm_showsEachBand() {
        show(stats(.8f, FloatArray(40) { 2f }).copy(rpmBandsMs = longArrayOf(60_000, 600_000, 240_000, 30_000, 0)))
        rule.onNodeWithText("Time by RPM").assertExists()
        rule.onNodeWithText("1,400–2,800 rpm").assertExists()
        rule.onNodeWithText("10 min").assertExists()
    }

    @Test fun noRpmReadings_noRpmBands() {
        show(stats(null, FloatArray(40) { Float.NaN }))
        rule.onNodeWithText("Time by RPM").assertDoesNotExist()
    }

    @Test fun readForAPartOnly_isSaid_andHealthNobodyReadIsNotOff() {
        rule.setContent { HejjeTheme { Column(Modifier.verticalScroll(rememberScrollState())) { ObdSections(stats(.8f, FloatArray(40) { 2f }).copy(share = .4f), Formatter(), healthRead = false) } } }
        rule.onNodeWithText("The adapter was read for 40% of this drive.", substring = true).assertExists()
        rule.onNodeWithText("Speed source", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Off").assertDoesNotExist()
        rule.onAllNodesWithText("Not read").fetchSemanticsNodes().let { org.junit.Assert.assertEquals(2, it.size) }
        rule.onNodeWithText("Fuel while idling · est.", substring = true).assertExists()
    }

    @Test fun healthNobodyKnowsAbout_isNotShown() {
        show(stats(.8f, FloatArray(40) { 2f }))
        rule.onNodeWithText("Check engine", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Off").assertDoesNotExist()
    }

    @Test fun timeWithoutGps_andUnseenBraking_areSaid() {
        val sim = com.canis.hejje.domain.DriveSim().drive(600, 14f)
        val s = com.canis.hejje.domain.TripProcessor.process(sim.points, sim.points.first().t, sim.t + 25 * 60_000L)!!
        val t = com.canis.hejje.domain.StatsCalculator.compute(listOf(s))
        val c = com.canis.hejje.domain.Coverage.of(listOf(s), emptyList())
        rule.setContent { HejjeTheme { Column(Modifier.verticalScroll(rememberScrollState())) { TimeSection(t, Formatter(), c); StyleSection(t, Formatter(), emptyList(), seen = false, score = c.fluidity) } } }
        java.io.File("build/screens").mkdirs()
        java.io.File("build/screens/detail-no-gps.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("GPS was missing for 25 min. Distance and times there are not known.").assertExists()
        rule.onNodeWithContentDescription("Moving 9 min, No GPS 25 min").assertExists()
        rule.onNodeWithText("Not measured: the GPS", substring = true).assertExists()
        // The score is still an answer, but only about.
        rule.onNodeWithText("≈ ", substring = true).assertExists()
        rule.onNodeWithText("No hard acceleration", substring = true).assertDoesNotExist()
    }

    @Test fun aDriveWithNothingToGoBy_hasNoFluidity() {
        val sim = com.canis.hejje.domain.DriveSim().drive(600, 14f)
        val t = com.canis.hejje.domain.StatsCalculator.compute(listOf(com.canis.hejje.domain.TripProcessor.process(sim.points, sim.points.first().t, sim.t)!!))
        rule.setContent { HejjeTheme { Column(Modifier.verticalScroll(rememberScrollState())) { StyleSection(t, Formatter(), emptyList(), seen = false, score = com.canis.hejje.domain.Coverage.Score.NOT) } } }
        rule.onNodeWithText("Not measured").assertExists()
        rule.onNodeWithText("/ 100", substring = true).assertDoesNotExist()
    }
}
