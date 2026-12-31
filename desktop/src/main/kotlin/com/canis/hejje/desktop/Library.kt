package com.canis.hejje.desktop

import com.canis.hejje.data.Codec
import com.canis.hejje.data.db.TagEntity
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.BackupZone
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Saved
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.TripRaw
import com.canis.hejje.domain.TripSearch
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.sync.Content
import com.canis.hejje.sync.DriveRef
import com.canis.hejje.sync.Engine
import com.canis.hejje.sync.ExtraRef
import com.canis.hejje.sync.Field
import com.canis.hejje.sync.Replica
import com.canis.hejje.sync.Row
import com.canis.hejje.sync.SameDrive
import com.canis.hejje.sync.Store
import com.canis.hejje.sync.Taken
import com.canis.hejje.sync.Things
import com.canis.hejje.sync.TripFields
import com.canis.hejje.sync.count
import com.canis.hejje.sync.list
import com.canis.hejje.sync.one
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A trip in the list: worked out once, when its drive came in or was edited. [trip] is what the Android app's screens show. */
class TripRow(val id: String, val trip: TripEntity, val tags: List<String>, val source: String, /** The same drive from another device, which counts instead. */ val twin: String?) {
    val start get() = trip.startTime
    val end get() = trip.endTime
    val distanceM get() = trip.distanceM
    val movingMs get() = trip.movingMs
    val maxSpeed get() = trip.maxSpeed
    val from get() = trip.startPlace
    val to get() = trip.endPlace
    val note get() = trip.note
    val vehicle get() = trip.vehicleId
    val passenger get() = trip.passenger
    val fuel get() = trip.fuel?.takeIf { it > 0 && it.isFinite() }
    val hard get() = trip.hardBrakes + trip.hardAccels
    val item by lazy { TripWithTags(trip, tags.map { TagEntity(numberOf(Things.tagId(it)), it) }) }
}

/** The number the Android app's screens know a record by, made from its id: the same at every start. */
fun numberOf(id: String): Long = ByteBuffer.wrap(java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray())).long and Long.MAX_VALUE

data class Filter(val text: String = "", val device: String? = null, val from: LocalDate? = null, val to: LocalDate? = null, val tag: String? = null, val place: String? = null, /** Also the drives that another device recorded too, and which count there. */ val twins: Boolean = true)

class Place(val id: String, val zone: BackupZone)
class DeviceRow(val id: String, val name: String, val app: String, val trips: Int, val lastTrip: Long, val here: Boolean, val files: Int)
class Total(val key: String, val trips: Int, val distanceM: Double, val movingMs: Long, val fuel: Double, val fuelM: Double, val hard: Int)

/** A trip opened: all of it, as it was recorded. */
class TripPage(val row: TripRow, val segments: List<Segment>, val vehicle: Vehicle, val obd: ObdStats?, val twin: TripRow?, val fields: Map<String, Field>)

/**
 * The desktop's own copy of all trips. The records of [Store] are the truth here, drives and raw recordings included;
 * the table for the list is made from them and can be made again.
 */
class Library(val file: File, now: () -> Long = System::currentTimeMillis) : Replica, AutoCloseable {
    private val db = Jdbc(file)
    val store = Store(db, now)
    private val zone: ZoneId get() = ZoneId.systemDefault()

    init {
        db.tx {
            if (store.get(TABLE) != VERSION) db.run("DROP TABLE IF EXISTS list") // made again below, from the records
            db.run(
                "CREATE TABLE IF NOT EXISTS list(id TEXT PRIMARY KEY, start INTEGER, stop INTEGER, distance REAL, moving INTEGER, top REAL, place_a TEXT, place_b TEXT, note TEXT, tags TEXT, vehicle INTEGER, " +
                    "passenger INTEGER, source TEXT, fuel REAL, hard INTEGER, twin TEXT, thumb BLOB, lat_a REAL, lon_a REAL, lat_b REAL, lon_b REAL, words TEXT, month TEXT, idle INTEGER, stopped INTEGER, stops INTEGER, stop_ms INTEGER, gain REAL, loss REAL, " +
                    "low REAL, high REAL, accels INTEGER, smooth INTEGER, bands TEXT, night REAL, parts INTEGER, baro INTEGER, cruising REAL, circuity REAL, twist REAL, share REAL, hard_seen INTEGER) WITHOUT ROWID",
            )
            db.run("CREATE INDEX IF NOT EXISTS list_start ON list(start DESC)")
            // Totals never read the wide rows.
            db.run("CREATE INDEX IF NOT EXISTS list_month ON list(month, twin, distance, moving, fuel, hard, vehicle, source)")
            db.run("CREATE INDEX IF NOT EXISTS list_source ON list(source, start DESC)")
            if (store.get(TABLE) != VERSION) { store.ids(Engine.TRIP).forEach(::list); store.set(TABLE, VERSION) }
        }
    }

