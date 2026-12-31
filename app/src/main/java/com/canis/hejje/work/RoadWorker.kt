package com.canis.hejje.work

import android.content.Context
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.domain.roads.RoadSnap
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Puts trips on the roads (new ones after each drive, older ones once), or takes them off again
 * when "Follow roads" is turned off. Once every older trip is done, a GitHub backup is started so
 * the backed-up trips match.
 */
class RoadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as HejjeApp).container
        val trips = c.trips
        val on = c.settings.current.followRoads
        var changed = 0
        val startedAt = System.currentTimeMillis()
        try {
            if (!on) {
                for (id in trips.onRoads()) {
                    if (trips.changeRoads(id) { segs -> segs.map(RoadSnap::gps) }) changed++
                }
            } else {
                val prefs = applicationContext.getSharedPreferences("roads", Context.MODE_PRIVATE)
                val done = prefs.getString("done${RoadSnap.VER}", "").orEmpty().split(',').mapNotNullTo(HashSet()) { it.toLongOrNull() }
                val need = trips.needingRoads(done) { now -> if (now != done) prefs.edit { clear().putString("done${RoadSnap.VER}", now.joinToString(",")) } }
                val hidden = c.db.zones().all().filter { it.hide }.map { com.canis.hejje.domain.Zone(it.lat, it.lon, it.radiusM) }
                for (id in need) {
                    if (isStopped) return Result.retry()
                    if (!c.settings.current.followRoads) return Result.success()
                    // One trip that cannot be worked out is left as recorded; it must not keep the older ones waiting.
                    try {
                        val trip = trips.trip(id) ?: continue
                        val bicycle = trips.vehicleOf(trip.vehicleId).kind == VehicleKind.BICYCLE
                        val saved = trips.changeRoads(id) { segs -> segs.map { s ->
                            if (!RoadSnap.needs(s)) return@map s
                            val keys = RoadSnap.tiles(s)
                            // An extremely long drive (over ~1,000 km of new ground) is left as recorded.
                            if (keys.size > MAX_TILES) return@map RoadSnap.apply(s, RoadNet(0.0, 0.0, emptyList(), emptyList()))
                            // Nothing is asked for around hidden places: there the GPS line stays.
                            val tiles = c.roadTiles.get(keys, hidden)
                            withContext(Dispatchers.Default) {
                                val r = RoadSnap.gps(s).data.route
                                val net = RoadNet.build(tiles, r.lat.average(), r.lon.average(), bicycle)
                                RoadSnap.apply(s, net)
                            }
                        } }
                        if (saved) {
                            changed++
                            // A trip from before roads were followed changed: Insights says so once.
                            if (trip.endTime < startedAt - DAY_MS && c.settings.current.roadsNote == 0) c.settings.update { it.copy(roadsNote = 1) }
                        }
                    } catch (e: Exception) {
                        if (e is IOException || e is kotlinx.coroutines.CancellationException) throw e
                    }
                }
            }
        } catch (e: IOException) {
            return Result.retry()
        }
        // The kinds of road are worked out from the drive on its roads.
        ExtrasWorker.enqueue(applicationContext)
        if (changed > 0) {
            // Back up the trips as they are now (they changed), whatever the backup timing.
            runCatching { c.github.schedule() }
            com.canis.hejje.widget.HejjeWidget.refresh(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val WORK = "roads"
        private const val DAY_MS = 24L * 3600 * 1000
        /** Tiles one segment may need (about 1,000 km of road with its edges). */
        private const val MAX_TILES = 1200

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Never throws: matching to the roads must not disturb saving or editing a trip. */
        fun enqueue(context: Context, delaySec: Long = 10) {
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    WORK, ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<RoadWorker>().setConstraints(online)
                        .setInitialDelay(delaySec, TimeUnit.SECONDS)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES).build(),
                )
            }
        }
    }
}
