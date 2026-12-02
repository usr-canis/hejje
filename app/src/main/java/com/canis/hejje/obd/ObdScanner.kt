package com.canis.hejje.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/** A Bluetooth device found nearby or paired, and what it probably is. */
data class FoundDevice(
    val name: String,
    val address: String,
    val ble: Boolean,
    val classic: Boolean,
    val bonded: Boolean,
    /** Car audio, headphones and the like: not an OBD adapter. */
    val audio: Boolean,
    /** Its name looks like an OBD adapter's. */
    val likely: Boolean,
    val rssi: Int? = null,
)

/** Lists paired devices and finds adapters nearby (Bluetooth Classic discovery and a BLE scan). */
@SuppressLint("MissingPermission") // every entry point checks the permissions first
object ObdScanner {
    private val ADAPTER_NAME = Regex("obd|elm|v-?link|vgate|icar|konnwei|veepeak|carista|kiwi|modaxe|scan|v2\\.?1|v1\\.?5|ios-", RegexOption.IGNORE_CASE)

    /** The permissions scanning needs on this Android version. */
    fun permissions(): Array<String> = if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun canScan(context: Context): Boolean =
        permissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun canConnect(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun describe(d: BluetoothDevice, ble: Boolean, rssi: Int? = null): FoundDevice {
        val name = runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: d.address
        val major = runCatching { d.bluetoothClass?.majorDeviceClass }.getOrNull()
        val type = runCatching { d.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        return FoundDevice(
            name = name,
            address = d.address,
            ble = ble || type == BluetoothDevice.DEVICE_TYPE_LE || type == BluetoothDevice.DEVICE_TYPE_DUAL,
            classic = !ble && type != BluetoothDevice.DEVICE_TYPE_LE,
            bonded = runCatching { d.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false),
            audio = major == BluetoothClass.Device.Major.AUDIO_VIDEO || major == BluetoothClass.Device.Major.PHONE,
            likely = ADAPTER_NAME.containsMatchIn(name),
            rssi = rssi,
        )
    }

    /** Sorted for the list: likely adapters first, then other devices, audio last. */
    fun order(list: Collection<FoundDevice>): List<FoundDevice> =
        list.sortedWith(compareBy<FoundDevice>({ !it.likely }, { it.audio }, { !it.bonded }, { it.name.lowercase() }))

    /** Paired devices now, then everything found during [durationMs] of scanning. */
    fun scan(context: Context, durationMs: Long = 12_000): Flow<List<FoundDevice>> = callbackFlow {
        val adapter = ObdConnector.adapter(context)
        if (adapter == null || !adapter.isEnabled || !canConnect(context)) {
            send(emptyList())
            close()
            return@callbackFlow
        }
        val found = LinkedHashMap<String, FoundDevice>()
        fun put(d: FoundDevice) {
            val old = found[d.address]
            found[d.address] = if (old == null) d else old.copy(ble = old.ble || d.ble, classic = old.classic || d.classic, rssi = d.rssi ?: old.rssi)
            trySend(order(found.values))
        }
        runCatching { adapter.bondedDevices }.getOrNull().orEmpty().forEach { put(describe(it, ble = false)) }
        trySend(order(found.values))
        if (!canScan(context)) {
            close()
            return@callbackFlow
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                d?.let { put(describe(it, ble = false, intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt().takeIf { r -> r != Short.MIN_VALUE.toInt() })) }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED)
        runCatching { adapter.startDiscovery() }
        val le = adapter.bluetoothLeScanner
        val leCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                put(describe(result.device, ble = true, result.rssi))
            }
        }
        runCatching { le?.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), leCallback) }
        launch {
            delay(durationMs)
            close()
        }
        awaitClose {
            runCatching { adapter.cancelDiscovery() }
            runCatching { le?.stopScan(leCallback) }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}
