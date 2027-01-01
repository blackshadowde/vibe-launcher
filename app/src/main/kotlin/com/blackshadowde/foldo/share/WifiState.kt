/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket

/** What the Wi-Fi of this device is up to. Files need it, even where there is no network to join. */
object WifiState {
    /** Off, and not lending its own network to others either. */
    fun isOff(context: Context): Boolean = wifi(context)?.isWifiEnabled == false && !hasHotspot()

    /** Up to Android 12 direct connections and networks of one's own only work while the location is on. */
    fun needsLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
            context.getSystemService(LocationManager::class.java)?.isLocationEnabled == false

    /**
     * A socket in the network that [to] is part of. With mobile data on, and a Wi-Fi without internet,
     * the system would otherwise look for the other device in the mobile network.
     */
    @Suppress("DEPRECATION")
    fun socketTo(
        context: Context,
        to: InetAddress,
    ): Socket {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return Socket()
        val network =
            manager.allNetworks.firstOrNull { network ->
                val able = manager.getNetworkCapabilities(network) ?: return@firstOrNull false
                val near = able.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || able.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                near &&
                    !able.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    manager.getLinkProperties(network)?.routes.orEmpty().any { !it.isDefaultRoute && it.matches(to) }
            } ?: return Socket()
        return runCatching { network.socketFactory.createSocket() }
            .onFailure { DiagnosticLog.w("FoldoWifi", "no socket in $network: ${it.message}") }
            .getOrElse { Socket() }
    }

    /** For the problem report. */
    @Suppress("DEPRECATION")
    fun describe(context: Context): String {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val joined = manager?.allNetworks.orEmpty().any { manager?.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        val vpn = manager?.allNetworks.orEmpty().any { manager?.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        return "on=${wifi(context)?.isWifiEnabled} joined=$joined hotspot=${hasHotspot()} vpn=$vpn direct=${wifi(context)?.isP2pSupported} " +
            "location missing=${needsLocation(context)}"
    }

    private fun wifi(context: Context): WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java)

    private fun hasHotspot(): Boolean =
        runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().any { face ->
                HOTSPOT.containsMatchIn(face.name) && face.isUp && face.inetAddresses.asSequence().any { it is Inet4Address }
            }
        }.getOrDefault(false)

    /** Joined networks are wlan0 as well, but this is only asked while the Wi-Fi is off. */
    private val HOTSPOT = Regex("^(ap|swlan|softap|wlan)")
}
