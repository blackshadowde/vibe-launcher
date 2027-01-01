/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.protocol.connection

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * How a sender shows that it is a device that was trusted before. When somebody says "always accept",
 * both sides make the same key out of the secret of that connection, and nothing of it goes over the
 * air. Later the sender shows a proof made with the key and with the secret of the new connection. So
 * a proof is worth nothing in any other connection, and a name alone proves nothing at all.
 */
internal class Trust(
    /** The `nextSecret` of this connection, which only its two ends know. */
    private val secret: ByteArray,
) {
    private val binding = mac(secret, "closeby trust binding".toByteArray())

    /** The key for later, the same on both ends. */
    val newKey: ByteArray get() = mac(secret, "closeby trust key".toByteArray())

    fun proof(key: ByteArray): ByteArray = mac(key, "closeby trust sender".toByteArray() + binding).copyOf(PROOF_SIZE)

    /** The key that one of the [proofs] was made with. */
    fun find(
        proofs: List<ByteArray>,
        keys: List<ByteArray>,
    ): ByteArray? =
        keys.firstOrNull { key ->
            val right = proof(key)
            proofs.take(MOST).any { MessageDigest.isEqual(it, right) }
        }

    companion object {
        const val PROOF_SIZE = 16

        /** Nobody has more devices than this that they send to all the time. */
        const val MOST = 32

        private fun mac(
            key: ByteArray,
            text: ByteArray,
        ): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(text)
    }
}

/** Where connections find the keys of trusted devices. Set once by the app. */
public object Trusted {
    /** Keys of devices whose files are accepted without a question. */
    @Volatile
    public var senders: () -> List<ByteArray> = { emptyList() }
}
