package com.canis.hejje.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.Undo
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Insights
import com.canis.hejje.recording.LiveState
import com.canis.hejje.recording.TraceState
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DayGroup(val day: LocalDate, val trips: List<TripWithTags>) {
    val distanceM: Double get() = trips.sumOf { it.trip.distanceM }
}

data class TripsState(
    val loading: Boolean = true,
    val groups: List<DayGroup> = emptyList(),
    val totalTrips: Int = 0,
    val tags: List<String> = emptyList(),
    val selectedTag: String? = null,
    val query: String = "",
    val settings: SettingsData = SettingsData(),
    /** Name of the place where the newest drive ended, when the car is still parked there. */
    val parkedPlace: String? = null,
    /** Every trip, also those the chosen tag hides: what lies between two chosen ones must be known. */
    val all: List<TripEntity> = emptyList(),
)

class TripsViewModel(private val container: AppContainer) : ViewModel() {
    private data class Filter(val tag: String? = null, val query: String = "")

    private val filter = MutableStateFlow(Filter())

    val live: StateFlow<LiveState?> = container.controller.live

    /** The line driven so far, for the live cluster. */
    val trace: StateFlow<TraceState> = container.controller.trace.state

    val state: StateFlow<TripsState> = combine(container.trips.trips, container.settings.data, filter) { trips, settings, f ->
        val zone = ZoneId.systemDefault()
        val shown = trips.filter { t -> f.tag == null || t.tags.any { it.name == f.tag } }
        TripsState(
            loading = false,
            groups = shown.groupBy { Insights.dayOf(it.trip.startTime, zone) }.map { DayGroup(it.key, it.value) }.sortedByDescending { it.day },
            totalTrips = trips.size,
            // Only tags that are in use are offered as filters.
            tags = trips.flatMap { t -> t.tags.map { it.name } }.distinct().sorted(),
            selectedTag = f.tag,
            query = f.query,
            settings = settings,
            parkedPlace = parkedPlace(trips.maxByOrNull { it.trip.endTime }?.trip, settings),
            all = trips.map { it.trip },
        )
    }.flowOn(Dispatchers.Default) // filtering and grouping every trip stays off the main thread
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsState())

    /** Joins the chosen trips into one. It goes on also when the page is left meanwhile. */
    fun join(ids: Set<Long>, done: (Undo?) -> Unit) {
        container.scope.launch {
            val undo = runCatching { container.trips.join(ids) }.getOrNull()
            // The route changed: the names on the way are looked up again.
            if (undo != null) undo.restore.forEach { container.places.forgetVia(it.trip.id) }
            withContext(Dispatchers.Main) { done(undo) }
        }
    }

    fun selectTag(tag: String?) = filter.update { it.copy(tag = if (it.tag == tag) null else tag) }

    /** The vehicle of the drive being recorded, and whether you are a passenger. */
    fun setLiveVehicle(vehicleId: Long, passenger: Boolean) {
        container.controller.setTripVehicle(vehicleId)
        container.controller.setTripPassenger(passenger)
    }
}

/** The newest drive's end, named, if the parked car is still within [PARKED_NEAR_M] of it. */
internal fun parkedPlace(newest: com.canis.hejje.data.db.TripEntity?, settings: SettingsData): String? {
    val lat = settings.parkedLat ?: return null
    val lon = settings.parkedLon ?: return null
    if (newest == null || Geo.distance(newest.endLat, newest.endLon, lat, lon) > PARKED_NEAR_M) return null
    return newest.endPlace?.substringBefore(", ")
}

private const val PARKED_NEAR_M = 300.0
