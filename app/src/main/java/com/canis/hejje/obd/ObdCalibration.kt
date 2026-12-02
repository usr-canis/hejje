package com.canis.hejje.obd

import kotlin.math.abs

/**
 * Learns how far the car's wheel speed is off (tyre size, the maker's speedometer margin) from
 * moments where GPS speed is precise: steady driving above about 30 km/h. The correction is the
 * ratio true/wheel, smoothed, kept within ±10 %. Starts from what earlier drives learned.
 */
class ObdCalibration(initial: Float = 1f, initialCount: Int = 0) {
    @Volatile var scale: Float = initial.coerceIn(MIN, MAX)
        private set
    @Volatile var count: Int = initialCount
        private set

    /** Starts again from [scale] learned over [count] readings (another car, or forgotten). */
    fun load(scale: Float, count: Int) {
        this.scale = scale.coerceIn(MIN, MAX)
        this.count = count
    }

    /** Wheel speed [obdKmh] corrected to m/s. */
    fun corrected(obdKmh: Float): Float = obdKmh / 3.6f * scale

    /**
     * One pair: GPS [gps] (m/s) with its accuracy [gpsSigma], the wheel speed [obdKmh] at the same
     * moment, and the forward acceleration [accel] (NaN if unknown). Returns whether it was used.
     */
    fun add(gps: Float, gpsSigma: Float, obdKmh: Float, accel: Float): Boolean {
        val wheel = obdKmh / 3.6f
        if (gps.isNaN() || gpsSigma.isNaN() || gpsSigma > MAX_SIGMA || gps < MIN_SPEED || wheel < MIN_SPEED) return false
        if (!accel.isNaN() && abs(accel) > MAX_ACCEL) return false
        val ratio = gps / wheel
        if (ratio !in 0.85f..1.15f) return false
        val alpha = maxOf(MIN_ALPHA, 1f / (count + 10))
        scale = (scale + (ratio - scale) * alpha).coerceIn(MIN, MAX)
        count++
        return true
    }

    companion object {
        const val MIN = 0.9f
        const val MAX = 1.1f
        private const val MIN_SPEED = 8.3f
        private const val MAX_SIGMA = 0.5f
        private const val MAX_ACCEL = 0.4f
        private const val MIN_ALPHA = 0.005f
    }
}
