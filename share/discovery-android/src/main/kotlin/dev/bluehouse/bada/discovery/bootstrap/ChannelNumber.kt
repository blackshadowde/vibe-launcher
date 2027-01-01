/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.discovery.bootstrap

/**
 * The number of the L2CAP channel as it is read over GATT: two letters as a mark, then the number, which
 * is 0 without a channel. The mark also tells the service of Closeby from the one of Quick Share.
 */
internal object ChannelNumber {
    private const val C = 0x43
    private const val B = 0x42
    private const val SIZE = 4
    private const val BYTE = 0xFF

    fun write(number: Int?): ByteArray =
        (number?.takeIf { it in 1..0xFFFF } ?: 0).let {
            byteArrayOf(C.toByte(), B.toByte(), (it shr Byte.SIZE_BITS).toByte(), it.toByte())
        }

    /** Null when this isn't a Closeby. */
    fun read(value: ByteArray): Int? {
        if (value.size != SIZE || value[0].toInt() != C || value[1].toInt() != B) return null
        return ((value[2].toInt() and BYTE) shl Byte.SIZE_BITS) or (value[3].toInt() and BYTE)
    }
}
