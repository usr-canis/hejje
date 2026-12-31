package com.canis.hejje.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.canis.hejje.data.FakeGithub
import com.canis.hejje.ui.theme.HejjeTheme
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As in a real window, pages are drawn on the window's thread: Compose tidies up there on its own, and drawing on
 * another thread meanwhile now and then ends in "LayoutNode not found in RectList".
 */
internal fun onWindowThread(work: () -> Unit) = try { javax.swing.SwingUtilities.invokeAndWait(work) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }

/** Made-up drives for real map pictures lie by the lakes of central Switzerland: water, woods, hills and towns. */
private val LAKES = 47.05 to 8.3

/** Waits on the window's thread, and lets what the map sends there happen meanwhile. */
internal fun pause(ms: Int) {
    val loop = java.awt.Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
    javax.swing.Timer(ms) { loop.exit() }.apply { isRepeats = false; start() }
    loop.enter()
}

@OptIn(ExperimentalComposeUiApi::class)
private fun shot(name: String, d: Desk, page: Page, dark: Boolean = false, width: Int = 1280, height: Int = 900, trip: String? = null, tiles: Boolean = false, frames: Int = if (tiles) 260 else 40, over: List<Over> = emptyList()) {
        d.set { it.copy(theme = if (dark) 2 else 1, tiles = tiles) }
        val job = Job()
        // One thread for the page, as in a real window: what was read elsewhere comes back to it here.
        val queue = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        val ui = object : kotlinx.coroutines.CoroutineDispatcher() { override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { queue += block } }
        fun turn() { while (true) (queue.poll() ?: break).run() }
        val scene = ImageComposeScene(width, height, Density(1f), coroutineContext = ui) { HejjeTheme(d.prefs.value.theme) { App(d, CoroutineScope(job + ui), Keys(), page, trip, over) } }
        try {
            // Pages read off the main thread: a few frames later all is there.
            var t = 0L
            repeat(frames) { turn(); scene.render(t); t += 50_000_000; pause(25) }
            turn()
            val png = scene.render(t).encodeToData()!!.bytes
            File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(png)
            assertTrue(png.size > 5_000)
        } finally { scene.close(); job.cancel() }
    }

/** Real maps under made-up drives: another class, so that both run at once. */
class MapPicturesTest {
    /** Only when asked for (`-Dhejje.tiles=1`), as it needs the network. */
    @Test fun mapPictures() = onWindowThread {
        org.junit.Assume.assumeTrue(System.getProperty("hejje.tiles") != null)
        val dir = Files.createTempDirectory("shots").toFile()
        try {
            val d = desk(File(dir, "desk"), demoHub(dir, 9, LAKES.first, LAKES.second))
            runBlocking { assertTrue(d.connect("me/backup", "")); assertTrue(d.state.value.error, d.sync()) }
            for (dark in listOf(false, true)) shot("tiles" + if (dark) "-dark" else "", d, Page.TRIPS, dark, width = 1600, tiles = true)
            val trips = d.library.trips(Filter(twins = false), 100)
            val a = trips.first(); val n = numberOf(a.id)
            val mid = a.trip.startTime + (a.trip.endTime - a.trip.startTime) / 3 to a.trip.startTime + (a.trip.endTime - a.trip.startTime) * 2 / 3
            for ((name, o) in listOf(
                "similar" to Over.Route(n, true), "route" to Over.Route(n), "sighting" to Over.Sighting(n, 0), "part" to Over.Stretch(trip = n, part = true), "section" to Over.Section(n, mid.first, mid.second),
                "segment-new" to Over.Stretch(), "roads" to Over.Roads(com.canis.hejje.domain.PeriodKind.ALL, 0, "mine"),
            )) shot("tiles-$name", d, Page.INSIGHTS, width = 1440, tiles = true, frames = 140, over = listOf(o))
            shot("tiles-spot", d, Page.ASK, width = 1440, tiles = true, frames = 140, over = listOf(Over.Spot))
            d.close()
        } finally { dir.deleteRecursively() }
    }
}

/** Pictures of every page in `build/screens`, to be looked at after a change. */
class ScreenshotTest {
    @Test fun everyPage() = onWindowThread {
        val dir = Files.createTempDirectory("shots").toFile()
        try {
            val hub = demoHub(dir, 150)
            val d = desk(File(dir, "desk"), hub)
            runBlocking { assertTrue(d.connect("me/backup", "")); assertTrue(d.state.value.error, d.sync()) }
            d.library.setNote(d.library.trips(Filter()).first().id, "Stopped for coffee")
            d.changed()
            for (dark in listOf(false, true)) for (p in Page.entries) shot(p.name.lowercase() + if (dark) "-dark" else "", d, p, dark)
            shot("trip-tall", d, Page.TRIPS, height = 2000)
            val driven = d.library.trips(Filter(), 1000).first { it.fuel != null && it.hard > 0 }.id
            for (dark in listOf(false, true)) shot("trip-car" + if (dark) "-dark" else "", d, Page.TRIPS, dark, width = 1600, height = 2000, trip = driven)
            shot("trip-twin", d, Page.TRIPS, height = 1000, trip = d.library.trips(Filter(), 1000).first { it.twin != null }.id)
            d.close()
        } finally { dir.deleteRecursively() }
    }
}

/** The rest of them. */
class MorePicturesTest {
    @Test fun sizesAndTroubles() = onWindowThread {
        val dir = Files.createTempDirectory("shots").toFile()
        try {
            val hub = demoHub(dir, 150)
            val d = desk(File(dir, "desk"), hub)
            runBlocking { assertTrue(d.connect("me/backup", "")); assertTrue(d.state.value.error, d.sync()) }
            val twin = d.library.trips(Filter(), 1000).first { it.twin != null }.id
            shot("insights-large", d, Page.INSIGHTS, width = 1920, height = 1080)
            shot("trip-large", d, Page.TRIPS, width = 1920, height = 1080)
            shot("pinned", d, Page.ASK, over = listOf(Over.Pinned))
            shot("small", d, Page.TRIPS, width = 900, height = 600)
            for (p in listOf(Page.TRIPS, Page.INSIGHTS)) shot("narrow-" + p.name.lowercase(), d, p, width = 412, height = 900)
            shot("narrow-trip", d, Page.TRIPS, width = 412, height = 900, trip = twin)
            val e = desk(File(dir, "empty"), FakeGithub())
            shot("empty", e, Page.TRIPS); shot("empty-insights", e, Page.INSIGHTS); shot("empty-backup", e, Page.BACKUP)
            hub.dropAfter = 0
            runBlocking { d.sync() }; shot("offline", d, Page.BACKUP)
            d.close(); e.close()
        } finally { dir.deleteRecursively() }
    }
}
