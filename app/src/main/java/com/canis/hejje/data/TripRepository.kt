package com.canis.hejje.data

import androidx.room.withTransaction
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.SegmentEntity
import com.canis.hejje.data.db.TagEntity
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripExtraEntity
import com.canis.hejje.data.db.TripRawEntity
import com.canis.hejje.data.db.TripTagEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Joining
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.TripEditor
import com.canis.hejje.domain.TripRaw
import com.canis.hejje.domain.TripTrack
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.obd.FuelScale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Everything needed to put a trip back exactly as it was. */
class TripBundle(val trip: TripEntity, val segments: List<SegmentEntity>, val tagIds: List<Long>, val raw: List<TripRawEntity> = emptyList(), val extras: List<TripExtraEntity> = emptyList())

/** How to reverse an edit: remove what it created and restore what it changed. */
class Undo(val restore: List<TripBundle>, val remove: List<Long> = emptyList())

/**
 * @param garage the vehicles trips can belong to; a trip's stats are worked out for its vehicle
 *   (speed bands, hard-event thresholds).
 */
class TripRepository(
    // Whoever changes a trip reads and writes it in one transaction: a note, the places found for a trip and the
    // roads it was put on may all be saved at the same moment, and none may undo another.
    private val db: HejjeDb,
    /** A vehicle's engine settings, for working out fuel from what was recorded. */
    private val car: (Long?, Long) -> com.canis.hejje.obd.CarSetup? = { _, _ -> null },
    private val garage: () -> List<Vehicle> = { listOf(Vehicle.DEFAULT) },
) {
    private val dao = db.trips()

    val trips: Flow<List<TripWithTags>> = dao.observeTrips()
    val tags: Flow<List<TagEntity>> = dao.observeTags()

    fun observeTrip(id: Long): Flow<TripWithTags?> = dao.observeTrip(id)

    suspend fun trip(id: Long): TripEntity? = dao.trip(id)

    suspend fun latest(): TripEntity? = dao.latest()

    suspend fun all(): List<TripEntity> = dao.all()

    suspend fun segments(tripId: Long): List<Segment> = withContext(Dispatchers.Default) {
        dao.segments(tripId).map(Codec::toSegment)
    }

    /** The trip's segments as the GPS recorded them (for cutting: the road line is worked out again after). */
    private suspend fun gpsSegments(tripId: Long): List<Segment> = segments(tripId).map(com.canis.hejje.domain.roads.RoadSnap::gps)

    /** Called after a trip's segments change, to match them to the roads again. */
    var afterEdit: (() -> Unit)? = null

    /**
     * Replaces a trip's segments with ones put on (or taken off) the roads; its stats are worked
     * out again. Notes, tags, places and vehicle stay. False when the trip changed meanwhile.
     */
    suspend fun replaceSegments(id: Long, segments: List<Segment>): Boolean = db.withTransaction {
        val before = bundle(id) ?: return@withTransaction false
        if (before.segments.size != segments.size || before.segments.zip(segments).any { (a, b) -> a.startTime != b.start || a.endTime != b.end }) return@withTransaction false
        save(before.trip, before.trip.uuid, segments)
        dao.trip(id)?.let { dao.update(it.copy(startPlace = before.trip.startPlace, endPlace = before.trip.endPlace)) }
        true
    }

    /**
     * Has [work] put a trip's segments on the roads (or take them off) and saves what comes back. That may take minutes:
     * whatever wrote the segments anew meanwhile (another vehicle's fuel, a cut) stays, and [work] is asked again.
     */
    suspend fun changeRoads(id: Long, work: suspend (List<Segment>) -> List<Segment>): Boolean {
        repeat(3) {
            val rows = dao.segments(id)
            val out = work(withContext(Dispatchers.Default) { rows.map { readable(it) ?: return@withContext null } } ?: return false)
            // Segments are never changed in place: the same rows are the same segments.
            val saved = db.withTransaction { if (dao.segments(id).map { it.id } != rows.map { it.id }) null else replaceSegments(id, out) }
            if (saved != null) return saved
        }
        return false
    }

    /** Whether all that is kept of a trip can be read. */
    suspend fun whole(id: Long): Boolean = withContext(Dispatchers.Default) {
        dao.segments(id).let { s -> s.isNotEmpty() && s.all { readable(it) != null } } && db.tripRaw().of(id).all { readable(it) != null }
    }

    private fun readable(e: TripRawEntity): TripRaw? = runCatching { Codec.toRaw(e) }.getOrNull()

    /**
     * Puts back from a copy ([segments], [raw]) what cannot be read here, and only that: the rest of the trip stays as it
     * is. The damaged bytes are first kept as files in [aside]. False when the copy has nothing for it.
     */
    suspend fun repair(id: Long, segments: List<Segment>, raw: List<TripRaw>, aside: java.io.File): Boolean = db.withTransaction {
        val trip = dao.trip(id) ?: return@withTransaction false
        val rows = dao.segments(id)
        val bad = rows.filter { readable(it) == null }
        val drive = when {
            bad.isEmpty() && rows.isNotEmpty() -> null
            bad.size == rows.size -> segments
            // Some of it can be read, and may have been cut since the copy was made.
            else -> rows.map { r -> readable(r) ?: segments.firstOrNull { it.start == r.startTime && it.end == r.endTime } }.takeIf { null !in it }?.filterNotNull()
        }?.takeIf { it.isNotEmpty() }
        val pieces = db.tripRaw().of(id)
        val found = pieces.filter { readable(it) == null }.mapNotNull { p -> raw.firstOrNull { it.start == p.startTime }?.let { p to it } }.toMap()
        if (drive == null && found.isEmpty()) return@withTransaction false
        if (drive != null) bad.forEach { keep(aside, "${trip.uuid}-drive-${it.startTime}", it.data) }
        found.keys.forEach { keep(aside, "${trip.uuid}-raw-${it.startTime}", it.data) }
        if (drive != null) {
            save(trip, trip.uuid, drive)
            dao.trip(id)?.let { dao.update(it.copy(startPlace = trip.startPlace, endPlace = trip.endPlace)) }
        }
        if (found.isNotEmpty()) {
            db.tripRaw().delete(id)
            db.tripRaw().insert(pieces.map { p -> found[p]?.let { Codec.toEntity(id, it) } ?: TripRawEntity(0, id, p.startTime, p.data) })
        }
        true
    }

    /** Written through to the disk before anything takes its place. */
    private fun keep(dir: java.io.File, name: String, data: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException("Cannot write")
        val file = generateSequence(1) { it + 1 }.map { java.io.File(dir, if (it == 1) name else "$name-$it") }.first { !it.exists() || it.readBytes().contentEquals(data) }
        if (!file.exists()) file.outputStream().use { it.write(data); it.fd.sync() }
    }

    /**
     * Ids of the trips with a segment not yet matched to the roads (newest first). Segments in [done]
     * are known to be matched and not read again; [checked] gets the ids to pass next time.
     */
    suspend fun needingRoads(done: Set<Long> = emptySet(), checked: (Set<Long>) -> Unit = {}): List<Long> = withContext(Dispatchers.Default) {
        val now = HashSet<Long>()
        val need = sortedSetOf<Long>()
        for (k in dao.segmentKeys()) {
            if (k.id !in done) {
                val s = dao.segment(k.id) ?: continue
                // One that cannot be read is skipped: it must not keep the others waiting.
                val read = runCatching { Codec.toSegment(s) }.getOrNull() ?: continue
                if (com.canis.hejje.domain.roads.RoadSnap.needs(read)) { need += k.tripId; continue }
            }
            now += k.id
        }
        checked(now)
        need.sortedDescending()
    }

    /** Ids of the trips with a segment on the roads. */
    suspend fun onRoads(): List<Long> = withContext(Dispatchers.Default) {
        dao.allSegments().groupBy { it.tripId }
            .filter { (_, rows) -> rows.any { readable(it)?.data?.roads?.gpsRoute != null } }
            .keys.sortedDescending()
    }

    /** A number for each trip that is another once any piece of it is. */
    suspend fun pieces(): Map<Long, Long> = HashMap<Long, Long>().apply { for (k in db.tripRaw().pieces()) merge(k.tripId, (k.id * -7046029254386353131L).let { it xor (it ushr 29) }, Long::plus) }

    private fun readable(e: SegmentEntity): Segment? = runCatching { Codec.toSegment(e) }.getOrNull()

    private val tracksLock = kotlinx.coroutines.sync.Mutex()
    /** The segments read last, by id; the phone may take the memory back. */
    private var tracksRead = java.lang.ref.SoftReference<Map<Long, Segment>>(null)

    /** Every trip's recorded pieces, newest trip first (for measuring stretches). One copy for all who ask; only what changed is read again. */
    suspend fun tracks(): List<TripTrack> = withContext(Dispatchers.Default) {
        tracksLock.withLock {
            val keys = dao.segmentKeys()
            val have = tracksRead.get().orEmpty()
            val missing = keys.count { it.id !in have }
            val read = HashMap<Long, Segment>(keys.size * 2)
            if (missing > keys.size / 2) dao.allSegments().forEach { e -> readable(e)?.let { read[e.id] = it } }
            else for (k in keys) (have[k.id] ?: dao.segment(k.id)?.let(::readable))?.let { read[k.id] = it }
            tracksRead = java.lang.ref.SoftReference(read)
            keys.groupBy { it.tripId }
                .map { (id, rows) -> TripTrack(id, rows.mapNotNull { read[it.id] }) }
                .filter { it.segments.isNotEmpty() }
                .sortedByDescending { t -> t.segments.first().start }
        }
    }

    /** The last learned fuel scale and the trips (and fuel unit) it came from. */
    @Volatile private var fuelScaleCache: Pair<List<Any>, FuelScale?>? = null

    /**
     * [vehicleId]'s own fuel colour scale, learned from its [FuelScale.TRIPS] most recent trips
     * with fuel figures in [unit]; null while they hold too little driving. Learned again only
     * when those trips change.
     */
    suspend fun learnedFuelScale(unit: String, vehicleId: Long = com.canis.hejje.domain.Vehicle.FIRST_ID): FuelScale? {
        val recent = dao.withFuel(vehicleId, vehicleId == com.canis.hejje.domain.Vehicle.FIRST_ID, FuelScale.TRIPS)
        val key: List<Any> = recent.map { listOf(it.id, it.startTime, it.endTime, it.distanceM, it.segmentCount) } + unit + vehicleId
        fuelScaleCache?.let { (k, scale) -> if (k == key) return scale }
        val scale = withContext(Dispatchers.Default) {
            FuelScale.learn(recent.flatMap { t -> dao.segments(t.id).map(Codec::toSegment) }, unit)
        }
        fuelScaleCache = key to scale
        return scale
    }

    private suspend fun bundle(id: Long): TripBundle? {
        val trip = dao.trip(id) ?: return null
        return TripBundle(trip, dao.segments(id), dao.tagIds(id), db.tripRaw().of(id), db.extras().of(id))
    }

    /** All that was recorded on a trip, as it came. */
    suspend fun raw(id: Long): List<TripRaw> = withContext(Dispatchers.Default) { db.tripRaw().of(id).map(Codec::toRaw) }

    /** Keeps all that was recorded with the trip it became. */
    suspend fun addRaw(id: Long, raw: List<TripRaw>) = withContext(Dispatchers.Default) { db.tripRaw().insert(raw.map { Codec.toEntity(id, it) }) }

    private suspend fun edited(id: Long, at: Long = System.currentTimeMillis()) = change(id) { it.copy(editedAt = at) }

    /** Changes a trip's own row, and nothing another has written to it meanwhile. */
    private suspend fun change(id: Long, how: (TripEntity) -> TripEntity) = db.withTransaction {
        dao.trip(id)?.let { t -> how(t).let { if (it != t) dao.update(it) } }
        Unit
    }

    /** The vehicle a trip was made in. */
    fun vehicleOf(vehicleId: Long?): Vehicle = Garage.of(garage(), vehicleId)

    private suspend fun save(
        base: TripEntity?,
        uuid: String,
        segments: List<Segment>,
        vehicleId: Long? = base?.vehicleId,
        passenger: Boolean = base?.passenger ?: false,
    ): Long {
        val vehicle = vehicleOf(vehicleId)
        val entity = withContext(Dispatchers.Default) {
            Codec.buildTrip(base, uuid, segments, vehicle, passenger).copy(vehicleId = vehicleId, editedAt = base?.editedAt ?: 0)
        }
        val rows = withContext(Dispatchers.Default) { segments.map { Codec.toEntity(0, it) } }
        return db.withTransaction {
            val id = if (base != null && base.id != 0L && dao.trip(base.id) != null) {
                dao.update(entity)
                dao.deleteSegments(base.id)
                base.id
            } else {
                dao.insert(entity.copy(id = 0))
            }
            dao.insertSegments(rows.map { SegmentEntity(0, id, it.startTime, it.endTime, it.data) })
            id
        }
    }

    /** "Continue" is offered for a moment after stopping: a trip that ended longer ago is not the one meant. */
    private val JOIN_MS = 5 * 60_000L

    /**
     * Stores a finished recording. It continues the previous trip as a new segment when it began
     * within the merge gap, otherwise it becomes a new trip.
     * @return the trip id, or null if the trip was shorter than the minimum length.
     */
    suspend fun addRecording(
        segment: Segment, mergeGapMs: Long, minTripM: Int, vehicleId: Long? = null, passenger: Boolean = false, join: Boolean = false,
    ): Long? = addRecording(listOf(segment), mergeGapMs, minTripM, vehicleId, passenger, join)

    /** The [parts] of one recording: more than one when it was paused. */
    suspend fun addRecording(
        parts: List<Segment>,
        mergeGapMs: Long,
        minTripM: Int,
        vehicleId: Long? = null,
        passenger: Boolean = false,
        join: Boolean = false,
    ): Long? = db.withTransaction {
        val segment = parts.first()
        val last = dao.latest()
        // You said it is the same drive.
        if (join && last != null && TripEditor.continuesTrip(last.endTime, segment.start, JOIN_MS)) {
            return@withTransaction save(last, last.uuid, segments(last.id) + parts).also { edited(it) }
        }
        // Only the same vehicle (and the same driver) continues a trip: a car drive and a bike
        // ride half an hour later are two trips.
        // A trip whose vehicle is not known yet never joins one: they may well be two vehicles.
        val sameRide = last != null && vehicleOf(last.vehicleId).id == vehicleOf(vehicleId).id && last.passenger == passenger &&
            !vehicleOf(vehicleId).unset
        if (last != null && sameRide && TripEditor.continuesTrip(last.endTime, segment.start, mergeGapMs)) {
            return@withTransaction save(last, last.uuid, segments(last.id) + parts).also { edited(it) }
        }
        if (minTripM > 0 && StatsCalculator.compute(parts).distanceM < minTripM) return@withTransaction null
        save(null, UUID.randomUUID().toString(), parts, vehicleId, passenger)
    }

    /**
     * A finished recording becomes a trip, or part of one, in one step: cut off anywhere, either all of it is a trip or
     * the recording is still there for the next start. Never both, or the drive would be there twice.
     */
    suspend fun keep(save: suspend () -> Long?, raw: suspend () -> List<TripRaw>, clear: suspend () -> Unit): Long? = db.withTransaction {
        val id = save()
        if (id != null) addRaw(id, raw())
        clear()
        id
    }

    /** Another fuel or engine: the readings are the same, but what they say about fuel is not. Worked out again from what was recorded. */
    private suspend fun fuelFor(id: Long, segments: List<Segment>, from: Long?, to: Long?): List<Segment> {
        val at = segments.minOfOrNull { it.start } ?: return segments
        val new = car(to, at) ?: return segments
        val old = car(from, at)
        if (old != null && old.fuel == new.fuel && old.engineCc == new.engineCc || segments.none { it.data.obd != null }) return segments
        val rows = raw(id).flatMap { it.readings() }
        val samples = com.canis.hejje.obd.ObdRows.samples(rows)
        return withContext(Dispatchers.Default) {
            segments.map { s ->
                val was = s.data.obd ?: return@map s
                val p = s.data.profile
                val health = com.canis.hejje.obd.ObdHealth(was.mil, was.codes)
                val now = com.canis.hejje.obd.ObdTrack.build(samples.filter { it.t <= s.end }, s.start, p.stepMs, p.size, new.fuel, new.engineCc, health, new.rpmLimit, new.maxRpm)
                if (now == null) s else Segment(s.start, s.end, s.data.copy(obd = now))
            }
        }
    }

    /** Moves a trip to another vehicle, or marks who drove; its stats are worked out again for it. */
    suspend fun setVehicle(id: Long, vehicleId: Long, passenger: Boolean): Undo? = db.withTransaction {
        val before = bundle(id) ?: return@withTransaction null
        val segments = fuelFor(id, segments(id), before.trip.vehicleId, vehicleId)
        if (segments.isEmpty()) return@withTransaction null
        save(before.trip, before.trip.uuid, segments, vehicleId, passenger)
        dao.trip(id)?.let { dao.update(it.copy(startPlace = before.trip.startPlace, endPlace = before.trip.endPlace, editedAt = System.currentTimeMillis())) }
        Undo(listOf(before))
    }

    /** Inserts a complete trip (import). */
    suspend fun insertTrip(
        uuid: String,
        segments: List<Segment>,
        note: String,
        startPlace: String?,
        endPlace: String?,
        tags: List<String>,
        vehicleId: Long? = null,
        passenger: Boolean = false,
        editedAt: Long = 0,
        raw: List<TripRaw> = emptyList(),
    ): Long = db.withTransaction {
        val id = save(null, uuid, segments, vehicleId, passenger)
        addRaw(id, raw)
        tags.forEach { setTag(id, it, true) }
        dao.trip(id)?.let { dao.update(it.copy(note = note, startPlace = startPlace, endPlace = endPlace, editedAt = editedAt)) }
        id
    }

    suspend fun byUuid(uuid: String): TripEntity? = dao.byUuid(uuid)

    /**
     * A trip as another phone saved it (two-way GitHub sync): replaces the one here with the same
     * uuid (keeping its id), or adds it.
     */
    suspend fun applyFromBackup(
        uuid: String,
        segments: List<Segment>,
        note: String,
        startPlace: String?,
        endPlace: String?,
        tags: List<String>,
        vehicleId: Long?,
        passenger: Boolean,
        editedAt: Long = 0,
        raw: List<TripRaw> = emptyList(),
    ): Long = db.withTransaction {
        val existing = dao.byUuid(uuid) ?: return@withTransaction insertTrip(uuid, segments, note, startPlace, endPlace, tags, vehicleId, passenger, editedAt, raw)
        val id = save(existing, uuid, segments, vehicleId, passenger)
        // Pieces that cannot be read are not the ones that came.
        if (runCatching { raw(id).map { it.key } }.getOrNull() != raw.map { it.key }) {
            db.tripRaw().delete(id)
            addRaw(id, raw)
        }
        val now = tagNames(id).toSet()
        (now - tags.toSet()).forEach { setTag(id, it, false) }
        (tags.toSet() - now).forEach { setTag(id, it, true) }
        dao.trip(id)?.let { dao.update(it.copy(note = note, startPlace = startPlace, endPlace = endPlace, editedAt = editedAt)) }
        id
    }

    /** What another device wrote on a trip, when its drive is the same: note, places and tags. */
    suspend fun applyLight(uuid: String, note: String, startPlace: String?, endPlace: String?, tags: List<String>, editedAt: Long) = db.withTransaction {
        val id = dao.byUuid(uuid)?.id ?: return@withTransaction
        val now = tagNames(id)
        now.filter { n -> tags.none { it.equals(n, ignoreCase = true) } }.forEach { setTag(id, it, false) }
        tags.filter { t -> now.none { it.equals(t, ignoreCase = true) } }.forEach { setTag(id, it, true) }
        dao.trip(id)?.let { dao.update(it.copy(note = note, startPlace = startPlace, endPlace = endPlace, editedAt = editedAt)) }
    }

    suspend fun delete(id: Long): Undo? = db.withTransaction {
        val before = bundle(id) ?: return@withTransaction null
        dao.delete(id)
        Undo(listOf(before))
    }

    suspend fun trim(id: Long, newStart: Long, newEnd: Long): Undo? = db.withTransaction {
        val before = bundle(id) ?: return@withTransaction null
        val kept = TripEditor.trim(gpsSegments(id), newStart, newEnd)
        if (kept.isEmpty()) return@withTransaction null
        save(before.trip, before.trip.uuid, kept)
        edited(id) // all that was recorded stays in the backups
        Undo(listOf(before))
    }?.also { afterEdit?.invoke() }

    /** Splits a trip in two at [at]. The second part becomes a new trip with the same tags. */
    suspend fun split(id: Long, at: Long): Undo? = db.withTransaction {
        // All or nothing: a split cut short must not leave the first half saved and the second lost.
        val before = bundle(id) ?: return@withTransaction null
        val (a, b) = TripEditor.split(gpsSegments(id), at)
        if (a.isEmpty() || b.isEmpty()) return@withTransaction null
        save(before.trip, before.trip.uuid, a)
        val second = save(null, UUID.randomUUID().toString(), b, before.trip.vehicleId, before.trip.passenger)
        before.tagIds.forEach { dao.addTripTag(TripTagEntity(second, it)) }
        val parts = raw(id).map { it.cut(at) }
        db.tripRaw().delete(id)
        addRaw(id, parts.mapNotNull { it.first })
        addRaw(second, parts.mapNotNull { it.second })
        // Both parts keep what is known: each shows its own part of it until it is worked out anew.
        before.extras.filter { it.state != Extras.WAITING }.forEach { db.extras().put(it.of(second)) }
        edited(id)
        edited(second)
        Undo(listOf(before), listOf(second))
    }?.also { afterEdit?.invoke() }

    /**
     * Joins two trips. The time between them becomes a stop. Trips that overlap in time are not
     * joined (null): their minutes would be counted twice.
     */
    suspend fun merge(idA: Long, idB: Long): Undo? = db.withTransaction { joinTwo(idA, idB) }?.also { afterEdit?.invoke() }

    /** Joins several trips into the first of them, or none at all (null), with one undo for the lot. */
    suspend fun join(ids: Set<Long>): Undo? = db.withTransaction {
        val all = dao.all()
        if (Joining.check(ids, all) { vehicleOf(it).id }.no != null) return@withTransaction null
        val order = all.filter { it.id in ids }.map { it.id }
        val before = order.map { bundle(it) ?: return@withTransaction null }
        // Undone as a whole should one of them not go: an exception takes the transaction back.
        for (next in order.drop(1)) checkNotNull(joinTwo(order[0], next)) { "not joined" }
        Undo(before)
    }?.also { afterEdit?.invoke() }

    private suspend fun joinTwo(idA: Long, idB: Long): Undo? = db.withTransaction {
        val a = bundle(idA) ?: return@withTransaction null
        val b = bundle(idB) ?: return@withTransaction null
        val (first, second) = if (a.trip.startTime <= b.trip.startTime) a to b else b to a
        if (second.trip.startTime < first.trip.endTime) return@withTransaction null
        val merged = TripEditor.merge(segments(first.trip.id), segments(second.trip.id))
        val note = listOf(first.trip.note, second.trip.note).filter { it.isNotBlank() }.joinToString("\n")
        save(first.trip.copy(note = note, endPlace = second.trip.endPlace, endLat = second.trip.endLat, endLon = second.trip.endLon), first.trip.uuid, merged)
        second.tagIds.forEach { dao.addTripTag(TripTagEntity(first.trip.id, it)) }
        db.tripRaw().insert(second.raw.map { TripRawEntity(0, first.trip.id, it.startTime, it.data) })
        for (kind in Extras.KINDS) ExtrasStore.joined(first.extras.firstOrNull { it.kind == kind }, second.extras.firstOrNull { it.kind == kind }, first.trip, second.trip)?.let { db.extras().put(it.of(first.trip.id)) }
        edited(first.trip.id)
        dao.delete(second.trip.id)
        Undo(listOf(a, b))
    }

    suspend fun undo(undo: Undo) { putBack(undo); afterEdit?.invoke() }

    private suspend fun putBack(undo: Undo) = db.withTransaction {
        undo.remove.forEach { dao.delete(it) }
        undo.restore.forEach { b ->
            dao.insert(b.trip.copy(editedAt = System.currentTimeMillis())) // replaces the edited row; its segments and tags go with it
            dao.insertSegments(b.segments.map { SegmentEntity(0, b.trip.id, it.startTime, it.endTime, it.data) })
            b.tagIds.forEach { dao.addTripTag(TripTagEntity(b.trip.id, it)) }
            db.tripRaw().insert(b.raw.map { TripRawEntity(0, b.trip.id, it.startTime, it.data) })
            b.extras.forEach { db.extras().put(it.of(b.trip.id)) }
        }
    }

    /**
     * Recalculates the stored stats of every trip, e.g. after the scoring changed, or of the trips in [vehicle].
     * Keeps notes, tags and places. A trip that cannot be read keeps its stats, and does not hold up the others.
     */
    suspend fun recomputeAll(vehicle: Long? = null) {
        for (id in dao.all().filter { vehicle == null || vehicleOf(it.vehicleId).id == vehicle }.map { it.id }) db.withTransaction {
            val t = dao.trip(id) ?: return@withTransaction
            val segments = withContext(Dispatchers.Default) { dao.segments(id).map { readable(it) ?: return@withContext emptyList() } }
            if (segments.isEmpty()) return@withTransaction
            val rebuilt = withContext(Dispatchers.Default) { Codec.buildTrip(t, t.uuid, segments, vehicleOf(t.vehicleId)) }
                .copy(vehicleId = t.vehicleId, editedAt = t.editedAt)
            dao.update(rebuilt.copy(startPlace = t.startPlace, endPlace = t.endPlace))
        }
    }

    /** The trips just before and after this one, in start time order. */
    suspend fun neighbours(id: Long): Pair<TripEntity?, TripEntity?> {
        val trip = dao.trip(id) ?: return null to null
        return dao.before(trip.startTime, trip.id) to dao.after(trip.startTime, trip.id)
    }

    suspend fun setNote(id: Long, note: String) {
        change(id) { if (it.note == note) it else it.copy(note = note, editedAt = System.currentTimeMillis()) }
    }

    suspend fun setPlaces(id: Long, start: String?, end: String?) {
        change(id) { it.copy(startPlace = start ?: it.startPlace, endPlace = end ?: it.endPlace) }
    }

    suspend fun withoutPlaces(limit: Int): List<TripEntity> = dao.withoutPlaces(limit)

    suspend fun setTag(tripId: Long, name: String, on: Boolean) = db.withTransaction {
        val clean = name.trim()
        if (clean.isEmpty() || dao.trip(tripId) == null) return@withTransaction
        val tag = dao.tagByName(clean) ?: run {
            dao.insertTag(TagEntity(name = clean))
            dao.tagByName(clean) ?: return@withTransaction
        }
        if (on) dao.addTripTag(TripTagEntity(tripId, tag.id)) else dao.removeTripTag(tripId, tag.id)
        edited(tripId)
    }

    suspend fun createTag(name: String) {
        if (name.isNotBlank() && dao.tagByName(name.trim()) == null) dao.insertTag(TagEntity(name = name.trim()))
    }

    suspend fun deleteTag(id: Long) = dao.deleteTag(id)

    suspend fun tagNames(tripId: Long): List<String> = dao.tagNames(tripId)

    suspend fun allTags(): List<TagEntity> = dao.tags()

    suspend fun deleteEverything() = db.withTransaction {
        dao.deleteAll()
        dao.deleteCustomTags()
        db.zones().deleteAll()
        db.places().deleteAll()
        db.raw().deleteAll()
        db.log().deleteAll()
        db.stopAsks().deleteAll()
        db.sightings().deleteAll()
        db.roadSegments().deleteAll()
        db.obd().deleteAll()
        // They can name places and hold positions.
        db.savedViews().deleteAll()
        db.moments().deleteAll()
        db.routes().deleteAll()
    }
}
