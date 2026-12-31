package com.canis.hejje.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val MARK = "SELECT t.id, t.uuid, t.note, t.startPlace, t.endPlace, t.vehicleId, t.passenger, t.editedAt, " +
    "(SELECT group_concat(id) FROM (SELECT id FROM segments WHERE tripId = t.id ORDER BY id)) AS segments, " +
    "(SELECT group_concat(id) FROM (SELECT id FROM trip_raw WHERE tripId = t.id ORDER BY id)) AS raw, " +
    "(SELECT group_concat(name, char(10)) FROM (SELECT g.name FROM tags g JOIN trip_tags x ON x.tagId = g.id WHERE x.tripId = t.id ORDER BY g.name)) AS tags FROM trips t"

private const val EXTRAS = "SELECT x.tripId, x.kind, t.startTime, t.endTime FROM trip_extras x JOIN trips t ON t.id = x.tripId"
/** The same as [com.canis.hejje.domain.Saved.due]; `ExtrasTest` holds the two together. */
private const val DUE = "(x.state = 0 OR x.version < :version OR (x.again > 0 AND x.again <= :now) OR (x.kind = 'wild' AND (x.fromTime != t.startTime OR x.toTime != t.endTime)) OR x.fromTime > t.startTime OR x.toTime < t.endTime)"

@Dao
interface TripDao {
    @Transaction
    @Query("SELECT * FROM trips ORDER BY startTime DESC")
    fun observeTrips(): Flow<List<TripWithTags>>

    @Transaction
    @Query("SELECT * FROM trips ORDER BY startTime, id")
    suspend fun allWithTags(): List<TripWithTags>

    @Transaction
    @Query("SELECT * FROM trips WHERE id = :id")
    fun observeTrip(id: Long): Flow<TripWithTags?>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun trip(id: Long): TripEntity?

    @Query("SELECT * FROM trips ORDER BY endTime DESC LIMIT 1")
    suspend fun latest(): TripEntity?

    @Query("SELECT * FROM trips ORDER BY startTime, id")
    suspend fun all(): List<TripEntity>

    /** The trip ordered just before (startTime, id), the same order as [all]. */
    @Query("SELECT * FROM trips WHERE startTime < :start OR (startTime = :start AND id < :id) ORDER BY startTime DESC, id DESC LIMIT 1")
    suspend fun before(start: Long, id: Long): TripEntity?

    @Query("SELECT * FROM trips WHERE startTime > :start OR (startTime = :start AND id > :id) ORDER BY startTime, id LIMIT 1")
    suspend fun after(start: Long, id: Long): TripEntity?

    /** The most recent trips with fuel figures from the OBD adapter, newest first. */
    @Query("SELECT * FROM trips WHERE fuel IS NOT NULL ORDER BY startTime DESC, id DESC LIMIT :limit")
    suspend fun withFuel(limit: Int): List<TripEntity>

    /** The same for one vehicle ([orUnset]: also trips from before vehicles, which were the first car's). */
    @Query("SELECT * FROM trips WHERE fuel IS NOT NULL AND (vehicleId = :vehicleId OR (:orUnset AND vehicleId IS NULL)) ORDER BY startTime DESC, id DESC LIMIT :limit")
    suspend fun withFuel(vehicleId: Long, orUnset: Boolean, limit: Int): List<TripEntity>

