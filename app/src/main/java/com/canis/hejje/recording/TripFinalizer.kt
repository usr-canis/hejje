package com.canis.hejje.recording

import android.content.Context
import androidx.core.content.edit
import com.canis.hejje.R
import com.canis.hejje.data.DriveLog
import com.canis.hejje.data.LogKind
import com.canis.hejje.data.RawBuffer
import com.canis.hejje.data.SettingsStore
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.RawDao
import com.canis.hejje.data.toPlace
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.ProcessorConfig
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SegmentData
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.TripProcessor
import com.canis.hejje.obd.ObdRows
import com.canis.hejje.obd.ObdTrack
import com.canis.hejje.widget.HejjeWidget
import com.canis.hejje.work.PlaceWorker
import com.canis.hejje.work.RoadWorker
import com.canis.hejje.work.SummaryWorker
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Marks a recording whose positions were too poor for a trip. */
private const val WEAK = "weak:"
private const val PAUSES = "pauses:"

/** The sixth of what is noted about a recording that ended. */
private operator fun List<String>.component6() = this[5]

/** Turns the raw fixes of a finished recording into a stored trip, and keeps them with it. */
class TripFinalizer(
    private val context: Context,
    private val rawDao: RawDao,
    private val trips: TripRepository,
    private val settings: SettingsStore,
    private val log: DriveLog? = null,
    private val zones: com.canis.hejje.data.db.ZoneDao? = null,
    private val obd: com.canis.hejje.data.db.ObdDao? = null,
) {
    /** After a drive was looked at, also one too short to keep: with what was recorded. */
    var saved: (suspend (List<Segment>) -> Unit)? = null

    /** How a recording that ended is to be saved, until it is: the app may be killed before. */
    private val ended by lazy { context.getSharedPreferences("recording-ended", Context.MODE_PRIVATE) }
    private val one = kotlinx.coroutines.sync.Mutex()

    fun note(session: String, start: Long, end: Long, vehicleId: Long, passenger: Boolean, join: Boolean, discard: Boolean) =
        ended.edit(commit = true) { putString(session, listOf(start, end, vehicleId, passenger, join, discard).joinToString(",")) }

    /** The pauses of a recording, kept until it is saved. */
    fun pauses(session: String): com.canis.hejje.domain.Pauses = com.canis.hejje.domain.Pauses.of(ended.getString(PAUSES + session, null))
    fun pauses(session: String, p: com.canis.hejje.domain.Pauses) = ended.edit(commit = true) { putString(PAUSES + session, p.toString()) }

    /** Its positions were too poor for a trip; they are kept as they are. */
    fun tooWeak(session: String) = ended.contains(WEAK + session)

    /** A recording that never got going (a vehicle's Bluetooth connected, nobody drove): nothing is kept. */
    suspend fun discard(session: String) = withContext(Dispatchers.Default) {
        rawDao.delete(session)
        obd?.delete(session)
        ended.edit { remove(session); remove(PAUSES + session) }
        HejjeWidget.refresh(context)
    }

    /**
     * @param vehicleId the garage vehicle it was made in (null: the one used last).
     * @param join it goes on with the trip saved just before ("Continue" after stopping by mistake).
     * @param passenger someone else drove: the trip is kept, the parked spot does not move.
     */
    suspend fun finalize(
        session: String, start: Long, end: Long, vehicleId: Long? = null, passenger: Boolean = false, join: Boolean = false,
    ): Long? = one.withLock { save(session, start, end, vehicleId, passenger, join).also { ended.edit { remove(session); if (!tooWeak(session)) remove(PAUSES + session) } } }

    private suspend fun save(session: String, from: Long, to: Long, vehicleId: Long?, passenger: Boolean, join: Boolean): Long? = withContext(Dispatchers.Default) {
        val raw = rawDao.points(session).map(RawBuffer::toRaw)
        // The phone's clock was set back during the drive, to before it began: its own fixes say when it was.
        val back = to - from <= 1 && raw.size > 1
        val start = if (back) raw.minOf { it.t } else from
        val end = if (back) raw.maxOf { it.t } else to
        val s = settings.current
        val vehicle = s.vehicle(vehicleId ?: s.lastVehicleId)
        val cfg = ProcessorConfig(vehicle.brakeThreshold, vehicle.accelThreshold, useSensors = !vehicle.kind.twoWheeler)
        val spans = pauses(session).after(raw, vehicle.kind.movingKmh).parts(start, end)
        val processed = spans.mapNotNull { TripProcessor.process(raw, it.first, it.last, cfg) }
        if (processed.isEmpty()) {
            log?.add(LogKind.NO_GPS)
            // Positions too poor to draw are still what was recorded: they stay, and are not tried again.
            if (raw.isNotEmpty()) ended.edit(commit = true) { putString(WEAK + session, listOf(start, end, vehicle.id, passenger, join).joinToString(",")) }
            else { rawDao.delete(session); obd?.delete(session) }
            if (end - start > 60_000) {
                settings.update { it.copy(lastProblem = context.getString(if (raw.isEmpty()) R.string.problem_no_gps else R.string.problem_weak_gps), lastProblemAt = System.currentTimeMillis()) }
            }
            return@withContext null
        }
        val segments = processed.map { withObd(it, session, s, vehicle.id, only = spans.size > 1) }
        val segment = segments.last()
        // Every reading stays with the trip; only then does the recording's own copy go.
        val pieces = com.canis.hejje.domain.TripRaw.pieces(raw, obd?.points(session).orEmpty())
        val tripId = trips.keep({ trips.addRecording(segments, s.mergeGapMs, s.minTripM, vehicle.id, passenger, join) }, { pieces }) { rawDao.delete(session); obd?.delete(session) }
        val distance = segments.sumOf { it.data.profile.dist.sum().toDouble() }.roundToLong().toString()
        when {
            tripId == null -> log?.add(LogKind.TRIP_SHORT, distance)
            (trips.trip(tripId)?.startTime ?: segments.first().start) < segments.first().start -> log?.add(LogKind.TRIP_MERGED, distance, tripId)
            else -> log?.add(LogKind.TRIP_SAVED, distance, tripId)
        }
        if (tripId != null) {
            val share = StatsCalculator.compute(segments, vehicle).sensorShare
            log?.add(LogKind.SENSORS, (share * 100).roundToInt().toString(), tripId)
        }
        val route = segment.data.route
        // A passenger did not park anything; nor did an unknown vehicle (until you say which it was).
        if (route.size > 0 && !passenger && !vehicle.unset) {
            settings.update { it.copy(parkedLat = route.lat.last(), parkedLon = route.lon.last(), parkedAt = segment.end, lastVehicleId = vehicle.id) }
            ParkedFix.note(context, segment.end, segment.start + route.t.last() * 1000L, route.acc.lastOrNull() ?: Float.NaN)
        }
        runCatching { saved?.invoke(segments) }
        if (tripId != null) {
            autoTag(tripId)
            if (vehicle.unset && !passenger) trips.trip(tripId)?.let { trip ->
                val last = s.lastVehicleId
                val choices = com.canis.hejje.domain.Garage.active(s.vehicles).sortedBy { if (it.id == last) 0 else 1 }
                com.canis.hejje.notify.Notifier(context).vehicleQuestion(trip, choices)
            }
            SummaryWorker.schedule(context, tripId, s)
            PlaceWorker.enqueue(context)
            RoadWorker.enqueue(context)
        }
        HejjeWidget.refresh(context)
        tripId
    }

    /** The segment with the car's readings from this recording added, when there are any. */
    private suspend fun withObd(segment: Segment, session: String, s: com.canis.hejje.data.SettingsData, vehicleId: Long, only: Boolean): Segment {
        // Of a paused drive each part has its own readings.
        val rows = obd?.points(session).orEmpty().filter { !only || it.t in segment.start..segment.end }
        if (rows.isEmpty()) return segment
        val p = segment.data.profile
        // The engine settings of the car the trip was made in.
        val car = s.car(vehicleId)
        val track = ObdTrack.build(
            ObdRows.samples(rows), segment.start, p.stepMs, p.size, car.fuel, car.engineCc, ObdRows.health(rows), car.rpmLimit, car.maxRpm,
        )
            ?: return segment
        val d = segment.data
        return Segment(segment.start, segment.end, SegmentData(d.route, d.profile, d.events, d.baro, track, d.lean, d.startGap))
    }

    /** Home <-> Work trips become "Commute", and a place's own tag goes on trips that end there. */
    private suspend fun autoTag(tripId: Long) {
        val driverTag = settings.current.driverTag.trim()
        if (driverTag.isNotEmpty()) {
            trips.setTag(tripId, driverTag, true)
        }
        val dao = zones ?: return
        val trip = trips.trip(tripId) ?: return
        val places = dao.all().map { it.toPlace() }
        val tags = Places.autoTags(Places.placeAt(trip.startLat, trip.startLon, places), Places.placeAt(trip.endLat, trip.endLon, places))
        tags.forEach { trips.setTag(tripId, it, true) }
    }

    /** A recording whose end we never saw (crash, power loss): it ends at its last fix. */
    suspend fun finalizeOrphan(session: String) {
        if (tooWeak(session)) return
        val first = rawDao.firstTime(session)
        if (first == null) { ended.edit { remove(session) }; return }
        val last = rawDao.lastTime(session) ?: return
        ended.getString(session, null)?.split(',')?.let { (start, end, vehicle, passenger, join, discard) ->
            if (discard.toBoolean()) discard(session) else finalize(session, start.toLong(), end.toLong(), vehicle.toLong(), passenger.toBoolean(), join.toBoolean())
            return
        }
        if (last <= first) {
            rawDao.delete(session)
            obd?.delete(session)
            return
        }
        finalize(session, first, last)
    }

    /** OBD readings left from recordings that no longer exist (no GPS fixes kept), except those of [keep]. */
    suspend fun purgeObd(keep: Set<String>) {
        val dao = obd ?: return
        val live = rawDao.sessions().toSet()
        for (session in dao.sessions()) if (session !in keep && session !in live) dao.delete(session)
    }
}
