package com.canis.hejje.sync

import com.canis.hejje.domain.BackupFile
import com.canis.hejje.domain.BackupMoment
import com.canis.hejje.domain.BackupRoadSegment
import com.canis.hejje.domain.BackupRoute
import com.canis.hejje.domain.BackupSighting
import com.canis.hejje.domain.BackupTrip
import com.canis.hejje.domain.BackupView
import com.canis.hejje.domain.BackupZone
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.HejjeJson
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SyncMeta
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.ViewsFile
import java.util.zip.GZIPInputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.jsonObject

/** Places, vehicles and the like as fields: one for each property, by name, each value as JSON. */
object Things {
    const val ZONE = "zone"
    const val ROAD = "road"
    const val SIGHTING = "sighting"
    const val VIEW = "view"
    const val MOMENT = "moment"
    const val ROUTE = "route"
    const val VEHICLE = "vehicle"
    const val TAG = "tag"
    const val DEVICE = "device"
    const val ADAPTERS = "adapters"

    fun <T> fields(s: KSerializer<T>, v: T): Map<String, String> = HejjeJson.encodeToJsonElement(s, v).jsonObject.mapValues { it.value.toString() }

    /** Null while a property it cannot do without is still missing. */
    fun <T> of(s: KSerializer<T>, fields: Map<String, String>): T? =
        runCatching { HejjeJson.decodeFromJsonElement(s, JsonObject(fields.mapValues { HejjeJson.parseToJsonElement(it.value) })) }.getOrNull()

    /** The same number may be written in two ways ("1.0E-5", "0.00001"). */
    fun same(a: String, b: String): Boolean = a == b || a.toDoubleOrNull().let { it != null && it == b.toDoubleOrNull() }

    private fun bits(vararg v: Double) = v.joinToString("") { java.lang.Long.toHexString(java.lang.Double.doubleToLongBits(it)).padStart(16, '0') }
    /** Two phones that shared a place before give it the same id. */
    fun zoneId(lat: Double, lon: Double, radiusM: Double) = bits(lat, lon, radiusM)
    fun roadId(aLat: Double, aLon: Double, bLat: Double, bLon: Double) = bits(aLat, aLon, bLat, bLon)
    fun tagId(name: String) = name.trim().lowercase()
}

/** A trip's own fields as values. */
object TripFields {
    const val DRIVE = "drive"
    const val FIT = "fit"
    const val RAW = "raw"
    const val NOTE = "note"
    const val START = "start"
    const val END = "end"
    const val VEHICLE = "vehicle"
    const val TAG = "tag:"
    const val SOURCE = "source"
    /** "1": not the same drive as another one, whatever it looks like. */
    const val SEPARATE = "separate"
    const val DELETED = "deleted"

    fun vehicle(id: Long?, passenger: Boolean) = "${id ?: "-"} ${if (passenger) 1 else 0}"
    fun vehicleOf(text: String?): Pair<Long?, Boolean> = text.orEmpty().split(' ').let { it[0].toLongOrNull() to (it.getOrNull(1) == "1") }
    fun tags(fields: Map<String, Field>): List<String> = fields.filter { (k, v) -> k.startsWith(TAG) && v.value.isNotEmpty() }.map { it.value.value }.sorted()
}

/**
 * Reads what `hejje/` in the repository holds: the format before, which phones not yet updated still write. It is
 * only read. Every edit in it gets the clock of the time it was made, so whoever reads it comes to the same.
 */
@OptIn(ExperimentalSerializationApi::class)
class OldFormat(private val store: Store, private val remote: Remote, /** Send on what was found, or leave it to the phones. */ private val send: Boolean) {
    /** Files known to be here already: path to git name. */
    fun known(files: Map<String, String>) = store.db.tx { files.forEach { (p, g) -> store.db.run("INSERT OR IGNORE INTO old_files(path, git) VALUES(?, ?)", p, g) } }

    suspend fun read(tree: Tree, r: Report, goOn: () -> Boolean = { true }) {
        val root = tree.folder("hejje").filterValues { !it.folder }.map { "hejje/${it.key}" to it.value.sha }
        val trips = tree.folder("hejje/trips").filterValues { !it.folder }.map { "hejje/trips/${it.key}" to it.value.sha }
        val had = store.db.list("SELECT path, git FROM old_files") { it.text(0)!! to it.text(1)!! }.toMap()
        // The places and vehicles first, the trips point to them.
        val new = (root + trips).filter { (p, g) -> had[p] != g && p.endsWith(".json.gz") }.toMap()
        fun one(path: String, open: () -> java.io.InputStream) {
            if (!goOn()) throw SyncStop(SyncStop.Why.PAUSED)
            val ok = try {
                store.db.tx {
                    GZIPInputStream(open()).use { s ->
                        when {
                            path == "hejje/meta.json.gz" -> meta(HejjeJson.decodeFromStream(BackupFile.serializer(), s))
                            path == "hejje/views.json.gz" -> HejjeJson.decodeFromStream(ViewsFile.serializer(), s).views.forEach(::view)
                            path.startsWith("hejje/trips/") -> trip(HejjeJson.decodeFromStream(BackupTrip.serializer(), s))
                        }
                    }
                    store.db.run("INSERT OR REPLACE INTO old_files(path, git) VALUES(?, ?)", path, new.getValue(path))
                }
                true
            } catch (e: SyncStop) { throw e } catch (e: java.util.zip.ZipException) { false } catch (e: java.io.EOFException) { false } catch (e: IllegalArgumentException) { false }
            if (!ok) r.damaged++
        }
        val left = new.toMutableMap()
        if (left.size >= STREAM) remote.archive(tree.head, { it in new }) { p, body ->
            val bytes = body.readBytes()
            if (Pack.git(bytes) == new[p]) { one(p) { bytes.inputStream() }; left.remove(p) }
        }
        for ((p, g) in left) { val bytes = remote.read(g); one(p) { bytes.inputStream() } }
    }

