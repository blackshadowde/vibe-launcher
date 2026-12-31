// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import androidx.exifinterface.media.ExifInterface
import com.blackshadowde.foldo.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** One line that was drawn on a photo. Places are parts of its width and height, [wide] is a part of the width. */
class Line(
    val color: Int,
    val wide: Float,
    val points: List<Pair<Float, Float>>,
)

/** What becomes of a photo. The frame is the photo after its quarter turns; [crop] is a part of it. */
data class Retouch(
    val quarters: Int = 0,
    val mirrored: Boolean = false,
    /** Degrees. The photo grows as it turns, so that no corner is empty. */
    val angle: Float = 0f,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
    val light: Float = 0f,
    val contrast: Float = 0f,
    val colour: Float = 0f,
    val warmth: Float = 0f,
    val lines: List<Line> = emptyList(),
) {
    val nothing: Boolean get() = this == Retouch()

    fun frame(
        w: Int,
        h: Int,
    ): Pair<Int, Int> = if (quarters % 2 == 0) w to h else h to w

    fun matrix(): ColorMatrix {
        val out = ColorMatrix().apply { setSaturation(1f + if (colour > 0) colour * 1.2f else colour) }
        val steep = 1f + contrast * if (contrast > 0) 0.9f else 0.6f
        val bright = Math.pow(2.0, light * 0.9).toFloat()
        val base = 0.46f * 255 * (1 - steep)
        out.postConcat(ColorMatrix(floatArrayOf(steep * bright * (1 + warmth * 0.14f), 0f, 0f, 0f, base, 0f, steep * bright, 0f, 0f, base, 0f, 0f, steep * bright * (1 - warmth * 0.16f), 0f, base, 0f, 0f, 0f, 1f, 0f)))
        return out
    }

    /** Draws all of it on a [w] by [h] canvas, without the crop. */
    fun draw(
        canvas: Canvas,
        photo: Bitmap,
        w: Float,
        h: Float,
    ) {
        val rad = Math.toRadians(abs(angle).toDouble())
        val grow = (cos(rad) + sin(rad) * max(w / h, h / w)).toFloat()
        val by = w / if (quarters % 2 == 0) photo.width else photo.height
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.translate(w / 2, h / 2)
        canvas.rotate(angle)
        canvas.scale(grow * by * if (mirrored) -1 else 1, grow * by)
        canvas.rotate(90f * quarters)
        canvas.drawBitmap(photo, -photo.width / 2f, -photo.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix()) })
        canvas.restore()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        for (line in lines) {
            pen.color = line.color
            pen.strokeWidth = line.wide * w
            val path = Path()
            line.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * w, y * h) else path.lineTo(x * w, y * h) }
            if (line.points.size == 1) path.lineTo(line.points[0].first * w + 0.1f, line.points[0].second * h)
            canvas.drawPath(path, pen)
        }
    }
}

/** Reading, changing and writing photos. */
object Pictures {
    /** More pixels than this don't fit into the memory of an app while they are changed. */
    private const val MOST = 40_000_000.0

    fun read(
        file: File,
        side: Int = 0,
    ): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val by = minOf(1.0, if (side > 0) side.toDouble() / max(w, h) else 1.0, Math.sqrt(MOST / (w.toDouble() * h)))
            if (by < 1) decoder.setTargetSize((w * by).toInt().coerceAtLeast(1), (h * by).toInt().coerceAtLeast(1))
        }

    fun write(
        picture: Bitmap,
        to: File,
        quality: Float = 0.95f,
    ) {
        val format =
            when (to.extension.lowercase()) {
                "png" -> Bitmap.CompressFormat.PNG
                "webp" -> if (quality >= 0.995f) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
                else -> Bitmap.CompressFormat.JPEG
            }
        val half = File(to.path + ".part")
        try {
            val whole = half.outputStream().use { picture.compress(format, (quality * 100).toInt().coerceIn(1, 100), it) }
            if (!whole || !half.renameTo(to)) throw IOException("The photo couldn't be written")
        } finally {
            half.delete()
        }
    }

    /** What the camera wrote about the photo, but not how it lies: that is done already. */
    private fun keepFacts(
        from: File,
        to: File,
    ) {
        runCatching {
            val old = ExifInterface(from)
            val new = ExifInterface(to)
            for (tag in FACTS) old.getAttribute(tag)?.let { new.setAttribute(tag, it) }
            new.saveAttributes()
        }
    }

    fun retouch(
        from: File,
        to: File,
        how: Retouch,
    ) {
        val photo = read(from)
        val (w, h) = how.frame(photo.width, photo.height)
        val left = (how.left * w).toInt().coerceIn(0, w - 1)
        val top = (how.top * h).toInt().coerceIn(0, h - 1)
        val wide = ((how.right - how.left) * w).toInt().coerceIn(1, w - left)
        val high = ((how.bottom - how.top) * h).toInt().coerceIn(1, h - top)
        val out = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (to.extension.lowercase() != "png") canvas.drawColor(Color.WHITE)
        canvas.translate(-left.toFloat(), -top.toFloat())
        how.draw(canvas, photo, w.toFloat(), h.toFloat())
        photo.recycle()
        write(out, to)
        out.recycle()
        keepFacts(from, to)
    }

    fun convert(
        from: File,
        to: File,
        side: Int,
        quality: Float,
        keep: Boolean,
        sign: String,
    ) {
        var photo = read(from, side)
        val clear = photo.hasAlpha() && to.extension.lowercase() == "jpg"
        if (clear || sign.isNotEmpty()) {
            val out = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            if (clear) canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(photo, 0f, 0f, null)
            if (sign.isNotEmpty()) {
                val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt(); textSize = max(photo.width, photo.height) * 0.026f; textAlign = Paint.Align.RIGHT; isFakeBoldText = true; setShadowLayer(textSize / 5, 0f, 0f, 0x99000000.toInt()) }
                canvas.drawText(sign, photo.width - pen.textSize * 0.8f, photo.height - pen.textSize * 0.8f, pen)
            }
            photo.recycle()
            photo = out
        }
        write(photo, to, quality)
        photo.recycle()
        if (keep) keepFacts(from, to)
    }

    /** Photos as the pages of a PDF, each as large as itself. */
    fun pdf(
        all: List<File>,
        to: File,
        side: Int,
        tell: (Float) -> Unit,
    ) {
        val out = PdfDocument()
        try {
            all.forEachIndexed { i, file ->
                tell(i.toFloat() / all.size)
                val photo = read(file, side)
                // As wide as a sheet of paper on its longer side.
                val by = 842f / max(photo.width, photo.height)
                val page = out.startPage(PdfDocument.PageInfo.Builder((photo.width * by).toInt().coerceAtLeast(1), (photo.height * by).toInt().coerceAtLeast(1), i + 1).create())
                page.canvas.scale(by, by)
                page.canvas.drawBitmap(photo, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                out.finishPage(page)
                photo.recycle()
            }
            to.outputStream().use { out.writeTo(it) }
        } finally {
            out.close()
        }
    }

    /** A file the engine can read: the photo itself, or a smaller PNG of it. */
    suspend fun plain(
        app: AppState,
        item: Item,
    ): File =
        if (item.extension in setOf("jpg", "jpeg", "png")) {
            item.file
        } else {
            withContext(Dispatchers.IO) { app.opened("plain.png").also { to -> read(item.file, 1200).let { write(it, to); it.recycle() } } }
        }

    private val FACTS =
        listOf(
            ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        )
}
