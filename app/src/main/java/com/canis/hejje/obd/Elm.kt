package com.canis.hejje.obd

/** Errors an ELM327 adapter reports instead of data. */
enum class ElmError {
    /** The car did not answer this request (often: PID not supported, or ignition off). */
    NO_DATA,
    /** No OBD protocol works: ignition off, or the car is not OBD-II. */
    UNABLE_TO_CONNECT,
    BUS_INIT,
    CAN_ERROR,
    BUFFER_FULL,
    /** The adapter was interrupted (usually by our next command arriving early). */
    STOPPED,
    BUS_BUSY,
    DATA_ERROR,
    /** The adapter did not understand the command. */
    UNKNOWN_COMMAND,
    /** Low voltage reset, ACT alert, internal error: the adapter needs a re-init. */
    ADAPTER_RESET,
}

/**
 * Parsing and safety rules for ELM327-style adapters. Pure Kotlin, no Android.
 *
 * Hejje only ever reads: every command sent goes through [isAllowed], which accepts set-up
 * commands, live data (mode 01), stored fault codes (mode 03) and the VIN (mode 09 PID 02).
 * Clearing codes (mode 04) or anything that writes to the car can never be sent.
 */
object Elm {
    private val AT = Regex("^AT(Z|WS|D|E0|L0|S0|H0|AT[0-2]|SP[0-9A-C]|DPN|DP|RV|I|@1|ST[0-9A-F]{2}|PC)$")
    private val MODE01 = Regex("^01([0-9A-F]{2}){1,6}$")

    fun isAllowed(cmd: String): Boolean {
        val c = cmd.uppercase().replace(" ", "")
        return AT.matches(c) || MODE01.matches(c) || c == "03" || c == "0902"
    }

    /**
     * The meaningful lines of a reply: no prompt, no echo of [cmd], no "SEARCHING...", no blanks;
     * upper case, spaces removed.
     */
    fun lines(raw: String, cmd: String? = null): List<String> {
        val echo = cmd?.uppercase()?.replace(" ", "")
        return raw.replace(">", "").split('\r', '\n')
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .map { if (it.startsWith("SEARCHING")) it.removePrefix("SEARCHING...").trim() else it }
            .filter { it.isNotEmpty() }
            .map { it.replace(" ", "") }
            .filter { it != echo }
    }

    fun error(lines: List<String>): ElmError? {
        for (l in lines) {
            when {
                l.startsWith("NODATA") -> return ElmError.NO_DATA
                l.startsWith("UNABLETOCONNECT") -> return ElmError.UNABLE_TO_CONNECT
                l.startsWith("BUSINIT") -> return ElmError.BUS_INIT
                l.startsWith("CANERROR") -> return ElmError.CAN_ERROR
                l.startsWith("BUFFERFULL") -> return ElmError.BUFFER_FULL
                l.startsWith("STOPPED") -> return ElmError.STOPPED
                l.startsWith("BUSBUSY") || l.startsWith("FBERROR") -> return ElmError.BUS_BUSY
                l.startsWith("DATAERROR") || l.startsWith("<DATAERROR") || l.startsWith("<RXERROR") -> return ElmError.DATA_ERROR
                l == "?" -> return ElmError.UNKNOWN_COMMAND
                l.startsWith("LVRESET") || l.startsWith("ACTALERT") || Regex("^ERR\\d\\d").containsMatchIn(l) -> return ElmError.ADAPTER_RESET
            }
        }
        return null
    }

    /**
     * Hex payload per responding ECU. CAN multi-frame replies ("014", "0:4902..", "1:..") are joined
     * into one and cut to their byte count; single-frame lines are kept as they are. Non-hex lines
     * are dropped, and so is a multi-frame reply that is not whole: frames without the count line
     * before them (the tail of a late reply), out of order or repeated (two ECUs interleaved), cut
     * short, or fewer bytes than counted.
     */
    fun payloads(lines: List<String>): List<String> = split(lines).first