    private fun put(kind: String, id: String, field: String, value: String, at: Long) = store.takeOld(Change(kind, id, field, value, Clock.old(at)), send)

    fun trip(t: BackupTrip) {
        val segments = t.segments.map { Segment(it.start, it.end, it.data) }.filter { it.end > it.start }
        if (segments.isEmpty()) return
        val had = store.fields(Engine.TRIP, t.uuid)
        // A version that did not note when it edited may have put its own old copy back: it only fills in.
        if (t.editedAt == 0L && TripFields.DRIVE in had) return
        val at = t.editedAt
        val ref = DriveRef.of(segments)
        fun keep(id: String, json: () -> String) { if (store.pathOf(id) == null) store.hold(id, json()) }
        val was = had[TripFields.DRIVE]?.value?.let(DriveRef::of)
        if (was?.gps != ref.gps) { keep(ref.body) { Content.encode(segments) }; put(Engine.TRIP, t.uuid, TripFields.DRIVE, ref.toString(), at) }
        if (t.raw.isNotEmpty()) {
            val ids = t.raw.map { r -> Content.raw(r).also { id -> keep(id) { Content.encode(r) } } }
            put(Engine.TRIP, t.uuid, TripFields.RAW, ids.joinToString(" "), at)
        }
        if (t.note.isNotEmpty() || TripFields.NOTE in had) put(Engine.TRIP, t.uuid, TripFields.NOTE, t.note, at)
        t.startPlace?.let { put(Engine.TRIP, t.uuid, TripFields.START, it, at) }
        t.endPlace?.let { put(Engine.TRIP, t.uuid, TripFields.END, it, at) }
        put(Engine.TRIP, t.uuid, TripFields.VEHICLE, TripFields.vehicle(t.vehicleId, t.passenger), at)
        t.tags.forEach { put(Engine.TRIP, t.uuid, TripFields.TAG + Things.tagId(it), it, at) }
        // Taken off there, if it was put on in that format too: this one's own tags it cannot know.
        val tags = t.tags.map { TripFields.TAG + Things.tagId(it) }.toSet()
        had.filter { (k, f) -> k.startsWith(TripFields.TAG) && k !in tags && f.value.isNotEmpty() && Clock.device(f.clock).isEmpty() }.keys.forEach { put(Engine.TRIP, t.uuid, it, "", at) }
    }

    fun meta(f: BackupFile) {
        fun <T> all(kind: String, id: String, s: KSerializer<T>, v: T, at: Long) = Things.fields(s, v).forEach { (k, x) -> put(kind, id, k, x, at) }
        f.zones.forEach { all(Things.ZONE, Things.zoneId(it.lat, it.lon, it.radiusM), BackupZone.serializer(), it, f.edits["z:" + SyncMeta.zoneKey(it)] ?: 0) }
        f.roadSegments.forEach { all(Things.ROAD, Things.roadId(it.aLat, it.aLon, it.bLat, it.bLon), BackupRoadSegment.serializer(), it, f.edits["r:" + SyncMeta.roadKey(it)] ?: 0) }
        f.sightings.forEach { all(Things.SIGHTING, SyncMeta.sightingKey(it), BackupSighting.serializer(), it, f.edits["s:" + SyncMeta.sightingKey(it)] ?: 0) }
        f.views.forEach(::view)
        f.moments.forEach { m -> Things.fields(BackupMoment.serializer(), m).forEach { (k, x) -> put(Things.MOMENT, m.uuid, k, x, m.editedAt) } }
        f.routes.forEach { r -> Things.fields(BackupRoute.serializer(), r).forEach { (k, x) -> put(Things.ROUTE, r.uuid, k, x, r.editedAt) } }
        f.tags.forEach { put(Things.TAG, Things.tagId(it), "name", it, 0) }
        Garage.decode(f.settings[SyncMeta.VEHICLES]).orEmpty().filter { it != Vehicle.DEFAULT }.forEach { all(Things.VEHICLE, it.id.toString(), Vehicle.serializer(), it, f.edits["v:${it.id}"] ?: 0) }
        f.settings["obdAdapters"]?.takeIf { it.isNotBlank() }?.let { put(Things.ADAPTERS, "all", "list", it, f.edits["o:obdAdapters"] ?: 0) }
    }

    private fun view(v: BackupView) = Things.fields(BackupView.serializer(), v).forEach { (k, x) -> put(Things.VIEW, v.uuid, k, x, v.editedAt) }

    private companion object {
        const val STREAM = 200
    }
}
