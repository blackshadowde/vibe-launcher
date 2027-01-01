/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.service.receiver

import dev.bluehouse.bada.protocol.connection.InboundConnection
import dev.bluehouse.bada.protocol.connection.InboundResult
import dev.bluehouse.bada.service.receiver.consent.ConsentRegistry

/** Lets the app keep a history of what arrives. Called from background threads. */
public interface IncomingTransferListener {
    /** Another device wants to send. Can be called twice for the same connection. */
    public fun onAsked(
        connectionId: Long,
        entry: ConsentRegistry.Entry,
    )

    /** The connection has ended, in whatever way. */
    public fun onFinished(
        connection: InboundConnection,
        result: InboundResult,
    )
}