    // ---- As sync sees it ----

    override val keepsHeld get() = true
    override val kinds = listOf(Things.DEVICE, Things.VEHICLE, Things.TAG, Things.ZONE, Things.ROAD, Things.SIGHTING, Things.VIEW, Things.MOMENT, Things.ROUTE, Things.ADAPTERS, Engine.TRIP, Engine.EXTRA)

    override suspend fun notice(store: Store) = db.tx {
        store.edit(Things.DEVICE, store.device, "name", NAME)
        store.edit(Things.DEVICE, store.device, "app", "desktop")
    }

    override suspend fun content(store: Store, trip: String, blob: String): String? = store.held(blob)
    override suspend fun renew(store: Store, trip: String) {}

    private fun drive(f: Map<String, Field>): DriveRef? {
        val drive = f[TripFields.DRIVE]?.value?.let(DriveRef::of) ?: return null
        return f[TripFields.FIT]?.value?.let(DriveRef::of)?.takeIf { it.gps == drive.gps && it.ver > drive.ver } ?: drive
    }

    /** Everything, also what is not shown: this is a whole backup of its own. */
    override suspend fun needs(store: Store, trip: String): Set<String> {
        if ('/' in trip) return setOfNotNull(store.field(Engine.EXTRA, trip, ExtraRef.FIELD)?.value?.let(ExtraRef::of)?.body)
        val f = store.fields(Engine.TRIP, trip)
        return listOfNotNull(f[TripFields.DRIVE], f[TripFields.FIT]).mapNotNull { DriveRef.of(it.value)?.body }.toSet() + f[TripFields.RAW]?.value.orEmpty().split(' ').filter { it.isNotEmpty() }
    }

    override suspend fun take(store: Store, kind: String, id: String, content: (String) -> String?): Taken {
        if (kind == Engine.EXTRA) {
            // Also kinds that only a newer Hejje knows: this is a whole backup.
            needs(store, id).forEach { blob -> if (!store.holds(blob)) store.hold(blob, content(blob) ?: return Taken.LATER) }
            settled(kind, id)
            return Taken.DONE
        }
        if (kind != Engine.TRIP) { settled(kind, id); if (kind == Things.VEHICLE) relist(id); return Taken.DONE }
        needs(store, id).forEach { blob -> if (!store.holds(blob)) store.hold(blob, content(blob) ?: return Taken.LATER) }
        db.tx { list(id); settled(kind, id) }
        return Taken.DONE
    }

    private fun settled(kind: String, id: String) = db.run("UPDATE fields SET seen = value, applied = clock WHERE kind = ? AND id = ?", kind, id)

    /** What counts as a hard stop depends on the vehicle. */
    private fun relist(vehicle: String) = db.list("SELECT id FROM list WHERE vehicle = ?", vehicle.toLongOrNull()) { it.text(0)!! }.forEach { db.tx { list(it) } }

    // ---- The list ----

