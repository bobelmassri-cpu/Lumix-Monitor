package com.patloch.lumixmonitor.network

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

/**
 * Handles Bluetooth Low Energy (BLE) background scanning and auto-wake for Panasonic Lumix cameras.
 * When the camera is in Bluetooth standby, writes the wake-up characteristic to start the camera's
 * Wi-Fi hotspot automatically without touching camera menus.
 */
class LumixBleHelper(private val context: Context) {

    companion object {
        // Panasonic Lumix BLE Service UUID
        val LUMIX_SERVICE_UUID: UUID = UUID.fromString("0000ffff-0000-1000-8000-00805f9b34fb")
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    private var activeGatt: BluetoothGatt? = null
    var onCameraWakeTriggered: (() -> Unit)? = null

    fun startAutoWakeScan() {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) return

        val scanner = adapter.bluetoothLeScanner ?: return

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(LUMIX_SERVICE_UUID))
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(listOf(filter), settings, scanCallback)
            Log.d("LUMIX", "BLE auto-wake scan started")
        } catch (e: SecurityException) {
            Log.w("LUMIX", "BLE permission missing: ${e.message}")
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            val device = result?.device ?: return
            Log.d("LUMIX", "Discovered Lumix BLE device: ${device.name ?: device.address}")
            stopScan()

            try {
                activeGatt = device.connectGatt(context, false, gattCallback)
            } catch (e: SecurityException) {
                Log.w("LUMIX", "Connect GATT error: ${e.message}")
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.d("LUMIX", "BLE connected to camera, discovering services...")
                try {
                    gatt.discoverServices()
                } catch (_: SecurityException) {}
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                try { gatt.close() } catch (_: SecurityException) {}
                activeGatt = null
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(LUMIX_SERVICE_UUID)
            if (service != null) {
                val chars = service.characteristics
                if (chars.isNotEmpty()) {
                    val char = chars[0]
                    char.value = byteArrayOf(0x01, 0x00) // Wake packet
                    try {
                        gatt.writeCharacteristic(char)
                        Log.d("LUMIX", "Camera Wi-Fi wake command sent over BLE!")
                        onCameraWakeTriggered?.invoke()
                    } catch (_: SecurityException) {}
                }
            }
        }
    }

    fun stopScan() {
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {}
    }

    fun release() {
        stopScan()
        try {
            activeGatt?.close()
            activeGatt = null
        } catch (_: Exception) {}
    }
}