    @Query("SELECT * FROM trips WHERE startPlace IS NULL OR endPlace IS NULL ORDER BY startTime DESC LIMIT :limit")
    suspend fun withoutPlaces(limit: Int): List<TripEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trip: TripEntity): Long

    @Update
    suspend fun update(trip: TripEntity)

    /** Every trip's uuid, newest drive first. */
    @Query("SELECT uuid FROM trips ORDER BY startTime DESC, id DESC")
    suspend fun uuids(): List<String>

    /** Trips that share time with one from [start] to [end]. */
    @Query("SELECT uuid, startTime, endTime FROM trips WHERE startTime < :end AND endTime > :start")
    suspend fun during(start: Long, end: Long): List<TripTime>

    @Query("$MARK ORDER BY t.startTime DESC")
    suspend fun marks(): List<TripMark>

    @Query("$MARK WHERE t.uuid = :uuid")
    suspend fun mark(uuid: String): TripMark?

    @Query("SELECT * FROM trips WHERE uuid = :uuid LIMIT 1")
    suspend fun byUuid(uuid: String): TripEntity?

    @Query("DELETE FROM trips WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM trips")
    suspend fun deleteAll()

    @Query("SELECT * FROM segments WHERE tripId = :tripId ORDER BY startTime")
    suspend fun segments(tripId: Long): List<SegmentEntity>

    /** Which segments there are, without their data. A changed trip gets new segment ids. */
    @Query("SELECT id, tripId FROM segments ORDER BY tripId, startTime")
    suspend fun segmentKeys(): List<SegmentKey>

    /** From when to when each part of each trip was driven, without its data. */
    @Query("SELECT tripId, startTime, endTime FROM segments ORDER BY tripId, startTime")
    suspend fun segmentTimes(): List<SegmentTime>

    @Query("SELECT * FROM segments WHERE id = :id")
    suspend fun segment(id: Long): SegmentEntity?

    @Query("SELECT * FROM segments ORDER BY tripId, startTime")
    suspend fun allSegments(): List<SegmentEntity>

    @Insert
    suspend fun insertSegments(segments: List<SegmentEntity>)

    @Query("DELETE FROM segments WHERE tripId = :tripId")
    suspend fun deleteSegments(tripId: Long)

    @Query("SELECT * FROM tags ORDER BY preset DESC, name COLLATE NOCASE")
    fun observeTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags")
    suspend fun tags(): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTag(tag: TagEntity): Long

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun tagByName(name: String): TagEntity?

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteTag(id: Long)

    @Query("DELETE FROM tags WHERE preset = 0")
    suspend fun deleteCustomTags()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTripTag(link: TripTagEntity)

    @Query("DELETE FROM trip_tags WHERE tripId = :tripId AND tagId = :tagId")
    suspend fun removeTripTag(tripId: Long, tagId: Long)

    @Query("SELECT tagId FROM trip_tags WHERE tripId = :tripId")
    suspend fun tagIds(tripId: Long): List<Long>

    @Query("SELECT t.name FROM tags t JOIN trip_tags x ON x.tagId = t.id WHERE x.tripId = :tripId")
    suspend fun tagNames(tripId: Long): List<String>
}

/** A trip without its drive: what tells whether it changed. [segments] and [raw]: row numbers, new ones whenever a drive is saved. */
data class TripMark(
    val id: Long, val uuid: String, val note: String, val startPlace: String?, val endPlace: String?, val vehicleId: Long?, val passenger: Boolean, val editedAt: Long,
    val segments: String?, val raw: String?, /** Names with a line break between them. */ val tags: String?,
) {
    fun tagNames(): List<String> = tags?.split('\n').orEmpty().filter { it.isNotEmpty() }
}

@Dao
interface TripRawDao {
    @Query("SELECT * FROM trip_raw WHERE tripId = :tripId ORDER BY startTime")
    suspend fun of(tripId: Long): List<TripRawEntity>

    /** What each trip is made of, by numbers that are never used again: its drive's pieces, and those of its recording as negative ones. */
    @Query("SELECT id, tripId FROM segments UNION ALL SELECT -id, tripId FROM trip_raw")
    suspend fun pieces(): List<SegmentKey>

    @Insert
    suspend fun insert(rows: List<TripRawEntity>)

    @Query("DELETE FROM trip_raw WHERE tripId = :tripId")
    suspend fun delete(tripId: Long)
}

@Dao
interface ChangeDao {
    @Query("SELECT * FROM changes")
    suspend fun all(): List<ChangeEntity>

    @Query("SELECT * FROM changes WHERE uuid = :uuid")
    suspend fun of(uuid: String): ChangeEntity?

    /** Trips changed or deleted here that GitHub does not have yet. */
    @Query("SELECT COUNT(*) FROM changes WHERE old = 0")
    fun count(): Flow<Int>

    /** Crosses one off, unless the trip changed again meanwhile. */
    @Query("DELETE FROM changes WHERE uuid = :uuid AND id = :id")
    suspend fun done(uuid: String, id: Long)

    @Query("DELETE FROM changes WHERE uuid = :uuid")
    suspend fun forget(uuid: String)

    @Query("DELETE FROM changes WHERE deleted = 1")
    suspend fun forgetDeletes()

    /** Every trip counts as changed (a new repository). */
    @Query("INSERT OR IGNORE INTO changes(uuid, deleted, old) SELECT uuid, 0, 0 FROM trips")
    suspend fun addAll()

    @Query("INSERT OR REPLACE INTO changes(uuid, deleted, old) VALUES(:uuid, 0, 0)")
    suspend fun add(uuid: String)

    @Query("INSERT OR IGNORE INTO changes(uuid, deleted, old) VALUES(:uuid, 1, 0)")
    suspend fun addDeleted(uuid: String)
}

