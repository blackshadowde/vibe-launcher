// Copyright 2026 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.share

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/** What is missing for devices to be found. */
enum class Obstacle(
    val text: String,
    val action: String,
) {
    Permission("Foldo may not look for devices nearby yet.", "Allow"),
    Bluetooth("Bluetooth is off, so devices nearby can't be found.", "Turn on"),
    Wifi("Wi-Fi is off. Files need it, even without a network to join.", "Turn on"),
    Location("Direct connections only work here while the location is on. Foldo doesn't use where you are.", "Turn on"),
}

/** What the system asks the person for, which differs from version to version. */
object Rights {
    /** Finding devices and connecting to them directly. */
    val nearby: Array<String> =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
            // Android 12: Bluetooth has permissions of its own, but Wi-Fi Direct still needs the location.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

    fun hasNearby(context: Context): Boolean =
        nearby.all { it == Manifest.permission.ACCESS_COARSE_LOCATION || ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun obstacle(context: Context): Obstacle? =
        when {
            !hasNearby(context) -> Obstacle.Permission
            context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == false -> Obstacle.Bluetooth
            WifiState.isOff(context) -> Obstacle.Wifi
            WifiState.needsLocation(context) -> Obstacle.Location
            else -> null
        }

    /** Opens the place where [what] can be switched on. Permissions are asked for by the page. */
    fun solve(
        context: Context,
        what: Obstacle,
    ) {
        val places =
            when (what) {
                Obstacle.Permission -> emptyList()
                Obstacle.Bluetooth -> listOf(BluetoothAdapter.ACTION_REQUEST_ENABLE, Settings.ACTION_BLUETOOTH_SETTINGS)
                // Not every maker has the small panel.
                Obstacle.Wifi -> listOf("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS)
                Obstacle.Location -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            }
        places.firstOrNull { runCatching { context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
    }
}

/** Other ways that are built into some phones, and that only take files from a screen of their own. */
object OtherWays {
    const val HUAWEI = "com.huawei.android.instantshare"
    private const val SERVICES = "com.google.android.gms"

    /** The part of Quick Share that talks to iPhones. */
    private const val EXTENSION = "com.google.android.mosey"
    private const val CLOSEBY = "com.blackshadowde.closeby"

    fun hasHuaweiShare(context: Context): Boolean = Intent(Intent.ACTION_SEND).setType("image/*").setPackage(HUAWEI).resolveActivity(context.packageManager) != null

    /** Both answer to the same devices, so only one of them should do it while nobody looks. */
    fun hasCloseby(context: Context): Boolean = runCatching { context.packageManager.getPackageInfo(CLOSEBY, 0) }.isSuccess

    /**
     * The screen of Quick Share that takes files, where it can hand them to AirDrop. The extension can be
     * installed on any phone, but it only works where it came with the system.
     */
    fun airDrop(context: Context): ComponentName? {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(EXTENSION, 0) }.getOrNull() ?: return null
        val system = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!system && pm.checkPermission("android.permission.MANAGE_WIFI_INTERFACES", EXTENSION) != PackageManager.PERMISSION_GRANTED) return null
        return pm
            .queryIntentActivities(Intent(Intent.ACTION_SEND).setType("image/*").setPackage(SERVICES), 0)
            .mapNotNull { it.activityInfo }
            .firstOrNull { "nearby.sharing" in it.name || "quickshare" in it.name.lowercase() }
            ?.let { ComponentName(it.packageName, it.name) }
    }
}
