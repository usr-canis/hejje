package com.canis.hejje.analyse

import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Route
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SegmentData
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdSample
import com.canis.hejje.obd.ObdTrack
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

/** Invented drives with everything Analyse must cope with: gaps, missing readings, a gas car, a passenger, midnight. */
internal object AnalyseWorld {
    val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    val PLACES = listOf("Copper Lane", "Lake O'Brien", "Mill Road", null)

    suspend fun fill(db: HejjeDb, trips: TripRepository, count: Int = 60, seed: Int = 3) {
        val r = Random(seed)
        db.zones().upsert(ZoneEntity(0, "Home", 12.9716, 77.5946, 250.0, icon = "home"))
        repeat(count) { n ->
            val start = LocalDateTime.of(2026, 9, 1, 0, 0).plusMinutes(n * 2_600L + r.nextLong(0, 1_400))
            val t = start.atZone(ZONE).toInstant().toEpochMilli() + r.nextLong(0, 900)
            val vehicle = when { n % 9 == 4 -> 3L; n % 4 == 1 -> 2L; n % 11 == 7 -> 0L; else -> 1L }
            val obd = vehicle == 3L || vehicle == 1L && n % 3 != 0
            val from = DriveSim(t = t, seed = n).apply { heading = 40.0 + n % 3 * 25 }
            from.drive(40 + r.nextInt(200), 9f + r.nextInt(14)).drive(6, 0f, accel = 4.5f).idle(20 + r.nextInt(120)).drive(60 + r.nextInt(300), 12f + r.nextInt(10), turnPerSec = r.nextDouble(-.4, .4))
                .drive(15, 0f, accel = 1.8f).idle(r.nextInt(1, 40))
            val parts = ArrayList<Segment>()
            // An imported track, without how precise a position was: nobody could have seen it brake hard.
            parts += segment(from, obd, r, vehicle).let { s ->
                val d = s.data
                if (n % 11 != 7) s else Segment(s.start, s.end, SegmentData(d.route.let { Route(it.lat, it.lon, it.t, it.v) }, d.profile, emptyList(), d.baro, d.obd))
            }
            if (n % 7 == 2) {
                val again = DriveSim(t = from.t + r.nextLong(30_000, 2_400_000), lat = from.lat, lon = from.lon, seed = n + 500).apply { heading = 200.0 }
                again.drive(120, 13f).drive(12, 0f, accel = 1.5f).idle(9)
                parts += segment(again, obd && n % 2 == 0, r, vehicle)
            }
            trips.insertTrip(
                "w$n", parts, if (n % 10 == 0) "a note, with \"quotes\"" else "", PLACES[r.nextInt(PLACES.size)], PLACES[r.nextInt(PLACES.size)],
                listOf("Work", "Errand", "Road trip").filter { r.nextInt(3) == 0 }, vehicleId = vehicle, passenger = n % 13 == 5,
            )
        }
    }

    private fun segment(sim: DriveSim, obd: Boolean, r: Random, vehicle: Long): Segment {
        val s = sim.segment()
        if (!obd) return s
        val p = s.data.profile
        val fuelUntil = if (r.nextInt(4) == 0) r.nextDouble(.2, .9) else 1.1
        val from = if (r.nextInt(3) == 0) 25_000L else 0L
        val base = 35f + r.nextInt(50)
        val samples = generateSequence(from) { it + 400L + r.nextLong(0, 300) }.takeWhile { it < s.durationMs }.map { ms ->
            val v = p.speed((ms / p.stepMs).toInt().coerceAtMost(p.size - 1)) * 3.6f
            val known = ms < s.durationMs * fuelUntil
            ObdSample(
                s.start + ms, 0, speed = if (v < 3) 0f else v, rpm = if (v < 3) 820f else 1_200f + v * 25 + r.nextInt(300), coolant = (base + ms / 9_000f).coerceAtMost(96f),
                maf = if (!known) Float.NaN else if (v < 3) 2.4f else 4f + v / 5, volts = 12.4f + r.nextInt(18) / 10f,
            )
        }.toList()
        val track = ObdTrack.build(samples, s.start, p.stepMs, p.size, if (vehicle == 3L) FuelType.CNG else FuelType.PETROL, 1_200, null)
        return Segment(s.start, s.end, SegmentData(s.data.route, p, s.data.events, s.data.baro, track))
    }
}
