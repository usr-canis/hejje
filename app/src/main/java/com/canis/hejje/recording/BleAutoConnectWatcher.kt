package com.canis.hejje.recording

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.canis.hejje.data.DriveLog
import com.canis.hejje.domain.Vehicle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps a lightweight, chip-level `connectGatt(autoConnect = true)` request open for
 * BLE-only vehicles in the Garage (such as TVS SmartXonnect scooters).
 *
 * Includes a 15-second disconnect debounce so brief 5-second BLE flaps (common on scooters)
 * never spam disconnect events or prematurely cut a ride short.
 */
@SuppressLint("MissingPermission") // guarded by CarBluetooth.hasPermission()
class BleAutoConnectWatcher(
    private val app: Context,
    private val controller: RecordingController,
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private val active = HashMap<String, BluetoothGatt>()
    private val pendingDisconnects = HashMap<String, Runnable>()

    fun watch(vehicles: Flow<List<Vehicle>>) {
        scope.launch {
            vehicles.distinctUntilChanged().collect { list ->
                sync(list)
            }
        }
    }

    fun sync(vehicles: List<Vehicle>) {
        if (!CarBluetooth.hasPermission(app) || !CarBluetooth.isOn(app)) {
            closeAll()
            return
        }
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val wanted = vehicles
            .filter { !it.archived && it.autoStart }
            .flatMap { it.devices }
            .map { it.address.uppercase() }
            .toSet()

        synchronized(lock) {
            val stale = active.keys.filter { it !in wanted }
            for (addr in stale) {
                cancelPendingDisconnect(addr)
                runCatching { active.remove(addr)?.close() }
            }

            for (addr in wanted) {
                if (addr in active) continue
                val device = runCatching {
                    adapter.bondedDevices.firstOrNull { it.address.equals(addr, ignoreCase = true) }
                        ?: adapter.getRemoteDevice(addr)
                }.getOrNull() ?: continue

                // Classic car stereos and headsets already reconnect on their own.
                if (device.type != BluetoothDevice.DEVICE_TYPE_LE) continue

                val gatt = runCatching {
                    device.connectGatt(
                        app,
                        /* autoConnect = */ true,
                        object : BluetoothGattCallback() {
                            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                                val devAddr = (gatt.device?.address ?: addr).uppercase()
                                when (newState) {
                                    BluetoothProfile.STATE_CONNECTED -> {
                                        val wasFlap = synchronized(lock) { cancelPendingDisconnect(devAddr) }
                                        if (!wasFlap) {
                                            Log.i(TAG, "BLE connected: $devAddr (status=$status)")
                                            controller.carConnected(DriveLog.SOURCE_BLUETOOTH, devAddr)
                                        } else {
                                            Log.d(TAG, "BLE flap ignored (reconnected inside debounce): $devAddr")
                                        }
                                    }
                                    BluetoothProfile.STATE_DISCONNECTED -> {
                                        scheduleDisconnect(devAddr, status)
                                    }
                                }
                            }
                        },
                        BluetoothDevice.TRANSPORT_LE,
                    )
                }.getOrNull()

                if (gatt != null) {
                    active[addr] = gatt
                    Log.i(TAG, "Watching BLE vehicle: $addr")
                }
            }
        }
    }

    private fun scheduleDisconnect(address: String, status: Int) {
        synchronized(lock) {
            cancelPendingDisconnect(address)
            val task = Runnable {
                synchronized(lock) { pendingDisconnects.remove(address) }
                Log.i(TAG, "BLE disconnected (after ${DISCONNECT_DEBOUNCE_MS / 1000}s debounce): $address (status=$status)")
                controller.carDisconnected(source = DriveLog.SOURCE_BLUETOOTH, address = address)
            }
            pendingDisconnects[address] = task
            main.postDelayed(task, DISCONNECT_DEBOUNCE_MS)
        }
    }

    private fun cancelPendingDisconnect(address: String): Boolean {
        val task = pendingDisconnects.remove(address) ?: return false
        main.removeCallbacks(task)
        return true
    }

    private fun closeAll() {
        synchronized(lock) {
            pendingDisconnects.values.forEach { main.removeCallbacks(it) }
            pendingDisconnects.clear()
            active.values.forEach { runCatching { it.close() } }
            active.clear()
        }
    }

    companion object {
        private const val TAG = "BleAutoConnectWatcher"
        private const val DISCONNECT_DEBOUNCE_MS = 15_000L
    }
}
