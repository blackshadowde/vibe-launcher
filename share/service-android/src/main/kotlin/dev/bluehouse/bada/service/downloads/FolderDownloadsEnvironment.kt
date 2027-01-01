/*
 * Copyright 2027 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.service.downloads

import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/** Foldo: where received files go. Asked anew for each file, and null as long as the app may not write there. */
public object SaveFolder {
    @Volatile
    public var where: (() -> File?)? = null
}

/**
 * Writes straight into a folder, which a file manager is allowed to do. A file that isn't complete is
 * hidden under a name of its own, and nothing that is there already is ever replaced.
 */
internal class FolderDownloadsEnvironment(
    private val otherwise: DownloadsEnvironment,
) : DownloadsEnvironment {
    private class Place(
        val folder: File,
        override val displayName: String,
    ) : DownloadsEnvironment.Destination {
        val part: File = File(folder, ".foldo-${UUID.randomUUID()}.part")
        override val internalKey: Any get() = part

        @Volatile
        override var savedUri: Uri? = null
    }

    override fun insertPending(
        displayName: String,
        mimeType: String?,
        relativeSubPath: List<String>,
    ): DownloadsEnvironment.Destination {
        val root = SaveFolder.where?.invoke() ?: return otherwise.insertPending(displayName, mimeType, relativeSubPath)
        val folder = relativeSubPath.fold(root) { at, name -> File(at, name) }
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("The folder ${folder.path} can't be made")
        val place = Place(folder, displayName)
        if (!place.part.createNewFile()) throw IOException("Nothing can be written into ${folder.path}")
        return place
    }

    override fun openOutputStream(destination: DownloadsEnvironment.Destination): OutputStream =
        if (destination is Place) FileOutputStream(destination.part) else otherwise.openOutputStream(destination)

    override fun commit(
        destination: DownloadsEnvironment.Destination,
        lastModifiedTimestampMillis: Long,
    ) {
        if (destination !is Place) return otherwise.commit(destination, lastModifiedTimestampMillis)
        // One after the other, so that two files with the same name don't choose the same place.
        synchronized(LOCK) {
            val file = free(destination.folder, destination.displayName)
            if (!destination.part.renameTo(file)) throw IOException("${file.name} can't be saved in ${destination.folder.path}")
            if (lastModifiedTimestampMillis > 0L) file.setLastModified(lastModifiedTimestampMillis)
            destination.savedUri = Uri.fromFile(file)
        }
    }

    override fun discard(destination: DownloadsEnvironment.Destination) {
        if (destination is Place) destination.part.delete() else otherwise.discard(destination)
    }

    private fun free(
        folder: File,
        name: String,
    ): File {
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return generateSequence(1) { it + 1 }
            .map { n -> File(folder, if (n == 1) name else "${name.substring(0, dot)} ($n)${name.substring(dot)}") }
            .first { !it.exists() }
    }

    private companion object {
        val LOCK = Any()
    }
}
