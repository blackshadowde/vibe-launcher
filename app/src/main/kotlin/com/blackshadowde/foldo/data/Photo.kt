// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale

/** What a photo says about itself: how large it is, when and with what it was taken. */
fun photoFacts(file: File): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, size)
    if (size.outWidth > 0) {
        val million = size.outWidth.toLong() * size.outHeight / 1e6
        out += "Pixels" to "${size.outWidth} x ${size.outHeight}" + if (million >= 0.5) String.format(Locale.getDefault(), ", %.1f megapixels", million) else ""
    }
    val exif = runCatching { ExifInterface(file) }.getOrNull() ?: return out
    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { said ->
        runCatching { java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).parse(said) }.getOrNull()?.let { out += "Taken" to fullDate(it.time / 1000) }
    }
    val camera = listOfNotNull(exif.getAttribute(ExifInterface.TAG_MAKE), exif.getAttribute(ExifInterface.TAG_MODEL)).map { it.trim() }.filter { it.isNotEmpty() }
    if (camera.isNotEmpty()) out += "Camera" to if (camera.size == 2 && camera[1].startsWith(camera[0], ignoreCase = true)) camera[1] else camera.joinToString(" ")
    val how =
        listOfNotNull(
            exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { String.format(Locale.getDefault(), "f/%.1f", it) },
            exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { if (it < 0.5) "1/${Math.round(1 / it)} s" else String.format(Locale.getDefault(), "%.1f s", it) },
            exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 }?.let { "ISO $it" },
            exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { String.format(Locale.getDefault(), "%.0f mm", it) },
        )
    if (how.isNotEmpty()) out += "Settings" to how.joinToString(", ")
    exif.latLong?.let { out += "Place on the map" to String.format(Locale.ROOT, "%.5f, %.5f", it[0], it[1]) }
    exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.trim()?.takeIf { it.isNotEmpty() }?.let { out += "Description" to it }
    return out
}