    private fun list(id: String) {
        val f = store.fields(Engine.TRIP, id)
        val segs = if (f[TripFields.DELETED]?.value == "1") emptyList() else drive(f)?.let { store.held(it.body) }?.let(Content::decode).orEmpty().filter { it.end > it.start }
        val was = db.list("SELECT id FROM list WHERE twin = ?", id) { it.text(0)!! }
        if (segs.isEmpty()) {
            db.run("DELETE FROM list WHERE id = ?", id)
            was.forEach { db.run("UPDATE list SET twin = NULL WHERE id = ?", it) }
            return
        }
        val (vehicleId, passenger) = TripFields.vehicleOf(f[TripFields.VEHICLE]?.value)
        val vehicle = Garage.of(vehicles(), vehicleId)
        val t = Codec.buildTrip(null, id, segs, vehicle, passenger)
        val tags = TripFields.tags(f)
        val a = f[TripFields.START]?.value
        val b = f[TripFields.END]?.value
        val note = f[TripFields.NOTE]?.value.orEmpty()
        val date = Instant.ofEpochMilli(t.startTime).atZone(zone).toLocalDate()
        db.run(
            "INSERT OR REPLACE INTO list VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id, t.startTime, t.endTime, t.distanceM, t.movingMs, t.maxSpeed.toDouble(), a, b, note, tags.joinToString("\n", "\n", "\n"), vehicleId, if (passenger) 1 else 0,
            f[TripFields.SOURCE]?.value.orEmpty(), t.fuel?.takeIf { it > 0 && it.isFinite() }, t.hardBrakes + t.hardAccels, t.thumb, t.startLat, t.startLon, t.endLat, t.endLon,
            TripSearch.normal(listOfNotNull(a, b, note, vehicle.name).plus(tags).joinToString(" ")), date.toString().take(7),
            t.idleMs, t.stoppedMs, t.stopCount, t.stopMs, t.elevGain.toDouble(), t.elevLoss.toDouble(), t.altMin?.toDouble(), t.altMax?.toDouble(), t.hardAccels, t.smoothness, t.bands, t.nightShare.toDouble(),
            t.segmentCount, if (t.baro) 1 else 0, t.cruising?.toDouble(), t.circuity, t.twistiness, t.obdShare, t.hardSeen?.let { if (it) 1 else 0 },
        )
        // The same drive from another device: both stay, the better one counts.
        for (o in db.list("SELECT id, start, stop FROM list WHERE id != ? AND start < ? AND stop > ? AND start > ?", id, t.endTime, t.startTime, t.startTime - DAY) { Triple(it.text(0)!!, it.long(1), it.long(2)) }) {
            if (!SameDrive.shareTime(t.startTime, t.endTime, o.second, o.third)) continue
            val g = store.fields(Engine.TRIP, o.first)
            if (f[TripFields.SEPARATE]?.value == "1" || g[TripFields.SEPARATE]?.value == "1") { db.run("UPDATE list SET twin = NULL WHERE id = ? AND twin = ?", o.first, id); continue }
            val other = drive(g)?.let { store.held(it.body) }?.let(Content::decode) ?: continue
            if (!SameDrive.likely(segs, other)) continue
            fun weight(i: String, x: List<Segment>) = SameDrive.Weight(i, x.sumOf { y -> if (y.data.obd != null) y.durationMs else 0L }.toDouble() / x.sumOf { it.durationMs }.coerceAtLeast(1), x.sumOf { it.durationMs })
            // One that holds another drive too is never the one left out.
            val mine = SameDrive.holdsMore(segs, other); val theirs = SameDrive.holdsMore(other, segs)
            if (mine && theirs) continue
            if (mine || !theirs && SameDrive.better(weight(id, segs), weight(o.first, other))) db.run("UPDATE list SET twin = ? WHERE id = ?", id, o.first)
            else db.run("UPDATE list SET twin = ? WHERE id = ?", o.first, id)
        }
    }

    private fun real(r: Row, i: Int): Double? = if (r.isNull(i)) null else r.text(i)!!.toDouble()
    private fun row(r: Row): TripRow {
        val id = r.text(0)!!
        fun float(i: Int) = real(r, i)?.toFloat()
        val hard = r.long(14).toInt()
        val accels = r.long(31).toInt()
        val number = numberOf(id).also { ids[it] = id }
        return TripRow(
            id,
            TripEntity(
                number, id, r.long(1), r.long(2), real(r, 3)!!, r.long(4), r.long(23), r.long(24), float(5)!!, r.long(25).toInt(), r.long(26), float(27)!!, float(28)!!, float(29), float(30), hard - accels, accels,
                r.long(32).toInt(), r.text(33).orEmpty(), float(34)!!, real(r, 17)!!, real(r, 18)!!, real(r, 19)!!, real(r, 20)!!, r.text(6), r.text(7), r.text(8).orEmpty(), r.bytes(16) ?: ByteArray(0), r.long(35).toInt(), r.long(36) == 1L,
                float(37), real(r, 38), real(r, 39), real(r, 13), real(r, 40), if (r.isNull(10)) null else r.long(10), r.long(11) == 1L, hardSeen = if (r.isNull(41)) null else r.long(41) == 1L,
            ),
            r.text(9).orEmpty().split('\n').filter { it.isNotEmpty() }, r.text(12).orEmpty(), r.text(15),
        )
    }
    /** Trips by the number the screens know them by. */
    private val ids = java.util.concurrent.ConcurrentHashMap<Long, String>()
    fun idOf(number: Long): String? = ids[number]

