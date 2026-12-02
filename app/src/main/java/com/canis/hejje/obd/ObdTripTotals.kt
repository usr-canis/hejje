package com.canis.hejje.obd

/**
 * The drive's running OBD totals for the car screen: fuel used, time idling and the distance the
 * wheels covered while the adapter answered. Counted the way [ObdTrack] counts them (each reading
 * holds until the next, gaps over [ObdTrack.MAX_GAP_MS] skipped), so the car screen agrees with
 * the trip page afterwards.
 */
class ObdTripTotals {
    /** Fuel used, in the fuel's unit (L or kg). */
    var fuel = 0.0
        private set
    var idleMs = 0L
        private set
    /** Distance by corrected wheel speed while readings arrived, metres. */
    var distanceM = 0.0
        private set
    /** Some reading gave a fuel estimate. */
    var hasFuel = false
        private set

    private var last: ObdSample? = null
    private var lastPerHour = Float.NaN

    /** One reading, with its fuel flow [perHour] and [toMs] turning wheel km/h into true m/s. */
    fun add(sample: ObdSample, perHour: Float, toMs: (Float) -> Float) {
        val a = last
        val flow = lastPerHour
        last = sample
        lastPerHour = perHour
        if (a == null) return
        val dt = sample.t - a.t
        if (dt <= 0 || dt > ObdTrack.MAX_GAP_MS) return
        val on = !a.rpm.isNaN() && a.rpm >= ObdFuel.ENGINE_ON_RPM
        val moving = !a.speed.isNaN() && a.speed >= ObdTrack.MOVING_KMH
        if (on && !a.speed.isNaN() && !moving) idleMs += dt
        if (!flow.isNaN()) {
            hasFuel = true
            fuel += flow * dt / 3_600_000.0
        }
        if (!a.speed.isNaN()) distanceM += toMs(a.speed) * dt / 1000.0
    }

    /** The link dropped: the time until the next reading is not counted. */
    fun gap() {
        last = null
        lastPerHour = Float.NaN
    }

    /** Distance per unit of fuel over the drive (km per L or kg), NaN until there is enough to say. */
    val economy: Float
        get() = if (hasFuel && fuel >= MIN_FUEL && distanceM >= MIN_DISTANCE_M) (distanceM / 1000.0 / fuel).toFloat() else Float.NaN

    private companion object {
        const val MIN_FUEL = 0.02
        const val MIN_DISTANCE_M = 200.0
    }
}
