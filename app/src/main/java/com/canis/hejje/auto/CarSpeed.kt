package com.canis.hejje.auto

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.car.app.CarContext
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.content.ContextCompat
import androidx.core.content.edit

/**
 * The car's own speed, where the car shares it over Android Auto. It is used only while there is no
 * GPS to go by (a tunnel). Many cars do not share it; everything works without.
 */
internal class CarSpeed(private val carContext: CarContext, private val onSpeed: () -> Unit) {
    private var value = Float.NaN
    private var at = 0L
    private var listening = false
    private val prefs = carContext.getSharedPreferences("car", Context.MODE_PRIVATE)
    private val listener = OnCarDataAvailableListener<Speed> { s ->
        read(s)?.let { value = it; at = SystemClock.elapsedRealtime(); onSpeed() }
    }
    private val supported = carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_3
    private val allowed get() = ContextCompat.checkSelfPermission(carContext, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** The speed now, m/s; null when the car does not say. */
    fun now(): Float? = value.takeIf { !it.isNaN() && SystemClock.elapsedRealtime() - at <= FRESH_MS }

    fun start() {
        if (listening || !supported || !allowed) return
        // Cars and hosts that cannot do this throw all kinds of things: then there is no speed.
        listening = runCatching {
            carContext.getCarService(CarHardwareManager::class.java).carInfo.addSpeedListener(ContextCompat.getMainExecutor(carContext), listener)
        }.isSuccess
    }

    fun stop() {
        if (listening) runCatching { carContext.getCarService(CarHardwareManager::class.java).carInfo.removeSpeedListener(listener) }
        listening = false
        value = Float.NaN
    }

    /** Asks for the permission, once ever. Only to be called standing still: the question is on the phone. */
    fun askOnce() {
        if (!supported || allowed || prefs.getBoolean(ASKED, false)) return
        prefs.edit { putBoolean(ASKED, true) }
        runCatching { carContext.requestPermissions(listOf(PERMISSION)) { granted, _ -> if (PERMISSION in granted) start() } }
    }

    companion object {
        const val PERMISSION = "com.google.android.gms.permission.CAR_SPEED"
        private const val ASKED = "speed_asked"
        private const val FRESH_MS = 5_000L

        /** The true speed, or what the speedometer shows when only that is given; null for neither. */
        fun read(s: Speed): Float? = sequenceOf(s.rawSpeedMetersPerSecond, s.displaySpeedMetersPerSecond)
            .firstOrNull { it.status == CarValue.STATUS_SUCCESS && it.value?.isFinite() == true }?.value?.let { kotlin.math.abs(it) }

        /** The speed to go by: [car]'s own once there has been no usable position for [lostMs], else [fused]. */
        fun choose(fused: Float?, car: Float?, lostMs: Long): Float? = if (car != null && lostMs > LOST_MS) car else fused

        private const val LOST_MS = 2_500L
    }
}
