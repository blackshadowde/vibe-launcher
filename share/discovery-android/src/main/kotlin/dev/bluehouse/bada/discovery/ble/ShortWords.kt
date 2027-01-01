/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.discovery.ble

import android.os.ParcelUuid

/**
 * What Closebys call to each other over Bluetooth in a few bytes, for example that one was knocked.
 * The scan for devices hears it along the way, because each scan of its own would count against the
 * few that Android allows.
 */
public object ShortWords {
    public val SERVICE: ParcelUuid by lazy { ParcelUuid.fromString("6b6e6f63-6b00-4c62-8a53-c105eb7c0de5") }

    /**
     * The number of the L2CAP channel, next to the short signal. It must not be inside of it: Quick
     * Share then asks for the name over that channel instead of over GATT.
     */
    internal val CHANNEL: ParcelUuid by lazy { ParcelUuid.fromString("6b6e6f63-6b01-4c62-8a53-c105eb7c0de5") }

    /** Called on the thread of the scan. */
    @Volatile
    public var ear: ((word: ByteArray, rssi: Int) -> Unit)? = null
}