@Dao
interface ZoneDao {
    @Query("SELECT * FROM zones ORDER BY name COLLATE NOCASE")
    fun observe(): Flow<List<ZoneEntity>>

    @Query("SELECT * FROM zones")
    suspend fun all(): List<ZoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(zone: ZoneEntity): Long

    @Query("DELETE FROM zones WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM zones")
    suspend fun deleteAll()
}

@Dao
interface StopAskDao {
    @Insert
    suspend fun insert(ask: StopAskEntity): Long

    @Query("SELECT * FROM stop_asks WHERE id = :id")
    suspend fun get(id: Long): StopAskEntity?

    @Query("SELECT * FROM stop_asks WHERE at >= :since ORDER BY at")
    suspend fun since(since: Long): List<StopAskEntity>

    @Query("SELECT * FROM stop_asks WHERE state = 'dismissed'")
    suspend fun dismissed(): List<StopAskEntity>

    @Update
    suspend fun update(ask: StopAskEntity)

    @Query("DELETE FROM stop_asks")
    suspend fun deleteAll()
}

@Dao
interface PlaceDao {
    @Query("SELECT * FROM places WHERE `key` = :key")
    suspend fun get(key: String): PlaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(place: PlaceEntity)

    @Query("DELETE FROM places")
    suspend fun deleteAll()
}

@Dao
interface LogDao {
    @Insert
    suspend fun insert(entry: LogEntity)

    @Query("SELECT * FROM log WHERE t >= :since ORDER BY t DESC, id DESC LIMIT 400")
    fun observe(since: Long): Flow<List<LogEntity>>

    @Query("SELECT * FROM log WHERE t >= :since ORDER BY t DESC, id DESC LIMIT 400")
    suspend fun recent(since: Long): List<LogEntity>

    @Query("DELETE FROM log WHERE t < :before")
    suspend fun deleteBefore(before: Long)

    @Query("DELETE FROM log")
    suspend fun deleteAll()
}

@Dao
interface ObdDao {
    @Insert
    suspend fun insert(points: List<ObdPointEntity>)

    @Query("SELECT * FROM obd_points WHERE session = :session ORDER BY t")
    suspend fun points(session: String): List<ObdPointEntity>

    @Query("SELECT DISTINCT session FROM obd_points")
    suspend fun sessions(): List<String>

    @Query("DELETE FROM obd_points WHERE session = :session")
    suspend fun delete(session: String)

    @Query("DELETE FROM obd_points")
    suspend fun deleteAll()
}

@Dao
interface RawDao {
    @Insert
    suspend fun insert(points: List<RawPointEntity>)

    @Query("SELECT * FROM raw_points WHERE session = :session ORDER BY t")
    suspend fun points(session: String): List<RawPointEntity>

    @Query("SELECT MIN(t) FROM raw_points WHERE session = :session")
    suspend fun firstTime(session: String): Long?

    @Query("SELECT MAX(t) FROM raw_points WHERE session = :session")
    suspend fun lastTime(session: String): Long?

    @Query("SELECT t FROM raw_points WHERE session = :session")
    suspend fun times(session: String): List<Long>

    @Query("SELECT DISTINCT session FROM raw_points")
    suspend fun sessions(): List<String>

    @Query("DELETE FROM raw_points WHERE session = :session")
    suspend fun delete(session: String)

    @Query("DELETE FROM raw_points")
    suspend fun deleteAll()
}

@Dao
interface RoadSegmentDao {
    @Query("SELECT * FROM road_segments ORDER BY createdAt")
    fun observe(): Flow<List<RoadSegmentEntity>>

    @Query("SELECT * FROM road_segments")
    suspend fun all(): List<RoadSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(segment: RoadSegmentEntity): Long

    @Query("DELETE FROM road_segments WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM road_segments")
    suspend fun deleteAll()
}

@Dao
interface SightingDao {
    @Query("SELECT * FROM sightings ORDER BY time")
    fun observe(): Flow<List<SightingEntity>>

    @Query("SELECT * FROM sightings ORDER BY createdAt")
    suspend fun all(): List<SightingEntity>

    @Query("SELECT * FROM sightings WHERE id = :id")
    suspend fun byId(id: Long): SightingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sighting: SightingEntity): Long

    @Query("DELETE FROM sightings WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM sightings")
    suspend fun deleteAll()
}

@Dao
interface RouteDao {
    @Query("SELECT * FROM routes ORDER BY createdAt, uuid")
    fun observe(): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes ORDER BY createdAt, uuid")
    suspend fun all(): List<RouteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(route: RouteEntity): Long

