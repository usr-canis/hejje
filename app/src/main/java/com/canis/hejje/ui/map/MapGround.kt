package com.canis.hejje.ui.map

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.AppContainer
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.LandCover
import com.canis.hejje.domain.Season
import com.canis.hejje.ui.components.LocalContainer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.ImageSource

/**
 * What lies under the roads of every map: the land as satellites see it now and the shaded hills, in the
 * map's own colours ([Tone]). The part of a trip lies on the land of its own days instead ([DriveSky]).
 */
internal object MapGround {
    /** How the land's colours are taken into a map: more or less colourful, darker, tinted, and laid over [base]. */
    class Tone(private val colourful: Double, private val bright: List<Double>, private val base: Int, private val keep: Double, /** How strong the hills are. */ val hills: Float) {
        fun of(rgb: Int): Int {
            val c = intArrayOf(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255)
            val grey = .3 * c[0] + .59 * c[1] + .11 * c[2]
            var out = 0
            for (i in 0..2) {
                val b = base shr (16 - 8 * i) and 255
                val v = (grey + (c[i] - grey) * colourful).coerceIn(0.0, 255.0) * bright[i]
                out = out shl 8 or (b + (v - b) * keep).roundToInt().coerceIn(0, 255)
            }
            return out
        }
    }

    private val plain = listOf(1.0, 1.0, 1.0)
    val LIGHT = Tone(1.0, plain, 0xF1EEEA, .75, .45f)
    val DARK = Tone(1.5, listOf(.2, .275, .232), 0x181B1E, .85, .5f)
    val LIVE_DAY = Tone(1.1, plain, 0xE6EAD8, .7, .45f)
    val LIVE_NIGHT = Tone(1.6, listOf(.156, .239, .184), 0x0E1A13, .8, .5f)

    fun tone(dark: Boolean) = if (dark) DARK else LIGHT

    /** What holds [points] (lat, lon), its edges moved out to whole [step]s, so that it seldom changes; null without any. */
    fun box(points: Sequence<Pair<Double, Double>>, step: Double = .1): DriveLight.Box? {
        var s = 90.0; var w = 180.0; var n = -90.0; var e = -180.0
        for ((la, lo) in points) { s = min(s, la); n = max(n, la); w = min(w, lo); e = max(e, lo) }
        if (s > n) return null
        return DriveLight.Box(floor(s / step) * step, floor(w / step) * step, ceil(n / step) * step, ceil(e / step) * step)
    }

    /** As far around [b] as a map can be moved. */
    private fun around(b: DriveLight.Box): DriveLight.Box {
        val h = max(b.north - b.south, .35)
        val w = max(b.east - b.west, .35)
        return DriveLight.Box((b.south - h).coerceAtLeast(-84.0), (b.west - w).coerceAtLeast(-180.0), (b.north + h).coerceAtMost(84.0), (b.east + w).coerceAtMost(180.0))
    }

