package com.canis.hejje.data

import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.RoadSegmentEntity
import com.canis.hejje.data.db.SavedViewEntity
import com.canis.hejje.data.db.SightingEntity
import com.canis.hejje.data.db.TripMark
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.BackupMoment
import com.canis.hejje.domain.BackupRoadSegment
import com.canis.hejje.domain.BackupRoute
import com.canis.hejje.domain.BackupSighting
import com.canis.hejje.domain.BackupView
import com.canis.hejje.domain.BackupZone
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.HejjeJson
import com.canis.hejje.domain.Saved
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SyncMeta
import com.canis.hejje.domain.TripRaw
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.roads.RoadSnap
import com.canis.hejje.sync.Clock
import com.canis.hejje.sync.Content
import com.canis.hejje.sync.DriveRef
import com.canis.hejje.sync.Engine
import com.canis.hejje.sync.ExtraRef
import com.canis.hejje.sync.Field
import com.canis.hejje.sync.Replica
import com.canis.hejje.sync.SameDrive
import com.canis.hejje.sync.Store
import com.canis.hejje.sync.Taken
import com.canis.hejje.sync.Things
import com.canis.hejje.sync.TripFields
import com.canis.hejje.sync.count
import com.canis.hejje.sync.list
import com.canis.hejje.sync.one
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * `hejje.db` as sync sees it. That database is not changed for it: an edit is noticed by comparing with what was seen
 * before ([Store]), so whichever part of the app made it, it cannot be forgotten.
 */
