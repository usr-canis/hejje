package com.canis.hejje.data

import com.canis.hejje.AppContainer
import com.canis.hejje.data.db.TagEntity
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.desktop.Desk
import com.canis.hejje.desktop.numberOf
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.TripTrack
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.obd.FuelScale
import com.canis.hejje.sync.Things
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** What an edit replaced. On the desktop each edit offers its own way back. */
class Undo(val back: suspend () -> Unit)

class TripRepository(private val container: AppContainer) {
    private val library get() = container.desk.library

    val trips: Flow<List<TripWithTags>> = container.read { library.everything() }
    val tags: Flow<List<TagEntity>> = container.read { library.tags().map { TagEntity(numberOf(Things.tagId(it)), it) } }

    suspend fun undo(u: Undo) = u.back()
    suspend fun all(): List<TripEntity> = trips.first().map { it.trip }
    suspend fun trip(id: Long): TripEntity? = trips.first().firstOrNull { it.trip.id == id }?.trip ?: withContext(Dispatchers.IO) { library.idOf(id)?.let(library::trip)?.trip }
    private var learned: Pair<List<Any>, FuelScale?>? = null
    /** The fuel colours' ends from the car's own latest drives, as on the phone. */
    suspend fun learnedFuelScale(unit: String, vehicle: Long): FuelScale? {
        val recent = trips.first().map { it.trip }.filter { it.fuel != null && (it.vehicleId == vehicle || vehicle == Vehicle.FIRST_ID && it.vehicleId == null) }.take(FuelScale.TRIPS)
        val key: List<Any> = recent.map { listOf(it.id, it.endTime, it.distanceM) } + unit + vehicle
        learned?.let { (k, scale) -> if (k == key) return scale }
        return withContext(Dispatchers.Default) { FuelScale.learn(recent.flatMap { segments(it.id) }, unit) }.also { learned = key to it }
    }
    fun vehicleOf(id: Long?): Vehicle = container.settings.current.vehicle(id)
    suspend fun latest(): TripEntity? = trips.first().firstOrNull()?.trip
    suspend fun segments(id: Long): List<Segment> = withContext(Dispatchers.IO) { library.idOf(id)?.let(library::segments).orEmpty() }
    suspend fun raw(id: Long): List<com.canis.hejje.domain.TripRaw> = withContext(Dispatchers.IO) { library.idOf(id)?.let(library::raw).orEmpty() }

    /** A number for each trip that is another once its drive or its recording is. */
    suspend fun pieces(): Map<Long, Long> = trips.first().associate { it.trip.id to 0L }.let { all -> withContext(Dispatchers.IO) { all.mapValues { (id, _) -> library.idOf(id)?.let(library::pieces) ?: 0 } } }

    /** Every drive, each read only when it is asked for: years of them do not fit in memory at once. */
    suspend fun tracks(): List<TripTrack> {
        val all = trips.first()
        return object : AbstractList<TripTrack>() {
            override val size get() = all.size
            override fun get(index: Int) = all[index].trip.let { TripTrack(it.id, library.segments(it.uuid)) }
        }
    }
}

class SettingsStore(private val desk: Desk, val data: StateFlow<SettingsData>) {
    val current: SettingsData get() = data.value
    suspend fun update(change: (SettingsData) -> SettingsData) {
        val s = change(current)
        desk.set { it.copy(miles = s.miles, theme = s.theme, bySpeed = s.routeBySpeed, byFuel = s.routeByFuel, engine = s.showEngine, zones = s.zonesInApp) }
    }
}

/** Names of places. The desktop asks nobody: it knows the names the trips already have. */
class PlaceRepository(private val trips: TripRepository) {
    private var known: Pair<List<TripWithTags>, Map<String, String>>? = null

    suspend fun cached(lat: Double, lon: Double): String? {
        val all = trips.trips.first()
        val names = known?.takeIf { it.first === all }?.second ?: withContext(Dispatchers.Default) {
            HashMap<String, String>().apply {
                for (t in all) { t.trip.startPlace?.let { put(keyOf(t.trip.startLat, t.trip.startLon), it) }; t.trip.endPlace?.let { put(keyOf(t.trip.endLat, t.trip.endLon), it) } }
            }
        }.also { known = all to it }
        return names[keyOf(lat, lon)]
    }
    suspend fun name(lat: Double, lon: Double): String? = cached(lat, lon)
    suspend fun nameOrFail(lat: Double, lon: Double): String? = cached(lat, lon)

    companion object { fun keyOf(lat: Double, lon: Double): String = String.format(Locale.US, "%.3f,%.3f", lat, lon) }
}
