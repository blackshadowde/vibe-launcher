/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.discovery.ble

import dev.bluehouse.bada.protocol.endpoint.BleAdvertisement
import dev.bluehouse.bada.protocol.endpoint.BleAdvertisementHeader
import dev.bluehouse.bada.protocol.endpoint.EndpointInfo
import dev.bluehouse.bada.protocol.endpoint.NearbyServiceId
import java.security.MessageDigest

/**
 * The short signal of a Closeby. It carries a hash of what the device says about itself, mixed with
 * something random. The random part made it look like a new device each time the signal was started
 * again, and then it had to be asked for its name again, which takes seconds. Here that part is made
 * from the id, which stays for as long as the app runs. So the hash stays too, whatever the address.
 */
internal object OwnSignal {
    fun header(
        endpointId: ByteArray,
        endpointInfo: EndpointInfo,
        psm: Int,
        supportsExtended: Boolean,
    ): ByteArray =
        BleAdvertisementHeader.encodeSingleSlot(
            serviceId = NearbyServiceId.VALUE,
            gattAdvertisement =
                BleAdvertisement.encodeGattAdvertisement(
                    endpointId = endpointId,
                    endpointInfo = endpointInfo,
                    psm = 0,
                    secondProfile = false,
                ),
            psm = psm,
            supportsExtendedAdvertisement = supportsExtended,
            dummyServiceId = filler(endpointId),
        )

    /** The hash that the short signal of this device has if it is a Closeby. */
    fun keyOf(
        endpointId: ByteArray,
        endpointInfo: EndpointInfo,
    ): String? =
        runCatching {
            BleAdvertisementHeader.parse(header(endpointId, endpointInfo, 0, true))?.let(::keyOf)
        }.getOrNull()

    fun keyOf(header: BleAdvertisementHeader): String = header.advertisementHash.joinToString("") { "%02x".format(it) }

    private fun filler(endpointId: ByteArray): ByteArray {
        val parts = (0 until PARTS).map { MessageDigest.getInstance("SHA-256").digest("closeby $it ".toByteArray() + endpointId) }
        return parts.reduce { all, part -> all + part }
    }

    private const val PARTS = 4
}
