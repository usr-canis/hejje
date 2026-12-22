package com.canis.hejje.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.LandCover
import com.canis.hejje.domain.Season
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * Land cover and greenness tiles from NASA's GIBS (free, no key), kept on the phone. Only tile numbers
 * (areas some 150 km across, or larger) and the 16 days are requested: no position or route leaves the phone.
 */
class LandTiles(private val http: OkHttpClient, private val dir: File, private val base: String = GIBS, private val maxBytes: Long = 60L * 1024 * 1024) {
    /**
     * The land around a drive: a wide picture over all of [light], and a sharper one over the drive itself
     * when that shows more. Null when the kind of land cannot be had; the map then keeps the usual season.
     */
    suspend fun around(drive: DriveLight.Box, light: DriveLight.Box, time: Long): List<LandCover.Picture>? = withContext(Dispatchers.IO) {
        val usual = Season.green((drive.south + drive.north) / 2, time)
        runCatching {
            val wide = LandCover.area(light, WIDE)
            val near = LandCover.area(drive, NEAR).takeIf { it.z > wide.z }
            val out = listOfNotNull(draw(light, wide, time, usual, false), near?.let { draw(drive, it, time, usual, true) })
            trim()
            out
        }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else null }
    }

    /**
     * What grows at each place of a drive in the year of [time], by lat and lon: null for places of which
     * nothing is known, and for those within a dot (600 m) of a town. Null when it cannot be had.
     */
    suspend fun kinds(places: List<Pair<Double, Double>>, time: Long): ((Double, Double) -> LandCover.Kind?)? = withContext(Dispatchers.IO) {
        val z = LandCover.MAX_ZOOM
        val n = LandCover.TILE
        val day = LocalDate.of(LandCover.year(time), 1, 1)
        fun dot(lat: Double, lon: Double) = LandCover.dot(lat, lon, z)
        runCatching {
            val tiles = places.map { (lat, lon) -> dot(lat, lon).let { (x, y) -> x / n to y / n } }.toSet().associateWith { (x, y) ->
                tile(TYPES, day, 8, z, x, y)?.let { BitmapFactory.decodeByteArray(it, 0, it.size, exact) }?.let { b -> IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n); b.recycle() } }
            }
            val at = { x: Int, y: Int -> tiles[x / n to y / n]?.let { LandCover.kind(it[y % n * n + x % n]) } }
            return@runCatching { lat: Double, lon: Double ->
                val (x, y) = dot(lat, lon)
                val town = (-1..1).any { dx -> (-1..1).any { dy -> at(x + dx, y + dy) == LandCover.Kind.TOWN } }
                if (town) null else at(x, y)
            }
        }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else null }
    }

    private suspend fun draw(box: DriveLight.Box, a: LandCover.Area, time: Long, usual: Double, soft: Boolean): LandCover.Picture {
        val types = pixels(TYPES, LocalDate.of(LandCover.year(time), 1, 1), 8, a) ?: throw IOException("No land cover")
        // The drive's own 16 days, or the newest ones already published before them.
        val green = LandCover.periods(time).firstNotNullOfOrNull { day ->
            try { pixels(GREEN, day, 9, a) } catch (_: IOException) { null }
        }
        return LandCover.picture(box, a, types, green, usual, soft)
    }

    /** All pixels of the tiles of [a] as one picture, or null when that day is not published. */
    private suspend fun pixels(layer: String, day: LocalDate, set: Int, a: LandCover.Area): IntArray? = coroutineScope {
        // One first: a day that does not exist is asked for once, not for every tile.
        val first = tile(layer, day, set, a.z, a.x0, a.y0) ?: return@coroutineScope null
        val few = Semaphore(4)
        val rest = (1 until a.count).map { i -> async { few.withPermit { tile(layer, day, set, a.z, a.x0 + i % a.across, a.y0 + i / a.across) } } }.awaitAll()
        val n = LandCover.TILE
        val out = IntArray(a.count * n * n)
        (listOf(first) + rest).forEachIndexed { i, bytes ->
            val b = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size, exact) } ?: return@forEachIndexed
            if (b.width == n && b.height == n) b.getPixels(out, i / a.across * n * a.across * n + i % a.across * n, a.across * n, 0, 0, n, n)
            b.recycle()
        }
        out
    }

    private fun tile(layer: String, day: LocalDate, set: Int, z: Int, x: Int, y: Int): ByteArray? {
        val f = File(dir, "$layer-$day-$z-$x-$y.png")
        if (f.exists()) { f.setLastModified(System.currentTimeMillis()); return f.readBytes() }
        val url = "$base/$layer/default/$day/GoogleMapsCompatible_Level$set/$z/$y/$x.png"
        val bytes = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.code == 404 || r.code == 400) return null
            if (!r.isSuccessful) throw IOException("$layer: HTTP ${r.code}")
            r.body?.bytes() ?: return null
        }
        dir.mkdirs()
        val tmp = File.createTempFile("land", ".tmp", dir)
        tmp.writeBytes(bytes)
        tmp.renameTo(f)
        return bytes
    }

    private fun trim() {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) { if (total <= maxBytes) return; total -= f.length(); f.delete() }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    private val exact = BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888; inPremultiplied = true }

    private companion object {
        const val GIBS = "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best"
        const val TYPES = "MODIS_Combined_L3_IGBP_Land_Cover_Type_Annual"
        const val GREEN = "MODIS_Terra_L3_NDVI_16Day"
        const val WIDE = 9
        const val NEAR = 12
    }
}
