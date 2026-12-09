package com.canis.hejje.obd

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException

/**
 * A byte pipe to an adapter (Bluetooth Classic serial or BLE). Transports push what they receive
 * into [incoming]; [write] sends. Closing ends the link.
 */
abstract class ObdPort : Closeable {
    val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    @Throws(IOException::class)
    abstract suspend fun write(bytes: ByteArray)

    /** Called by the transport when bytes arrive. */
    protected fun received(bytes: ByteArray) {
        incoming.trySend(bytes)
    }
}

/** A reply: its meaningful lines, the adapter's error if any, and whether it timed out. */
class Reply(val raw: String, val lines: List<String>, val error: ElmError?, val timedOut: Boolean) {
    val ok: Boolean get() = !timedOut && error == null && lines.isNotEmpty()
}

/**
 * One command at a time to an ELM327 adapter: writes it, reads up to the ">" prompt (or a
 * timeout), parses. Refuses anything [Elm.isAllowed] does not allow, so nothing can write to the car.
 */
class ElmSession(private val port: ObdPort) {
    private val pending = StringBuilder()

    suspend fun send(cmd: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Reply {
        require(Elm.isAllowed(cmd)) { "Not a read-only command: $cmd" }
        // Whatever arrived late from an earlier command is stale.
        while (true) port.incoming.tryReceive().getOrNull() ?: break
        pending.clear()
        port.write("$cmd\r".toByteArray(Charsets.US_ASCII))
        val raw = withTimeoutOrNull(timeoutMs) {
            var at = -1
            while (at < 0) {
                pending.append(String(port.incoming.receive(), Charsets.US_ASCII))
                at = pending.indexOf('>')
            }
            pending.substring(0, at)
        }
        if (raw == null) return Reply(pending.toString(), Elm.lines(pending.toString(), cmd), null, timedOut = true)
        val lines = Elm.lines(raw, cmd)
        return Reply(raw, lines, Elm.error(lines), timedOut = false)
    }

    fun close() = port.close()

    companion object {
        const val DEFAULT_TIMEOUT_MS = 1_500L
    }
}
