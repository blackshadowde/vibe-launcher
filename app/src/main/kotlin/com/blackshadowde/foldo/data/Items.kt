// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.text.format.DateUtils
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.File
import java.text.Collator
import java.util.Date
import java.util.Locale

enum class Kind { Folder, Photo, Video, Music, Paper, Table, Archive, App, Other }

/** A file or folder. [line] is where a search found its words inside. [inside]: part of an archive that wasn't unpacked. */
data class Item(
    val path: String,
    val name: String,
    val dir: Boolean,
    val size: Long,
    /** Seconds since 1970. */
    val modified: Long,
    val line: String? = null,
    val inside: Boolean = false,
) {
    val kind: Kind = if (dir) Kind.Folder else kindOf(name)
    val file: File get() = File(path)
    val extension: String get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

private val PHOTOS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "bmp", "dng")
private val VIDEOS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts")
private val SONGS = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "amr", "wma")
private val PAPERS = setOf("pdf", "doc", "docx", "odt", "rtf", "txt", "md", "epub", "ppt", "pptx", "odp", "html", "log", "json", "xml")
private val TABLES = setOf("xls", "xlsx", "ods", "csv", "tsv")
private val PACKED = setOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "cbz", "cbr", "jar", "iso")

fun kindOf(name: String): Kind =
    when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        in PHOTOS -> Kind.Photo
        in VIDEOS -> Kind.Video
        in SONGS -> Kind.Music
        in PAPERS -> Kind.Paper
        in TABLES -> Kind.Table
        in PACKED -> Kind.Archive
        "apk", "apks", "xapk" -> Kind.App
        else -> Kind.Other
    }

fun File.item() = Item(path, name, isDirectory, if (isDirectory) 0 else length(), lastModified() / 1000)

fun JSONObject.item(inside: Boolean = false) =
    Item(getString("path"), getString("name"), getBoolean("dir"), getLong("size"), getLong("modified"), optString("line").ifEmpty { null }, inside)

enum class Order(
    val label: String,
) {
    Newest("Newest"),
    Name("Name"),
    Largest("Largest"),
    Kind("Type"),
}

/** Folders first, then as asked. Names as people sort them: "file 2" before "file 10". */
fun List<Item>.sortedAs(order: Order): List<Item> {
    val words = Collator.getInstance().apply { strength = Collator.PRIMARY }
    val byName = Comparator<Item> { a, b -> naturally(a.name, b.name, words) }
    val rest: Comparator<Item> =
        when (order) {
            Order.Name -> byName
            Order.Newest -> compareByDescending<Item> { it.modified }.then(byName)
            Order.Largest -> compareByDescending<Item> { it.size }.then(byName)
            Order.Kind -> compareBy<Item> { it.kind.ordinal }.thenBy { it.extension }.then(byName)
        }
    return sortedWith(compareByDescending<Item> { it.dir }.then(rest))
}

fun naturally(
    a: String,
    b: String,
    words: Comparator<Any>,
): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val x = run(a, i)
        val y = run(b, j)
        val both = x[0].isDigit() && y[0].isDigit()
        val way =
            if (both) {
                val m = x.trimStart('0')
                val n = y.trimStart('0')
                if (m.length != n.length) m.length - n.length else m.compareTo(n)
            } else {
                words.compare(x, y)
            }
        if (way != 0) return way
        i += x.length
        j += y.length
    }
    return (a.length - i) - (b.length - j)
}

/** The digits, or everything but digits, that begins at [from]. */
private fun run(
    text: String,
    from: Int,
): String {
    val digits = text[from].isDigit()
    var to = from
    while (to < text.length && text[to].isDigit() == digits) to++
    return text.substring(from, to)
}

fun sizeText(bytes: Long): String {
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1000.0
    if (bytes < 1000) return if (bytes == 1L) "1 byte" else "$bytes bytes"
    var unit = 0
    while (value >= 999.5 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    return if (value < 9.95) String.format(Locale.getDefault(), "%.1f %s", value, units[unit]) else "${Math.round(value)} ${units[unit]}"
}

fun dateText(
    seconds: Long,
    now: Long = System.currentTimeMillis(),
): String {
    val at = seconds * 1000
    if (at <= 0) return ""
    if (now - at < 60_000) return "just now"
    return if (now - at < 7 * DateUtils.DAY_IN_MILLIS) {
        DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
    } else {
        java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(Date(at))
    }
}

fun countText(
    n: Int,
    one: String,
    many: String = "${one}s",
): String = if (n == 1) "1 $one" else "${String.format(Locale.getDefault(), "%,d", n)} $many"

fun mimeOf(name: String): String {
    val end = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(end) ?: "*/*"
}
