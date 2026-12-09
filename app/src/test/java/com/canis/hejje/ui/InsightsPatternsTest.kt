package com.canis.hejje.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.MainActivity
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.DriveSim
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The Insights patterns (regular routes, traffic, when you drive, last 6 months) with a few weeks of commuting. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class InsightsPatternsTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule(order = 0)
    val seed = object : ExternalResource() {
        override fun before() {
            WorkManagerTestInitHelper.initializeTestWorkManager(app)
            runBlocking { seed() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val zone = ZoneId.systemDefault()
    private fun at(day: LocalDate, time: String) = day.atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

    /** Home to the office: the same roads each time; [waitSec] standing still in traffic on the way. */
    private fun commute(start: Long, waitSec: Int, back: Boolean): List<com.canis.hejje.domain.Segment> {
        val sim = if (!back) DriveSim(t = start).apply { heading = 40.0 } else DriveSim(t = start, lat = officeLat, lon = officeLon).apply { heading = 220.0 }
        sim.drive(240, 13f).idle(waitSec / 2).drive(300, 16f, turnPerSec = .1).idle(waitSec - waitSec / 2).drive(180, 11f).drive(15, 0f, accel = 1.5f)
        return listOf(sim.segment())
    }

    private var officeLat = 0.0
    private var officeLon = 0.0

    private suspend fun seed() {
        val c = app.container
        // Where the commute ends: the office.
        val probe = DriveSim().apply { heading = 40.0 }
        probe.drive(240, 13f).drive(300, 16f, turnPerSec = .1).drive(180, 11f).drive(15, 0f, accel = 1.5f)
        officeLat = probe.lat; officeLon = probe.lon
        c.db.zones().upsert(ZoneEntity(0, "Home", 12.9716, 77.5946, 250.0, icon = "home", hide = false))
        c.db.zones().upsert(ZoneEntity(0, "Office", officeLat, officeLon, 250.0, icon = "work", hide = false))
        val today = LocalDate.now(zone)
        var n = 0
        for (k in 1..30) {
            val day = today.minusDays(k.toLong())
            if (day.dayOfWeek.value >= 6) {
                if (day.dayOfWeek.value == 7) {
                    val sim = DriveSim(t = at(day, "10:15")).apply { heading = 300.0 }
                    sim.drive(1500, 22f, turnPerSec = .05).drive(20, 0f, accel = 1.5f)
                    c.trips.insertTrip("w$k", listOf(sim.segment()), "", null, "Nandi Hills", emptyList())
                }
                continue
            }
            val early = k % 2 == 0
            c.trips.insertTrip("m$k", commute(at(day, if (early) "07:45" else "09:05"), if (early) 60 else 960, false), "", null, null, emptyList())
            if (k % 3 != 0) c.trips.insertTrip("e$k", commute(at(day, "18:20"), 600, true), "", null, null, emptyList())
            n++
        }
        // Earlier months, for the trend.
        for (m in 1..5) for (j in 0 until 6 - m / 2) {
            val day = today.minusMonths(m.toLong()).withDayOfMonth(3 + j * 4)
            c.trips.insertTrip("p$m-$j", commute(at(day, "08:10"), 300 + m * 60, false), "", null, null, emptyList())
        }
        c.settings.update { it.copy(onboardingDone = true, placeLookup = false) }
    }

    private fun await(text: String) {
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitUntil(20_000) { rule.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_500)
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun scrollTo(text: String) = rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))

    @Test fun patterns_showRoutesTrafficHabitsAndMonths() {
        await("This week")
        rule.onNodeWithText("Insights").performClick()
        await("Driving calendar")
        scrollTo("Your regular routes"); shot("insights-patterns-1")
        rule.onNodeWithText("Home  →  Office").assertExists()
        scrollTo("When you drive"); shot("insights-patterns-2")
        scrollTo("Highlights"); shot("insights-patterns-3")
    }
}