    private fun where(f: Filter): Pair<String, List<Any?>> {
        val w = ArrayList<String>()
        val a = ArrayList<Any?>()
        fun add(sql: String, vararg v: Any?) { w += sql; a.addAll(v) }
        TripSearch.normal(f.text).split(' ').filter { it.isNotBlank() }.forEach { add("instr(words, ?) > 0", it) }
        f.device?.let { add("source = ?", it) }
        if (!f.twins) add("twin IS NULL")
        f.from?.let { add("start >= ?", it.atStartOfDay(zone).toInstant().toEpochMilli()) }
        f.to?.let { add("start < ?", it.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()) }
        f.tag?.let { add("instr(tags, ?) > 0", "\n$it\n") }
        f.place?.let { id -> places().firstOrNull { it.id == id } }?.zone?.let { z ->
            // A box around the place; what lies in its corners is told apart by [near].
            val dLat = z.radiusM / 111_000.0
            val dLon = dLat / kotlin.math.cos(Math.toRadians(z.lat)).coerceAtLeast(0.01)
            add("((lat_a BETWEEN ? AND ? AND lon_a BETWEEN ? AND ?) OR (lat_b BETWEEN ? AND ? AND lon_b BETWEEN ? AND ?))", z.lat - dLat, z.lat + dLat, z.lon - dLon, z.lon + dLon, z.lat - dLat, z.lat + dLat, z.lon - dLon, z.lon + dLon)
        }
        return (if (w.isEmpty()) "" else " WHERE " + w.joinToString(" AND ")) to a
    }

    private fun near(z: BackupZone, t: TripRow) = Geo.distance(z.lat, z.lon, t.trip.startLat, t.trip.startLon) <= z.radiusM || Geo.distance(z.lat, z.lon, t.trip.endLat, t.trip.endLon) <= z.radiusM

    fun trips(f: Filter, limit: Int = PAGE, offset: Int = 0): List<TripRow> {
        val (w, a) = where(f)
        val z = f.place?.let { id -> places().firstOrNull { it.id == id }?.zone }
        return db.list("SELECT * FROM list$w ORDER BY start DESC LIMIT ? OFFSET ?", *a.toTypedArray(), limit, offset, read = ::row).filter { z == null || near(z, it) }
    }

    /** Every trip that counts, for the figures over all of them. */
    fun everything(): List<TripWithTags> = db.list("SELECT * FROM list WHERE twin IS NULL ORDER BY start DESC", read = ::row).map { it.item }

    private val partsRead = java.util.concurrent.ConcurrentHashMap<String, List<LongRange>>()

    /** From when to when each part was driven, of the trips that were parked on the way; each drive is read once. */
    fun partTimes(): List<Pair<Long, List<LongRange>>> = everything().filter { it.trip.stoppedMs > 0 }.map { t ->
        val drive = drive(store.fields(Engine.TRIP, t.trip.uuid))?.body ?: ""
        t.trip.id to partsRead.getOrPut(t.trip.uuid + drive) { segments(t.trip.uuid).map { it.start..it.end } }
    }.filter { it.second.isNotEmpty() }

    /** Another once the trip's drive or its recording is another: both are named by what is in them. */
    fun pieces(id: String): Long = store.fields(Engine.TRIP, id).let { f -> listOf(f[TripFields.DRIVE], f[TripFields.FIT], f[TripFields.RAW]).fold(0L) { h, x -> h * 1_000_003 + numberOf(x?.value ?: "") } }

    /** Its drive alone, as it is shown. */
    fun segments(id: String): List<Segment> = drive(store.fields(Engine.TRIP, id))?.let { store.held(it.body) }?.let(Content::decode)?.filter { it.end > it.start }.orEmpty()

    fun count(f: Filter): Int { val (w, a) = where(f); return db.count("SELECT count(*) FROM list$w", *a.toTypedArray()).toInt() }
    fun trip(id: String): TripRow? = db.one("SELECT * FROM list WHERE id = ?", id, read = ::row)

    fun open(id: String): TripPage? {
        val row = trip(id) ?: return null
        val f = store.fields(Engine.TRIP, id)
        val segs = segments(id).ifEmpty { return null }
        val twin = (row.twin ?: db.one("SELECT id FROM list WHERE twin = ?", id) { it.text(0) })?.let(::trip)
        return TripPage(row, segs, Garage.of(vehicles(), row.vehicle), ObdStats.compute(segs), twin, f)
    }

