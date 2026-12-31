package com.canis.hejje.data.db

import com.canis.hejje.AppContainer
import com.canis.hejje.data.entity
import com.canis.hejje.data.packed
import com.canis.hejje.desktop.Library
import com.canis.hejje.desktop.numberOf
import com.canis.hejje.domain.BackupMoment
import com.canis.hejje.domain.BackupRoadSegment
import com.canis.hejje.domain.BackupRoute
import com.canis.hejje.domain.BackupSighting
import com.canis.hejje.domain.BackupView
import com.canis.hejje.domain.BackupZone
import com.canis.hejje.domain.SyncMeta
import com.canis.hejje.sync.Store
import com.canis.hejje.sync.Things
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer

class HejjeDb(container: AppContainer) {
    private val zones = Zones(container)
    private val segments = Segments(container)
    private val sightings = Sightings(container)
    private val views = Views(container)
    private val moments = Moments(container)
    private val routes = MyRoutes(container)
    private val trips = Trips(container)
    fun zones() = zones
    fun roadSegments() = segments
    fun sightings() = sightings
    fun savedViews() = views
    fun moments() = moments
    fun routes() = routes
    fun trips() = trips

    class Zones(private val container: AppContainer) {
        private val all: Flow<List<ZoneEntity>> = container.read {
            container.desk.library.places().map { p -> p.zone.let { ZoneEntity(numberOf(p.id), it.name, it.lat, it.lon, it.radiusM, it.icon, it.hide, it.tag, it.rating, it.purpose) } }
        }
        fun observe() = all
        suspend fun all() = all.first()
        private suspend fun edit(change: (Library) -> Unit) = withContext(Dispatchers.IO) { change(container.desk.library); container.desk.changed() }
        /** One just deleted keeps its id, so that taking it back is not a second place. */
        private val ids = java.util.concurrent.ConcurrentHashMap<Long, String>()
        private fun Library.id(number: Long) = places().firstOrNull { numberOf(it.id) == number }?.id ?: ids[number]

        suspend fun upsert(z: ZoneEntity) = edit { l ->
            l.savePlace(if (z.id == 0L) Store.newDevice() else l.id(z.id), BackupZone(z.name, z.lat, z.lon, z.radiusM, z.icon, z.hide, z.tag, z.rating, z.purpose))
        }
        suspend fun delete(number: Long) = edit { l -> l.id(number)?.let { ids[number] = it; l.deletePlace(it) } }
    }

    /** Records that the phones share, with the numbers the screens know them by. */
    abstract class Shared<E, B : Any>(protected val container: AppContainer, private val kind: String, private val form: KSerializer<B>, private val show: (Long, B) -> E) {
        private val library get() = container.desk.library
        private val all: Flow<List<E>> = container.read { library.things(kind, form).map { (id, b) -> show(numberOf(id), b) } }
        fun observe() = all
        suspend fun all(): List<E> = withContext(Dispatchers.IO) { library.things(kind, form).map { (id, b) -> show(numberOf(id), b) } }
        /** One just deleted keeps its id, so that taking it back is not a second one. */
        private val gone = java.util.concurrent.ConcurrentHashMap<Long, String>()
        protected suspend fun save(number: Long, b: B, id: String): Long = withContext(Dispatchers.IO) {
            val known = if (number == 0L) null else library.things(kind, form).firstOrNull { numberOf(it.first) == number }?.first ?: gone[number]
            library.saveThing(kind, known ?: id, form, b)
            container.desk.changed()
            numberOf(known ?: id)
        }
        protected suspend fun remove(which: (Long, String) -> Boolean) = withContext(Dispatchers.IO) {
            library.things(kind, form).filter { which(numberOf(it.first), it.first) }.forEach { gone[numberOf(it.first)] = it.first; library.deleteThing(kind, it.first) }
            container.desk.changed()
        }
    }

    class Segments(c: AppContainer) : Shared<RoadSegmentEntity, BackupRoadSegment>(c, Things.ROAD, BackupRoadSegment.serializer(), { n, r -> RoadSegmentEntity(n, r.name, r.aLat, r.aLon, r.bLat, r.bLon, 0) }) {
        suspend fun upsert(s: RoadSegmentEntity): Long = save(s.id, BackupRoadSegment(s.name, s.aLat, s.aLon, s.bLat, s.bLon), Things.roadId(s.aLat, s.aLon, s.bLat, s.bLon))
        suspend fun delete(number: Long) = remove { n, _ -> n == number }
    }

    class Sightings(c: AppContainer) : Shared<SightingEntity, BackupSighting>(c, Things.SIGHTING, BackupSighting.serializer(), { n, s -> SightingEntity(n, s.kind, s.name, s.count, s.lat, s.lon, s.time, s.createdAt) }) {
        suspend fun byId(number: Long): SightingEntity? = all().firstOrNull { it.id == number }
        suspend fun upsert(s: SightingEntity): Long = BackupSighting(s.kind, s.name, s.count, s.lat, s.lon, s.time, s.createdAt).let { save(s.id, it, SyncMeta.sightingKey(it)) }
        suspend fun delete(number: Long) = remove { n, _ -> n == number }
    }

    class Views(c: AppContainer) : Shared<SavedViewEntity, BackupView>(c, Things.VIEW, BackupView.serializer(), { n, v -> SavedViewEntity(n, v.uuid, v.kind, v.name, v.body, v.createdAt, v.editedAt) }) {
        suspend fun upsert(v: SavedViewEntity): Long = save(v.id, BackupView(v.uuid, v.kind, v.name, v.body, v.createdAt, v.editedAt), v.uuid)
        suspend fun delete(uuid: String) = remove { _, id -> id == uuid }
    }

    class Moments(c: AppContainer) : Shared<MomentEntity, BackupMoment>(c, Things.MOMENT, BackupMoment.serializer(), { n, m -> m.entity(n) }) {
        suspend fun byUuid(uuid: String): MomentEntity? = all().firstOrNull { it.uuid == uuid }
        suspend fun upsert(m: MomentEntity): Long = save(m.id, m.packed(), m.uuid)
        suspend fun delete(uuid: String) = remove { _, id -> id == uuid }
    }

    class MyRoutes(c: AppContainer) : Shared<RouteEntity, BackupRoute>(c, Things.ROUTE, BackupRoute.serializer(), { n, r -> r.entity(n) }) {
        suspend fun upsert(r: RouteEntity): Long = save(r.id, r.packed(), r.uuid)
        suspend fun delete(uuid: String) = remove { _, id -> id == uuid }
    }

    class Trips(private val container: AppContainer) {
        /** Which recording each trip has; it changes when the drive does. */
        suspend fun segmentKeys(): List<SegmentKey> = withContext(Dispatchers.IO) { container.desk.library.recordings().map { (trip, drive) -> SegmentKey(numberOf(drive), numberOf(trip)) } }
        /** Only trips parked on the way have parts of their own; the others are one, from start to end. */
        suspend fun segmentTimes(): List<SegmentTime> = withContext(Dispatchers.IO) { container.desk.library.partTimes().flatMap { (id, parts) -> parts.map { SegmentTime(id, it.first, it.last) } } }
        suspend fun allWithTags(): List<TripWithTags> = withContext(Dispatchers.IO) { container.desk.library.everything() }
    }
}