    /** [payloads], and the lines that were dropped because they did not make a whole reply. */
    internal fun split(lines: List<String>): Pair<List<String>, List<String>> {
        val out = ArrayList<String>()
        val bad = ArrayList<String>()
        var group: StringBuilder? = null
        val seen = ArrayList<String>()
        var count = 0
        var next = 0
        var short = false
        var broken = false
        fun close() {
            val g = group ?: return
            if (!broken && g.length >= count * 2) out += g.substring(0, count * 2) else bad += seen
            group = null
            seen.clear()
        }
        for (l in lines) {
            val m = FRAME.matchEntire(l)
            when {
                m != null -> {
                    val g = group
                    if (g == null) { bad += l; continue }
                    seen += l
                    val data = m.groupValues[2]
                    // Every frame but the last is full: 6 bytes in the first, 7 in the others.
                    if (m.groupValues[1].toInt(16) != next || data.length % 2 != 0 || short) broken = true
                    short = data.length < (if (next == 0) 12 else 14)
                    g.append(data)
                    next = (next + 1) % 16
                }
                // The byte count line that opens a multi-frame reply (3 hex digits).
                l.length == 3 && HEX.matches(l) -> {
                    close()
                    group = StringBuilder()
                    seen += l
                    count = l.toInt(16)
                    next = 0
                    short = false
                    broken = false
                }
                HEX.matches(l) && l.length % 2 == 0 -> out += l
                HEX.matches(l) -> bad += l
            }
        }
        close()
        return out to bad
    }

    /** A mode 01 reply read strictly: [values] answers only the PIDs asked for. */
    class Answer(val values: Map<Int, IntArray>, val bad: List<String>, val other: Boolean)

    /**
     * The values in a reply to a request for [asked], trusting only whole answers. Each ECU's payload
     * must start "41", be made of known PIDs each with all its bytes and end exactly there, and name
     * no PID twice; anything else is a damaged or cut-off reply and none of it is used ([Answer.bad]).
     * A whole answer to other PIDs (a late reply to an earlier request) is left out too ([Answer.other]).
     */
    fun answer(lines: List<String>, asked: Collection<Int>): Answer {
        val (payloads, bad) = split(lines).let { it.first to it.second.toMutableList() }
        val out = LinkedHashMap<Int, IntArray>()
        var other = false
        for (p in payloads) {
            val b = hexBytes(p)
            val found = LinkedHashMap<Int, IntArray>()
            var i = 1
            var whole = b.size > 1 && b[0] == 0x41
            while (whole && i < b.size) {
                val pid = b[i]
                val n = Pid.length(pid)
                if (n == null || pid in found || i + 1 + n > b.size) { whole = false; break }
                found[pid] = b.copyOfRange(i + 1, i + 1 + n)
                i += 1 + n
            }
            when {
                !whole -> bad += p
                found.keys.any { it !in asked } -> other = true
                else -> for ((pid, d) in found) if (pid !in out) out[pid] = d
            }
        }
        return Answer(out, bad, other)
    }

    private val FRAME = Regex("^([0-9A-F]):([0-9A-F]+)$")
    private val HEX = Regex("^[0-9A-F]+$")

