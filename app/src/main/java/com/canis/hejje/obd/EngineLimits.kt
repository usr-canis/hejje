package com.canis.hejje.obd

/** Engine readings and settings the drive card and the Garage check against. */
object EngineLimits {
    /** Coolant at or above this is overheating. */
    const val HOT_C = 105f
    /** Above this the engine has caught and is running on its own. */
    const val CAUGHT_RPM = 500f
    /** Battery below this while the engine runs: the alternator is not charging it. */
    const val LOW_VOLTS = 12.5f

    /** Since when the engine runs without charging the battery, given what it was [before]; a reading that is missing changes nothing. */
    fun lowSince(before: Long?, s: ObdSample): Long? = when {
        s.volts.isNaN() || s.rpm.isNaN() -> before
        s.rpm > CAUGHT_RPM && s.volts < LOW_VOLTS -> before ?: s.t
        else -> null
    }
    const val MIN_CYLINDERS = 1
    const val MAX_CYLINDERS = 6
}
