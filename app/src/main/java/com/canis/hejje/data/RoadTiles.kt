package com.canis.hejje.data

import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Zone
import com.canis.hejje.domain.roads.Mvt
import com.canis.hejje.domain.roads.TileKey
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Road map tiles (OpenFreeMap vector tiles, z14) for matching drives to the roads, kept on the
 * phone so a road driven again costs nothing. Only tile numbers are requested: no position or
 * route leaves the phone.
 */
class RoadTiles(private val http: OkHttpClient, private val dir: File, private val maxBytes: Long = 300L * 1024 * 1024) {
    @Volatile private var template: String? = null
    @Volatile private var templateAt = 0L

    private fun file(k: TileKey) = File(dir, "${k.x}-${k.y}.pbf")

    /** The tile from the phone, if it was downloaded before (empty: a tile with nothing in it). */
    fun cached(k: TileKey): ByteArray? = file(k).takeIf { it.exists() }?.let { f -> try { f.readBytes() } catch (_: java.io.FileNotFoundException) { null } }
        // One that is no map (an error page that was kept) is fetched again.
        ?.let { if (Mvt.whole(it)) it else { file(k).delete(); null } }

    /**
     * Every tile asked for, downloading the missing ones.
     * Those that hold one of the [hidden] places are not asked for: they are left out, unless they are here already.
     * @throws IOException when one cannot be downloaded now (offline, server trouble).
     */
    suspend fun get(keys: Collection<TileKey>, hidden: List<Zone> = emptyList()): Map<TileKey, ByteArray> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<TileKey, ByteArray>()
        var downloaded = false
        for (k in keys) {
            val have = cached(k)
            if (have != null) { out[k] = have; continue }
            if (Extras.isPrivate(k, hidden)) continue
            val bytes = download(k)
            dir.mkdirs()
            // A name of its own: two may ask for the same one at once.
            val tmp = File.createTempFile("${k.x}-${k.y}-", ".tmp", dir)
            tmp.writeBytes(bytes)
            tmp.renameTo(file(k))
            out[k] = bytes
            downloaded = true
        }
        if (downloaded) trim()
        out
    }

    /**
     * OpenFreeMap answers with an empty tile where nothing is mapped. When it does not know the tile, the address may be
     * of an old map: asked once more at the newest address, and only then is there nothing.
     */
    private fun download(k: TileKey): ByteArray = ask(k) ?: run { template = null; ask(k) } ?: ByteArray(0)

    private fun ask(k: TileKey): ByteArray? {
        val url = tileUrl().replace("{z}", TileKey.Z.toString()).replace("{x}", k.x.toString()).replace("{y}", k.y.toString())
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.code == 404) return null
            if (r.code == 204) return ByteArray(0)
            if (!r.isSuccessful) throw IOException("Tile ${k.x},${k.y}: HTTP ${r.code}")
            val type = r.body?.contentType()
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (!Mvt.whole(bytes) || bytes.isEmpty() && (type == null || type.type == "text")) throw IOException("Tile ${k.x},${k.y}: not a map")
            return bytes
        }
    }

    /** The tile address from OpenFreeMap's tile description (its version changes now and then). */
    private fun tileUrl(): String {
        val now = System.currentTimeMillis()
        template?.takeIf { now - templateAt < DAY_MS }?.let { return it }
        http.newCall(Request.Builder().url(com.canis.hejje.ui.map.MapStyle.TILES).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Tile list: HTTP ${r.code}")
            val url = runCatching { Json.parseToJsonElement(r.body?.string() ?: "").jsonObject.getValue("tiles").jsonArray.first().jsonPrimitive.content }.getOrElse { throw IOException("Tile list: not readable", it) }
            template = url
            templateAt = now
            return url
        }
    }

    /** Keeps the tiles under [maxBytes], dropping the ones used longest ago. */
    private fun trim() {
        val files = dir.listFiles()?.filter { it.name.endsWith(".pbf") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 0.8) break
            total -= f.length()
            f.delete()
        }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    /** Space the tiles take, bytes. */
    fun size(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    companion object {
        private const val DAY_MS = 24L * 3600 * 1000
    }
}
