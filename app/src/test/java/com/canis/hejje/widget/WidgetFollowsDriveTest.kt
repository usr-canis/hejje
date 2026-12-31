package com.canis.hejje.widget

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.runComposition
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.R
import com.canis.hejje.recording.LiveState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Drive widget says Start or Stop with the drive, while Android keeps the same widget at work. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetFollowsDriveTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    private fun words(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { words(v.getChildAt(it)) }
        else -> emptyList()
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class, androidx.glance.ExperimentalGlanceApi::class)
    @Test fun theButton_changesWithTheDrive_withoutTheWidgetBeingMadeAnew() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val start = app.getString(R.string.start_drive)
        val stop = app.getString(R.string.stop_drive)
        val controller = app.container.controller
        runBlocking {
            val seen = java.util.Collections.synchronizedList(mutableListOf<String>())
            val drawn = async(Dispatchers.Default) {
                DriveWidget().runComposition(app).collect { views -> seen += words(views.apply(app, FrameLayout(app))) }
            }
            suspend fun waitFor(text: String) = withTimeout(20_000) { while (seen.lastOrNull() != text) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); kotlinx.coroutines.delay(20) } }
            try {
                waitFor(start)
                controller.manualStart()
                waitFor(stop)
                controller.manualStop()
                waitFor(start)
            } finally { drawn.cancel() }
        }
    }

    @Test fun theDrive_isShownAtOnce_whenItStartsPausesOrStops_andElseEveryHalfMinute() {
        val a = LiveState(startedAt = 1_000, manual = true)
        val states = listOf(null, null, a, a.copy(hasFix = true, lastFixAt = 2_000), a.copy(hasFix = true, lastFixAt = 3_000), a.copy(hasFix = true, lastFixAt = 32_500), a.copy(hasFix = true, lastFixAt = 33_000, pausedAt = 33_000), null)
        val shown = runBlocking { HejjeWidget.shown(flowOf(*states.toTypedArray())).toList() }
        assertEquals(listOf(null, a, states[3], states[5], states[6], null), shown)
    }
}
