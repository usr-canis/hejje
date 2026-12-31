package com.canis.hejje

import android.content.Context
import com.canis.hejje.data.AnalyseDb
import com.canis.hejje.data.LandTiles
import com.canis.hejje.data.PlaceRepository
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.SettingsStore
import com.canis.hejje.data.SimilarDrives
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.WildlifeRecords
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.desktop.Desk
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Reserves
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.insights.RoadLines
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn

/** What the Android app's screens ask for, answered from the desktop's own library. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppContainer(val desk: Desk, val scope: CoroutineScope) {
    private val version = desk.state.map { it.version }.distinctUntilChanged()

    /** The same for one who looks alone. */
    internal fun <T> fresh(what: () -> T): Flow<T> = version.mapLatest { what() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Read off the main thread, again whenever the library changed, once for all who look. */
    internal fun <T> read(what: () -> T): Flow<T> = fresh(what).shareIn(scope, SharingStarted.WhileSubscribed(5_000), 1)

    val db = HejjeDb(this)
    val trips = TripRepository(this)
    val places = PlaceRepository(trips)
    val settings = SettingsStore(
        desk,
        combine(desk.prefs, version) { p, _ ->
            SettingsData(
                miles = p.miles, theme = p.theme, routeBySpeed = p.bySpeed, routeByFuel = p.byFuel, showEngine = p.engine, mapWeather = p.weather && p.tiles, mapLand = p.land && p.tiles, mapWildlife = p.wildlife && p.tiles, zonesInApp = p.zones,
                vehiclesJson = desk.library.vehicles().takeIf { it.isNotEmpty() }?.let(Garage::encode), obdEnabled = true,
            )
        }.distinctUntilChanged().flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, SettingsData(miles = desk.prefs.value.miles, theme = desk.prefs.value.theme, mapWeather = false, mapLand = false, mapWildlife = false, obdEnabled = true)),
    )
    val roadLines = RoadLines(this)
    val app: Context get() = Context.it
    /** For the maps' surroundings, under the app's name. */
    val http = desk.http.newBuilder().addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", "HejjeDesktop/1.0").build()) }.build()
    val weatherDir = File(Desk.cache(), "weather")
    val landTiles = LandTiles(http, File(Desk.cache(), "land"))
    val wildlife = WildlifeRecords(http, File(Desk.cache(), "wildlife"))
    private fun asset(name: String) = AppContainer::class.java.getResourceAsStream("/$name")!!.reader().use { it.readText() }
    val reserves by lazy { Reserves.load { asset(Reserves.FILE) } }
    val landscapes by lazy { Reserves.landscapes { asset(Reserves.LANDSCAPES) } }
    val faultCodes by lazy { com.canis.hejje.domain.FaultCodes.load { asset(com.canis.hejje.domain.FaultCodes.FILE) } }
    val extras = com.canis.hejje.data.ExtrasStore(this)
    /** Whether what one keeps is also on GitHub. */
    class Backed(val on: Boolean)
    class Github(val config: kotlinx.coroutines.flow.StateFlow<Backed>)
    val github = Github(desk.state.map { Backed(it.connected) }.stateIn(scope, SharingStarted.Eagerly, Backed(false)))
    val ways = com.canis.hejje.data.Ways(trips, File(Desk.cache(), "ways.bin"))
    val similar = SimilarDrives(trips, ways)
    val routes = com.canis.hejje.data.RouteBook(this, File(Desk.cache(), "roads.json"))
    val segments = com.canis.hejje.data.SegmentBook(trips, File(Desk.cache(), "segments.json"))
    /** The roads' names, for telling the roads of a route apart. */
    val roadTiles = com.canis.hejje.data.RoadTiles(http, File(Desk.cache(), "road-tiles"))
    /** The trips unpacked for Ask Engine: only a copy, one for each library. */
    val analyse = AnalyseDb(app, db, trips, { settings.current }, { it.label(app) })
}
