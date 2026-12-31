package com.canis.hejje.recording

import com.canis.hejje.domain.RawPoint
import com.canis.hejje.domain.TripProcessor
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.TileKey
import com.canis.hejje.ui.live.LiveRoadLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The road being driven, for the notification: by the shapes of the roads around, which [net] has or gets. It is asked
 * only while somebody can see the answer, so in a pocket it costs nothing.
 */
internal class RoadNow(private val net: suspend (Set<TileKey>, RawPoint) -> RoadNet) {
    private val roads = LiveRoadLine()
    private var loading: Job? = null
    private var askedAt = 0L
    private var before: String? = null
    var name: String? = null
        private set

    fun see(p: RawPoint, scope: CoroutineScope) {
        val want = roads.wanted(p.lat, p.lon)
        if (loading?.isActive != true && TileKey.of(p.lat, p.lon) !in roads.keys && (p.t < askedAt || p.t - askedAt >= AGAIN_MS)) {
            askedAt = p.t
            loading = scope.launch(Dispatchers.IO) {
                try {
                    roads.setNet(net(want, p), want)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Without internet there is no name; it is tried again further on.
                }
            }
        }
        if (TileKey.of(p.lat, p.lon) !in roads.keys) { name = null; before = null; return }
        // A poor position says nothing about the road.
        if (p.acc > TripProcessor.MAX_ACCURACY_M) return
        // Crossing a road is not driving on it: a name counts once it comes twice.
        val road = roads.nameAt(p.lat, p.lon, name)
        if (road == before) name = road
        before = road
    }

    fun forget() { name = null; before = null }

    private companion object { const val AGAIN_MS = 30_000L }
}
