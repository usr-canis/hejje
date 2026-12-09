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
    /** PID 03 status byte (NaN unknown); see [Pid.fuelLoop]. */
    val fuelStatus: Float = Float.NaN,
    /** Oxygen sensor volts before the catalyst. */
    val o2Pre: Float = Float.NaN,
    /** Measured (wide-range sensor) and target equivalence ratio λ. */
    val lambda: Float = Float.NaN,
    val lambdaTarget: Float = Float.NaN,
)

/** Check-engine lamp and stored codes, read once per connection. */
data class ObdHealth(val mil: Boolean, val codes: List<String>)

/** The link is unusable (too many failures in a row): reconnect and set up again. */
class ObdLinkLost(message: String) : IOException(message)

/**
 * Polls a set-up adapter: speed and RPM every cycle, plus one slower reading per cycle in turn.
 * When the car allows several PIDs in one request, throttle and load come every cycle too (so the
 * car screen's engine follows the pedal), and in [detail] mode (the combustion chamber on the car
 * screen) air flow, the first oxygen sensor and the fuel system status instead of load. Readings the
 * car does not answer three times are dropped for this connection. Too many failures in a row end
 * the loop with [ObdLinkLost].
 *
 * Only whole answers to what was asked are used (see [Elm.answer]), and an RPM above [rpmLimit]
 * (the engine cannot turn that fast) is left out; each reading left out goes to [onLeftOut].
 */
class ObdPoller(
    private val elm: ElmSession,
    private val profile: ObdProfile,
    private val wall: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = System::nanoTime,
    private val detail: () -> Boolean = { false },
    private val rpmLimit: () -> Float = { RpmLimit.UNSET },
    private val onLeftOut: (String) -> Unit = {},
) {
    private val air = when {
        profile.has(Pid.MAF) -> Pid.MAF
        profile.has(Pid.MAP) -> Pid.MAP
        else -> null
    }
    private val oxygen = when {
        profile.has(Pid.LAMBDA) -> Pid.LAMBDA
        profile.has(Pid.O2_PRE) -> Pid.O2_PRE
        else -> null
    }
    private val baseSlow = ArrayList<Int>().apply {
        for (pid in listOf(Pid.COOLANT, Pid.LOAD, Pid.THROTTLE, Pid.FUEL_RATE)) if (profile.has(pid)) add(pid)
        // Fuel from air: the mass air flow sensor, or else manifold pressure and intake temperature.
        if (profile.has(Pid.MAF)) add(Pid.MAF) else if (profile.has(Pid.MAP) && profile.has(Pid.IAT)) { add(Pid.MAP); add(Pid.IAT) }
        if (profile.has(Pid.FUEL_LEVEL)) add(Pid.FUEL_LEVEL)
        add(if (profile.has(Pid.VOLTS)) Pid.VOLTS else VOLTS_AT)
    }
    private val detailSlow = listOf(Pid.FUEL_STATUS, Pid.O2_PRE, Pid.LAMBDA, Pid.LAMBDA_TARGET, Pid.MAF, Pid.MAP)
        .filter { profile.has(it) }
    private val dropped = HashSet<Int>()

    /** The readings asked for every cycle (at most six fit one request). */
    internal fun fast(detail: Boolean): List<Int> {
        val base = listOf(Pid.SPEED, Pid.RPM).filter { profile.has(it) }
        if (!profile.multi) return base
        val extra = if (detail) listOf(Pid.THROTTLE, air, oxygen, Pid.FUEL_STATUS) else listOf(Pid.THROTTLE, Pid.LOAD)
        return (base + extra.filterNotNull().filter { profile.has(it) && it !in dropped }).distinct().take(MAX_PER_REQUEST)
    }

    /** The readings taken one per cycle, in turn. */
    internal fun slow(detail: Boolean): List<Int> {
        val now = fast(detail)
        return (baseSlow + if (detail) detailSlow else emptyList()).distinct().filter { it !in now && it !in dropped }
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
        val detailed = detail()
        val fast = fast(detailed)
        val slow = slow(detailed)
        if (profile.multi && fast.size > 1) {
            val r = elm.send("01" + fast.joinToString("") { "%02X".format(it) })
            fastOk = collect(r, values, fast) == Got.VALUES
        } else for (pid in fast) {
            if (collect(elm.send("01%02X".format(pid)), values, listOf(pid)) == Got.VALUES) fastOk = true
        }
        if (fastOk) failures = 0 else if (++failures >= MAX_FAILURES) throw ObdLinkLost("$failures failed reads")
        if (slow.isNotEmpty()) {
            val pid = slow[nextSlow % slow.size]
            nextSlow++
            if (pid == VOLTS_AT) {
                val v = Elm.volts(elm.send("ATRV").lines)
                if (!v.isNaN()) values[Pid.VOLTS] = v
            } else when (collect(elm.send("01%02X".format(pid)), values, listOf(pid))) {
                Got.NOTHING -> {
                    val n = (misses[pid] ?: 0) + 1
                    misses[pid] = n
                    if (n >= 3) dropped += pid
                }
                Got.VALUES -> misses.remove(pid)
                // A late answer to the request before: says nothing about this PID.
                Got.OTHER -> Unit
            }
        }
        values[Pid.RPM]?.let { rpm ->
            if (rpm > rpmLimit()) {
                values.remove(Pid.RPM)
                onLeftOut("%,d rpm".format(rpm.toInt()))
            }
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
            fuelStatus = values[Pid.FUEL_STATUS] ?: p.fuelStatus,
            o2Pre = values[Pid.O2_PRE] ?: p.o2Pre,
            lambda = values[Pid.LAMBDA] ?: p.lambda,
            lambdaTarget = values[Pid.LAMBDA_TARGET] ?: p.lambdaTarget,
        )
        last = s
        if (!fastOk) delay(RETRY_PAUSE_MS)
        return s
    }

    private enum class Got { VALUES, OTHER, NOTHING }

    private suspend fun collect(r: Reply, into: MutableMap<Int, Float>, asked: List<Int>): Got {
        if (r.error == ElmError.ADAPTER_RESET) throw ObdLinkLost("adapter reset")
        if (r.error == ElmError.BUFFER_FULL || r.error == ElmError.CAN_ERROR || r.error == ElmError.BUS_BUSY) delay(RETRY_PAUSE_MS)
        if (!r.ok) return Got.NOTHING
        val a = Elm.answer(r.lines, asked)
        if (a.bad.isNotEmpty()) onLeftOut("reply " + a.bad.joinToString(" "))
        var any = false
        for ((pid, d) in a.values) {
            val v = Pid.value(pid, d)
            if (!v.isNaN()) { into[pid] = v; any = true }
        }
        return when {
            any -> Got.VALUES
            a.other -> Got.OTHER
            else -> Got.NOTHING
        }
    }

    companion object {
        /** Stands for "ATRV" in the slow rotation, for cars without PID 42. */
        private const val VOLTS_AT = -1
        const val MAX_FAILURES = 8
        /** PIDs per request an ELM327 allows on CAN. */
        private const val MAX_PER_REQUEST = 6
        private const val RETRY_PAUSE_MS = 200L
    }
}
