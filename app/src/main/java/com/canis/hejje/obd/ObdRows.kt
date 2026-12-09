package com.canis.hejje.obd

import com.canis.hejje.data.db.ObdPointEntity

/** Between stored rows and samples. */
object ObdRows {
    private fun Float.orNull(): Float? = takeUnless { it.isNaN() }
    private fun Float?.orNaN(): Float = this ?: Float.NaN

    fun row(session: String, s: ObdSample) = ObdPointEntity(
        session = session, t = s.t, speed = s.speed.orNull(), rpm = s.rpm.orNull(), coolant = s.coolant.orNull(),
        load = s.load.orNull(), throttle = s.throttle.orNull(), maf = s.maf.orNull(), map = s.map.orNull(), iat = s.iat.orNull(),
        fuelRate = s.fuelRate.orNull(), fuelLevel = s.fuelLevel.orNull(), volts = s.volts.orNull(),
    )

    fun row(session: String, t: Long, h: ObdHealth) = ObdPointEntity(session = session, t = t, mil = h.mil, codes = h.codes.joinToString(","))

    fun samples(rows: List<ObdPointEntity>): List<ObdSample> = rows.filter { it.codes == null }.map {
        ObdSample(
            t = it.t, elapsedNs = 0, speed = it.speed.orNaN(), rpm = it.rpm.orNaN(), coolant = it.coolant.orNaN(), load = it.load.orNaN(),
            throttle = it.throttle.orNaN(), maf = it.maf.orNaN(), map = it.map.orNaN(), iat = it.iat.orNaN(), fuelRate = it.fuelRate.orNaN(),
            fuelLevel = it.fuelLevel.orNaN(), volts = it.volts.orNaN(),
        )
    }

    /** The check-engine state of the drive: lamp on if any connection saw it, all codes seen. */
    fun health(rows: List<ObdPointEntity>): ObdHealth? {
        val h = rows.filter { it.codes != null }
        if (h.isEmpty()) return null
        return ObdHealth(h.any { it.mil == true }, h.flatMap { r -> r.codes.orEmpty().split(',').filter { it.isNotBlank() } }.distinct())
    }
}
