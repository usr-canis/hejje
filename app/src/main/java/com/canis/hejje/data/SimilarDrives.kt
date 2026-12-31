package com.canis.hejje.data

import com.canis.hejje.data.db.RoadSegmentEntity
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Course
import com.canis.hejje.domain.DriveTime
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Stretches
import com.canis.hejje.domain.TripTrack
import com.canis.hejje.domain.Usual
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds the drives a trip can be compared with. Reads only trips that begin and end where it did. */
class SimilarDrives(private val trips: TripRepository, private val ways: Ways) {
    /** Another way between the same two places: its drives (latest first) and the place that sets it apart. */
    class OtherRoute(val drives: List<DriveTime>, val lat: Double, val lon: Double)

    /** [drives]: every drive the same way but this one, latest first, those after it too; [usual] looks only at those before it. */
    class Found(val trip: TripEntity, val usual: Usual?, val routes: List<OtherRoute>, val drives: List<DriveTime> = emptyList(), val me: DriveTime? = null)

    /** @return null for a trip that is gone, or on which someone else drove. */
    suspend fun of(tripId: Long): Found? = withContext(Dispatchers.Default) {
        val all = trips.all()
        val trip = all.firstOrNull { it.id == tripId }?.takeIf { !it.passenger } ?: return@withContext null
        val kind = trips.vehicleOf(trip.vehicleId).kind
        val candidates = all.filter {
            it.id != trip.id && !it.passenger && trips.vehicleOf(it.vehicleId).kind == kind &&
                Geo.distance(it.startLat, it.startLon, trip.startLat, trip.startLon) <= Course.ENDS_M &&
                Geo.distance(it.endLat, it.endLon, trip.endLat, trip.endLon) <= Course.ENDS_M
        }.sortedByDescending { it.startTime }
        if (candidates.isEmpty()) return@withContext Found(trip, null, emptyList())
        val ways = ways.now()
        ways.ahead(candidates + trip)
        val mine = ways.of(trip).course
        val (same, other) = candidates.map { it to ways.of(it) }
            // One with a good part of it missing has no time of its own to compare with.
            .filter { !it.second.patchy }.map { it.first to it.second.course }.partition { it.second.same(mine) }
        // The other ways, each named after the drives that share it.
        val routes = ArrayList<MutableList<Pair<TripEntity, Course>>>()
        for (d in other) (routes.firstOrNull { it.first().second.same(d.second) } ?: ArrayList<Pair<TripEntity, Course>>().also { routes += it }) += d
        ways.keep(all.mapTo(HashSet()) { it.id })
        val me = time(trip)
        val drives = same.map { time(it.first) }
        Found(
            trip, Usual.of(me, drives, Usual.SAME_TRIP_MS),
            routes.sortedByDescending { it.size }.mapNotNull { r -> r.first().second.apart(mine)?.let { OtherRoute(r.map { d -> time(d.first) }, it.first, it.second) } },
            drives, me,
        )
    }

    /** A saved segment this trip drove through, and how it went against the times before. */
    class OnTheWay(val segment: RoadSegmentEntity, val usual: Usual)

    suspend fun segments(tripId: Long, saved: List<RoadSegmentEntity>): List<OnTheWay> = withContext(Dispatchers.Default) {
        if (saved.isEmpty()) return@withContext emptyList()
        val mine = listOf(TripTrack(tripId, trips.segments(tripId)))
        val here = saved.mapNotNull { s -> Stretches.find(s.aLat, s.aLon, s.bLat, s.bLon, mine).minByOrNull { it.start }?.let { s to it } }.sortedBy { it.second.start }
        if (here.isEmpty()) return@withContext emptyList()
        val driven = trips.all().filter { !it.passenger }.map { it.id }.toSet()
        if (tripId !in driven) return@withContext emptyList()
        val tracks = trips.tracks().filter { it.tripId in driven }
        here.mapNotNull { (s, pass) ->
            fun time(p: com.canis.hejje.domain.StretchPass) = DriveTime(p.tripId, p.start, p.durationMs, p.stoppedMs, (p.distanceM * 1000 / (p.durationMs - p.stoppedMs).coerceAtLeast(1)).toFloat())
            val before = Stretches.find(s.aLat, s.aLon, s.bLat, s.bLon, tracks).filter { it.tripId != tripId }
            Usual.of(time(pass), before.map(::time), Usual.SAME_SEGMENT_MS)?.let { OnTheWay(s, it) }
        }
    }

    private fun time(t: TripEntity) = DriveTime(t.id, t.startTime, t.driveMs, t.idleMs, t.avgMovingSpeed)
}