    fun hexBytes(s: String): IntArray = IntArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16) }

    /**
     * Values of mode 01 PIDs in a reply, by PID: each ECU's "41 PID data [PID data...]" walked with
     * the known data lengths (several PIDs per request on CAN). The first ECU to answer a PID wins,
     * except supported-PID bitmaps, which are combined.
     */
    fun mode01(lines: List<String>): Map<Int, IntArray> {
        val out = LinkedHashMap<Int, IntArray>()
        for (p in payloads(lines)) {
            val b = hexBytes(p)
            var i = b.indexOf(0x41).takeIf { it >= 0 } ?: continue
            i++
            while (i < b.size) {
                val pid = b[i]
                val n = Pid.length(pid) ?: break
                if (i + 1 + n > b.size) break
                val data = b.copyOfRange(i + 1, i + 1 + n)
                val prev = out[pid]
                out[pid] = if (prev != null && Pid.isBitmap(pid)) IntArray(n) { prev[it] or data[it] } else prev ?: data
                i += 1 + n
            }
        }
        return out
    }

    /** Stored fault codes from a mode 03 reply. On CAN ([can]) each ECU's reply starts with a count byte. */
    fun dtcs(lines: List<String>, can: Boolean): List<String> {
        val codes = LinkedHashSet<String>()
        for (p in payloads(lines)) {
            val b = hexBytes(p)
            var i = b.indexOf(0x43).takeIf { it >= 0 } ?: continue
            i++
            if (can && i < b.size) i++
            while (i + 1 < b.size) {
                val a = b[i]
                val c = b[i + 1]
                if (a != 0 || c != 0) codes += dtc(a, c)
                i += 2
            }
        }
        return codes.toList()
    }

    fun dtc(a: Int, b: Int): String =
        "PCBU"[a shr 6] + ((a shr 4) and 3).toString() + (a and 0xF).toString(16).uppercase() + "%02X".format(b)

    /** The VIN from a mode 09 PID 02 reply, or null. */
    fun vin(lines: List<String>): String? {
        val text = payloads(lines).joinToString("") { p ->
            val b = hexBytes(p)
            val i = b.indexOfFirst { it == 0x49 }
            if (i < 0 || i + 2 >= b.size) "" else b.copyOfRange(i + 3, b.size).filter { it in 0x30..0x5A }.map { it.toChar() }.joinToString("")
        }
        return text.takeLast(17).takeIf { it.length == 17 }
    }

    /** Volts from an ATRV reply ("12.6V"), or NaN. */
    fun volts(lines: List<String>): Float =
        lines.firstNotNullOfOrNull { Regex("^(\\d{1,2}(\\.\\d)?)V$").find(it)?.groupValues?.get(1)?.toFloatOrNull() } ?: Float.NaN

    /** The adapter's version ("ELM327 v1.5") from an ATZ or ATI reply, or null. */
    fun version(raw: String): String? = Regex("ELM327\\s*v?([0-9.]+[A-Za-z]?)", RegexOption.IGNORE_CASE).find(raw)?.let { "ELM327 v${it.groupValues[1]}" }

    /** Protocol number from an ATDPN reply ("A6" when found automatically): '1'..'C', or null. */
    fun protocol(lines: List<String>): Char? = lines.firstOrNull()?.removePrefix("A")?.firstOrNull()?.takeIf { it in "123456789ABC" }

    fun isCan(protocol: Char?): Boolean = protocol != null && protocol in "6789ABC"

    fun protocolName(p: Char?): String = when (p) {
        '1' -> "SAE J1850 PWM"
        '2' -> "SAE J1850 VPW"
        '3' -> "ISO 9141-2"
        '4' -> "ISO 14230-4 KWP (5 baud init)"
        '5' -> "ISO 14230-4 KWP (fast init)"
        '6' -> "CAN 11-bit, 500 kbit/s"
        '7' -> "CAN 29-bit, 500 kbit/s"
        '8' -> "CAN 11-bit, 250 kbit/s"
        '9' -> "CAN 29-bit, 250 kbit/s"
        'A' -> "SAE J1939 CAN"
        'B', 'C' -> "CAN (user defined)"
        else -> "Unknown"
    }
}

/** The mode 01 readings Hejje uses, with their data length and decoding. */
object Pid {
    const val SUPPORTED_00 = 0x00
    const val STATUS = 0x01
    /** Fuel system status: closed loop, open loop (warming up, full load or fuel cut), faults. */
    const val FUEL_STATUS = 0x03
    const val LOAD = 0x04
    const val COOLANT = 0x05
    const val MAP = 0x0B
    const val RPM = 0x0C
    const val SPEED = 0x0D
    const val IAT = 0x0F
    const val MAF = 0x10
    const val THROTTLE = 0x11
    /** Oxygen sensor voltage, bank 1 sensor 1 (before the catalyst). */
    const val O2_PRE = 0x14
    /** Wide-range oxygen sensor, bank 1 sensor 1: the measured equivalence ratio λ. */
    const val LAMBDA = 0x24
    /** The equivalence ratio λ the engine is aiming for. */
    const val LAMBDA_TARGET = 0x44
    const val FUEL_LEVEL = 0x2F
    const val VOLTS = 0x42
    const val FUEL_RATE = 0x5E

