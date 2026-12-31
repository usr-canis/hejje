package com.canis.hejje.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canis.hejje.AppContainer
import com.canis.hejje.data.FakeGithub
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.LandCover
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapFrame
import com.canis.hejje.ui.map.MapMarker
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.theme.HejjeTheme
import com.canis.hejje.ui.theme.LocalReduceMotion
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * From one day or night of a drive to another, with the map's own engine, the same the phone has: the map goes there and
 * the light comes up in about a second, without a flash, and the second time looks like the first.
 */
class PartLightTest {
    private val north = if (System.getProperty("hejje.tiles") != null) 47.05 else 13.0
    private val east = if (System.getProperty("hejje.tiles") != null) 8.3 else 77.6
    private fun at(h: Int) = LocalDateTime.of(2026, 9, 12, h, 0).toInstant(ZoneOffset.ofHours(if (north > 40) 2 else 5)).toEpochMilli()
    private fun leg(from: Double, to: Double, start: Long, end: Long) = MapRoute(
        DoubleArray(201) { north + (from + (to - from) * it / 200) / 110.54 }, DoubleArray(201) { east + kotlin.math.sin(it / 20.0) * 0.02 },
        FloatArray(201) { 8f + it % 40 / 2f }, time = LongArray(201) { start + (end - start) * it / 200 },
    )

    @Test fun light() = run(false)
    @Test fun dark() = run(true)

    @OptIn(ExperimentalComposeUiApi::class)
    private fun run(dark: Boolean) = onWindowThread {
        // Where nothing can draw a map, the page draws the drive plainly.
        org.junit.Assume.assumeTrue(runCatching { org.maplibre.android.MapLibre.gpu }.isSuccess)
        val dir = Files.createTempDirectory("parts").toFile()
        val desk = desk(dir, FakeGithub())
        val work = CoroutineScope(Job())
        val container = AppContainer(desk, work)
        // In the night to the north, by day back south.
        val routes = listOf(leg(0.0, 24.0, at(1), at(4)), leg(24.0, -14.0, at(9), at(12)))
        val scene = DriveLight.scene(routes.map { r -> List(r.size) { DriveLight.At(r.lat[it], r.lon[it], r.time!![it]) } })!!
        assertEquals(listOf(false, true), scene.parts.map { it.day })
        val b = scene.box
        val land = listOf(LandCover.Picture(64, 64, IntArray(4096) { if (it / 64 % 16 < 8) 0xFF4E8A4A.toInt() else 0xFFB9A86A.toInt() }, b))
        val queue = ConcurrentLinkedQueue<Runnable>()
        val ui = object : CoroutineDispatcher() { override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { queue += block } }
        var part by mutableIntStateOf(0)
        val centre = MapCentre()
        val page = ImageComposeScene(W, H, Density(1f), coroutineContext = ui) {
            HejjeTheme(if (dark) 2 else 1) {
                CompositionLocalProvider(LocalContainer provides container, LocalReduceMotion provides false) {
                    TripMap(routes, Modifier.fillMaxSize(), markers = listOf(MapMarker(routes[0].lat[0], routes[0].lon[0], 0)), scene = scene, ground = land, part = part, frame = MapFrame(false, 0.dp, 0.dp), centre = centre)
                }
            }
        }
        val begun = System.nanoTime()
        fun now() = (System.nanoTime() - begun) / 1_000_000
        fun frame(): Image {
            while (true) (queue.poll() ?: break).run()
            return page.render(System.nanoTime() - begun)
        }
        /** Draws for [ms]; what it looked like every so often. */
        fun watch(ms: Long): List<Pair<Long, IntArray>> {
            val from = now(); val seen = ArrayList<Pair<Long, IntArray>>()
            while (now() - from < ms) { val t = now() - from; seen += t to frame().small(); pause(12) }
            return seen
        }
        fun save(name: String) { File("build/screens").apply { mkdirs() }.resolve("part-$name${if (dark) "-dark" else ""}.png").writeBytes(frame().encodeToData()!!.bytes) }
        try {
            watch(if (north > 40) 9_000 else 4_500)
            val whole = frame().small(); save("0-whole")
            assertTrue("a map is drawn", whole.toSet().size > 3)
            fun go(to: Int, name: String): IntArray {
                part = to; centre.recentre()
                val seen = watch(2_600)
                // A machine that hardly draws says nothing about how long it takes: only what comes out is looked at.
                if (seen.size < 60) { println("$name dark=$dark: only ${seen.size} pictures in 2.6 s"); return watch(5_000).last().second.also { save(name) } }
                val end = seen.last().second
                val there = seen.last { off(it.second, end) > 4.0 }.first
                val bright = seen.map { it.first to it.second.sumOf { c -> (c shr 16 and 255) + (c shr 8 and 255) + (c and 255) } / it.second.size / 3 }
                println("$name dark=$dark: done after $there ms, ${seen.size} pictures; brightness ${bright.filterIndexed { i, _ -> i % (seen.size / 14).coerceAtLeast(1) == 0 }.joinToString(" ") { "${it.first}:${it.second}" }}")
                save(name)
                assertTrue("$name took $there ms", there < 1_900)
                // No flash: from where the map has got to, never clearly brighter or darker than both ends.
                val light = bright.filter { it.first > 540 }
                val ends = listOf(light.first().second, light.last().second)
                assertTrue("$name flashed: $light", light.all { it.second in ends.min() - 12..ends.max() + 12 })
                return end
            }
            val night = go(1, "1-night")
            val day = go(2, "2-day")
            assertTrue("the night is darker than the day", night.average() < day.average() || off(night, day) > 10)
            assertEquals("the same night again", 0.0, off(night, go(1, "3-night-again")), 2.5)
            assertEquals("the whole as before", 0.0, off(whole, go(0, "4-whole-again")), 2.5)
            assertEquals("the same day again", 0.0, off(day, go(2, "5-day-again")), 2.5)
            save("6-end")
        } finally { page.close(); work.cancel(); desk.close(); dir.deleteRecursively() }
    }

    private fun off(a: IntArray, b: IntArray) = a.indices.sumOf { i -> (0..2).sumOf { k -> abs((a[i] shr 8 * k and 255) - (b[i] shr 8 * k and 255)) } } / 3.0 / a.size

    /** The middle of the picture, 24 by 24 places. */
    private fun Image.small(): IntArray {
        val bitmap = Bitmap.makeFromImage(this)
        return IntArray(576) { bitmap.getColor(W / 10 + it % 24 * (W * 8 / 10) / 24, H / 10 + it / 24 * (H * 8 / 10) / 24) }
    }

    private companion object { const val W = 412; const val H = 720 }
}
