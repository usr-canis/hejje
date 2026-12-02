package com.canis.hejje.obd

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.IOException

/**
 * One moment of car data. Speed and RPM are fresh with every sample; the slower readings are the
 * latest known (NaN until first read). Units: km/h, rpm, °C, %, g/s, kPa, L/h, V.
 */
data class ObdSample(
    /** Wall clock, ms. */
    val t: Long,
    /** Elapsed-realtime clock, ns: when the reply arrived (the fusion's clock). */
    val elapsedNs: Long,
    val speed: Float = Float.NaN,
    val rpm: Float = Float.NaN,
    val coolant: Float = Float.NaN,
    val load: Float = Float.NaN,
    val throttle: Float = Float.NaN,
    val maf: Float = Float.NaN,
    val map: Float = Float.NaN,
    val iat: Float = Float.NaN,
    val fuelRate: Float = Float.NaN,
    val fuelLevel: Float = Float.NaN,
    val volts: Float = Float.NaN,
)

/** Check-engine lamp and stored codes, read once per connection. */
data class ObdHealth(val mil: Boolean, val codes: List<String>)

/** The link is unusable (too many failures in a row): reconnect and set up again. */
class ObdLinkLost(message: String) : IOException(message)

/**
 * Polls a set-up adapter: speed and RPM every cycle (one request when the car allows several PIDs
 * at once), plus one slower reading per cycle in turn. Readings the car does not answer three
 * times are dropped for this connection. Too many failures in a row end the loop with [ObdLinkLost].
 */
class ObdPoller(
    private val elm: ElmSession,
    private val profile: ObdProfile,
    private val wall: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = System::nanoTime,
) {
    private val fast = listOf(Pid.SPEED, Pid.RPM).filter { profile.has(it) }
    private val slow = ArrayList<Int>().apply {
        for (pid in listOf(Pid.COOLANT, Pid.LOAD, Pid.THROTTLE, Pid.FUEL_RATE)) if (profile.has(pid)) add(pid)
        // Fuel from air: the mass air flow sensor, or else manifold pressure and intake temperature.
        if (profile.has(Pid.MAF)) add(Pid.MAF) else if (profile.has(Pid.MAP) && profile.has(Pid.IAT)) { add(Pid.MAP); add(Pid.IAT) }
        if (profile.has(Pid.FUEL_LEVEL)) add(Pid.FUEL_LEVEL)
        add(if (profile.has(Pid.VOLTS)) Pid.VOLTS else VOLTS_AT)
    }
    private val misses = HashMap<Int, Int>()
    private var nextSlow = 0
    private var last = ObdSample(0, 0)
    private var failures = 0

    /** Reads the check-engine lamp and, when it says there are any, the stored codes. */
    suspend fun health(): ObdHealth? {
        val status = Elm.mode01(elm.send("0101").lines)[Pid.STATUS] ?: return null
        val (mil, count) = Pid.status(status)
        val codes = if (count > 0) Elm.dtcs(elm.send("03", 4_000).lines, profile.can) else emptyList()
        return ObdHealth(mil, codes)
    }

    /** Polls until cancelled or the link is lost; each sample goes to [onSample]. */
    suspend fun run(onSample: suspend (ObdSample) -> Unit) {
        while (currentCoroutineContext().isActive) {
            onSample(cycle())
        }
    }

    /** One cycle: fast readings plus one slow one. */
    suspend fun cycle(): ObdSample {
        val values = HashMap<Int, Float>()
        var fastOk = false
        if (profile.multi && fast.size > 1) {
            val r = elm.send("01" + fast.joinToString("") { "%02X".format(it) })
            fastOk = collect(r, values)
        } else for (pid in fast) {
            if (collect(elm.send("01%02X".format(pid)), values)) fastOk = true
        }
        if (fastOk) failures = 0 else if (++failures >= MAX_FAILURES) throw ObdLinkLost("$failures failed reads")
        if (slow.isNotEmpty()) {
            val pid = slow[nextSlow % slow.size]
            nextSlow++
            if (pid == VOLTS_AT) {
                val v = Elm.volts(elm.send("ATRV").lines)
                if (!v.isNaN()) values[Pid.VOLTS] = v
            } else if (!collect(elm.send("01%02X".format(pid)), values)) {
                val n = (misses[pid] ?: 0) + 1
                misses[pid] = n
                if (n >= 3) slow.remove(pid)
            } else misses.remove(pid)
        }
        val p = last
        val s = ObdSample(
            t = wall(),
            elapsedNs = elapsed(),
            speed = values[Pid.SPEED] ?: Float.NaN,
            rpm = values[Pid.RPM] ?: Float.NaN,
            coolant = values[Pid.COOLANT] ?: p.coolant,
            load = values[Pid.LOAD] ?: p.load,
            throttle = values[Pid.THROTTLE] ?: p.throttle,
            maf = values[Pid.MAF] ?: p.maf,
            map = values[Pid.MAP] ?: p.map,
            iat = values[Pid.IAT] ?: p.iat,
            fuelRate = values[Pid.FUEL_RATE] ?: p.fuelRate,
            fuelLevel = values[Pid.FUEL_LEVEL] ?: p.fuelLevel,
            volts = values[Pid.VOLTS] ?: p.volts,
        )
        last = s
        if (!fastOk) delay(RETRY_PAUSE_MS)
        return s
    }

    private suspend fun collect(r: Reply, into: MutableMap<Int, Float>): Boolean {
        if (r.error == ElmError.ADAPTER_RESET) throw ObdLinkLost("adapter reset")
        if (r.error == ElmError.BUFFER_FULL || r.error == ElmError.CAN_ERROR || r.error == ElmError.BUS_BUSY) delay(RETRY_PAUSE_MS)
        if (!r.ok) return false
        var any = false
        for ((pid, d) in Elm.mode01(r.lines)) {
            val v = Pid.value(pid, d)
            if (!v.isNaN()) { into[pid] = v; any = true }
        }
        return any
    }

    companion object {
        /** Stands for "ATRV" in the slow rotation, for cars without PID 42. */
        private const val VOLTS_AT = -1
        const val MAX_FAILURES = 8
        private const val RETRY_PAUSE_MS = 200L
    }
}
