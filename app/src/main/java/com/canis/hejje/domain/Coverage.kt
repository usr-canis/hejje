package com.canis.hejje.domain

import kotlin.math.max
import kotlin.math.min

/**
 * What of a trip was not measured, worked out from what is kept with it: the stored figures stay as they are,
 * and the page says what they leave out.
 */
class Coverage(
    /** Time without a position while recording, and how much of it the figures count as moving. */
    val noGpsMs: Long,
    val noGpsMovingMs: Long,
    /** Some of it lies between two positions: the line is straight there. Else only before the first or after the last. */
    val between: Boolean,
    /** Time between two parts whose ends lie apart: the vehicle was driven, not parked. */
    val unrecordedMs: Long,
    private val unrecorded: Set<Long>,
    /** Hard braking could have been seen in at least half of the driving; null: nobody knows any more. */
    val hardSeen: Boolean?,
    /** The car was asked for its check engine light and codes; null: nobody knows any more. */
    val healthRead: Boolean?,
    private val totalMs: Long,
    /** What Fluidity rests on: how evenly the speed changed is told by far less than hard braking is. */
    val fluidity: Score = Score.MEASURED,
    /** When there was no position while recording. */
    val gaps: List<LongRange> = emptyList(),
) {
    enum class Score {
        MEASURED,
        /** Its speed is known often enough, but hard events could not be seen, or nobody knows whether they could. */
        ABOUT,
        /** Its speed is known too seldom to say how evenly it changed. */
        NOT,
    }


    /** So much is not known that the drive's times say nothing beside others. */
    val patchy: Boolean get() = (noGpsMs + unrecordedMs) * 10 >= totalMs

    /** The stops that were stops. */
    fun parked(stops: List<Stop>) = stops.filterNot { it.parked && it.start in unrecorded }

    companion object {
        /** Shorter is a tunnel or a poor moment, and no gap worth a word. */
        const val GAP_MS = 60_000L
        internal const val APART_M = 500.0
        /** A first position that comes late lies away from where the vehicle stood: up to this fast, m/s. */
        private const val LATE_MPS = 30.0
        /** Without the positions themselves, only a clear way driven tells a gap from standing. */
        private const val ROUTE_GAP_M = 200.0
        /** How far apart two positions may lie for the 5 seconds of [Profile] to be more than a straight line between them. */
        private const val EVEN_STEP_MS = 6_500L
        /** Windows one after the other that differ by less, m, were drawn between two positions, not driven. */
        private const val SAME_M = 0.02f
        /** What [HarshEventDetector] needs between two speeds. */
        private const val SPEED_STEP_MS = 2_600L

        /** The ends of the parts after which the vehicle moved unrecorded. */
        fun unrecorded(segments: List<Segment>): Set<Long> = segments.sortedBy { it.start }.zipWithNext().filter { (a, b) ->
            val from = a.data.route
            val to = b.data.route
            if (from.size == 0 || to.size == 0 || b.start <= a.end) return@filter false
            val blindS = (a.end - a.start) / 1000 - from.t.last() + to.t.first()
            Geo.distance(from.lat.last(), from.lon.last(), to.lat.first(), to.lon.first()) - max(0L, blindS) * LATE_MPS >= APART_M
        }.map { it.first.end }.toSet()

        /** Whether hard braking could have been seen on all of a drive, by the drive alone; null: nobody can tell. */
        fun tellsHard(segments: List<Segment>): Boolean? = segments.map(::routeTells).let { told -> if (false in told) false else if (told.isEmpty() || null in told) null else true }

        fun of(segments: List<Segment>, raw: List<TripRaw>): Coverage {
            val sorted = segments.sortedBy { it.start }
            val fixes = raw.flatMap { it.fixes() }.sortedBy { it.t }
            var gone = 0L
            val blind = ArrayList<LongRange>()
            var moving = 0.0
            var between = false
            var driven = 0L
            var seen = 0L
            var known = 0.0
            var moved = 0L
            val told = ArrayList<Boolean?>()
            for (s in sorted) {
                val mine = TripProcessor.clean(fixes.filter { it.t in s.start..s.end })
                val gaps = if (mine.isNotEmpty()) gaps(s, mine) else gaps(s)
                for (g in gaps) {
                    val ms = g.last - g.first
                    gone += ms
                    blind += g
                    moving += counted(s, g.first, g.last)
                    if (g.first > s.start && g.last < s.end && (mine.isEmpty() || g.first >= mine.first().t && g.last <= mine.last().t)) between = true
                }
                for ((a, b) in mine.zipWithNext()) {
                    val dt = b.t - a.t
                    if (Geo.distance(a.lat, a.lon, b.lat, b.lon) / (dt / 1000.0) < 1.0) continue
                    driven += dt
                    if (dt <= SPEED_STEP_MS && !a.speed.isNaN() && !b.speed.isNaN()) seen += dt
                }
                if (mine.isEmpty()) told += routeTells(s)
                val ms = s.data.profile.moving.sumOf { it.toLong() }
                moved += ms
                known += ms * speedKnown(s, mine)
            }
            val apart = unrecorded(sorted)
            val health = raw.flatMap { it.codes }.any { it != null }
            val lit = sorted.any { it.data.obd?.let { o -> o.mil || o.codes.isNotEmpty() } == true }
            val hard = if (seen * 2 < driven || false in told) false else if (null in told) null else true
            return Coverage(
                gone, moving.toLong(), between,
                sorted.zipWithNext().filter { it.first.end in apart }.sumOf { (a, b) -> b.start - a.end }, apart,
                hard,
                if (health || lit) true else if (raw.any { it.obdT.isNotEmpty() }) false else null,
                sorted.last().end - sorted.first().start,
                if (hard == true) Score.MEASURED else if (moved > 0 && known * 2 >= moved) Score.ABOUT else Score.NOT, blind,
            )
        }

        /** The share of the driving, 0 to 1, whose speed was measured at least every few seconds: by GPS, the car or the phone's sensors. */
        private fun speedKnown(s: Segment, fixes: List<RawPoint>): Double {
            val p = s.data.profile
            val r = s.data.roads?.gpsRoute ?: s.data.route
            if (p.size == 0) return 0.0
            val pairs = fixes.zipWithNext()
            if (pairs.isNotEmpty()) {
                val all = pairs.sumOf { (a, b) -> Geo.distance(a.lat, a.lon, b.lat, b.lon) }
                return if (all <= 0) 0.0 else pairs.sumOf { (a, b) -> if (b.t - a.t <= EVEN_STEP_MS) Geo.distance(a.lat, a.lon, b.lat, b.lon) else 0.0 } / all
            }
            // Recorded by Hejje: never more than 5 seconds apart but in a gap, which counts apart.
            if (r.acc.isNotEmpty() || p.hasSensors || s.data.obd != null) return 1.0
            // From a Hejje that did not keep how precise a position was, or an imported track: positions far
            // apart leave window after window with the very same distance.
            val steps = (1 until p.size).filter { p.moving[it] > 0 && p.moving[it - 1] > 0 }
            return if (steps.isEmpty()) 0.0 else steps.count { kotlin.math.abs(p.dist[it] - p.dist[it - 1]) > SAME_M }.toDouble() / steps.size
        }

        private fun gaps(s: Segment, fixes: List<RawPoint>): List<LongRange> =
            (listOf(s.start) + fixes.map { it.t } + s.end).zipWithNext { a, b -> a..b }.filter { it.last - it.first > GAP_MS }

        /** A trip without its positions: from its line, which leaves out the points of a vehicle standing still. */
        private fun gaps(s: Segment): List<LongRange> {
            val r = s.data.roads?.gpsRoute ?: s.data.route
            if (r.size == 0) return emptyList()
            fun at(i: Int) = s.start + r.t[i] * 1000L
            val within = (1 until r.size).filter { i ->
                val d = Geo.distance(r.lat[i - 1], r.lon[i - 1], r.lat[i], r.lon[i])
                d >= ROUTE_GAP_M && d >= r.t[i] - r.t[i - 1]
            }.map { at(it - 1)..at(it) }
            return (listOf(s.start..at(0)) + within + listOf(at(r.size - 1)..s.end)).filter { it.last - it.first > GAP_MS }
        }

        /** The milliseconds from [from] to [to] that the figures count as moving. */
        private fun counted(s: Segment, from: Long, to: Long): Double {
            val p = s.data.profile
            var ms = 0.0
            for (i in 0 until p.size) {
                val w = s.start + i.toLong() * p.stepMs
                val part = min(to, w + p.stepMs) - max(from, w)
                if (part > 0) ms += p.moving[i].toDouble() * part / p.stepMs
            }
            return ms
        }

        /** A drive without its positions: an imported track has no accuracy, and the battery saver's points are never within 3 s. */
        private fun routeTells(s: Segment): Boolean? {
            val r = s.data.roads?.gpsRoute ?: s.data.route
            if (s.data.events.isNotEmpty() || s.data.profile.hasSensors) return true
            if (r.acc.isEmpty()) return false
            return if ((1 until r.size).any { r.t[it] - r.t[it - 1] in 1..3 }) true else null
        }
    }
}