    private val made = object : LinkedHashMap<String, List<LandCover.Picture>>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<LandCover.Picture>>) = size > 4
    }

    /** The land around [box] as it is now; null when it cannot be had, or is not wanted. */
    suspend fun pictures(container: AppContainer, box: DriveLight.Box, now: Long = System.currentTimeMillis()): List<LandCover.Picture>? {
        if (!container.settings.data.value.mapLand) return null
        val key = "%.2f %.2f %.2f %.2f %d".format(java.util.Locale.ROOT, box.south, box.west, box.north, box.east, now / 86_400_000)
        synchronized(made) { made[key] }?.let { return it }
        return container.landTiles.around(box, around(box), now)?.also { synchronized(made) { made[key] = it } }
    }

    /** [pictures] in the colours of [tone]. The widest fades out at its edges, into the ground around it. */
    fun bitmaps(pictures: List<LandCover.Picture>, tone: Tone): List<Bitmap> = pictures.mapIndexed { k, p ->
        val out = IntArray(p.argb.size) { i ->
            var a = p.argb[i] ushr 24
            if (k == 0) {
                val x = i % p.width
                val y = i / p.width
                a = (a * min(min(x, p.width - 1 - x) / (p.width * FADE), min(y, p.height - 1 - y) / (p.height * FADE)).coerceIn(0.0, 1.0)).roundToInt()
            }
            a shl 24 or tone.of(p.argb[i] and 0xFFFFFF)
        }
        createBitmap(p.width, p.height).apply { setPixels(out, 0, p.width, 0, 0, p.width, p.height) }
    }

    fun source(id: String, b: DriveLight.Box, bitmap: Bitmap) =
        ImageSource(id, LatLngQuad(LatLng(b.north, b.west), LatLng(b.north, b.east), LatLng(b.south, b.east), LatLng(b.south, b.west)), bitmap)

    /** The land as it is now, in the map's own colours, and over it that of a drive's own days, for a part of the drive. */
    const val NOW = "ground"
    const val OWN = "own-ground"

    /** Lays [bitmaps] on the ground, in place of those before; unseen where another land is shown ([seen]). */
    fun put(style: Style, pictures: List<LandCover.Picture>, bitmaps: List<Bitmap>, ms: Long, own: Boolean = false, seen: Boolean = true) {
        val name = if (own) OWN else NOW
        for (i in 0..2) if (style.getSource("$name-$i") != null) { style.removeLayer("$name-$i"); style.removeSource("$name-$i") }
        var below = (0..2).map { "$NOW-$it" }.lastOrNull { style.getLayer(it) != null } ?: "background"
        pictures.forEachIndexed { i, p ->
            val id = "$name-$i"
            style.addSource(source(id, p.box, bitmaps[i]))
            style.addLayerAbove(RasterLayer(id, id).withProperties(PropertyFactory.rasterFadeDuration(0f), PropertyFactory.rasterOpacity(0f)), below)
            if (seen) style.getLayerAs<RasterLayer>(id)?.apply {
                rasterOpacityTransition = TransitionOptions(ms, 0)
                setProperties(PropertyFactory.rasterOpacity(1f))
            }
            below = id
        }
    }

    /** How strong the hills are on a part of a drive. */
    const val HILLS = .45f

    fun hills(style: Style, strong: Float = HILLS) {
        style.getLayerAs<HillshadeLayer>(MapStyle.HILLS)?.apply {
            hillshadeExaggerationTransition = TransitionOptions(600, 0)
            setProperties(PropertyFactory.visibility(Property.VISIBLE), PropertyFactory.hillshadeExaggeration(strong))
        }
    }

    /** The bare ground, for where no picture lies. */
    fun ground(style: Style, tone: Tone, lat: Double, now: Long) {
        style.getLayer("background")?.setProperties(PropertyFactory.backgroundColor(0xFF000000.toInt() or tone.of(Season.of(lat, now).ground)))
    }

    private const val FADE = .1
}

/**
 * Brings the land and the hills onto [style], last, so that they never hold up what the map is for. [box] is what the map
 * shows; [given] is land that is known already. Without internet the usual season's colour stays, and it is tried again.
 * [seen] says whether the map shows it: a part of a drive lies on the land of its own days.
 */
@Composable
internal fun MapLand(style: Style?, box: DriveLight.Box?, tone: MapGround.Tone, still: Boolean, given: List<LandCover.Picture>? = null, seen: () -> Boolean = { true }) {
    val container = LocalContainer.current
    val settings by container.settings.data.collectAsStateWithLifecycle()
    val shown by rememberUpdatedState(seen)
    val at = remember(box?.south, box?.west, box?.north, box?.east) { box }
    LaunchedEffect(style, at, tone, given, settings.mapLand) {
        val s = style ?: return@LaunchedEffect
        val b = at ?: return@LaunchedEffect
        if (shown()) runCatching { MapGround.ground(s, tone, (b.south + b.north) / 2, System.currentTimeMillis()) }
        delay(500)
        runCatching { MapGround.hills(s, if (shown()) tone.hills else MapGround.HILLS) }
        // What a trip keeps comes a moment after its map: it is waited for before anything is asked for.
        if (given == null) delay(700)
        for (again in 0..3) {
            val pictures = given ?: MapGround.pictures(container, b)
            if (pictures != null) {
                val bitmaps = withContext(Dispatchers.Default) { MapGround.bitmaps(pictures, tone) }
                runCatching { MapGround.put(s, pictures, bitmaps, if (still) 0L else 600L, seen = shown()) }
                return@LaunchedEffect
            }
            if (!settings.mapLand) return@LaunchedEffect
            delay(60_000)
        }
    }
}
