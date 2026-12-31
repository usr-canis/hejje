package com.canis.hejje.ui.detail

import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Segment
import com.canis.hejje.ui.components.GraphTime
import kotlin.math.max

/** Speed-over-time series for the chart, with the place and time of every sample. */
class ChartSeries(
    val speeds: FloatArray, val times: LongArray, val lat: DoubleArray, val lon: DoubleArray, val alts: FloatArray = FloatArray(speeds.size) { Float.NaN },
    /** How much time one sample stands for, ms. */
    val spanMs: Long = 0,
) {
    val size: Int get() = speeds.size

    /** Where [time] lies along the graphs, 0 to 1. The graphs leave out the time between two parts of a trip. */
    fun at(time: Long): Float {
        if (size < 2) return 0f
        val i = times.indexOfLast { it <= time }
        if (i < 0) return 0f
        if (i == size - 1) return 1f
        return (i + ((time - times[i]).toFloat() / (times[i + 1] - times[i]).coerceAtLeast(1)).coerceIn(0f, 1f)) / (size - 1)
    }

    /** What the graphs lie over: the nights of the drive, and where it was parked between two parts. */
    fun over(f: Formatter): GraphTime? {
        if (size < 2) return null
        fun x(i: Int) = i.toFloat() / (size - 1)
        val nights = ArrayList<Pair<Float, Float>>()
        var from = -1
        for (i in 0 until size) {
            val dark = Geo.valid(lat[i], lon[i]) && Geo.sunAltitudeDeg(times[i], lat[i], lon[i]) < DriveLight.DARK_EL
            if (dark && from < 0) from = i
            if (from >= 0 && (!dark || i == size - 1)) { nights += x(from) to x(i); from = -1 }
        }
        val parked = (1 until size).filter { times[it] - times[it - 1] > spanMs + 60_000 }.map { (x(it - 1) + x(it)) / 2 }
        return GraphTime(nights, parked, time(0, f), time(size - 1, f))
    }

    /** When its [i]th point was, with the day on a trip over several. */
    fun time(i: Int, f: Formatter): String = f.timeIn(times[i], times[0], times[size - 1])

    companion object {
        val EMPTY = ChartSeries(FloatArray(0), LongArray(0), DoubleArray(0), DoubleArray(0), FloatArray(0))
        private const val MAX_SAMPLES = 240

        fun of(segments: List<Segment>): ChartSeries {
            val total = segments.sumOf { it.data.profile.size }
            if (total == 0) return EMPTY
            val group = max(1, (total + MAX_SAMPLES - 1) / MAX_SAMPLES)
            val speeds = ArrayList<Float>()
            val times = ArrayList<Long>()
            val lat = ArrayList<Double>()
            val lon = ArrayList<Double>()
            val alts = ArrayList<Float>()
            for (s in segments) {
                val p = s.data.profile
                val r = s.data.route
                var i = 0
                while (i < p.size) {
                    val end = minOf(p.size, i + group)
                    var dist = 0f
                    var altSum = 0f
                    var altN = 0
                    for (k in i until end) {
                        dist += p.dist[k]
                        if (k < p.alt.size && !p.alt[k].isNaN()) { altSum += p.alt[k]; altN++ }
                    }
                    alts += if (altN > 0) altSum / altN else Float.NaN
                    val mid = (i + end) / 2f * p.stepMs
                    speeds += dist / ((end - i) * p.stepMs / 1000f)
                    times += s.start + mid.toLong()
                    val idx = r.indexAt(mid / 1000f)
                    lat += r.latAt(idx)
                    lon += r.lonAt(idx)
                    i = end
                }
            }
            return ChartSeries(speeds.toFloatArray(), times.toLongArray(), lat.toDoubleArray(), lon.toDoubleArray(), alts.toFloatArray(), group * segments.maxOf { it.data.profile.stepMs }.toLong())
        }
    }
}
