package com.canis.hejje.data

import com.canis.hejje.domain.BackupRoadSegment
import com.canis.hejje.domain.BackupSighting
import com.canis.hejje.data.db.RoadSegmentEntity
import com.canis.hejje.data.db.SavedViewEntity
import com.canis.hejje.data.db.SightingEntity
import com.canis.hejje.domain.BackupView
import com.canis.hejje.domain.ViewsFile
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.canis.hejje.BuildConfig
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.BackupFile
import com.canis.hejje.domain.BackupSegment
import com.canis.hejje.domain.BackupTrip
import com.canis.hejje.domain.BackupZone
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.HejjeJson
import com.canis.hejje.domain.ProcessorConfig
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.TripProcessor
import com.canis.hejje.domain.Zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.BufferedInputStream
import androidx.room.withTransaction
import com.canis.hejje.data.db.ChangeEntity
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.SyncMeta
import com.canis.hejje.domain.TripsOneByOne
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.max
import kotlin.math.min

/** How a backup into the chosen folder went. [NO_FOLDER]: it is gone, or no longer open to Hejje. */
enum class FolderBackup { DONE, OFF, NO_FOLDER, FAILED }

data class ImportResult(val added: Int = 0, val duplicates: Int = 0, val failed: Int = 0) {
    operator fun plus(o: ImportResult) = ImportResult(added + o.added, duplicates + o.duplicates, failed + o.failed)
}

