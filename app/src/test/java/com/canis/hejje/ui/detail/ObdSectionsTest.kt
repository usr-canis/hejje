package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.canis.hejje.domain.Formatter
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.theme.HejjeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The trip page's engine section charts fuel used per hour (not RPM). */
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

    @Test fun fuelUseOverTime_replacesTheRpmChart() {
        // Peak 3.9 L/h: the chart's top line is 4 L/h.
        show(stats(.8f, FloatArray(40) { 1.5f + it % 7 * .4f }))
        rule.onNodeWithText("Fuel use over time · est.").assertExists()
        rule.onNodeWithText("4 L/h").assertExists()
        rule.onNodeWithText("RPM over time").assertDoesNotExist()
        // The average and top RPM stay as a figure.
        rule.onNodeWithText("1,407 / 3,127").assertExists()
    }

    @Test fun noFuelFigures_noFuelChart() {
        show(stats(null, FloatArray(40) { Float.NaN }))
        rule.onNodeWithText("Fuel use over time · est.").assertDoesNotExist()
    }
}
