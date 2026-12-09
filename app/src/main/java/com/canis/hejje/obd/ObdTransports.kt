package com.canis.hejje.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

/** How an adapter talks: Bluetooth Classic serial (SPP) or Bluetooth Low Energy. */
enum class ObdTransport(val key: String) {
    CLASSIC("classic"), BLE("ble");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/** Opens a link to an adapter, trying the saved transport first and the other one after. */
object ObdConnector {
    fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    @SuppressLint("MissingPermission") // callers hold BLUETOOTH_CONNECT
    suspend fun open(context: Context, address: String, preferred: ObdTransport?): Pair<ObdPort, ObdTransport> {
        val adapter = adapter(context)?.takeIf { it.isEnabled } ?: throw IOException("Bluetooth is off")
        val device = adapter.getRemoteDevice(address)
        val order = when (preferred) {
            ObdTransport.BLE -> listOf(ObdTransport.BLE, ObdTransport.CLASSIC)
            ObdTransport.CLASSIC -> listOf(ObdTransport.CLASSIC, ObdTransport.BLE)
            // Unknown: what the device says it is decides the first try.
            null -> if (device.type == BluetoothDevice.DEVICE_TYPE_LE) listOf(ObdTransport.BLE, ObdTransport.CLASSIC) else listOf(ObdTransport.CLASSIC, ObdTransport.BLE)
        }
        var last: Exception? = null
        for (t in order) {
            if (t == ObdTransport.CLASSIC && device.type == BluetoothDevice.DEVICE_TYPE_LE) continue
            try {
                val port = when (t) {
                    ObdTransport.CLASSIC -> ClassicPort.open(adapter, device)
                    ObdTransport.BLE -> BlePort(context, device).also { it.connect() }
                }
                return port to t
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                last = e
            }
        }
        throw IOException("Could not connect", last)
    }
}

/** Bluetooth Classic serial port (SPP): how most ELM327 adapters talk. */
@SuppressLint("MissingPermission")
class ClassicPort private constructor(private val socket: BluetoothSocket) : ObdPort() {
    init {
        thread(name = "hejje-obd-rx", isDaemon = true) {
            val buf = ByteArray(512)
            try {
                val input = socket.inputStream
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) received(buf.copyOf(n))
                }
            } catch (_: IOException) {
            }
            incoming.close()
        }
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        socket.outputStream.write(bytes)
        socket.outputStream.flush()
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        /**
         * connect() blocks and ignores coroutine cancellation; closing the socket is what aborts it.
         * So a timeout or a stopped drive closes the socket instead of waiting for Android's own timeout.
         */
        private suspend fun connectCancellable(s: BluetoothSocket) = suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { s.close() } }
            thread(name = "hejje-obd-connect", isDaemon = true) {
                val result = runCatching { s.connect() }
                if (cont.isActive) cont.resumeWith(result)
            }
        }

        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        suspend fun open(adapter: BluetoothAdapter, device: BluetoothDevice): ClassicPort = withContext(Dispatchers.IO) {
            runCatching { adapter.cancelDiscovery() }
            var last: IOException? = null
            // Secure first; many cheap adapters only accept an insecure (no-MITM) link.
            for (make in listOf({ device.createRfcommSocketToServiceRecord(SPP) }, { device.createInsecureRfcommSocketToServiceRecord(SPP) })) {
                val s = runCatching(make).getOrNull() ?: continue
                try {
                    connectCancellable(s)
                    return@withContext ClassicPort(s)
                } catch (e: IOException) {
                    last = e
                    runCatching { s.close() }
                }
            }
            throw last ?: IOException("No serial port")
        }
    }
}

/**
 * Bluetooth Low Energy adapter: a serial line over GATT, one characteristic that notifies replies
 * and one that takes writes. The known layouts (FFF0, FFE0, 18F0, Vlink) are tried first, then any
 * service with a notify and a write characteristic.
 */
@SuppressLint("MissingPermission")
class BlePort(private val context: Context, private val device: BluetoothDevice) : ObdPort() {
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var ready = CompletableDeferred<Unit>()
    private var written: CompletableDeferred<Boolean>? = null
    private val writeLock = Mutex()
    @Volatile private var closed = false

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                ready.completeExceptionally(IOException("BLE disconnected ($status)"))
                written?.complete(false)
                incoming.close()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val pair = pick(g) ?: run {
                ready.completeExceptionally(IOException("No serial service"))
                return
            }
            writeChar = pair.second
            val notify = pair.first
            g.setCharacteristicNotification(notify, true)
            val cccd = notify.getDescriptor(CCCD) ?: run { ready.complete(Unit); return }
            val value = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(cccd, value)
            else @Suppress("DEPRECATION") run { cccd.value = value; g.writeDescriptor(cccd) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            ready.complete(Unit)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            written?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            received(value)
        }

        @Deprecated("Before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") c.value?.let { received(it.copyOf()) }
        }
    }

    suspend fun connect() {
        ready = CompletableDeferred()
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        try {
            withTimeout(CONNECT_MS) { ready.await() }
        } catch (e: Exception) {
            close()
            throw if (e is IOException) e else IOException("BLE connect timed out", e)
        }
    }

    override suspend fun write(bytes: ByteArray) = writeLock.withLock {
        val g = gatt ?: throw IOException("closed")
        val c = writeChar ?: throw IOException("closed")
        val noResponse = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        for (chunk in bytes.toList().chunked(CHUNK)) {
            val data = chunk.toByteArray()
            val done = CompletableDeferred<Boolean>().also { written = it }
            val started = if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, data, type) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else @Suppress("DEPRECATION") run {
                c.writeType = type
                c.value = data
                g.writeCharacteristic(c)
            }
            if (!started) throw IOException("BLE write refused")
            if (withTimeoutOrNull(WRITE_MS) { done.await() } == false) throw IOException("BLE write failed")
            if (noResponse) delay(5)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        incoming.close()
    }

    private fun pick(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        fun notifies(c: BluetoothGattCharacteristic) =
            c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        fun writes(c: BluetoothGattCharacteristic) =
            c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        for ((svc, n, w) in KNOWN) {
            val s = g.getService(svc) ?: continue
            val nc = s.getCharacteristic(n) ?: continue
            val wc = s.getCharacteristic(w) ?: continue
            if (notifies(nc) && writes(wc)) return nc to wc
        }
        for (s in g.services) {
            if (s.uuid in STANDARD) continue
            val nc = s.characteristics.firstOrNull(::notifies) ?: continue
            val wc = s.characteristics.firstOrNull(::writes) ?: continue
            return nc to wc
        }
        return null
    }

    companion object {
        private fun short(id: String): UUID = UUID.fromString("0000$id-0000-1000-8000-00805F9B34FB")
        private val CCCD = short("2902")
        private val VLINK_SVC = UUID.fromString("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2")
        private val VLINK_CHR = UUID.fromString("BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F")
        private val KNOWN = listOf(
            Triple(short("FFF0"), short("FFF1"), short("FFF2")),
            Triple(short("FFE0"), short("FFE1"), short("FFE1")),
            Triple(short("18F0"), short("2AF0"), short("2AF1")),
            Triple(VLINK_SVC, VLINK_CHR, VLINK_CHR),
        )
        private val STANDARD = setOf(short("1800"), short("1801"), short("180A"), short("180F"))
        private const val CHUNK = 20
        private const val CONNECT_MS = 15_000L
        private const val WRITE_MS = 2_000L
    }
}