    @Query("DELETE FROM routes WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM routes")
    suspend fun deleteAll()
}

@Dao
interface MomentDao {
    @Query("SELECT * FROM moments ORDER BY time DESC, id DESC")
    fun observe(): Flow<List<MomentEntity>>

    @Query("SELECT * FROM moments ORDER BY time DESC, id DESC")
    suspend fun all(): List<MomentEntity>

    @Query("SELECT * FROM moments WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): MomentEntity?

    @Query("SELECT * FROM moments WHERE lat IS NULL AND time BETWEEN :from AND :to")
    suspend fun withoutPlace(from: Long, to: Long): List<MomentEntity>

    /** Only while it has none: a place is never put in the place of another. */
    @Query("UPDATE moments SET lat = :lat, lon = :lon WHERE uuid = :uuid AND lat IS NULL")
    suspend fun place(uuid: String, lat: Double, lon: Double)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(moment: MomentEntity): Long

    @Query("DELETE FROM moments WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM moments")
    suspend fun deleteAll()
}

@Dao
interface SavedViewDao {
    @Query("SELECT * FROM saved_views ORDER BY createdAt DESC, id DESC")
    fun observe(): Flow<List<SavedViewEntity>>

    @Query("SELECT * FROM saved_views ORDER BY createdAt, id")
    suspend fun all(): List<SavedViewEntity>

    @Query("SELECT * FROM saved_views WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): SavedViewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(view: SavedViewEntity): Long

    @Query("DELETE FROM saved_views WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM saved_views")
    suspend fun deleteAll()
}

/** A row of trip_extras without what it holds: enough to tell whether it changed. */
data class ExtraMark(
    val id: Long, val uuid: String, val kind: String, val state: Int, val source: String, val fetchedAt: Long, val version: Int, val fromTime: Long, val toTime: Long, val again: Long,
)

data class ExtraLight(val id: Long, val tripId: Long, val kind: String, val fromTime: Long, val toTime: Long)

/** What waits to be worked out. */
data class ExtraDue(val tripId: Long, val kind: String, val startTime: Long, val endTime: Long)

data class ExtraProgress(val trips: Int, val waiting: Int, val unreadable: Int)

@Dao
interface TripExtraDao {
    @Query("SELECT * FROM trip_extras WHERE tripId = :tripId")
    suspend fun of(tripId: Long): List<TripExtraEntity>

    @Query("SELECT * FROM trip_extras WHERE tripId = :tripId AND kind = :kind")
    suspend fun one(tripId: Long, kind: String): TripExtraEntity?

    @Query("SELECT * FROM trip_extras WHERE tripId = :tripId AND kind IN (:kinds)")
    fun observe(tripId: Long, kinds: List<String>): Flow<List<TripExtraEntity>>

    /** Every row of these kinds that holds something, light enough for all trips at once. */
    @Query("SELECT x.id, t.uuid, x.kind, x.state, x.source, x.fetchedAt, x.version, x.fromTime, x.toTime, x.again FROM trip_extras x JOIN trips t ON t.id = x.tripId WHERE x.state != 0")
    suspend fun marks(): List<ExtraMark>

    @Query("SELECT id, tripId, kind, fromTime, toTime FROM trip_extras WHERE kind IN (:kinds) AND state != 0")
    suspend fun light(kinds: List<String>): List<ExtraLight>

    @Query("SELECT * FROM trip_extras WHERE id = :id")
    suspend fun row(id: Long): TripExtraEntity?

    @Query("SELECT id FROM trip_extras WHERE kind IN (:kinds)")
    fun observeIds(kinds: List<String>): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: TripExtraEntity)

    @Query("$EXTRAS WHERE x.kind IN (:kinds) AND t.endTime >= :since AND $DUE ORDER BY t.startTime DESC, x.id")
    suspend fun due(kinds: List<String>, since: Long, now: Long, version: Int): List<ExtraDue>

    @Query(
        "SELECT (SELECT count(*) FROM trips) AS trips, count(DISTINCT CASE WHEN $DUE THEN t.id END) AS waiting, count(DISTINCT CASE WHEN x.state = 3 THEN t.id END) AS unreadable " +
            "FROM trip_extras x JOIN trips t ON t.id = x.tripId WHERE x.kind IN (:kinds)",
    )
    fun progress(kinds: List<String>, now: Long, version: Int): Flow<ExtraProgress>

    /** The wild parts found while the land was not to be looked at: only reserves were known then. */
    @Query("UPDATE trip_extras SET again = 1 WHERE kind = 'wild' AND source = :without")
    suspend fun redoWild(without: String)
}