class PhoneReplica(
    private val db: HejjeDb,
    private val trips: TripRepository,
    private val settings: SettingsStore,
    private val name: String,
    private val app: String,
    /** When things were edited, from before this format; keys as in [SyncMeta]. */
    private val editTimes: () -> Map<String, Long> = { emptyMap() },
    /** Many deletions at once have been confirmed. */
    private val manyAllowed: () -> Boolean = { false },
) : Replica {
    override val kinds = listOf(Things.ADAPTERS, Things.VEHICLE, Things.TAG, Things.ZONE, Things.ROAD, Things.SIGHTING, Things.VIEW, Things.MOMENT, Things.ROUTE, Things.DEVICE, Engine.TRIP, Engine.EXTRA)
    private val extras = ExtrasStore(db)

    // ---- Noticing ----

    override suspend fun notice(store: Store) {
        store.db.run("CREATE TABLE IF NOT EXISTS local_ids(kind TEXT NOT NULL, local INTEGER NOT NULL, id TEXT NOT NULL, PRIMARY KEY(kind, local)) WITHOUT ROWID")
        rewound(store)
        val joining = store.get(JOINED) == null
        noticeTrips(store, joining)
        noticeExtras(store, joining)
        if ((store.get(HELD_BACK)?.toInt() ?: 0) == 0) noticeThings(store, joining)
        store.set(JOINED, "1")
    }

    /** The trips' database was put back to an earlier state (its row numbers only ever grow): nothing in it counts as an edit or a deletion. */
    private fun rewound(store: Store) {
        val list = db.openHelper.readableDatabase.query("SELECT name, seq FROM sqlite_sequence WHERE name IN ('trips', 'segments')").use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) }
        }.let { listOf(it["trips"] ?: 0, it["segments"] ?: 0) }
        val was = store.get(LAST_IDS)?.split(',')?.map { it.toLong() }
        if (was != null && was.zip(list).any { (a, b) -> b < a }) store.db.tx {
            store.db.run("UPDATE fields SET seen = NULL, applied = NULL")
            store.db.run("DELETE FROM marks"); store.db.run("DELETE FROM local_ids"); store.db.run("DELETE FROM aside")
            store.set(JOINED, null)
        }
        store.set(LAST_IDS, list.joinToString(","))
    }

    /** What a trip looks like without reading its drive: the light part, its segments' and raw pieces' row numbers. */
    private class Mark(val light: String, val segments: String, val raw: String) {
        override fun toString() = "$light\n$segments\n$raw"
        /** The same as it was seen, with what could not be read then left out. */
        fun same(now: Mark) = light == now.light && (segments == UNREAD || segments == now.segments) && (raw == UNREAD || raw == now.raw)

        companion object {
            fun of(m: TripMark) = Mark(
                Integer.toHexString(listOf(m.note, m.startPlace, m.endPlace, m.vehicleId, m.passenger, m.tags).hashCode()) + ":" + m.note.length + ":" + m.editedAt,
                m.segments.orEmpty(), m.raw.orEmpty(),
            )
            fun of(text: String) = text.split('\n').let { Mark(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }
        }
    }

    private suspend fun noticeTrips(store: Store, joining: Boolean) {
        val deleted = db.changes().all().filter { it.deleted }.map { it.uuid }.toSet()
        // Deleted before there was anything to compare with: those are told like the ones after.
        if (joining) store.db.tx { deleted.forEach { store.db.run("INSERT OR IGNORE INTO marks(kind, id, mark) VALUES('trip', ?, '')", it) } }
        val had = store.db.list("SELECT id, mark FROM marks WHERE kind = 'trip'") { it.text(0)!! to it.text(1)!! }.toMap(HashMap())
        val total = had.size
        for (row in db.trips().marks()) {
            val was = had.remove(row.uuid)
            if (was != Mark.of(row).toString()) noteTrip(store, row, was?.let(Mark::of), joining)
        }
        // Gone here. A trigger of the database tells the ones that were deleted from ones that were lost.
        val lost = had.keys.filter { it !in deleted }
        store.db.tx {
            for (id in lost) {
                store.db.run("UPDATE fields SET seen = NULL, applied = NULL WHERE kind = 'trip' AND id = ?", id)
                store.db.run("DELETE FROM marks WHERE kind = 'trip' AND id = ?", id)
            }
        }
        val gone = had.keys.filter { it in deleted }
        val many = gone.size >= GithubBackup.MANY || gone.size >= 3 && gone.size * 2 >= total
        // Perhaps a mistake, or lost data: nothing leaves GitHub without a yes.
        if (many && !manyAllowed()) { store.set(HELD_BACK, gone.size.toString()); return }
        store.set(HELD_BACK, null)
        // Recorded and deleted before any of it was noted: nobody else needs to hear of it.
        for (id in deleted - gone.toSet()) if (trips.byUuid(id) == null) db.changes().forget(id)
        for (id in gone) {
            store.db.tx {
                store.edit(Engine.TRIP, id, TripFields.DELETED, "1")
                settled(store, Engine.TRIP, id)
            }
            db.changes().forget(id)
        }
    }

    /** Nothing waits for it any more. */
    private fun settled(store: Store, kind: String, id: String) {
        store.db.run("UPDATE fields SET seen = value, applied = clock WHERE kind = ? AND id = ?", kind, id)
        store.db.run("DELETE FROM marks WHERE kind = ? AND id = ?", kind, id)
    }

    private suspend fun noteTrip(store: Store, row: TripMark, was: Mark?, joining: Boolean) {
        val mark = Mark.of(row)
        val uuid = row.uuid
        val at = if (joining) row.editedAt else null
        val segments = if (was?.segments != mark.segments) runCatching { trips.segments(row.id) }.getOrNull() else null
        val drive = segments?.takeIf { it.isNotEmpty() }?.let(DriveRef::of)
        val raw = if (was?.raw != mark.raw && mark.raw.isNotEmpty()) runCatching { trips.raw(row.id).map(Content::raw) }.getOrNull() else null
        val rawFailed = raw == null && was?.raw != mark.raw && mark.raw.isNotEmpty()
        store.db.tx {
            val had = store.fields(Engine.TRIP, uuid)
            if (was != null && was.segments != mark.segments) again(store, uuid)
            fun note(field: String, value: String, seen: String = value, same: (String, String) -> Boolean = { a, b -> a == b }) = store.note(Engine.TRIP, uuid, field, value, at, seen, same)
            if (drive != null) {
                note(TripFields.DRIVE, drive.toString(), drive.gps) { a, b -> DriveRef.of(a)?.gps == DriveRef.of(b)?.gps }
                // Put on the roads since: no edit, but others need not do it again.
                val now = store.field(Engine.TRIP, uuid, TripFields.DRIVE)?.value?.let(DriveRef::of)
                val fit = had[TripFields.FIT]?.value?.let(DriveRef::of)?.takeIf { it.gps == drive.gps }
                if (now?.gps == drive.gps && drive.ver > maxOf(now.ver, fit?.ver ?: 0)) store.edit(Engine.TRIP, uuid, TripFields.FIT, drive.toString(), drive.gps)
                // Cut or put back here, and a line on the roads that was passed over before fits it now.
                if (now?.gps == drive.gps && fit != null && fit.ver > drive.ver) store.db.run("UPDATE fields SET applied = NULL WHERE kind = ? AND id = ? AND field = ?", Engine.TRIP, uuid, TripFields.FIT)
            }
            // What was recorded is never given up: none here means it was lost, or never came.
            if (raw != null) note(TripFields.RAW, raw.joinToString(" ")) { a, b -> a.split(' ').toSet() == b.split(' ').toSet() }
            if (row.note.isNotEmpty() || TripFields.NOTE in had) note(TripFields.NOTE, row.note)
            row.startPlace?.let { note(TripFields.START, it) }
            row.endPlace?.let { note(TripFields.END, it) }
            val vehicle = TripFields.vehicle(row.vehicleId, row.passenger)
            if (TripFields.VEHICLE in had || vehicle != NO_VEHICLE) note(TripFields.VEHICLE, vehicle)
            val tags = row.tagNames().associateBy { TripFields.TAG + Things.tagId(it) }
            for ((field, tag) in tags) note(field, tag) { a, b -> a.equals(b, ignoreCase = true) }
            for ((field, f) in had) if (field.startsWith(TripFields.TAG) && field !in tags && !f.seen.isNullOrEmpty()) note(field, "")
            if (TripFields.SOURCE !in had) store.note(Engine.TRIP, uuid, TripFields.SOURCE, store.device, if (joining) 0 else null)
            // Deleted before, and brought back by Undo.
            had[TripFields.DELETED]?.let { if (it.value == "1" && !it.waiting) { store.edit(Engine.TRIP, uuid, TripFields.DELETED, "0"); store.again(Engine.TRIP, uuid) } }
            // A drive that cannot be read now is looked at again.
            val kept = Mark(mark.light, if (was?.segments != mark.segments && drive == null) UNREAD else mark.segments, if (rawFailed) UNREAD else mark.raw)
            store.db.run("INSERT OR REPLACE INTO marks(kind, id, mark) VALUES('trip', ?, ?)", uuid, kept.toString())
        }
    }

    // ---- What is kept with the trips ----

    /** Nobody edits these: another device's with the same worth is as good as the one here, and is not sent again. */
    private fun asGood(a: String, b: String): Boolean {
        val x = ExtraRef.of(a) ?: return false
        val y = ExtraRef.of(b) ?: return false
        return x.state == y.state && x.version == y.version && x.from == y.from && x.to == y.to && (x.again == 0L) == (y.again == 0L)
    }

    /** The trip was cut or put back: what another device knows of it, passed over when it did not fit, may fit now. */
    private fun again(store: Store, uuid: String) = Extras.KINDS.forEach { store.db.run("UPDATE fields SET applied = NULL WHERE kind = ? AND id = ?", Engine.EXTRA, ExtraRef.id(uuid, it)) }

    private suspend fun noticeExtras(store: Store, joining: Boolean) {
        val had = store.db.list("SELECT id, mark FROM marks WHERE kind = 'extra'") { it.text(0)!! to it.text(1)!! }.toMap(HashMap())
        for (m in extras.marks()) {
            val id = ExtraRef.id(m.uuid, m.kind)
            val mark = m.id.toString()
            // A drive this phone cannot read says nothing to the others.
            if (had.remove(id) == mark || m.state == Extras.UNREADABLE) continue
            val ref = runCatching { extras.row(m.id) }.getOrNull()?.let { ExtraRef.of(it) } ?: continue
            store.db.tx {
                store.note(Engine.EXTRA, id, ExtraRef.FIELD, ref.toString(), if (joining) m.fetchedAt else null, ref.toString(), ::asGood)
                store.db.run("INSERT OR REPLACE INTO marks(kind, id, mark) VALUES('extra', ?, ?)", id, mark)
            }
        }
        // Gone with their trip, whose deletion is told by itself.
        store.db.tx { had.keys.forEach { store.db.run("DELETE FROM marks WHERE kind = 'extra' AND id = ?", it) } }
    }

    private suspend fun takeExtra(store: Store, id: String, content: (String) -> String?): Taken {
        val (uuid, kind) = id.split('/', limit = 2).takeIf { it.size == 2 } ?: return Taken.LATER
        val field = store.field(Engine.EXTRA, id, ExtraRef.FIELD) ?: return Taken.LATER
        // Not known to this version, or its trip is not here (yet): it stays where it is.
        val ref = ExtraRef.of(field.value)?.takeIf { kind in Extras.KINDS } ?: return Taken.LATER
        val trip = trips.byUuid(uuid) ?: return Taken.LATER
        if (wanted(trip, kind, ref)) {
            val json = ref.body?.let { content(it) ?: return Taken.LATER }
            json?.let { ExtraForm.check(kind, it) }
            extras.take(trip.id, listOf(ref.saved(kind, json)))
        }
        val row = db.extras().one(trip.id, kind)
        store.db.tx {
            store.seen(Engine.EXTRA, id, ExtraRef.FIELD, field.value, field.clock)
            if (row != null && row.state != Extras.WAITING) store.db.run("INSERT OR REPLACE INTO marks(kind, id, mark) VALUES('extra', ?, ?)", id, row.id.toString())
            // What is known of the trip as it was cut for a while came last, and says less than what is here: told again.
            val mine = row?.let { runCatching { ExtrasStore.saved(it) }.getOrNull() }?.takeIf { it.state == Extras.DONE || it.state == Extras.NOTHING }
            if (mine != null && mine.fits(trip.startTime, trip.endTime) && !ref.saved(kind, null).fits(trip.startTime, trip.endTime)) store.edit(Engine.EXTRA, id, ExtraRef.FIELD, ExtraRef.of(mine).toString())
        }
        return Taken.DONE
    }

    private suspend fun wanted(trip: com.canis.hejje.data.db.TripEntity, kind: String, ref: ExtraRef): Boolean {
        val here = db.extras().one(trip.id, kind)?.let { Saved(it.kind, it.state, it.source, it.fetchedAt, it.version, it.fromTime, it.toTime, it.again) }
        return Extras.better(ref.saved(kind, null), here, trip.startTime, trip.endTime)
    }

    // ---- Places, vehicles and the like ----

    /** One kind of thing: how to list it, its lasting id, and how to write it. */
    private inner class Shelf<T : Any>(
        val kind: String, val serializer: KSerializer<T>, val all: suspend () -> List<Pair<Long, T>>,
        /** Its id. [numbered]: made from its coordinates, so it is kept with the row it belongs to. */
        val id: (T) -> String, val numbered: Boolean, val time: (T) -> String,
        val put: suspend (Long?, T) -> Long, val remove: suspend (Long, T) -> Unit, val title: (T) -> String,
        /** Deleting one elsewhere is asked about here; the others stay. */
        val asks: Boolean = true,
    ) {
        suspend fun here(store: Store): Map<String, Pair<Long, T>> {
            if (!numbered) return all().associateBy { id(it.second) }
            val known = store.db.list("SELECT local, id FROM local_ids WHERE kind = ?", kind) { it.long(0) to it.text(1)!! }.toMap()
            val used = known.values.toHashSet()
            return all().associate { (local, v) ->
                val gid = known[local] ?: id(v).let { own ->
                    val free = own !in used && store.field(kind, own, TripFields.DELETED).let { it == null || it.value != "1" || it.waiting }
                    (if (free) own else Store.newDevice()).also {
                        used += it
                        store.db.run("INSERT OR REPLACE INTO local_ids(kind, local, id) VALUES(?, ?, ?)", kind, local, it)
                    }
                }
                gid to (local to v)
            }
        }

        suspend fun notice(store: Store, joining: Boolean, times: Map<String, Long>) {
            val here = here(store)
            store.db.tx {
                val had = store.db.list("SELECT id FROM marks WHERE kind = ?", kind) { it.text(0)!! }.toHashSet()
                for ((gid, item) in here) {
                    val at = if (joining) times[time(item.second)] ?: 0L else null
                    Things.fields(serializer, item.second).forEach { (k, v) -> store.note(kind, gid, k, v, at, v, Things::same) }
                    val known = had.remove(gid)
                    // Brought back, or made anew with the same id.
                    if (asks || !known) store.field(kind, gid, TripFields.DELETED)?.let { if (it.value == "1" && !it.waiting) store.edit(kind, gid, TripFields.DELETED, "0") }
                    if (!known) store.db.run("INSERT OR REPLACE INTO marks(kind, id, mark) VALUES(?, ?, '')", kind, gid)
                }
                for (gid in had) {
                    store.edit(kind, gid, TripFields.DELETED, "1")
                    settled(store, kind, gid)
                    store.db.run("DELETE FROM local_ids WHERE kind = ? AND id = ?", kind, gid)
                }
            }
        }

        suspend fun take(store: Store, gid: String): Taken {
            val fields = store.fields(kind, gid)
            val item = here(store)[gid]
            if (fields[TripFields.DELETED]?.value == "1") {
                if (item != null && asks) return Taken.LATER
                if (item != null) {
                    // Not asked about, so not done: it stays here, and is not sent back either.
                    store.db.run("UPDATE fields SET applied = clock, seen = coalesce(seen, value) WHERE kind = ? AND id = ?", kind, gid)
                    return Taken.DONE
                }
                settled(store, kind, gid)
                return Taken.DONE
            }
            if (item != null && Things.fields(serializer, item.second).any { (k, v) -> fields[k]?.seen?.let { !Things.same(it, v) } == true }) return Taken.LATER
            val v = Things.of(serializer, fields.filterKeys { it != TripFields.DELETED }.mapValues { it.value.value }) ?: return Taken.LATER
            val local = put(item?.first, v)
            val now = here(store).let { h -> h[gid] ?: all().first { it.first == local } }
            store.db.tx {
                if (numbered) store.db.run("INSERT OR REPLACE INTO local_ids(kind, local, id) VALUES(?, ?, ?)", kind, local, gid)
                store.db.run("INSERT OR REPLACE INTO marks(kind, id, mark) VALUES(?, ?, '')", kind, gid)
                val texts = Things.fields(serializer, now.second)
                // A property a newer Hejje added is kept, and waits until this one knows it.
                fields.forEach { (k, f) -> if (k in texts || k == TripFields.DELETED) store.seen(kind, gid, k, texts[k] ?: f.value, f.clock) }
            }
            return Taken.DONE
        }

        suspend fun waiting(store: Store): Map<String, String> {
            if (!asks) return emptyMap()
            val asked = asked(store, kind)
            return if (asked.isEmpty()) emptyMap() else here(store).filterKeys { it in asked }.mapValues { title(it.value.second) }
        }

        suspend fun delete(store: Store, ids: Set<String>) = here(store).filterKeys { it in ids }.forEach { (gid, item) ->
            remove(item.first, item.second)
            store.db.tx { settled(store, kind, gid); store.db.run("DELETE FROM local_ids WHERE kind = ? AND id = ?", kind, gid) }
        }
    }

    private suspend fun vehicles() = settings.data.first().vehicles
    private suspend fun garage(list: List<Vehicle>) = settings.import(mapOf(SyncMeta.VEHICLES to Garage.encode(list)))

    private val zones = Shelf(
        Things.ZONE, BackupZone.serializer(), { db.zones().all().map { it.id to BackupZone(it.name, it.lat, it.lon, it.radiusM, it.icon, it.hide, it.tag, it.rating, it.purpose) } },
        { Things.zoneId(it.lat, it.lon, it.radiusM) }, true, { "z:" + SyncMeta.zoneKey(it) },
        { local, z -> db.zones().upsert(ZoneEntity(local ?: 0, z.name, z.lat, z.lon, z.radiusM, z.icon, z.hide, z.tag, z.rating, z.purpose)) }, { local, _ -> db.zones().delete(local) }, { it.name },
    )
    private val roads = Shelf(
        Things.ROAD, BackupRoadSegment.serializer(), { db.roadSegments().all().map { it.id to BackupRoadSegment(it.name, it.aLat, it.aLon, it.bLat, it.bLon) } },
        { Things.roadId(it.aLat, it.aLon, it.bLat, it.bLon) }, true, { "r:" + SyncMeta.roadKey(it) },
        { local, r ->
            val made = local?.let { l -> db.roadSegments().all().firstOrNull { it.id == l }?.createdAt } ?: System.currentTimeMillis()
            db.roadSegments().upsert(RoadSegmentEntity(local ?: 0, r.name, r.aLat, r.aLon, r.bLat, r.bLon, made))
        }, { local, _ -> db.roadSegments().delete(local) }, { it.name },
    )
    private val sightings = Shelf(
        Things.SIGHTING, BackupSighting.serializer(), { db.sightings().all().map { it.id to BackupSighting(it.kind, it.name, it.count, it.lat, it.lon, it.time, it.createdAt) } },
        SyncMeta::sightingKey, false, { "s:" + SyncMeta.sightingKey(it) },
        { local, s -> db.sightings().upsert(SightingEntity(local ?: 0, s.kind, s.name, s.count, s.lat, s.lon, s.time, s.createdAt)) }, { local, _ -> db.sightings().delete(local) },
        { it.name ?: it.kind.lowercase().replace('_', ' ') },
    )
    private val views = Shelf(
        Things.VIEW, BackupView.serializer(), { db.savedViews().all().map { it.id to BackupView(it.uuid, it.kind, it.name, it.body, it.createdAt, it.editedAt) } },
        { it.uuid }, false, { "w:" + it.uuid },
        { local, v -> db.savedViews().upsert(SavedViewEntity(local ?: 0, v.uuid, v.kind, v.name, v.body, v.createdAt, v.editedAt)) }, { _, v -> db.savedViews().delete(v.uuid) }, { it.name },
    )
    private val moments = Shelf(
        Things.MOMENT, BackupMoment.serializer(), { db.moments().all().map { it.id to it.packed() } }, { it.uuid }, false, { "m:" + it.uuid },
        { local, m -> db.moments().upsert(m.entity(local ?: 0)) }, { _, m -> db.moments().delete(m.uuid) }, { it.name.ifBlank { it.kind } },
    )
    private val routes = Shelf(
        Things.ROUTE, BackupRoute.serializer(), { db.routes().all().map { it.id to it.packed() } }, { it.uuid }, false, { "t:" + it.uuid },
        { local, r -> db.routes().upsert(r.entity(local ?: 0)) }, { _, r -> db.routes().delete(r.uuid) }, { it.name }, asks = false,
    )
    private val garage = Shelf(
        // A garage nobody filled in says nothing about the first vehicle.
        Things.VEHICLE, Vehicle.serializer(), { vehicles().filter { it != Vehicle.DEFAULT }.map { it.id to it } }, { it.id.toString() }, false, { "v:" + it.id },
        { _, v -> garage(vehicles().let { l -> if (l.any { it.id == v.id }) l.map { if (it.id == v.id) v else it } else l + v }); v.id }, { _, _ -> }, { it.name }, asks = false,
    )
    private val shelves = listOf(garage, zones, roads, sightings, views, moments, routes)

    private suspend fun noticeThings(store: Store, joining: Boolean) {
        val times = if (joining) editTimes() + db.savedViews().all().associate { "w:" + it.uuid to it.editedAt } + db.moments().all().associate { "m:" + it.uuid to it.editedAt } + db.routes().all().associate { "t:" + it.uuid to it.editedAt } else emptyMap()
        shelves.forEach { it.notice(store, joining, times) }
        val tags = db.trips().tags().map { it.name }
        val s = settings.data.first()
        val all = settings.export(s)
        store.db.tx {
            tags.forEach { store.note(Things.TAG, Things.tagId(it), "name", it, 0) { a, b -> a.equals(b, ignoreCase = true) } }
            if (s.adapters.isNotEmpty()) store.note(Things.ADAPTERS, "all", "list", all.getValue(ADAPTERS), if (joining) times["o:$ADAPTERS"] ?: 0 else null)
            store.edit(Things.DEVICE, store.device, "name", name)
            store.edit(Things.DEVICE, store.device, "app", app)
            store.edit(Things.DEVICE, store.device, "settings", HejjeJson.encodeToString(TEXTS, (all - SyncMeta.VEHICLES - ADAPTERS).toSortedMap()))
        }
    }

    // ---- Sending ----

    private var last: Pair<String, List<Segment>>? = null
    private var lastRaw: Pair<String, List<TripRaw>>? = null

    override suspend fun content(store: Store, trip: String, blob: String): String? {
        if ('/' in trip) {
            val (uuid, kind) = trip.split('/', limit = 2)
            return runCatching { trips.byUuid(uuid)?.let { t -> db.extras().one(t.id, kind) }?.let { extras.row(it.id) }?.body?.takeIf { Content.extra(it) == blob } }.getOrNull()
        }
        val id = trips.byUuid(trip)?.id ?: return null
        return runCatching {
            if (blob.startsWith("r")) {
                val key = "$trip ${db.trips().mark(trip)?.raw}"
                (lastRaw?.takeIf { it.first == key } ?: (key to trips.raw(id)).also { lastRaw = it }).second.firstOrNull { Content.raw(it) == blob }?.let(Content::encode)
            } else {
                val key = "$trip ${db.trips().mark(trip)?.segments}"
                val segments = (last?.takeIf { it.first == key } ?: (key to trips.segments(id)).also { last = it }).second
                val ref = DriveRef.of(segments)
                // Put on the roads since it was noted: as the GPS recorded it, it is still in there.
                if (ref.body == blob) Content.encode(segments) else if (ref.gps == blob) Content.encode(segments.map(RoadSnap::gps)) else null
            }
        }.getOrNull()
    }

    override fun dropped(store: Store, kind: String, id: String) {
        if (kind == Engine.EXTRA) store.db.run("DELETE FROM marks WHERE kind = 'extra' AND id = ?", id)
        else store.db.one("SELECT mark FROM marks WHERE kind = 'trip' AND id = ?", id) { Mark.of(it.text(0)!!) }
            ?.let { store.db.run("UPDATE marks SET mark = ? WHERE kind = 'trip' AND id = ?", Mark(it.light, "", it.raw).toString(), id) }
    }

    override suspend fun renew(store: Store, trip: String) {
        val id = trips.byUuid(trip)?.id ?: return
        val ref = runCatching { trips.segments(id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(DriveRef::of) ?: return
        if (store.field(Engine.TRIP, trip, TripFields.DRIVE)?.value?.let(DriveRef::of)?.gps == ref.gps) store.edit(Engine.TRIP, trip, TripFields.DRIVE, ref.toString(), ref.gps)
    }

    // ---- Taking over ----

    private class Want(val drive: DriveRef?, val raw: List<String>)

    /** The drive that belongs here, on the roads when that is known. */
    private suspend fun want(f: Map<String, Field>): Want {
        val drive = f[TripFields.DRIVE]?.value?.let(DriveRef::of)
        val fit = f[TripFields.FIT]?.value?.let(DriveRef::of)
        val best = if (drive != null && fit != null && fit.gps == drive.gps && fit.ver > drive.ver && settings.data.first().followRoads) fit else drive
        return Want(best, f[TripFields.RAW]?.value.orEmpty().split(' ').filter { it.isNotEmpty() })
    }

    /** Which two drives were found to be the same. */
    private fun together(store: Store, f: Map<String, Field>, other: String) = f[TripFields.DRIVE]?.clock + " " + store.field(Engine.TRIP, other, TripFields.DRIVE)?.seen

    /** The one it was put aside for is still here. */
    private suspend fun aside(store: Store, id: String, f: Map<String, Field>): Boolean {
        val (other, clock) = store.db.one("SELECT other, clock FROM aside WHERE id = ?", id) { it.text(0)!! to it.text(1)!! } ?: return false
        // Either one cut or joined since: looked at again.
        return clock == together(store, f, other) && f[TripFields.SEPARATE]?.value != "1" && store.field(Engine.TRIP, other, TripFields.SEPARATE)?.value != "1" && trips.byUuid(other) != null
    }

    /** Deleted here with many others, and not confirmed yet: it does not come back by itself. */
    private fun deletedHere(store: Store, id: String) = store.db.count("SELECT count(*) FROM marks WHERE kind = 'trip' AND id = ?", id) > 0

    /** Nothing for a trip here that cannot be read: it must not keep the others from coming in. */
    private suspend fun read(id: Long): List<Segment> = runCatching { trips.segments(id) }.getOrNull().orEmpty()

    /** Which parts of the drive here are to be replaced. */
    private suspend fun stale(id: Long, f: Map<String, Field>, w: Want): Pair<Boolean, Boolean> {
        val drive = f[TripFields.DRIVE]
        val fit = f[TripFields.FIT]
        val newDrive = w.drive != null && drive != null && drive.waiting && drive.seen != w.drive.gps ||
            w.drive != null && (fit?.waiting == true || drive?.waiting == true) && w.drive.ver > 0 && read(id).let { s -> s.isNotEmpty() && s.minOf { it.data.roads?.ver ?: 0 } < w.drive.ver }
        val raw = f[TripFields.RAW]
        return newDrive to (raw?.waiting == true && raw.seen?.split(' ')?.toSet() != w.raw.toSet())
    }

    override suspend fun needs(store: Store, trip: String): Set<String> {
        if ('/' in trip) {
            val (uuid, kind) = trip.split('/', limit = 2)
            val ref = store.field(Engine.EXTRA, trip, ExtraRef.FIELD)?.value?.let(ExtraRef::of) ?: return emptySet()
            val here = trips.byUuid(uuid) ?: return emptySet()
            return if (kind in Extras.KINDS && wanted(here, kind, ref)) setOfNotNull(ref.body) else emptySet()
        }
        val f = store.fields(Engine.TRIP, trip)
        if (f[TripFields.DELETED]?.value == "1") return emptySet()
        val w = want(f)
        val here = trips.byUuid(trip)
        if (here == null) return if (w.drive == null || deletedHere(store, trip) || aside(store, trip, f)) emptySet() else (w.raw + w.drive.body).toSet()
        val (drive, raw) = stale(here.id, f, w)
        return ((if (raw) w.raw else emptyList()) + listOfNotNull(w.drive?.body?.takeIf { drive })).toSet()
    }

    override suspend fun take(store: Store, kind: String, id: String, content: (String) -> String?): Taken {
        shelves.firstOrNull { it.kind == kind }?.let { return it.take(store, id) }
        return when (kind) {
            Engine.TRIP -> takeTrip(store, id, content)
            Engine.EXTRA -> takeExtra(store, id, content)
            Things.TAG -> { store.field(kind, id, "name")?.let { if (store.field(kind, id, TripFields.DELETED)?.value != "1") trips.createTag(it.value) }; settled(store, kind, id); Taken.DONE }
            Things.ADAPTERS -> {
                // Kept when this phone already has some.
                store.field(kind, id, "list")?.let { settings.import(mapOf(ADAPTERS to it.value)) }
                val now = settings.data.first()
                store.field(kind, id, "list")?.let { store.seen(kind, id, "list", if (now.adapters.isEmpty()) it.value else settings.export(now).getValue(ADAPTERS), it.clock) }
                Taken.DONE
            }
            else -> { settled(store, kind, id); Taken.DONE }
        }
    }

    private suspend fun takeTrip(store: Store, uuid: String, content: (String) -> String?): Taken {
        val f = store.fields(Engine.TRIP, uuid)
        val here = trips.byUuid(uuid)
        val before = db.trips().mark(uuid)?.let(Mark::of)
        if (f[TripFields.DELETED]?.value == "1") {
            if (here != null) return Taken.LATER // asked first
            store.db.tx { settled(store, Engine.TRIP, uuid); store.db.run("DELETE FROM aside WHERE id = ?", uuid) }
            return Taken.DONE
        }
        val w = want(f)
        val drive = w.drive ?: return Taken.LATER
        fun segments() = content(drive.body)?.let(Content::decode)?.filter { it.end > it.start }
        fun raw(): List<TripRaw>? = w.raw.map { Content.decodeRaw(content(it) ?: return null) }
        val (vehicle, passenger) = TripFields.vehicleOf(f[TripFields.VEHICLE]?.value)
        val note = f[TripFields.NOTE]?.value.orEmpty()
        val start = f[TripFields.START]?.value
        val end = f[TripFields.END]?.value
        val tags = TripFields.tags(f)
        // The drive here stayed, even if its rows were written anew (another vehicle).
        var stayed = here != null
        val editedAt = f.filterKeys { it != TripFields.START && it != TripFields.END && it != TripFields.FIT && it != TripFields.SOURCE }.values.maxOf { Clock.ms(it.clock) }
        if (here == null) {
            if (deletedHere(store, uuid)) return Taken.LATER
            if (aside(store, uuid, f)) return Taken.ASIDE
            val segs = segments() ?: return Taken.LATER
            if (segs.isEmpty()) { settled(store, Engine.TRIP, uuid); return Taken.DONE }
            val pieces = raw() ?: return Taken.LATER
            twin(store, uuid, f, segs)?.let { other ->
                store.db.run("INSERT OR REPLACE INTO aside(id, other, clock) VALUES(?, ?, ?)", uuid, other, together(store, f, other))
                return Taken.ASIDE
            }
            trips.insertTrip(uuid, segs, note, start, end, tags, vehicle, passenger, editedAt, pieces)
        } else {
            val row = db.trips().mark(uuid) ?: return Taken.LATER
            if (store.db.one("SELECT mark FROM marks WHERE kind = 'trip' AND id = ?", uuid) { Mark.of(it.text(0)!!) }?.same(Mark.of(row)) != true) return Taken.LATER // edited this very moment
            val (newDrive, newRaw) = stale(here.id, f, w)
            stayed = !newDrive
            if (newDrive || newRaw || f[TripFields.VEHICLE]?.waiting == true) {
                // What cannot be read here is not written over.
                val segs = (if (newDrive) segments() else runCatching { trips.segments(here.id) }.getOrNull())?.takeIf { it.isNotEmpty() } ?: return Taken.LATER
                val pieces = (if (newRaw) raw() else runCatching { trips.raw(here.id) }.getOrNull()) ?: return Taken.LATER
                trips.applyFromBackup(uuid, segs, note, start ?: here.startPlace, end ?: here.endPlace, tags, if (TripFields.VEHICLE in f) vehicle else here.vehicleId, if (TripFields.VEHICLE in f) passenger else here.passenger, editedAt, pieces)
            } else trips.applyLight(uuid, note, start ?: here.startPlace, end ?: here.endPlace, tags, editedAt)
        }
        val otherFit = f[TripFields.FIT]?.let { it.waiting && DriveRef.of(it.value)?.gps != f[TripFields.DRIVE]?.value?.let(DriveRef::of)?.gps } == true
        val row = db.trips().mark(uuid) ?: return Taken.LATER
        // Still not readable, as long as nothing took its place.
        val mark = Mark.of(row).let { m -> store.db.one("SELECT mark FROM marks WHERE kind = 'trip' AND id = ?", uuid) { Mark.of(it.text(0)!!) }?.takeIf { here != null && m.segments == before?.segments && m.raw == before.raw }?.let { Mark(m.light, it.segments, it.raw) } ?: m }
            // The same drive as here, after others in between: that it is on the roads here was perhaps never told. Looked at again.
            // So it is when the line on the roads that was told last is for the drive as it was cut for a while.
            .let { if (stayed && (f[TripFields.DRIVE]?.waiting == true || otherFit)) Mark(it.light, "", it.raw) else it }
        db.changes().forget(uuid)
        store.db.tx {
            store.db.run("DELETE FROM aside WHERE id = ?", uuid)
            if (mark.segments != before?.segments) again(store, uuid)
            for ((k, x) in store.fields(Engine.TRIP, uuid)) store.seen(Engine.TRIP, uuid, k, if (k == TripFields.DRIVE || k == TripFields.FIT) DriveRef.of(x.value)?.gps else x.value, x.clock)
            store.db.run("INSERT OR REPLACE INTO marks(kind, id, mark) VALUES('trip', ?, ?)", uuid, mark.toString())
        }
        return Taken.DONE
    }

    /** A trip here that is the same drive from another device. */
    private suspend fun twin(store: Store, uuid: String, f: Map<String, Field>, segs: List<Segment>): String? {
        if (f[TripFields.SEPARATE]?.value == "1") return null
        val start = segs.minOf { it.start }
        val end = segs.maxOf { it.end }
        return db.trips().during(start, end).firstOrNull { o ->
            o.uuid != uuid && SameDrive.shareTime(start, end, o.startTime, o.endTime) && store.field(Engine.TRIP, o.uuid, TripFields.SEPARATE)?.value != "1" &&
                trips.byUuid(o.uuid)?.let { read(it.id) }.orEmpty().let { SameDrive.likely(segs, it) && !SameDrive.holdsMore(segs, it) }
        }?.uuid
    }

    // ---- Deletions made elsewhere ----

    /** What another device deleted and is still here, with names to ask by. */
    suspend fun asked(store: Store, title: suspend (String) -> String): PendingDeletes = PendingDeletes(
        asked(store, Engine.TRIP).filter { trips.byUuid(it) != null }.associateWith { title(it) },
        zones.waiting(store), roads.waiting(store), sightings.waiting(store), views.waiting(store), store.get(HELD_BACK)?.toInt() ?: 0, moments.waiting(store),
    )

    suspend fun confirm(store: Store, p: PendingDeletes) {
        for (id in p.trips.keys) {
            // Asked about what is deleted there: brought back meanwhile, it stays.
            if (store.field(Engine.TRIP, id, TripFields.DELETED)?.value != "1") continue
            trips.byUuid(id)?.let { trips.delete(it.id) }
            settled(store, Engine.TRIP, id)
            db.changes().forget(id)
        }
        zones.delete(store, p.zones.keys); roads.delete(store, p.roads.keys); sightings.delete(store, p.sightings.keys); views.delete(store, p.views.keys); moments.delete(store, p.moments.keys)
    }

    fun keep(store: Store, p: PendingDeletes) {
        for ((kind, ids) in listOf(Engine.TRIP to p.trips, Things.ZONE to p.zones, Things.ROAD to p.roads, Things.SIGHTING to p.sightings, Things.VIEW to p.views, Things.MOMENT to p.moments)) {
            ids.keys.forEach { store.edit(kind, it, TripFields.DELETED, "0") }
        }
    }

    /** The trips deleted here come back from what is known of them. */
    suspend fun bringBack(store: Store) {
        db.changes().all().filter { it.deleted }.forEach { db.changes().done(it.uuid, it.id) }
        store.set(HELD_BACK, null)
        notice(store)
    }

    companion object {
        /** Set once everything here was noted for the first time. */
        const val JOINED = "joined"
        const val HELD_BACK = "heldBack"
        private const val UNREAD = "?"
        private const val LAST_IDS = "lastIds"
        private const val ADAPTERS = "obdAdapters"
        private const val NO_VEHICLE = "- 0"
        private val TEXTS = MapSerializer(String.serializer(), String.serializer())

        private fun asked(store: Store, kind: String): Set<String> =
            store.db.list("SELECT id FROM fields WHERE kind = ? AND field = 'deleted' AND value = '1' AND applied IS NOT clock", kind) { it.text(0)!! }.toSet()

        /** Trips here whose drive or recording cannot be read, and so cannot be sent. */
        fun unreadable(store: Store): Int =
            store.db.list("SELECT id, mark FROM marks WHERE kind = 'trip' AND instr(mark, char(10) || '?') > 0") { it.text(0)!! to Mark.of(it.text(1)!!) }
                .filter { (_, m) -> m.segments == UNREAD || m.raw == UNREAD }.map { it.first }.plus(store.missing).toSet().size

        /** Drives another device recorded too: how many are kept in the repository only. */
        fun twins(store: Store): Int = store.db.count("SELECT count(*) FROM aside").toInt()
    }
}
