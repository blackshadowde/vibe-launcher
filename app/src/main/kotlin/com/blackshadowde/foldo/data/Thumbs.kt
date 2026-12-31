// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Small pictures of files, kept in memory while there is room. */
class Thumbs(
    private val context: Context,
) {
    private val kept =
        object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ) = value.width * value.height * 4
        }
    private val empty = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val gate = Semaphore(4)

    private fun key(
        item: Item,
        side: Int,
    ) = "${item.path}|${item.modified}|$side"

    fun ready(
        item: Item,
        side: Int = SMALL,
    ): ImageBitmap? = kept[key(item, side)]

    /** For tests, where the system makes no small pictures. */
    internal fun keep(
        item: Item,
        side: Int,
        image: ImageBitmap,
    ) {
        kept.put(key(item, side), image)
    }

    suspend fun of(
        item: Item,
        side: Int = SMALL,
    ): ImageBitmap? {
        val key = key(item, side)
        kept[key]?.let { return it }
        if (key in empty || item.inside) return null
        return gate.withPermit {
            kept[key] ?: withContext(Dispatchers.IO) {
                val made = runCatching { make(item, side) }.getOrNull()?.asImageBitmap()
                if (made == null) empty += key else kept.put(key, made)
                made
            }
        }
    }

    private fun make(
        item: Item,
        side: Int,
    ): Bitmap? {
        val size = Size(side, side)
        return when (item.kind) {
            Kind.Photo -> ThumbnailUtils.createImageThumbnail(item.file, size, null)
            Kind.Video -> ThumbnailUtils.createVideoThumbnail(item.file, size, null)
            Kind.Music -> ThumbnailUtils.createAudioThumbnail(item.file, size, null)
            Kind.App -> appIcon(item.path, side)
            Kind.Paper -> if (item.extension == "pdf") firstPage(item.file, side) else null
            else -> null
        }
    }

    private fun appIcon(
        path: String,
        side: Int,
    ): Bitmap? {
        val info = context.packageManager.getPackageArchiveInfo(path, 0)?.applicationInfo ?: return null
        info.sourceDir = path
        info.publicSourceDir = path
        val icon = info.loadIcon(context.packageManager)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, side, side)
        icon.draw(Canvas(out))
        return out
    }

    private fun firstPage(
        file: File,
        side: Int,
    ): Bitmap =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { open ->
            PdfRenderer(open).use { pdf ->
                pdf.openPage(0).use { page ->
                    val by = side.toFloat() / max(page.width, page.height)
                    val out = Bitmap.createBitmap((page.width * by).toInt().coerceAtLeast(1), (page.height * by).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    out.eraseColor(Color.WHITE)
                    page.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out
                }
            }
        }

    /** A photo for the whole screen. */
    suspend fun large(
        file: File,
        most: Int = 2600,
    ): ImageBitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder
                    .decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                        val by = most.toFloat() / max(info.size.width, info.size.height)
                        if (by < 1) decoder.setTargetSize((info.size.width * by).toInt().coerceAtLeast(1), (info.size.height * by).toInt().coerceAtLeast(1))
                    }.asImageBitmap()
            }.getOrNull()
        }

    companion object {
        const val SMALL = 320
        const val WIDE = 1100
    }
}