    private val LENGTHS = mapOf(
        0x00 to 4, 0x20 to 4, 0x40 to 4, 0x60 to 4, 0x80 to 4, 0xA0 to 4, 0xC0 to 4,
        0x01 to 4, 0x03 to 2, 0x04 to 1, 0x05 to 1, 0x06 to 1, 0x07 to 1, 0x0A to 1, 0x0B to 1, 0x0C to 2, 0x0D to 1,
        0x0E to 1, 0x0F to 1, 0x10 to 2, 0x11 to 1, 0x13 to 1, 0x1C to 1, 0x1F to 2, 0x21 to 2, 0x2F to 1, 0x31 to 2,
        0x33 to 1, 0x42 to 2, 0x46 to 1, 0x51 to 1, 0x5C to 1, 0x5E to 2, 0xA6 to 4,
        0x14 to 2, 0x15 to 2, 0x16 to 2, 0x17 to 2, 0x18 to 2, 0x19 to 2, 0x1A to 2, 0x1B to 2,
        0x24 to 4, 0x25 to 4, 0x26 to 4, 0x27 to 4, 0x28 to 4, 0x29 to 4, 0x2A to 4, 0x2B to 4,
        0x3C to 2, 0x3D to 2, 0x3E to 2, 0x3F to 2, 0x44 to 2,
    )

    fun length(pid: Int): Int? = LENGTHS[pid]
    fun isBitmap(pid: Int) = pid % 0x20 == 0 && pid <= 0xC0

    /** Supported PIDs from the bitmaps (0100, 0120, ...). */
    fun supported(bitmaps: Map<Int, IntArray>): Set<Int> {
        val out = HashSet<Int>()
        for ((base, b) in bitmaps) if (isBitmap(base) && b.size == 4) {
            for (i in 0 until 32) if (b[i / 8] and (0x80 shr (i % 8)) != 0) out += base + i + 1
        }
        return out
    }

    /** The decoded value in Hejje's units (km/h, rpm, °C, %, g/s, kPa, V, L/h), or NaN. */
    fun value(pid: Int, d: IntArray): Float {
        fun a() = d[0].toFloat()
        fun ab() = (d[0] * 256 + d[1]).toFloat()
        return when (pid) {
            LOAD, THROTTLE, FUEL_LEVEL -> a() * 100f / 255f
            COOLANT, IAT -> a() - 40f
            MAP -> a()
            RPM -> ab() / 4f
            SPEED -> a()
            MAF -> ab() / 100f
            VOLTS -> ab() / 1000f
            FUEL_RATE -> ab() / 20f
            FUEL_STATUS -> a()
            O2_PRE -> a() / 200f
            LAMBDA, LAMBDA_TARGET -> ab() * 2f / 65536f
            else -> Float.NaN
        }
    }

    /** What fuel system status (PID 03) byte [a] says, or null if it says nothing known. */
    fun fuelLoop(a: Int): FuelLoop? = when {
        a and 0x02 != 0 -> FuelLoop.CLOSED
        a and 0x10 != 0 -> FuelLoop.CLOSED_FAULT
        a and 0x01 != 0 -> FuelLoop.WARMING
        a and 0x04 != 0 -> FuelLoop.LOAD_OR_DECEL
        a and 0x08 != 0 -> FuelLoop.OPEN_FAULT
        else -> null
    }

    /** Check-engine lamp and number of stored codes, from PID 01. */
    fun status(d: IntArray): Pair<Boolean, Int> = ((d[0] and 0x80) != 0) to (d[0] and 0x7F)
}

/** The fuel system's state from PID 03, as the engine computer reports it. */
enum class FuelLoop {
    /** Using the oxygen sensor to hold the ideal mixture. */
    CLOSED,
    /** Closed loop, but one oxygen sensor is faulty. */
    CLOSED_FAULT,
    /** Open loop because the engine is still cold. */
    WARMING,
    /** Open loop because of full load, or fuel cut while decelerating. */
    LOAD_OR_DECEL,
    /** Open loop because of a system fault. */
    OPEN_FAULT,
}
