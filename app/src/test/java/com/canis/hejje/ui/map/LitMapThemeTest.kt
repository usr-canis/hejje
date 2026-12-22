package com.canis.hejje.ui.map

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.theme.DarkPalette
import com.canis.hejje.ui.theme.LightPalette
import com.canis.hejje.ui.theme.LocalPalette
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A drive by day on a phone in dark mode: the map once took the light theme's colours there and was never dimmed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LitMapThemeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun aLitMap_followsThePhonesTheme() {
        val noon = 1_797_000_000_000L
        val at = List(50) { DriveLight.At(13.0 + it * 0.002, 77.6, noon + it * 20_000L) }
        val routes = listOf(MapRoute(DoubleArray(50) { at[it].lat }, DoubleArray(50) { at[it].lon }, FloatArray(50) { 15f }, time = LongArray(50) { at[it].time }))
        val seen = ArrayList<Boolean>()
        rule.setContent {
            for (p in listOf(DarkPalette, LightPalette)) CompositionLocalProvider(LocalPalette provides p, LocalContainer provides (rule.activity.application as HejjeApp).container) {
                TripMap(routes, light = DriveLight.scene(listOf(at)), onLook = { seen += it.topDark })
            }
        }
        rule.waitForIdle()
        assertEquals(setOf(true, false), seen.toSet())
    }
}
