/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.service.downloads

import dev.bluehouse.bada.protocol.payload.KeptPart
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.SeekableByteChannel
import java.util.Base64

/**
 * What is left of transfers that broke off. For each file there is either `<key>.part`, the first
 * bytes of it, or `<key>.done`, a note that it was saved while others of the same transfer are
 * missing. The files say everything themselves, so there is no list that could disagree with them.
 *
 * The time of a file is when the person last agreed to it. A part that is older is still used, but
 * then the person is asked again.
 */
internal class KeptParts(
    private val folder: File,
    private val now: () -> Long = System::currentTimeMillis,
    /** Whether a file that was saved is still there. */
    private val isThere: (String) -> Boolean = { true },
) {
    private fun part(key: String) = File(folder, "$key.part")

    private fun done(key: String) = File(folder, "$key.done")

    /** Keys come from the other device and become names of files. */
    fun isKey(key: String): Boolean = key.length in 32..64 && key.all { it in '0'..'9' || it in 'a'..'f' }

    fun held(
        key: String,
        totalSize: Long,
    ): KeptPart? {
        letGo(key)
        savedAs(key)?.let { saved -> return KeptPart(totalSize, saved.tailHash).takeIf { saved.size == totalSize && totalSize > 0 } }
        val file = part(key)
        val size = file.length()
        if (size < KeptPart.LEAST || size > totalSize) return null
        return runCatching { RandomAccessFile(file, "r").use { KeptPart.of(it.channel, size) } }.getOrNull()
    }

    /** The file to write to, kept up to [offset], or null when there is less than that. */
    fun open(
        key: String,
        offset: Long,
    ): SeekableByteChannel? {
        letGo(key)
        folder.mkdirs()
        val file = part(key)
        if (offset > 0 && file.length() < offset) return null
        val channel = RandomAccessFile(file, "rw").channel
        // Anything behind the place where it goes on is written again.
        channel.truncate(offset)
        writing[file.path] = channel
        return channel
    }

    fun fileOf(key: String): File = part(key)

    /** It was saved as [uri]. The part isn't needed any more. */
    fun saved(
        key: String,
        uri: String,
    ) {
        val file = part(key)
        val size = file.length()
        val tail = runCatching { RandomAccessFile(file, "r").use { KeptPart.of(it.channel, size) } }.getOrNull()
        if (tail != null) done(key).writeText("$size ${Base64.getEncoder().encodeToString(tail.tailHash)} $uri")
        letGo(key)
        file.delete()
    }

    class Saved(
        val size: Long,
        val tailHash: ByteArray,
        val uri: String,
    )

    fun savedAs(key: String): Saved? {
        val note = done(key)
        if (!note.exists()) return null
        val saved =
            runCatching {
                val (size, tail, uri) = note.readText().split(' ', limit = 3)
                Saved(size.toLong(), Base64.getDecoder().decode(tail), uri)
            }.getOrNull()
        if (saved != null && isThere(saved.uri)) return saved
        note.delete()
        return null
    }

    fun wasAccepted(keys: Collection<String>): Boolean =
        keys.isNotEmpty() &&
            keys.all { key ->
                val time = maxOf(part(key).lastModified(), done(key).lastModified())
                time > 0 && now() - time < STILL_FINE
            }

    /** Also creates empty parts, so that later it is known that these files belonged to it. */
    fun accept(keys: Collection<String>) {
        folder.mkdirs()
        keys.forEach { key ->
            val file = if (done(key).exists()) done(key) else part(key).also { runCatching { it.createNewFile() } }
            file.setLastModified(now())
        }
    }

    /** The connection broke. What was written to a part has changed its time, which is fine here. */
    fun touch(keys: Collection<String>) = accept(keys)

    /** Nobody wanted this to stop by accident, so next time the question comes again. */
    fun askAgain(keys: Collection<String>) {
        keys.forEach { key -> listOf(part(key), done(key)).forEach { if (it.exists()) it.setLastModified(now() - 2 * STILL_FINE) } }
    }

    fun drop(keys: Collection<String>) {
        keys.forEach { key ->
            letGo(key)
            part(key).delete()
            done(key).delete()
        }
    }

    /** Parts that nobody came back for. */
    fun tidy() {
        folder.listFiles()?.forEach { if ((it.name.endsWith(".part") || it.name.endsWith(".done")) && now() - it.lastModified() > OLD) it.delete() }
    }

    companion object {
        private const val STILL_FINE = 15 * 60_000L
        private const val OLD = 3 * 24 * 60 * 60_000L

        /** A connection that is dead without knowing it may still hold a part. The new one takes it over. */
        private val writing = java.util.concurrent.ConcurrentHashMap<String, SeekableByteChannel>()
    }

    private fun letGo(key: String) {
        writing.remove(part(key).path)?.let { runCatching { it.close() } }
    }
}

/** For a file that is there already: takes nothing and has nothing. */
internal class NothingToWrite(
    private val size: Long,
) : SeekableByteChannel {
    private var open = true

    override fun read(dst: java.nio.ByteBuffer): Int = -1

    override fun write(src: java.nio.ByteBuffer): Int = src.remaining().also { src.position(src.limit()) }

    override fun position(): Long = size

    override fun position(newPosition: Long): SeekableByteChannel = this

    override fun size(): Long = size

    override fun truncate(size: Long): SeekableByteChannel = this

    override fun isOpen(): Boolean = open

    override fun close() {
        open = false
    }
}