    /** What a phone looked up for a trip and keeps with it, by kind; the bodies are read only when [body] asks for them. */
    fun extras(id: String): Map<String, Saved> = Extras.KINDS.mapNotNull { kind ->
        val ref = store.field(Engine.EXTRA, ExtraRef.id(id, kind), ExtraRef.FIELD)?.value?.let(ExtraRef::of) ?: return@mapNotNull null
        kind to ref.saved(kind, ref.body?.let { store.held(it) ?: return@mapNotNull null })
    }.toMap()

    /** The same for all trips at once, without what they hold. */
    fun extraRefs(): Map<String, Map<String, ExtraRef>> = db.list("SELECT id, value FROM fields WHERE kind = 'extra' AND field = 'v'") { it.text(0)!! to it.text(1)!! }
        .mapNotNull { (id, v) -> ExtraRef.of(v)?.let { Triple(id.substringBefore('/'), id.substringAfter('/'), it) } }.groupBy { it.first }.mapValues { (_, l) -> l.associate { it.second to it.third } }
    fun body(ref: ExtraRef): String? = ref.body?.let(store::held)

    fun raw(id: String): List<TripRaw> = store.field(Engine.TRIP, id, TripFields.RAW)?.value.orEmpty().split(' ').filter { it.isNotEmpty() }.mapNotNull { store.held(it)?.let(Content::decodeRaw) }

    /** Totals per month, the newest last. A drive that two devices recorded counts once, and none as a passenger does not count here either. */
    fun months(device: String? = null): List<Total> = totals("month", device)
    fun byVehicle(): List<Total> = totals("vehicle", null)
    private fun totals(by: String, device: String?): List<Total> = db.list(
        "SELECT $by, count(*), sum(distance), sum(moving), total(fuel), total(CASE WHEN fuel IS NOT NULL THEN distance END), sum(hard) FROM list WHERE twin IS NULL${if (device != null) " AND source = ?" else ""} GROUP BY $by ORDER BY $by",
        *listOfNotNull(device).toTypedArray(),
    ) { Total(it.text(0).orEmpty(), it.long(1).toInt(), real(it, 2)!!, it.long(3), real(it, 4)!!, real(it, 5)!!, it.long(6).toInt()) }

    val twins: Int get() = db.count("SELECT count(*) FROM list WHERE twin IS NOT NULL").toInt()

    // ---- Places, tags, vehicles, devices ----

    private fun <T : Any> all(kind: String, s: kotlinx.serialization.KSerializer<T>): List<Pair<String, T>> = store.ids(kind).mapNotNull { id ->
        val f = store.fields(kind, id)
        if (f[TripFields.DELETED]?.value == "1") null else Things.of(s, f.filterKeys { it != TripFields.DELETED }.mapValues { it.value.value })?.let { id to it }
    }

    fun places(): List<Place> = all(Things.ZONE, BackupZone.serializer()).map { Place(it.first, it.second) }.sortedBy { it.zone.name.lowercase() }
    fun vehicles(): List<Vehicle> = all(Things.VEHICLE, Vehicle.serializer()).map { it.second }.sortedBy { it.id }
    fun tags(): List<String> = (store.ids(Things.TAG).filter { store.field(Things.TAG, it, TripFields.DELETED)?.value != "1" }.mapNotNull { store.field(Things.TAG, it, "name")?.value } +
        db.list("SELECT DISTINCT tags FROM list") { it.text(0).orEmpty().split('\n') }.flatten()).filter { it.isNotEmpty() }.distinctBy(Things::tagId).sortedBy { it.lowercase() }

    /** The tags on trips: the ones worth filtering by. */
    fun usedTags(): List<String> = db.list("SELECT DISTINCT tags FROM list") { it.text(0).orEmpty().split('\n') }.flatten().filter { it.isNotEmpty() }.distinctBy(Things::tagId).sortedBy { it.lowercase() }

    fun devices(): List<DeviceRow> {
        val trips = db.list("SELECT source, count(*), max(start) FROM list GROUP BY source") { it.text(0).orEmpty() to (it.long(1).toInt() to it.long(2)) }.toMap()
        val peers = store.peers().associateBy { it.device }
        return (store.ids(Things.DEVICE) + peers.keys + trips.keys).distinct().map { id ->
            DeviceRow(id, deviceName(id), store.field(Things.DEVICE, id, "app")?.value.orEmpty(), trips[id]?.first ?: 0, trips[id]?.second ?: 0, id == store.device, peers[id]?.seq ?: 0)
        }.filter { it.here || it.trips > 0 || it.app != "desktop" } // a desktop from before a restore is not another one
            .sortedByDescending { it.lastTrip }
    }
    fun deviceName(id: String): String = store.field(Things.DEVICE, id, "name")?.value ?: store.peer(id)?.name ?: if (id.isEmpty()) "Not known" else "Device ${id.take(6)}"

