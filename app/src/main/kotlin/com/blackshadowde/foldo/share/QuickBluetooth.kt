/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import java.io.Closeable

/**
 * Bluetooth saves power and lets two devices talk only a few times each second. While files go over
 * it, that is far too slow. The wish for more belongs to the whole link between two devices, so it
 * also counts for the connection that carries the files.
 */
@SuppressLint("MissingPermission")
class QuickBluetooth(
    context: Context,
    address: String,
) : Closeable {
    private val gatt: BluetoothGatt? =
        runCatching {
            val device = context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)
            device?.connectGatt(context, false, Wish, BluetoothDevice.TRANSPORT_LE)
        }.onFailure { DiagnosticLog.w(TAG, "no link: ${it.message}") }.getOrNull()

    override fun close() {
        runCatching { gatt?.close() }
    }

    private object Wish : BluetoothGattCallback() {
        override fun onConnectionStateChange(
            gatt: BluetoothGatt,
            status: Int,
            newState: Int,
        ) {
            if (newState != BluetoothProfile.STATE_CONNECTED) return
            runCatching {
                val quick = gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                gatt.setPreferredPhy(BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_OPTION_NO_PREFERRED)
                DiagnosticLog.w(TAG, "asked for a quick link: $quick")
            }
        }

        override fun onPhyUpdate(
            gatt: BluetoothGatt,
            txPhy: Int,
            rxPhy: Int,
            status: Int,
        ) {
            DiagnosticLog.w(TAG, "phy tx=$txPhy rx=$rxPhy status=$status")
        }
    }

    private companion object {
        const val TAG = "FoldoBluetooth"
    }
}
