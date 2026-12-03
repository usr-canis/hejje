package com.canis.hejje.obd

import kotlinx.coroutines.delay

/**
 * A scripted ELM327 adapter on a CAN car: answers like a v1.5 clone, ~40 ms per reply. The car's
 * [speed] and [rpm] can change between commands; PIDs outside [supported] answer NO DATA.
 */
class FakeElm(
    var supported: Set<Int> = setOf(0x01, 0x04, 0x05, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x42),
    var protocol: Char = '6',
) : ObdPort() {
    var speed = 0
    var rpm = 800
    var coolant = 85
    var maf = 5.0
    /** The car does not answer at all (ignition off). */
    var carOff = false
    /** Every reply after this many commands is lost (link broken). */
    var dropAfter = Int.MAX_VALUE
    var multi = true
    var mil = false
    var codes = listOf<Int>()
    val sent = ArrayList<String>()
    /** A reply to send instead of the car's for a command (a damaged or late one), or null. */
    var replace: (String) -> String? = { null }
    private var echo = true

    override suspend fun write(bytes: ByteArray) {
        val cmd = String(bytes).trim().uppercase()
        sent += cmd
        delay(40)
        if (sent.size > dropAfter) return
        val body = (if (cmd.startsWith("01")) replace(cmd) else null) ?: answer(cmd)
        received(((if (echo) "$cmd\r" else "") + body + "\r\r>").toByteArray())
    }

    private fun hex(vararg b: Int) = b.joinToString("") { "%02X".format(it) }

    private fun bitmap(base: Int): String {
        val b = IntArray(4)
        for (pid in supported + (if (supported.any { it > base + 0x20 }) setOf(base + 0x20) else emptySet())) {
            val i = pid - base - 1
            if (i in 0 until 32) b[i / 8] = b[i / 8] or (0x80 shr (i % 8))
        }
        return hex(*b)
    }

    private fun answer(cmd: String): String {
        when {
            cmd == "ATZ" -> { echo = true; return "\r\rELM327 v1.5" }
            cmd == "ATI" -> return "ELM327 v1.5"
            cmd == "ATE0" -> { echo = false; return "OK" }
            cmd == "ATRV" -> return "12.6V"
            cmd == "ATDPN" -> return "A$protocol"
            cmd.startsWith("AT") -> return "OK"
        }
        if (carOff) return "UNABLE TO CONNECT"
        if (cmd == "03") return "43" + hex(codes.size) + codes.joinToString("") { hex(it shr 8, it and 0xFF) }
        if (cmd == "0902") return "014\r0:490201314434\r1:47503030523535\r2:42313233343536"
        if (!cmd.startsWith("01")) return "?"
        val pids = cmd.drop(2).chunked(2).map { it.toInt(16) }
        if (pids.size > 1 && !multi) return "NO DATA"
        val parts = pids.mapNotNull { pid ->
            when {
                pid % 0x20 == 0 -> hex(pid) + bitmap(pid)
                pid !in supported -> null
                pid == 0x01 -> hex(pid, (if (mil) 0x80 else 0) or codes.size, 0, 0, 0)
                pid == 0x0C -> hex(pid, (rpm * 4) shr 8, (rpm * 4) and 0xFF)
                pid == 0x0D -> hex(pid, speed)
                pid == 0x05 -> hex(pid, coolant + 40)
                pid == 0x10 -> ((maf * 100).toInt()).let { hex(pid, it shr 8, it and 0xFF) }
                pid == 0x42 -> hex(pid, 12_600 shr 8, 12_600 and 0xFF)
                else -> hex(pid, 0x40)
            }
        }
        return if (parts.isEmpty()) "NO DATA" else "41" + parts.joinToString("")
    }

    override fun close() {}
}
