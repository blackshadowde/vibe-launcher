// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import java.io.File

/** The storage of the phone, an SD card or a USB drive. */
data class Drive(
    val name: String,
    val path: String,
    val free: Long,
    val total: Long,
    val own: Boolean,
)

/** How much of the storage photos and the like take. */
data class Shares(
    val photos: Long = 0,
    val videos: Long = 0,
    val music: Long = 0,
    val rest: Long = 0,
)

/** What the lists of the system know, so that nothing has to be searched for them. */
class Places(
    private val context: Context,
) {
    fun drives(): List<Drive> =
        context
            .getSystemService(StorageManager::class.java)
            .storageVolumes
            .mapNotNull { volume ->
                val dir = volume.directory ?: return@mapNotNull null
                if (volume.state != Environment.MEDIA_MOUNTED && volume.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
                val room = runCatching { StatFs(dir.path) }.getOrNull() ?: return@mapNotNull null
                val name = if (volume.isPrimary) "Phone" else volume.getDescription(context)
                Drive(name, dir.path, room.availableBytes, room.totalBytes, volume.isPrimary)
            }.sortedByDescending { it.own }

    private val files = MediaStore.Files.getContentUri("external")

    fun recent(most: Int = 40): List<Item> = ask("${MediaStore.MediaColumns.SIZE} > 0 AND ${MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL", most)

    fun all(kind: Kind): List<Item> =
        when (kind) {
            Kind.Photo -> ask("$TYPE = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}")
            Kind.Video -> ask("$TYPE = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}")
            Kind.Music -> ask("$TYPE = ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}")
            else -> ask("$TYPE NOT IN (1, 2, 3) AND ${MediaStore.MediaColumns.SIZE} > 0").filter { it.kind == kind || (kind == Kind.Paper && it.kind == Kind.Table) }
        }

    fun shares(used: Long): Shares {
        fun sum(type: Int): Long {
            var all = 0L
            context.contentResolver.query(files, arrayOf(MediaStore.MediaColumns.SIZE), "$TYPE = $type", null, null)?.use { while (it.moveToNext()) all += it.getLong(0) }
            return all
        }
        val photos = sum(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE)
        val videos = sum(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
        val music = sum(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO)
        return Shares(photos, videos, music, (used - photos - videos - music).coerceAtLeast(0))
    }

    private fun ask(
        what: String,
        most: Int = 20_000,
    ): List<Item> {
        val out = ArrayList<Item>()
        val columns = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)
        context.contentResolver.query(files, columns, what, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use {
            while (it.moveToNext() && out.size < most) {
                val path = it.getString(0) ?: continue
                // Hidden folders, and the trash of Foldo.
                if ("/." in path || "/Android/" in path) continue
                val file = File(path)
                if (!file.isFile) continue
                out += Item(path, file.name, false, it.getLong(1), it.getLong(2))
            }
        }
        return out
    }

    private companion object {
        const val TYPE = MediaStore.Files.FileColumns.MEDIA_TYPE
    }
}
