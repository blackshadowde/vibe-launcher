/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.service.receiver

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Whether other devices could be in the same network: a Wi-Fi that was joined, a hotspot or a cable. */
internal object LocalNetwork {
    fun isThere(): Boolean =
        // When in doubt, try.
        runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().any { face ->
                face.isUp && face.inetAddresses.asSequence().any { counts(face.name, it) }
            }
        }.getOrDefault(true)

    /** Mobile networks and Wi-Fi Direct have private addresses as well. */
    fun counts(
        name: String,
        address: InetAddress,
    ): Boolean = NAMES.containsMatchIn(name) && address is Inet4Address && !address.isLoopbackAddress

    private val NAMES = Regex("^(wlan|ap|swlan|softap|eth|usb|rndis|ncm|bt-pan|br)")
}
