package com.canis.hejje.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.CancellationSignal
import android.os.OperationCanceledException
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.AnalyseRows
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.HardRow
import com.canis.hejje.domain.NamedPlace
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.ReadingRow
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.SqlText
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.obd.ObdStats
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.cos
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What a query gave, as the database gave it: null, Long, Double, String or ByteArray in each field. */
class QueryResult(val columns: List<String>, val rows: List<List<Any?>>, val more: Boolean, val ms: Long)

/** A query that could not run. [text] is for the person, in plain words. */
class QueryError(val kind: Kind, val detail: String = "") : Exception("$kind $detail") {
    enum class Kind { EMPTY, NOT_READING, MORE_THAN_ONE, TOO_LONG, NO_SUCH_TABLE, NO_SUCH_COLUMN, NEAR, CUT_SHORT, OTHER }
}

/**
 * The trips unpacked into plain tables (analyse.db): what Analyse adds up and what queries read. It is
 * only a copy, made from hejje.db trip by trip as they change; thrown away and made again whenever it is
 * missing, damaged or from another version. Nothing is ever written back, and queries open it read-only.
 */
class AnalyseDb(
    private val context: Context,
    private val db: HejjeDb,
    private val trips: TripRepository,
    private val settings: () -> SettingsData,
    private val vehicleName: (Vehicle) -> String,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val lock = Mutex()
    private val file: File get() = context.getDatabasePath(NAME)

    /** Brings the copy up to date; [progress] says how many of the trips that need reading are done. */
    suspend fun refresh(progress: (done: Int, of: Int) -> Unit = { _, _ -> }) = lock.withLock { withContext(Dispatchers.IO) { fresh(progress) } }

    /** Trips whose recording could not be read at the last [refresh]: only what the trip itself says is known of them. */
    @Volatile var unread = 0
        private set

    /** Every trip's figures. Call [refresh] first. */
    suspend fun facts(): List<DriveFacts> = reading { d -> d.rawQuery("SELECT * FROM _trips ORDER BY start_ms, id", null).use { c -> facts(c, tagsOf(d)) } }

    /** What happened within [spot], for each trip that passed it. */
    suspend fun near(spot: Spot, facts: List<DriveFacts>): Map<Long, DriveFacts> = reading { d ->
        val dLat = (spot.radiusM + 1) / 110_540.0
        val dLon = (spot.radiusM + 1) / (111_320.0 * cos(Math.toRadians(spot.lat)))
        val rows = HashMap<Long, ArrayList<ReadingRow>>()
        // Loosely by the square around it, then exactly. Across 180° the square would miss: there all are read.
        val square = spot.lon - dLon > -180 && spot.lon + dLon < 180
        d.rawQuery(
            "SELECT * FROM _readings WHERE lat BETWEEN ${spot.lat - dLat} AND ${spot.lat + dLat}" + if (square) " AND lon BETWEEN ${spot.lon - dLon} AND ${spot.lon + dLon}" else "", null,
        ).use { c -> while (c.moveToNext()) if (spot.contains(c.getDouble(LAT), c.getDouble(LON))) rows.getOrPut(c.getLong(0)) { ArrayList() } += reading(c) }
        val hard = HashMap<Long, ArrayList<HardRow>>()
        d.rawQuery("SELECT trip_id, t, brake, g, lat, lon FROM _hard", null).use { c ->
            while (c.moveToNext()) if (spot.contains(c.getDouble(4), c.getDouble(5)))
                hard.getOrPut(c.getLong(0)) { ArrayList() } += HardRow(c.getLong(1), c.getInt(2) == 1, c.getDouble(3), c.getDouble(4), c.getDouble(5))
        }
        facts.mapNotNull { f -> rows[f.id]?.let { r -> AnalyseRows.near(f, r, hard[f.id].orEmpty())?.let { f.id to it } } }.toMap()
    }

    /** Where most time went by standing on the way, longest first: not where trips begin and end. */
    suspend fun waits(max: Int = 5): List<Triple<Spot, Long, Int>> = reading { d ->
        val cells = HashMap<Pair<Long, Long>, ArrayList<DoubleArray>>()
        val lat0 = d.rawQuery("SELECT avg(lat) FROM _stops", null).use { if (it.moveToFirst()) it.getDouble(0) else 0.0 }
        d.rawQuery(
            "SELECT s.lat, s.lon, s.ms, s.trip_id, t.start_lat, t.start_lon, t.end_lat, t.end_lon FROM _stops s JOIN _trips t ON t.id = s.trip_id " +
                "WHERE s.lat IS NOT NULL AND s.ms < 600000 AND t.passenger = 0", null,
        ).use { c ->
            while (c.moveToNext()) {
                val a = c.getDouble(0)
                val b = c.getDouble(1)
                if (Geo.distance(a, b, c.getDouble(4), c.getDouble(5)) < AWAY_M || Geo.distance(a, b, c.getDouble(6), c.getDouble(7)) < AWAY_M) continue
                cells.getOrPut(Math.floorDiv((Geo.y(a, lat0)).toLong(), CELL_M) to Math.floorDiv(Geo.x(b, 0.0, lat0).toLong(), CELL_M)) { ArrayList() } +=
                    doubleArrayOf(a, b, c.getDouble(2), c.getDouble(3))
            }
        }
        cells.values.map { l ->
            val ms = l.sumOf { it[2] }
            Triple(Spot(l.sumOf { it[0] * it[2] } / ms, l.sumOf { it[1] * it[2] } / ms), ms.toLong(), l.map { it[3] }.distinct().size)
        }.filter { it.third >= 2 }.sortedByDescending { it.second }.fold(ArrayList<Triple<Spot, Long, Int>>()) { out, s ->
            if (out.size < max && out.none { Geo.distance(it.first.lat, it.first.lon, s.first.lat, s.first.lon) < 2.0 * CELL_M }) out += s
            out
        }
    }

    /** Runs one reading query. Never touches hejje.db, cannot write, and stops after [limitMs]. */
    suspend fun query(sql: String, limitMs: Long = LIMIT_MS, maxRows: Int = MAX_ROWS): QueryResult {
        val one = SqlText.single(sql)
        return reading { d -> run(d, one, limitMs, maxRows) }
    }

    /** Every row of [sql], handed on one by one: for a file, which has room for more than a page. */
    suspend fun all(sql: String, columns: (List<String>) -> Unit, row: (List<Any?>) -> Unit) {
        val one = SqlText.single(sql)
        reading { d -> run(d, one, FILE_LIMIT_MS, Int.MAX_VALUE, columns, row) }
    }

    /** With [each], the rows go there and are not kept. */
    private suspend fun run(d: SQLiteDatabase, sql: String, limitMs: Long, maxRows: Int, named: (List<String>) -> Unit = {}, each: ((List<Any?>) -> Unit)? = null): QueryResult = coroutineScope {
        val stop = CancellationSignal()
        // It runs from here on, not once a thread is free for it: stopped before that, nothing would end the query,
        // and every other one would wait for it.
        val clock = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { try { delay(limitMs) } finally { stop.cancel() } }
        try {
            val from = System.nanoTime()
            d.rawQuery(sql, null, stop).use { c ->
                val columns = c.columnNames.toList().also(named)
                val rows = ArrayList<List<Any?>>()
                var bytes = 0L
                while (rows.size < maxRows && bytes < MAX_BYTES && c.moveToNext()) {
                    ensureActive()
                    val row = List(columns.size) { i ->
                        when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> null
                            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                            Cursor.FIELD_TYPE_BLOB -> c.getBlob(i).also { if (each == null) bytes += it.size }
                            else -> c.getString(i).also { if (each == null) bytes += it.length * 2L }
                        }
                    }
                    if (each != null) each(row) else rows += row
                }
                val more = each == null && !c.isLast && !c.isAfterLast && c.count > rows.size
                QueryResult(columns, rows, more, (System.nanoTime() - from) / 1_000_000)
            }
        } catch (e: OperationCanceledException) {
            currentCoroutineContext().ensureActive()
            throw QueryError(QueryError.Kind.TOO_LONG, (limitMs / 1000).toString())
        } catch (e: SQLiteException) {
            throw SqlText.explain(e.message.orEmpty())
        } catch (e: IllegalStateException) {
            throw QueryError(QueryError.Kind.OTHER, e.message.orEmpty())
        } finally {
            clock.cancel()
        }
    }

    /** With everything else the person deleted. */
    suspend fun delete() = lock.withLock { withContext(Dispatchers.IO) { SQLiteDatabase.deleteDatabase(file) } }

    private suspend fun <T> reading(block: suspend (SQLiteDatabase) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!file.exists()) fresh { _, _ -> }
            val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            try { block(d) } finally { d.close() }
        }
    }

    // ---- Making the copy ----------------------------------------------------------------------------

    private suspend fun fresh(progress: (Int, Int) -> Unit) {
        try {
            update(progress)
        } catch (e: SQLiteException) {
            // Damaged, or no longer readable: it is only a copy.
            SQLiteDatabase.deleteDatabase(file)
            update(progress)
        }
    }

    private suspend fun update(progress: (Int, Int) -> Unit) {
        val z = zone()
        val now = settings()
        val stamp = "$VERSION $z"
        file.parentFile?.mkdirs()
        val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        try {
            if (stampOf(d) != stamp) create(d, stamp)
            val parts = db.trips().segmentKeys().groupBy({ it.tripId }, { it.id })
            val places = db.zones().all().map { it.toPlace() }
            val all = db.trips().allWithTags()
            val had = HashMap<Long, Pair<String, String>>()
            d.rawQuery("SELECT id, k_drive, k_rest FROM _trips", null).use { c -> while (c.moveToNext()) had[c.getLong(0)] = c.getString(1) to c.getString(2) }
            d.tx {
                (had.keys - all.map { it.trip.id }.toSet()).forEach { id -> TABLES.forEach { (t, key) -> d.execSQL("DELETE FROM $t WHERE $key = $id") } }
                d.execSQL("DELETE FROM places")
                places.forEach { p -> d.insertOrThrow("places", null, ContentValues().apply { put("name", p.name); put("lat", p.lat); put("lon", p.lon); put("radius_m", p.radiusM) }) }
            }
            // The recording is read again only when it changed, or how its car's readings are judged.
            class Job(val t: TripWithTags, val drive: String, val rest: String)
            val jobs = all.mapNotNull { t ->
                val car = now.car(t.trip.vehicleId)
                val v = now.vehicle(t.trip.vehicleId)
                val drive = "${parts[t.trip.id]} ${t.trip.startTime} ${t.trip.endTime} ${car.rpmLimit} ${v.brakeThreshold} ${v.accelThreshold} ${v.kind}"
                val rest = listOf(row(t, now, places, z).let { v -> v.keySet().map { "$it=${v.get(it)}" }.sorted() }, t.tags.map { it.name }, places.map { listOf(it.name, it.lat, it.lon, it.radiusM) }.hashCode()).toString()
                if (had[t.trip.id] == drive to rest) null else Job(t, drive, rest)
            }
            val heavy = jobs.filter { had[it.t.trip.id]?.first != it.drive }
            for (j in jobs) if (had[j.t.trip.id]?.first == j.drive) d.tx {
                d.update("_trips", row(j.t, now, places, z).apply { put("k_rest", j.rest) }, "id = ${j.t.trip.id}", null)
                tags(d, j.t)
                near(d, j.t.trip.id, places)
            }
            var bad = 0
            heavy.forEachIndexed { n, j ->
                currentCoroutineContext().ensureActive()
                progress(n, heavy.size)
                val id = j.t.trip.id
                val read = try { trips.segments(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
                if (read == null) bad++
                val segments = read.orEmpty()
                d.tx {
                    TABLES.forEach { (t, key) -> d.execSQL("DELETE FROM $t WHERE $key = $id") }
                    // Not readable now: tried again the next time.
                    write(d, j.t, segments, now, places, z, if (read == null) "unread" else j.drive, j.rest)
                }
            }
            unread = bad
            if (heavy.isNotEmpty()) progress(heavy.size, heavy.size)
        } finally {
            d.close()
        }
    }

    private inline fun SQLiteDatabase.tx(block: () -> Unit) {
        beginTransaction()
        try { block(); setTransactionSuccessful() } finally { endTransaction() }
    }

    private fun stampOf(d: SQLiteDatabase): String? = runCatching { d.rawQuery("SELECT v FROM _made", null).use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()

    private fun create(d: SQLiteDatabase, stamp: String) = d.tx {
        val old = d.rawQuery("SELECT type, name FROM sqlite_master WHERE type IN ('table', 'view') AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
        old.sortedBy { it.first == "table" }.forEach { (type, name) -> d.execSQL("DROP $type \"$name\"") }
        SCHEMA.forEach(d::execSQL)
        d.execSQL("INSERT INTO _made VALUES (?)", arrayOf<Any>(stamp))
    }

    /** What can change without the recording changing: places, vehicle, tags, note, and the trip's own figures. */
    private fun row(t: TripWithTags, now: SettingsData, places: List<NamedPlace>, z: ZoneId) = ContentValues().apply {
        val e = t.trip
        val v = Garage.of(now.vehicles, e.vehicleId)
        put("start_ms", e.startTime); put("end_ms", e.endTime)
        put("start_local", local(e.startTime, z)); put("end_local", local(e.endTime, z))
        put("from_place", Places.placeAt(e.startLat, e.startLon, places)?.name ?: e.startPlace)
        put("to_place", Places.placeAt(e.endLat, e.endLon, places)?.name ?: e.endPlace)
        put("vehicle_id", v.id); put("vehicle", if (v.unset) null else vehicleName(v))
        put("passenger", if (e.passenger) 1 else 0); put("note", e.note.ifBlank { null })
        put("tags", t.tags.map { it.name }.sorted().joinToString(", ").ifEmpty { null })
        put("metres", e.distanceM); put("moving_ms", e.movingMs); put("standing_ms", e.idleMs); put("parked_ms", e.stoppedMs)
        put("top", e.maxSpeed.toDouble()); put("cruising", e.cruising?.toDouble())
        // Where nobody could have seen one, none counted is not none.
        put("hard_brakes", e.hardBrakes.takeIf { e.hardSeen == true }); put("hard_accels", e.hardAccels.takeIf { e.hardSeen == true })
        // Without any height the climb is not known, which is not none.
        put("climb", if (e.altMin == null) null else e.elevGain.toDouble())
        put("start_lat", e.startLat); put("start_lon", e.startLon); put("end_lat", e.endLat); put("end_lon", e.endLon)
    }

    private fun write(d: SQLiteDatabase, t: TripWithTags, segments: List<com.canis.hejje.domain.Segment>, now: SettingsData, places: List<NamedPlace>, z: ZoneId, drive: String, rest: String) {
        val id = t.trip.id
        val car = now.car(t.trip.vehicleId)
        val obd = ObdStats.compute(segments, car.rpmLimit, car.rpmTop)
        d.insertOrThrow("_trips", null, row(t, now, places, z).apply {
            put("id", id); put("k_drive", drive); put("k_rest", rest)
            put("recorded_ms", segments.sumOf { it.durationMs })
            val s = obd?.sums
            put("obd_ms", s?.coveredMs ?: 0L)
            if (obd?.fuel != null) { put("fuel", s!!.fuel); put("idle_fuel", s.idleFuel); put("fuel_unit", obd.fuelUnit) }
            put("eco_metres", s?.economyM ?: 0.0); put("eco_fuel", s?.economyFuel ?: 0.0)
            put("coolant", obd?.coolantMax?.toDouble()); put("warm_up_ms", obd?.warmUpMs)
            put("rpm_ms", s?.rpmMs ?: 0.0); put("rpm_moving_ms", s?.rpmMovingMs ?: 0L)
            put("peak_rpm", obd?.rpmMax?.toDouble()); put("volts", obd?.voltStart?.toDouble())
        })
        tags(d, t)
        val rows = AnalyseRows.readings(segments, car.rpmLimit)
        d.compileStatement("INSERT INTO _readings VALUES (" + List(READING.size) { "?" }.joinToString(",") + ")").use { s ->
            for (r in rows) {
                val v = listOf<Any?>(
                    id, r.part, r.i, r.t - t.trip.startTime, local(r.t, z), r.lengthMs, r.lat, r.lon, r.metres, r.movingMs, r.top, r.altitude,
                    r.obdMs, r.fuelMs, r.coolant, r.rpm, r.peakRpm, r.rpmMoving, r.rpmMovingMs, r.volts, r.fuel, r.idleFuel,
                )
                s.clearBindings()
                v.forEachIndexed { i, x -> when (x) { null -> s.bindNull(i + 1); is Double -> s.bindDouble(i + 1, x); is Number -> s.bindLong(i + 1, x.toLong()) } }
                s.executeInsert()
            }
        }
        AnalyseRows.stops(rows).forEach { s ->
            d.insertOrThrow("_stops", null, ContentValues().apply {
                put("trip_id", id); put("local", local(s.t, z)); put("ms", s.ms); put("engine_on_ms", s.engineOnMs); put("lat", s.lat); put("lon", s.lon)
            })
        }
        AnalyseRows.hard(segments, now.vehicle(t.trip.vehicleId)).forEach { h ->
            d.insertOrThrow("_hard", null, ContentValues().apply {
                put("trip_id", id); put("t", h.t); put("local", local(h.t, z)); put("brake", if (h.brake) 1 else 0); put("g", h.g); put("lat", h.lat); put("lon", h.lon)
            })
        }
        near(d, id, places)
    }

    private fun tags(d: SQLiteDatabase, t: TripWithTags) {
        d.execSQL("DELETE FROM trip_tags WHERE trip_id = ${t.trip.id}")
        t.tags.forEach { g -> d.insertOrThrow("trip_tags", null, ContentValues().apply { put("trip_id", t.trip.id); put("tag", g.name) }) }
    }

    /** Names the stops at one of your places. */
    private fun near(d: SQLiteDatabase, id: Long, places: List<NamedPlace>) {
        val at = d.rawQuery("SELECT rowid, lat, lon FROM _stops WHERE trip_id = $id AND lat IS NOT NULL", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to Places.placeAt(c.getDouble(1), c.getDouble(2), places)?.name) }
        }
        at.forEach { (row, name) -> d.update("_stops", ContentValues().apply { put("place", name) }, "rowid = $row", null) }
    }

    /** Seconds on the clock there and then, as if they were UTC: SQLite turns them into text without knowing time zones. */
    private fun local(ms: Long, z: ZoneId): Long = Math.floorDiv(ms, 1000L) + z.rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds

    private fun tagsOf(d: SQLiteDatabase): Map<Long, List<String>> = HashMap<Long, ArrayList<String>>().also { m ->
        d.rawQuery("SELECT trip_id, tag FROM trip_tags", null).use { c -> while (c.moveToNext()) m.getOrPut(c.getLong(0)) { ArrayList() } += c.getString(1) }
    }

    private fun facts(c: Cursor, tags: Map<Long, List<String>>): List<DriveFacts> = buildList {
        fun col(n: String) = c.getColumnIndexOrThrow(n)
        fun long(n: String) = c.getLong(col(n))
        fun num(n: String) = c.getDouble(col(n))
        fun numOrNull(n: String) = col(n).let { if (c.isNull(it)) null else c.getDouble(it) }
        fun text(n: String) = col(n).let { if (c.isNull(it)) null else c.getString(it) }
        while (c.moveToNext()) add(
            DriveFacts(
                long("id"), LocalDateTime.ofEpochSecond(long("start_local"), 0, ZoneOffset.UTC), long("vehicle_id"), long("passenger") == 1L, text("from_place"), text("to_place"),
                tags[long("id")].orEmpty(), num("metres"), long("moving_ms") + long("standing_ms"), long("moving_ms"), long("standing_ms"), num("top"), numOrNull("cruising"),
                numOrNull("hard_brakes")?.toInt(), numOrNull("hard_accels")?.toInt(), numOrNull("climb"), numOrNull("fuel"), text("fuel_unit"), num("eco_metres"), num("eco_fuel"), numOrNull("idle_fuel"),
                numOrNull("coolant"), numOrNull("warm_up_ms")?.toLong(), num("rpm_ms"), long("rpm_moving_ms"), numOrNull("peak_rpm"), numOrNull("volts"), long("obd_ms"), long("recorded_ms"),
            ),
        )
    }

    private fun reading(c: Cursor): ReadingRow {
        fun num(n: String) = READING.indexOf(n).let { if (c.isNull(it)) null else c.getDouble(it) }
        fun long(n: String) = c.getLong(READING.indexOf(n))
        return ReadingRow(
            c.getInt(1), c.getInt(2), long("off_ms"), long("length_ms"), num("lat"), num("lon"), num("metres")!!, long("moving_ms"), num("top")!!, num("altitude"),
            long("obd_ms"), long("fuel_ms"), num("coolant"), num("rpm"), num("peak_rpm"), num("rpm_moving"), long("rpm_moving_ms"), num("volts"), num("fuel"), num("idle_fuel"),
        )
    }

    companion object {
        const val NAME = "analyse.db"
        /** Raise it when the tables or how they are worked out change: the copy is then made again. */
        const val VERSION = 4
        const val LIMIT_MS = 10_000L
        const val MAX_ROWS = 5_000
        const val FILE_LIMIT_MS = 120_000L
        private const val MAX_BYTES = 8_000_000L
        private const val AWAY_M = 200.0
        private const val CELL_M = 120L

        /** The tables kept trip by trip, and the column that says whose row it is. */
        private val TABLES = listOf("_trips" to "id", "_readings" to "trip_id", "_stops" to "trip_id", "_hard" to "trip_id", "trip_tags" to "trip_id")

        private val READING = listOf(
            "trip_id", "part", "i", "off_ms", "local", "length_ms", "lat", "lon", "metres", "moving_ms", "top", "altitude",
            "obd_ms", "fuel_ms", "coolant", "rpm", "peak_rpm", "rpm_moving", "rpm_moving_ms", "volts", "fuel", "idle_fuel",
        )
        private val LAT = READING.indexOf("lat")
        private val LON = READING.indexOf("lon")

        private const val AT = "'%Y-%m-%d %H:%M:%S'"

        /**
         * The figures are kept in tables whose names begin with _, in the units they were measured in; what
         * queries read are views on them, in km, minutes and litres. As decimals, so nothing is cut off when dividing.
         */
        private val SCHEMA = listOf(
            "CREATE TABLE _made (v TEXT NOT NULL)",
            "CREATE TABLE _trips (id INTEGER PRIMARY KEY, k_drive TEXT, k_rest TEXT, start_ms INTEGER, end_ms INTEGER, start_local INTEGER, end_local INTEGER, from_place TEXT, to_place TEXT, " +
                "vehicle_id INTEGER, vehicle TEXT, passenger INTEGER, note TEXT, tags TEXT, metres REAL, moving_ms INTEGER, standing_ms INTEGER, parked_ms INTEGER, top REAL, cruising REAL, hard_brakes INTEGER, " +
                "hard_accels INTEGER, climb REAL, start_lat REAL, start_lon REAL, end_lat REAL, end_lon REAL, recorded_ms INTEGER, obd_ms INTEGER, fuel REAL, idle_fuel REAL, fuel_unit TEXT, " +
                "eco_metres REAL, eco_fuel REAL, coolant REAL, warm_up_ms INTEGER, rpm_ms REAL, rpm_moving_ms INTEGER, peak_rpm REAL, volts REAL)",
            "CREATE TABLE _readings (" + READING.joinToString { it + if (it in setOf("trip_id", "part", "i", "off_ms", "local") || it.endsWith("_ms")) " INTEGER" else " REAL" } +
                ", PRIMARY KEY (trip_id, part, i)) WITHOUT ROWID",
            "CREATE TABLE _stops (trip_id INTEGER, local INTEGER, ms INTEGER, engine_on_ms INTEGER, lat REAL, lon REAL, place TEXT)",
            "CREATE TABLE _hard (trip_id INTEGER, t INTEGER, local INTEGER, brake INTEGER, g REAL, lat REAL, lon REAL)",
            "CREATE TABLE trip_tags (trip_id INTEGER, tag TEXT)",
            "CREATE TABLE places (name TEXT, lat REAL, lon REAL, radius_m REAL)",
            "CREATE INDEX _stops_trip ON _stops (trip_id)",
            "CREATE INDEX _hard_trip ON _hard (trip_id)",
            "CREATE INDEX _tags_trip ON trip_tags (trip_id)",
            "CREATE VIEW trips AS SELECT id, strftime('%Y-%m-%d', start_local, 'unixepoch') AS date, strftime('%H:%M', start_local, 'unixepoch') AS start, " +
                "strftime($AT, start_local, 'unixepoch') AS started, strftime($AT, end_local, 'unixepoch') AS ended, strftime('%Y', start_local, 'unixepoch') AS year, " +
                "strftime('%Y-%m', start_local, 'unixepoch') AS month, date(start_local, 'unixepoch', '-6 days', 'weekday 1') AS week, " +
                "substr('SunMonTueWedThuFriSat', 1 + 3 * strftime('%w', start_local, 'unixepoch'), 3) AS weekday, (strftime('%w', start_local, 'unixepoch') + 6) % 7 AS day_no, " +
                "CAST(strftime('%H', start_local, 'unixepoch') AS INTEGER) AS hour, from_place, to_place, vehicle, vehicle_id, tags, note, passenger, metres / 1000.0 AS km, " +
                "(moving_ms + standing_ms) / 60000.0 AS total_min, moving_ms / 60000.0 AS moving_min, standing_ms / 60000.0 AS standing_min, parked_ms / 60000.0 AS parked_min, " +
                "CASE WHEN moving_ms > 0 THEN metres / (moving_ms / 1000.0) * 3.6 END AS avg_kmh, top * 3.6 AS top_kmh, cruising * 3.6 AS cruise_kmh, hard_brakes, hard_accels, climb AS climb_m, " +
                "fuel AS fuel_l, CASE WHEN eco_fuel > 0.01 THEN eco_metres / 1000.0 / eco_fuel END AS kmpl, CASE WHEN fuel IS NOT NULL THEN eco_metres / 1000.0 END AS obd_km, " +
                "CASE WHEN fuel IS NOT NULL THEN eco_fuel END AS obd_fuel_l, idle_fuel AS idle_fuel_l, fuel_unit, coolant AS peak_coolant_c, warm_up_ms / 60000.0 AS warmup_min, " +
                "CASE WHEN rpm_moving_ms > 0 THEN rpm_ms / rpm_moving_ms END AS avg_rpm, CASE WHEN rpm_moving_ms > 0 THEN rpm_moving_ms / 60000.0 END AS rpm_min, peak_rpm, volts AS start_volts, " +
                "obd_ms / 60000.0 AS obd_min, recorded_ms / 60000.0 AS recorded_min FROM _trips",
            "CREATE VIEW readings AS SELECT trip_id, strftime($AT, local, 'unixepoch') AS at, off_ms / 1000.0 AS sec, length_ms / 1000.0 AS seconds, lat, lon, metres, moving_ms / 1000.0 AS moving_sec, " +
                "max(length_ms - moving_ms, 0) / 1000.0 AS standing_sec, CASE WHEN length_ms > 0 THEN metres / (length_ms / 1000.0) * 3.6 END AS kmh, top * 3.6 AS max_kmh, altitude AS altitude_m, " +
                "coolant AS coolant_c, rpm, peak_rpm, rpm_moving, rpm_moving_ms / 1000.0 AS rpm_sec, volts, fuel AS fuel_ml, idle_fuel AS idle_fuel_ml, fuel_ms / 1000.0 AS fuel_sec, obd_ms / 1000.0 AS obd_sec FROM _readings",
            "CREATE VIEW stops AS SELECT trip_id, strftime($AT, local, 'unixepoch') AS at, ms / 60000.0 AS minutes, engine_on_ms / 60000.0 AS engine_on_min, place, lat, lon FROM _stops",
            "CREATE VIEW hard_events AS SELECT trip_id, strftime($AT, local, 'unixepoch') AS at, CASE brake WHEN 1 THEN 'brake' ELSE 'accelerate' END AS kind, g, lat, lon FROM _hard",
        )
    }
}
