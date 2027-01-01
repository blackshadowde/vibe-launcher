/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.protocol.payload

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ReadableByteChannel
import java.nio.channels.SeekableByteChannel
import java.security.MessageDigest

/** The beginning of a file that is still there from a transfer that broke off. */
public class KeptPart(
    public val size: Long,
    /** SHA-256 of the last [TAIL] bytes of it, or of all when there are fewer. */
    public val tailHash: ByteArray,
) {
    public companion object {
        public const val TAIL: Int = 64 * 1024

        /** Below this it isn't worth it. */
        public const val LEAST: Long = 256L * 1024

        /**
         * Moves [source] behind [part]. False when it isn't the same file any more, and then
         * [source] stands anywhere and has to be opened again.
         */
        public fun skip(
            source: ReadableByteChannel,
            part: KeptPart,
        ): Boolean {
            val tail = minOf(part.size, TAIL.toLong()).toInt()
            var ahead = part.size - tail
            if (source is SeekableByteChannel) {
                source.position(source.position() + ahead)
            } else {
                val waste = ByteBuffer.allocate(TAIL * 4)
                while (ahead > 0) {
                    waste.clear().limit(minOf(ahead, waste.capacity().toLong()).toInt())
                    val n = source.read(waste)
                    if (n < 0) return false
                    ahead -= n
                }
            }
            return MessageDigest.isEqual(hashOf(source, tail) ?: return false, part.tailHash)
        }

        /** The hash of the next [size] bytes, or null when there aren't as many. */
        public fun hashOf(
            source: ReadableByteChannel,
            size: Int,
        ): ByteArray? {
            val bytes = ByteBuffer.allocate(size)
            while (bytes.hasRemaining()) if (source.read(bytes) < 0) return null
            return MessageDigest.getInstance("SHA-256").digest(bytes.array())
        }

        /** What there is of a file of which the first [size] bytes were written. */
        public fun of(
            channel: SeekableByteChannel,
            size: Long,
        ): KeptPart? {
            val tail = minOf(size, TAIL.toLong()).toInt()
            return try {
                channel.position(size - tail)
                hashOf(channel, tail)?.let { KeptPart(size, it) }
            } catch (_: IOException) {
                null
            }
        }
    }
}
