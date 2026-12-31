package com.canis.hejje.data

import com.canis.hejje.AppContainer
import com.canis.hejje.data.Weather
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.DrivePoints
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.Saved
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.Zone
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.RoadSnap
import com.canis.hejje.ui.detail.WildState
import java.io.IOException
import kotlinx.coroutines.flow.lastOrNull

/**
 * Works out what is kept with a trip, one kind at a time. Only squares of maps, places rounded to 10 km with
 * their dates, and for the name of a wild part one place rounded to about 1 km are asked for, and nothing around hidden places. An [IOException] means: not now.
 */
class ExtrasMaker(private val c: AppContainer, private val weatherUrl: (String) -> String = { it }) {
    /** The kinds the settings allow. The landscapes come with the app, so nothing is asked for them. */
    fun kinds(): List<String> = c.settings.current.let { s ->
        listOfNotNull(Extras.LAND, Extras.ROAD.takeIf { s.followRoads && s.mapLand }, Extras.WILD.takeIf { s.mapWildlife }, Extras.WEATHER.takeIf { s.mapWeather }, Extras.GROUND.takeIf { s.mapLand })
    }

    /** What to keep of [kind], or null when it has to wait for something here. */
    suspend fun make(tripId: Long, kind: String, start: Long, end: Long, now: Long = System.currentTimeMillis()): Saved? {
        val segments = try { c.trips.segments(tripId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        fun saved(state: Int, source: String = "", body: String? = null, again: Long = 0) = Saved(kind, state, source, now, Extras.VERSION, start, end, again, body)
        if (segments.isEmpty()) return saved(Extras.UNREADABLE)
        val hidden = c.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }
        val pieces = Gpx.pointsOf(segments, hidden)
        return when (kind) {
            Extras.LAND -> {
                val all = c.landscapes
                val spans = Extras.joined(segments.sortedBy { it.start }.flatMap { Extras.landscapes(it, all) })
                if (spans.all { it.v == Extras.UNKNOWN }) saved(Extras.NOTHING, LANDSCAPES) else saved(Extras.DONE, LANDSCAPES, ExtraForm.spansJson(spans))
            }
            Extras.ROAD -> roads(tripId, segments, hidden, end, now)?.let { spans ->
                if (spans.all { it.v == Extras.UNKNOWN }) saved(Extras.NOTHING, ROADS) else saved(Extras.DONE, ROADS, ExtraForm.spansJson(spans))
            }
            Extras.WILD -> {
                val land = c.settings.current.mapLand
                val wild = WildState.of(c, segments, land, whole = true).lastOrNull()
                val source = if (land) ANIMALS else ANIMALS_ONLY
                if (wild == null || wild.places.isEmpty()) saved(Extras.NOTHING, source) else saved(Extras.DONE, source, ExtraForm.wildJson(wild.saved()), if (wild.nameless) now + DAY_MS else 0L) // the names once more
            }
            Extras.WEATHER -> {
                val places = DrivePoints.points(pieces)
                if (places.isEmpty()) return saved(Extras.NOTHING, WEATHER)
                val hours = Weather.ask(c.http, places, weatherUrl)
                // Just after a drive the last hours are still a forecast.
                val again = if (Weather.settled(end, now)) 0L else end + Weather.SETTLED_MS + 1
                if (hours == null) saved(Extras.NOTHING, WEATHER, again = again) else saved(Extras.DONE, WEATHER, ExtraForm.hoursJson(hours), again)
            }
            Extras.GROUND -> {
                val scene = DriveLight.scene(pieces.map { p -> p.map { DriveLight.At(it.lat, it.lon, it.time) } }, null)?.takeIf { it.samples.isNotEmpty() } ?: return saved(Extras.NOTHING, LAND)
                val s = scene.samples
                val ground = c.landTiles.ground(DriveLight.around(s), scene.box, s[s.size / 2].time)
                if (ground.failed) throw IOException("The greenness cannot be had now")
                // How green it was is published some five weeks later.
                val again = if (ground.final || now - end > LATE_MS) 0L else maxOf(end + PUBLISHED_MS, now + DAY_MS)
                saved(Extras.DONE, LAND, ExtraForm.cutsJson(ground.cuts), again)
            }
            else -> null
        }
    }

    private suspend fun roads(tripId: Long, segments: List<Segment>, hidden: List<Zone>, end: Long, now: Long): List<Extras.Span>? {
        // Put on its roads first; a drive that could not be is not waited for forever.
        if (segments.any(RoadSnap::needs) && now - end < DAY_MS) return null
        val bicycle = c.trips.vehicleOf(c.trips.trip(tripId)?.vehicleId).kind == VehicleKind.BICYCLE
        val out = ArrayList<Extras.Span>()
        for (s in segments.sortedBy { it.start }) {
            val r = s.data.route
            val seen = r.lat.indices.filter { i -> hidden.none { com.canis.hejje.domain.Geo.distance(it.lat, it.lon, r.lat[i], r.lon[i]) <= it.radiusM } }
            val keys = if (r.size < 2 || seen.isEmpty()) emptySet() else RoadNet.tilesFor(r.lat, r.lon)
            // Extremely long: as with putting it on the roads, left out.
            val tiles = if (keys.size > MAX_TILES) emptyMap() else c.roadTiles.get(keys, hidden)
            val land = if (tiles.isEmpty()) null else c.landTiles.land(seen.map { r.lat[it] to r.lon[it] }, s.start)
            out += kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val net = if (tiles.isEmpty()) RoadNet(0.0, 0.0, emptyList(), emptyList()) else RoadNet.build(tiles, r.lat.average(), r.lon.average(), bicycle)
                Extras.roads(s, net, hidden) { lat, lon -> land?.town(lat, lon) == true }
            }
        }
        return Extras.joined(out)
    }

    companion object {
        const val LANDSCAPES = "Natural Earth"
        const val ROADS = "OpenStreetMap (OpenFreeMap), NASA MODIS"
        const val ANIMALS = "iNaturalist, GBIF, NASA MODIS"
        /** While the land is not looked at, only reserves are known to be wild. */
        const val ANIMALS_ONLY = "iNaturalist, GBIF"
        const val WEATHER = "Open-Meteo"
        const val LAND = "NASA MODIS"
        private const val MAX_TILES = 1200
        private const val DAY_MS = 24L * 3600 * 1000
        private const val PUBLISHED_MS = 45 * DAY_MS
        private const val LATE_MS = 90 * DAY_MS
    }
}