    /** Trips deleted on a phone. Here they are only hidden: what was recorded is kept. */
    fun deleted(): List<String> = db.list("SELECT id FROM fields WHERE kind = 'trip' AND field = 'deleted' AND value = '1'") { it.text(0)!! }

    // ---- Editing ----

    private fun edit(id: String, field: String, value: String) = db.tx { store.edit(Engine.TRIP, id, field, value); list(id) }
    fun setNote(id: String, note: String) = edit(id, TripFields.NOTE, note)
    fun setTag(id: String, tag: String, on: Boolean) {
        val name = tag.trim()
        if (name.isEmpty()) return
        db.tx {
            if (on) { val known = store.field(Things.TAG, Things.tagId(name), "name"); if (known == null) store.edit(Things.TAG, Things.tagId(name), "name", name) }
            edit(id, TripFields.TAG + Things.tagId(name), if (on) store.field(Things.TAG, Things.tagId(name), "name")!!.value else "")
        }
    }
    fun setPlaces(id: String, from: String, to: String) = db.tx {
        val t = trip(id)
        if (from.isNotBlank() && from.trim() != t?.from) store.edit(Engine.TRIP, id, TripFields.START, from.trim())
        if (to.isNotBlank() && to.trim() != t?.to) store.edit(Engine.TRIP, id, TripFields.END, to.trim())
        list(id)
    }
    fun setVehicle(id: String, vehicle: Long?, passenger: Boolean) = edit(id, TripFields.VEHICLE, TripFields.vehicle(vehicle, passenger))
    /** Two drives after all, not one recorded twice. */
    fun setSeparate(id: String, on: Boolean) = edit(id, TripFields.SEPARATE, if (on) "1" else "0")
    fun bringBack(id: String) = edit(id, TripFields.DELETED, "0")

    fun savePlace(id: String?, z: BackupZone) = db.tx {
        val gid = id ?: Store.newDevice()
        Things.fields(BackupZone.serializer(), z).forEach { (k, v) -> store.edit(Things.ZONE, gid, k, v) }
        if (store.field(Things.ZONE, gid, TripFields.DELETED)?.value == "1") store.edit(Things.ZONE, gid, TripFields.DELETED, "0")
    }
    /** Records of one kind that the devices share: segments, sightings, pinned queries. */
    fun <T : Any> things(kind: String, s: kotlinx.serialization.KSerializer<T>): List<Pair<String, T>> = all(kind, s)
    fun <T : Any> saveThing(kind: String, id: String, s: kotlinx.serialization.KSerializer<T>, v: T) = db.tx {
        Things.fields(s, v).forEach { (k, x) -> store.edit(kind, id, k, x) }
        if (store.field(kind, id, TripFields.DELETED)?.value == "1") store.edit(kind, id, TripFields.DELETED, "0")
    }
    fun deleteThing(kind: String, id: String) = store.edit(kind, id, TripFields.DELETED, "1")

    /** Every listed trip, and the name of the drive it shows. */
    fun recordings(): List<Pair<String, String>> = db.list("SELECT id FROM list WHERE twin IS NULL") { it.text(0)!! }.mapNotNull { id -> drive(store.fields(Engine.TRIP, id))?.let { id to it.body } }

    fun deletePlace(id: String) = store.edit(Things.ZONE, id, TripFields.DELETED, "1")

    /** Whole, by SQLite's own check and by the number of trips and drives. Null: fine. */
    fun check(): String? {
        db.one("PRAGMA quick_check(1)") { it.text(0) }.let { if (it != "ok") return "The database is damaged." }
        val trips = store.ids(Engine.TRIP).filter { store.field(Engine.TRIP, it, TripFields.DELETED)?.value != "1" }
        val missing = trips.count { id -> drive(store.fields(Engine.TRIP, id))?.let { !store.holds(it.body) } != false }
        return if (missing > 0) "$missing trips are not complete." else null
    }

    override fun close() = db.close()

    companion object {
        const val PAGE = 60
        private const val DAY = 86_400_000L
        private const val TABLE = "listVersion"
        /** Raised when the list's columns, or how they are worked out, change: it is then made again. */
        private const val VERSION = "3"
        val NAME: String get() = "Desktop (" + (runCatching { File("/etc/hostname").readText().trim() }.getOrNull()?.ifBlank { null } ?: "Linux") + ")"
    }
}