class BackupManager(
    private val context: Context,
    private val db: HejjeDb,
    private val trips: TripRepository,
    private val settings: SettingsStore,
) {
    private class Known(val uuid: String, val start: Long, val end: Long)

    private suspend fun sightings() = db.sightings().all().map { BackupSighting(it.kind, it.name, it.count, it.lat, it.lon, it.time, it.createdAt) }

    private suspend fun addSightings(list: List<BackupSighting>) {
        val have = db.sightings().all().map { it.createdAt }.toSet()
        list.filter { it.createdAt !in have }.forEach { db.sightings().upsert(SightingEntity(0, it.kind, it.name, it.count, it.lat, it.lon, it.time, it.createdAt)) }
    }

    /** Everything but the trips: settings, tags, places, saved segments and sightings. */
    suspend fun meta(): BackupFile = BackupFile(
        settings = settings.export(settings.current),
        tags = trips.allTags().map { it.name },
        zones = db.zones().all().map { BackupZone(it.name, it.lat, it.lon, it.radiusM, it.icon, it.hide, it.tag, it.rating, it.purpose) },
        roadSegments = db.roadSegments().all().sortedBy { it.createdAt }.map { BackupRoadSegment(it.name, it.aLat, it.aLon, it.bLat, it.bLon) },
        sightings = sightings(),
    )

    /** The saved views and queries of Analyse. */
    suspend fun views(): List<BackupView> = db.savedViews().all().map { BackupView(it.uuid, it.kind, it.name, it.body, it.createdAt, it.editedAt) }

    /**
     * Adds [views], or puts them in place of the ones with their uuid. With [was], what was here when they
     * were decided on: one changed since then stays as the person just left it.
     */
    suspend fun putViews(views: List<BackupView>, was: List<BackupView>? = null) = db.withTransaction {
        val now = if (was == null) emptyMap() else views().associateBy { it.uuid }
        for (v in views) if (was == null || now[v.uuid] == was.firstOrNull { it.uuid == v.uuid }) db.savedViews().upsert(SavedViewEntity(db.savedViews().byUuid(v.uuid)?.id ?: 0, v.uuid, v.kind, v.name, v.body, v.createdAt, v.editedAt))
    }

    suspend fun deleteViews(uuids: Set<String>) = uuids.forEach { db.savedViews().delete(it) }

    /** Adds the views that are not here yet. */
    suspend fun addViews(views: List<BackupView>) {
        val have = db.savedViews().all().map { it.uuid }.toSet()
        putViews(views.filter { it.uuid !in have })
    }

    private suspend fun packed(t: TripEntity) = BackupTrip(
        t.uuid, t.note, t.startPlace, t.endPlace, trips.tagNames(t.id),
        trips.segments(t.id).map { BackupSegment(it.start, it.end, it.data) }, t.vehicleId, t.passenger, t.editedAt, trips.raw(t.id),
    )

    /** One trip with all that belongs to it; null when it is gone, or cannot be read. */
    suspend fun trip(uuid: String): BackupTrip? = trips.byUuid(uuid)?.let {
        try { packed(it) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** Writes everything into one file, a trip at a time. How many trips are in it. */
    suspend fun writeBackup(out: OutputStream): Int = withContext(Dispatchers.IO) {
        val head = HejjeJson.encodeToString(BackupFile.serializer(), meta().copy(exportedAt = System.currentTimeMillis(), appVersion = BuildConfig.VERSION_NAME, views = views()))
        val at = head.indexOf(NO_TRIPS) + NO_TRIPS.length - 1
        var count = 0
        GZIPOutputStream(out).writer().buffered().use { w ->
            w.write(head, 0, at)
            for (uuid in db.trips().uuids().asReversed()) {
                val t = trip(uuid) ?: continue
                if (count++ > 0) w.write(",")
                w.write(HejjeJson.encodeToString(BackupTrip.serializer(), t))
            }
            w.write(head, at, head.length - at)
        }
        count
    }

    /** Writes everything to [file] and reads it back; false when it does not hold what was written. */
    suspend fun safetyCopy(file: java.io.File): Boolean = withContext(Dispatchers.IO) {
        val tmp = java.io.File(file.path + ".tmp")
        val wrote = tmp.outputStream().use { writeBackup(it) }
        var found = 0
        eachTrip(tmp) { found++ }
        found == wrote && (!file.exists() || file.delete()) && tmp.renameTo(file)
    }

    /** Hands over the trips in [file] one at a time, and returns the rest of it. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun eachTrip(file: java.io.File, take: (BackupTrip) -> Unit): BackupFile {
        TripsOneByOne.each.set(take)
        try {
            return BufferedInputStream(file.inputStream()).use { s ->
                s.mark(1)
                val zipped = s.read() == 0x1f
                s.reset()
                HejjeJson.decodeFromStream(BackupFile.serializer(), if (zipped) GZIPInputStream(s) else s)
            }
        } finally {
            TripsOneByOne.each.remove()
        }
    }

    // ---- What GitHub does not have yet ----

    suspend fun uuids(): List<String> = db.trips().uuids()
    suspend fun changes(): List<ChangeEntity> = db.changes().all()
    suspend fun change(uuid: String): ChangeEntity? = db.changes().of(uuid)
    suspend fun crossOff(c: ChangeEntity) = db.changes().done(c.uuid, c.id)
    suspend fun forgetChange(uuid: String) = db.changes().forget(uuid)
    suspend fun markChanged(uuid: String) = db.changes().add(uuid)
    suspend fun markDeleted(uuid: String) = db.changes().addDeleted(uuid)
    /** A repository never seen before: every trip is new to it, and nothing was deleted from it. */
    suspend fun startOver() { db.changes().forgetDeletes(); db.changes().addAll() }
    /** How many trips were changed or deleted here and are not on GitHub yet. */
    val waiting: kotlinx.coroutines.flow.Flow<Int> = db.changes().count()

    // ---- Two-way GitHub sync: the parts of the backup files, item by item ----

    @OptIn(ExperimentalSerializationApi::class)
    fun decodeMeta(bytes: ByteArray): BackupFile = HejjeJson.decodeFromStream(BackupFile.serializer(), GZIPInputStream(bytes.inputStream()))

    @OptIn(ExperimentalSerializationApi::class)
    fun encodeMeta(meta: BackupFile): ByteArray =
        java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { HejjeJson.encodeToStream(BackupFile.serializer(), meta, it) } }.toByteArray()

    @OptIn(ExperimentalSerializationApi::class)
    fun decodeViews(bytes: ByteArray): ViewsFile = HejjeJson.decodeFromStream(ViewsFile.serializer(), GZIPInputStream(bytes.inputStream()))

    @OptIn(ExperimentalSerializationApi::class)
    fun encodeViews(views: List<BackupView>): ByteArray =
        java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { HejjeJson.encodeToStream(ViewsFile.serializer(), ViewsFile(views = views), it) } }.toByteArray()

    @OptIn(ExperimentalSerializationApi::class)
    fun decodeTrip(bytes: ByteArray): BackupTrip = HejjeJson.decodeFromStream(BackupTrip.serializer(), GZIPInputStream(bytes.inputStream()))

    @OptIn(ExperimentalSerializationApi::class)
    fun encodeTrip(t: BackupTrip): ByteArray =
        java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { HejjeJson.encodeToStream(BackupTrip.serializer(), t, it) } }.toByteArray()

    enum class Applied { DONE, DUPLICATE, EMPTY, BUSY }

    /**
     * A trip from another device: added, or replacing the one with its uuid. It then is no change of this
     * device's. BUSY: it was edited here since [change] was read, so nothing is replaced.
     */
    suspend fun applyTrip(t: BackupTrip, change: ChangeEntity? = null): Applied {
        val segs = t.segments.map { Segment(it.start, it.end, it.data) }.filter { it.end > it.start }
        if (segs.isEmpty()) return Applied.EMPTY
        return db.withTransaction {
            if (db.changes().of(t.uuid)?.id != change?.id) return@withTransaction Applied.BUSY
            // The same drive already here under another id (an earlier import) is not added twice.
            if (trips.byUuid(t.uuid) == null && known(t.uuid, segs)) return@withTransaction Applied.DUPLICATE
            trips.applyFromBackup(t.uuid, segs, t.note, t.startPlace, t.endPlace, t.tags, t.vehicleId, t.passenger, t.editedAt, t.raw)
            db.changes().forget(t.uuid)
            Applied.DONE
        }
    }

    private suspend fun known(uuid: String?, segs: List<Segment>): Boolean {
        val start = segs.minOf { it.start }
        val end = segs.maxOf { it.end }
        if (uuid != null && trips.byUuid(uuid) != null) return true
        return isDuplicate(db.trips().during(start, end).map { Known(it.uuid, it.startTime, it.endTime) }, uuid, start, end)
    }

    /** "Indiranagar → MG Road", to name a trip in a question. */
    suspend fun tripTitle(uuid: String): String? = trips.byUuid(uuid)?.let { t ->
        listOfNotNull(t.startPlace?.substringBefore(','), t.endPlace?.substringBefore(',')).joinToString(" → ").ifEmpty { null }
    }

    suspend fun deleteTripByUuid(uuid: String) {
        trips.byUuid(uuid)?.let { trips.delete(it.id) }
    }

    /** Adds places, saved segments, sightings and tags from another phone (only ones not here yet). */
    suspend fun addMeta(zones: List<BackupZone>, roads: List<BackupRoadSegment>, tags: List<String>, sightings: List<BackupSighting> = emptyList()) {
        addSightings(sightings)
        tags.forEach { trips.createTag(it) }
        val haveRoads = db.roadSegments().all().map { roadKey(it.aLat, it.aLon, it.bLat, it.bLon) }.toSet()
        roads.filter { roadKey(it.aLat, it.aLon, it.bLat, it.bLon) !in haveRoads }
            .forEach { db.roadSegments().upsert(RoadSegmentEntity(name = it.name, aLat = it.aLat, aLon = it.aLon, bLat = it.bLat, bLon = it.bLon, createdAt = System.currentTimeMillis())) }
        val haveZones = db.zones().all().map { zoneKey(it.lat, it.lon, it.radiusM) }.toSet()
        zones.filter { zoneKey(it.lat, it.lon, it.radiusM) !in haveZones }
            .forEach { db.zones().upsert(ZoneEntity(0, it.name, it.lat, it.lon, it.radiusM, it.icon, it.hide, it.tag, it.rating, it.purpose)) }
    }

    fun exportSettings(): Map<String, String> = settings.export(settings.current)

    /**
     * Takes over what another device edited ([merged], made from [mine]): places, saved segments and
     * sightings both have, and the garage. The other settings (theme, units…) stay each device's own.
     */
    suspend fun applyEdits(mine: BackupFile, merged: BackupFile): Boolean {
        var changed = false
        val zones = db.zones().all().associateBy { zoneKey(it.lat, it.lon, it.radiusM) }
        (merged.zones - mine.zones.toSet()).forEach { z ->
            zones[zoneKey(z.lat, z.lon, z.radiusM)]?.let {
                db.zones().upsert(it.copy(name = z.name, icon = z.icon, hide = z.hide, tag = z.tag, rating = z.rating, purpose = z.purpose))
                changed = true
            }
        }
        val roads = db.roadSegments().all().associateBy { roadKey(it.aLat, it.aLon, it.bLat, it.bLon) }
        (merged.roadSegments - mine.roadSegments.toSet()).forEach { r ->
            roads[roadKey(r.aLat, r.aLon, r.bLat, r.bLon)]?.let { db.roadSegments().upsert(it.copy(name = r.name)); changed = true }
        }
        val seen = db.sightings().all().associateBy { it.createdAt }
        (merged.sightings - mine.sightings.toSet()).forEach { s ->
            seen[s.createdAt]?.let { db.sightings().upsert(it.copy(kind = s.kind, name = s.name, count = s.count, lat = s.lat, lon = s.lon, time = s.time)); changed = true }
        }
        val garage = merged.settings[SyncMeta.VEHICLES]
        if (garage != null && garage != mine.settings[SyncMeta.VEHICLES]) {
            settings.import(listOfNotNull(SyncMeta.VEHICLES to garage, merged.settings["obdAdapters"]?.let { "obdAdapters" to it }).toMap())
            changed = true
        }
        return changed
    }

    /** Deletes places, saved segments and sightings by their keys ([zoneKey], [roadKey], when they were added). */
    suspend fun deleteMeta(zoneKeys: Set<String>, roadKeys: Set<String>, sightingKeys: Set<String> = emptySet()) {
        db.sightings().all().filter { it.createdAt.toString() in sightingKeys }.forEach { db.sightings().delete(it.id) }
        db.zones().all().filter { zoneKey(it.lat, it.lon, it.radiusM) in zoneKeys }.forEach { db.zones().delete(it.id) }
        db.roadSegments().all().filter { roadKey(it.aLat, it.aLon, it.bLat, it.bLon) in roadKeys }.forEach { db.roadSegments().delete(it.id) }
    }

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { writeBackup(it) } ?: error("Cannot open file")
    }

    /** Imports a Hejje backup or a GPX file; the type is detected from the content. */
    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { read(it) } ?: ImportResult(failed = 1)
    }

    suspend fun read(input: InputStream): ImportResult = withContext(Dispatchers.IO) {
        val file = java.io.File.createTempFile("import", null, context.cacheDir)
        try {
            file.outputStream().use { input.copyTo(it) }
            val b0 = file.inputStream().use { it.read() }
            if (b0 != 0x1f && b0 != '{'.code) {
                val known = trips.all().map { Known(it.uuid, it.startTime, it.endTime) }.toMutableList()
                return@withContext importGpx(file.readText(), known)
            }
            // Read once to the end first: a damaged file changes nothing. The vehicles come before the trips.
            restoreMeta(eachTrip(file) {})
            var sum = ImportResult()
            eachTrip(file) { t -> kotlinx.coroutines.runBlocking { sum += restoreTrip(t) } }
            sum
        } finally {
            file.delete()
        }
    }

    private fun isDuplicate(known: List<Known>, uuid: String?, start: Long, end: Long): Boolean = known.any { k ->
        val overlap = min(k.end, end) - max(k.start, start)
        k.uuid == uuid || overlap > 0.5 * min(k.end - k.start, end - start).coerceAtLeast(1)
    }

    /** The places, tags, saved segments, sightings and settings of a backup. */
    suspend fun restoreMeta(file: BackupFile) {
        require(file.format == BackupFile.FORMAT) { "Not a Hejje backup" }
        require(file.version <= BackupFile.VERSION) { "Backup was made by a newer version of the app" }
        file.tags.forEach { trips.createTag(it) }
        val roads = db.roadSegments().all()
        file.roadSegments.filter { r -> roads.none { it.aLat == r.aLat && it.aLon == r.aLon && it.bLat == r.bLat && it.bLon == r.bLon } }
            .forEach { db.roadSegments().upsert(RoadSegmentEntity(name = it.name, aLat = it.aLat, aLon = it.aLon, bLat = it.bLat, bLon = it.bLon, createdAt = System.currentTimeMillis())) }
        addSightings(file.sightings)
        addViews(file.views)
        val zones = db.zones().all()
        file.zones.filter { z -> zones.none { it.lat == z.lat && it.lon == z.lon && it.radiusM == z.radiusM } }
            .forEach { db.zones().upsert(ZoneEntity(0, it.name, it.lat, it.lon, it.radiusM, it.icon, it.hide, it.tag, it.rating, it.purpose)) }
        // The vehicles first, so restored trips find theirs (and are worked out for the right kind).
        if (file.settings.isNotEmpty()) settings.import(file.settings)
    }

    /** A trip of a backup, unless it is here already. */
    suspend fun restoreTrip(t: BackupTrip): ImportResult {
        val segs = t.segments.map { Segment(it.start, it.end, it.data) }.filter { it.end > it.start }
        if (segs.isEmpty()) return ImportResult(failed = 1)
        if (known(t.uuid, segs)) return ImportResult(duplicates = 1)
        return try {
            trips.insertTrip(t.uuid, segs, t.note, t.startPlace, t.endPlace, t.tags, t.vehicleId, t.passenger, t.editedAt, t.raw)
            ImportResult(added = 1)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ImportResult(failed = 1)
        }
    }

    private suspend fun importGpx(text: String, known: MutableList<Known>): ImportResult {
        val tracks = Gpx.parse(text)
        if (tracks.isEmpty()) return ImportResult(failed = 1)
        var added = 0
        var duplicates = 0
        var failed = 0
        val s = settings.current
        val cfg = ProcessorConfig(s.brakeThreshold, s.accelThreshold)
        // Long pauses split a track into trips, like recordings (90 min unless set otherwise).
        val gapMs = s.mergeGapMs.takeIf { it > 0 } ?: GPX_TRIP_GAP_MS
        for (track in tracks) for (parts in Gpx.trips(track.segments, gapMs)) {
            // Each part is sorted, so its first and last points are its real start and end.
            val segs = parts.mapNotNull { pts -> TripProcessor.process(pts, pts.first().t, pts.last().t, cfg) }
            if (segs.isEmpty()) { failed++; continue }
            val start = segs.minOf { it.start }
            val end = segs.maxOf { it.end }
            if (isDuplicate(known, null, start, end)) { duplicates++; continue }
            val uuid = UUID.randomUUID().toString()
            trips.insertTrip(uuid, segs, track.name.orEmpty().takeIf { it != DEFAULT_GPX_NAME }.orEmpty(), null, null, emptyList())
            known += Known(uuid, start, end)
            added++
        }
        return ImportResult(added, duplicates, failed)
    }

    suspend fun gpx(tripId: Long): String {
        val zones = db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }
        val trip = trips.trip(tripId)
        val name = trip?.note?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() } ?: DEFAULT_GPX_NAME
        return Gpx.write(name, "Hejje ${BuildConfig.VERSION_NAME}", Gpx.pointsOf(trips.segments(tripId), zones))
    }

    suspend fun exportGpx(tripId: Long, uri: Uri) = withContext(Dispatchers.IO) {
        val text = gpx(tripId)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Cannot open file")
    }

    private val folderLock = Mutex()

    /** Writes a dated backup into the chosen folder and keeps only the newest few. How it went is kept for Settings. */
    suspend fun autoBackup(): FolderBackup = folderLock.withLock {
        withContext(Dispatchers.IO) {
            val s = settings.current
            val uri = s.backupUri ?: return@withContext FolderBackup.OFF
            val result = try {
                val tree = DocumentFile.fromTreeUri(context, uri.toUri())
                if (tree == null || !tree.canWrite()) FolderBackup.NO_FOLDER
                else if (writeInto(tree, backupName(), s.backupKeep, { context.contentResolver.openOutputStream(it) }) { writeBackup(it) }) FolderBackup.DONE
                else FolderBackup.NO_FOLDER
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FolderBackup.FAILED
            }
            settings.update { if (result == FolderBackup.DONE) it.copy(lastBackup = System.currentTimeMillis(), backupFailed = false) else it.copy(backupFailed = true) }
            result
        }
    }

    companion object {
        const val PREFIX = "hejje-backup-"
        const val EXTENSION = ".hejje"
        /** A backup still being written: never counted as one. */
        const val UNFINISHED = "hejje-unfinished-"

        /**
         * Writes the file [name] into [tree]: under another name first, so an earlier one of the same day is
         * only replaced by a whole backup, and older ones only go once the new one is there.
         * False when the folder takes no files; throws when writing failed.
         */
        suspend fun writeInto(tree: DocumentFile, name: String, keep: Int, open: (Uri) -> OutputStream?, write: suspend (OutputStream) -> Unit): Boolean {
            tree.listFiles().filter { it.name?.startsWith(UNFINISHED) == true }.forEach { it.delete() }
            val tmp = tree.createFile("application/octet-stream", UNFINISHED + name) ?: return false
            try {
                (open(tmp.uri) ?: return false.also { tmp.delete() }).use { write(it) }
            } catch (e: Throwable) {
                runCatching { tmp.delete() }
                throw e
            }
            tree.findFile(name)?.delete()
            if (!runCatching { tmp.renameTo(name) }.getOrDefault(false)) {
                // A folder that cannot rename: written again under its own name, and the first copy goes last.
                val file = tree.createFile("application/octet-stream", name) ?: return false
                (open(file.uri) ?: return false).use { write(it) }
                tmp.delete()
            }
            tree.listFiles().filter { it.name?.startsWith(PREFIX) == true }
                .sortedByDescending { it.name }.drop(keep.coerceAtLeast(1)).forEach { it.delete() }
            return true
        }

        private const val DEFAULT_GPX_NAME = "Drive"
        /** A pause longer than this splits an imported track into trips when trips never continue. */
        private const val GPX_TRIP_GAP_MS = 90 * 60_000L

        fun backupName(): String = "$PREFIX${LocalDate.now()}$EXTENSION"

        /** Paths of the separate-files backup on GitHub: one per trip (trips/<uuid>.json.gz) and one with the rest. */
        const val META_FILE = "meta.json.gz"
        const val VIEWS_FILE = "views.json.gz"
        /** What tells two places, or two saved segments, apart when syncing. */
        fun zoneKey(lat: Double, lon: Double, radiusM: Double) = "$lat,$lon,$radiusM"
        fun roadKey(aLat: Double, aLon: Double, bLat: Double, bLon: Double) = "$aLat,$aLon,$bLat,$bLon"
        const val TRIPS_DIR = "trips/"
        private const val NO_TRIPS = "\"trips\":[]"
    }
}
