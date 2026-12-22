package com.canis.hejje.auto

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.lifecycleScope
import com.canis.hejje.HejjeApp
import com.canis.hejje.R
import com.canis.hejje.domain.nav.Destinations
import com.canis.hejje.ui.formatter
import kotlinx.coroutines.launch

/**
 * Where to: the places driven to from around here, the most driven first. One tap starts guidance
 * along the last trip that went there.
 */
internal class PlacesScreen(carContext: CarContext, here: () -> Pair<Double, Double>?) : Screen(carContext) {
    private val container = (carContext.applicationContext as HejjeApp).container
    private var found: List<Destinations.Reachable>? = null

    init {
        lifecycleScope.launch {
            val places = container.db.zones().all().map { Destinations.Place(it.name, it.lat, it.lon, it.radiusM) }
            val trips = container.trips.all().filter { !it.passenger && it.distanceM >= MIN_M }.map {
                Destinations.Candidate(
                    it.id, it.startTime, it.startLat, it.startLon, it.endLat, it.endLon, it.startPlace, it.endPlace, it.distanceM, it.movingMs,
                )
            }
            found = here()?.let { Destinations.from(it, places, trips) }.orEmpty()
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val t = ListTemplate.Builder()
        val rows = found
        if (rows == null) {
            t.setLoading(true)
        } else {
            val limit = runCatching { carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }.getOrDefault(6)
            val list = ItemList.Builder().setNoItemsMessage(carContext.getString(R.string.car_places_none))
            rows.take(limit).forEach { list.addItem(row(it)) }
            t.setSingleList(list.build())
        }
        val title = carContext.getString(R.string.car_places_title)
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7) {
            t.setHeader(Header.Builder().setTitle(title).setStartHeaderAction(Action.BACK).build())
        } else {
            @Suppress("DEPRECATION")
            t.setTitle(title).setHeaderAction(Action.BACK)
        }
        return t.build()
    }

    private fun row(r: Destinations.Reachable): Row {
        val f = carContext.formatter()
        val times = carContext.resources.getQuantityString(R.plurals.trip_count, r.trips, r.trips)
        return Row.Builder().setTitle(r.name ?: carContext.getString(R.string.car_trip_fallback))
            .addText("${f.distance(r.last.distanceM)} · ${f.duration(r.last.movingMs)} · $times")
            .setOnClickListener { setResult(FollowChoice(r.last.id, false)); finish() }
            .build()
    }

    private companion object {
        /** Shorter trips are not worth following. */
        const val MIN_M = 1_000.0
    }
}

/** A trip to follow, as it was driven or ([reversed]) back the other way. */
internal data class FollowChoice(val tripId: Long, val reversed: Boolean)

/** Asked to go somewhere Hejje has no trip to: says so, and how to get one. */
internal class NoTripScreen(carContext: CarContext, private val name: String?) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val title = name?.let { carContext.getString(R.string.nav_no_trip_to, it) } ?: carContext.getString(R.string.nav_no_trip)
        return androidx.car.app.model.MessageTemplate.Builder(carContext.getString(R.string.nav_no_trip_text))
            .setTitle(title)
            .setHeaderAction(Action.BACK)
            .build()
    }
}
