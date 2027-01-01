/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.service.downloads

import android.net.Uri
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each received file was saved, by its payload id. The protocol part only knows names, and a
 * name can change on the way ("photo (1).jpg"), so the app asks here to show or open a file.
 */
public object SavedFiles {
    private val uris: ConcurrentHashMap<Long, Uri> = ConcurrentHashMap()

    internal fun put(
        payloadId: Long,
        uri: Uri,
    ) {
        uris[payloadId] = uri
    }

    /** The address of the file, or null when it isn't saved, or not in a place other apps can read. */
    public fun of(payloadId: Long): Uri? = uris[payloadId]
}
