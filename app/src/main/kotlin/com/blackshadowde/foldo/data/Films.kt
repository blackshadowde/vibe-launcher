// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer

/** Cutting films without loss, taking out their sound, and making GIFs of them. */
object Films {
    /**
     * Copies what lies between two moments, in microseconds, without packing it anew. The pictures begin at the last
     * whole picture before [from], because the ones after it only say what changed.
     */
    fun cut(
        film: File,
        to: File,
        from: Long,
        until: Long,
        sound: Boolean,
        stopped: () -> Boolean,
        tell: (Float) -> Unit,
    ) {
        val reader = MediaExtractor()
        val half = File(to.path + ".part")
        var writer: MediaMuxer? = null
        try {
            reader.setDataSource(film.path)
            val tracks = (0 until reader.trackCount).map { it to reader.getTrackFormat(it) }
            val wanted = tracks.filter { (_, f) -> f.getString(MediaFormat.KEY_MIME).orEmpty().let { m -> m.startsWith("audio/") || !sound && m.startsWith("video/") } }
            if (wanted.isEmpty()) throw IOException(if (sound) "There is no sound in it" else "There is nothing in it that can be cut")
            val open = wanted.any { (_, f) -> f.getString(MediaFormat.KEY_MIME) in setOf("video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "audio/vorbis") || sound && f.getString(MediaFormat.KEY_MIME) == "audio/opus" }
            val made = MediaMuxer(half.path, if (open) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { writer = it }
            val places = HashMap<Int, Int>()
            var largest = 1 shl 20
            for ((i, f) in wanted) {
                places[i] = runCatching { made.addTrack(f) }.getOrNull() ?: continue
                reader.selectTrack(i)
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) largest = maxOf(largest, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            if (places.isEmpty()) throw IOException("This kind of film can't be cut here")
            wanted.firstOrNull { (_, f) -> f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") }?.second?.let { if (it.containsKey(MediaFormat.KEY_ROTATION)) made.setOrientationHint(it.getInteger(MediaFormat.KEY_ROTATION)) }
            reader.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val first = reader.sampleTime.coerceAtLeast(0)
            made.start()
            val buffer = ByteBuffer.allocate(largest)
            val about = MediaCodec.BufferInfo()
            while (!stopped()) {
                val at = reader.sampleTime
                if (at < 0 || at > until) break
                val size = reader.readSampleData(buffer, 0)
                if (size < 0) break
                val flags = if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                about.set(0, size, (at - first).coerceAtLeast(0), flags)
                places[reader.sampleTrackIndex]?.let { made.writeSampleData(it, buffer, about) }
                tell(((at - from).toFloat() / (until - from).coerceAtLeast(1)).coerceIn(0f, 1f))
                reader.advance()
            }
            made.stop()
            if (stopped() || !half.renameTo(to)) throw IOException("The part couldn't be saved")
        } finally {
            runCatching { writer?.release() }
            reader.release()
            half.delete()
        }
    }

    /** Which ending a sound that is taken out gets. */
    fun soundEnd(film: File): String {
        val reader = MediaExtractor()
        return try {
            reader.setDataSource(film.path)
            val kind = (0 until reader.trackCount).firstNotNullOfOrNull { reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.takeIf { m -> m.startsWith("audio/") } }
            if (kind == "audio/vorbis" || kind == "audio/opus") "webm" else "m4a"
        } finally {
            reader.release()
        }
    }

    fun gif(
        film: File,
        to: File,
        from: Long,
        until: Long,
        wide: Int,
        stopped: () -> Boolean,
        tell: (Float) -> Unit,
    ) {
        val reader = MediaMetadataRetriever()
        val half = File(to.path + ".part")
        try {
            reader.setDataSource(film.path)
            val step = 100_000L
            val count = ((until - from) / step).toInt().coerceIn(1, 300)
            BufferedOutputStream(half.outputStream(), 1 shl 16).use { out ->
                var gif: Gif? = null
                for (i in 0 until count) {
                    if (stopped()) throw IOException("Stopped")
                    tell(i.toFloat() / count)
                    val frame = reader.getScaledFrameAtTime(from + i * step, MediaMetadataRetriever.OPTION_CLOSEST, wide, wide) ?: continue
                    val g = gif ?: Gif(out, frame.width, frame.height).also { gif = it }
                    g.add(frame, 10)
                    frame.recycle()
                }
                gif?.end() ?: throw IOException("There are no pictures in it")
            }
            if (!half.renameTo(to)) throw IOException("The GIF couldn't be saved")
        } finally {
            reader.release()
            half.delete()
        }
    }
}

/** Writes a moving GIF: every picture with 256 colours of its own and a little noise, so that skies stay smooth. */
class Gif(
    private val out: OutputStream,
    private val w: Int,
    private val h: Int,
) {
    private var first = true

    private fun short(n: Int) {
        out.write(n and 255)
        out.write(n shr 8 and 255)
    }

    fun add(
        picture: Bitmap,
        hundredths: Int,
    ) {
        val pixels = IntArray(w * h)
        val own = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
        own.getPixels(pixels, 0, w, 0, 0, w, h)
        add(pixels, hundredths)
    }

    fun add(
        pixels: IntArray,
        hundredths: Int,
    ) {
        if (first) {
            out.write("GIF89a".toByteArray())
            short(w)
            short(h)
            out.write(byteArrayOf(0x70, 0, 0))
            // Again and again.
            out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
            out.write("NETSCAPE2.0".toByteArray())
            out.write(byteArrayOf(3, 1, 0, 0, 0))
            first = false
        }
        val table = colours(pixels)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 4))
        short(hundredths)
        out.write(byteArrayOf(0, 0, 0x2C))
        short(0)
        short(0)
        short(w)
        short(h)
        out.write(0x87)
        for (i in 0 until 256) {
            val c = table.getOrElse(i) { 0 }
            out.write(c shr 16 and 255)
            out.write(c shr 8 and 255)
            out.write(c and 255)
        }
        pack(places(pixels, table))
    }

    fun end() {
        out.write(0x3B)
        out.flush()
    }

    /** Cuts the box of all colours in two where it is longest, until there are 256 of them. */
    private fun colours(pixels: IntArray): IntArray {
        val counts = HashMap<Int, Int>()
        for (i in pixels.indices step 3) counts.merge(pixels[i] and 0xF8F8F8, 1, Int::plus)
        class Box(
            val all: List<Int>,
        ) {
            val weight = all.sumOf { counts[it]!! }
            val spans = listOf(16, 8, 0).map { s -> all.maxOf { it shr s and 255 } - all.minOf { it shr s and 255 } }
            val way = listOf(16, 8, 0)[spans.indexOf(spans.max())]
            val worth = if (all.size < 2) -1L else spans.max().toLong() * weight
        }
        val boxes = arrayListOf(Box(counts.keys.toList()))
        while (boxes.size < 256) {
            val large = boxes.maxBy { it.worth }
            if (large.worth <= 0) break
            val sorted = large.all.sortedBy { it shr large.way and 255 }
            var sum = 0
            var at = sorted.indexOfFirst { c -> sum += counts[c]!!; sum * 2 >= large.weight } + 1
            at = at.coerceIn(1, sorted.size - 1)
            boxes -= large
            boxes += Box(sorted.subList(0, at))
            boxes += Box(sorted.subList(at, sorted.size))
        }
        return IntArray(boxes.size) { i ->
            val b = boxes[i]
            val sum = { s: Int -> (b.all.sumOf { (it shr s and 255).toLong() * counts[it]!! } / b.weight).toInt() }
            sum(16) shl 16 or (sum(8) shl 8) or sum(0)
        }
    }

    private fun places(
        pixels: IntArray,
        table: IntArray,
    ): ByteArray {
        val near = IntArray(1 shl 15) { -1 }
        val out = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val noise = NOISE[(i / w and 3) * 4 + (i % w and 3)]
            val p = pixels[i]
            val r = ((p shr 16 and 255) + noise).coerceIn(0, 255)
            val g = ((p shr 8 and 255) + noise).coerceIn(0, 255)
            val b = ((p and 255) + noise).coerceIn(0, 255)
            val key = r shr 3 shl 10 or (g shr 3 shl 5) or (b shr 3)
            if (near[key] < 0) {
                var best = 0
                var far = Int.MAX_VALUE
                for (n in table.indices) {
                    val c = table[n]
                    val x = (c shr 16 and 255) - r
                    val y = (c shr 8 and 255) - g
                    val z = (c and 255) - b
                    val d = x * x * 3 + y * y * 6 + z * z
                    if (d < far) {
                        far = d
                        best = n
                    }
                }
                near[key] = best
            }
            out[i] = near[key].toByte()
        }
        return out
    }

    /** LZW, as GIF wants it. */
    private fun pack(data: ByteArray) {
        out.write(8)
        val block = ByteArray(255)
        var filled = 0
        var bits = 0
        var held = 0
        fun byte(b: Int) {
            block[filled++] = b.toByte()
            if (filled == 255) {
                out.write(255)
                out.write(block, 0, 255)
                filled = 0
            }
        }
        var width = 9
        fun code(c: Int) {
            held = held or (c shl bits)
            bits += width
            while (bits >= 8) {
                byte(held and 255)
                held = held ushr 8
                bits -= 8
            }
        }
        val known = HashMap<Int, Int>()
        var next = 258
        code(256)
        var now = data[0].toInt() and 255
        for (i in 1 until data.size) {
            val b = data[i].toInt() and 255
            val key = now shl 8 or b
            val longer = known[key]
            if (longer != null) {
                now = longer
                continue
            }
            code(now)
            if (next < 4096) {
                known[key] = next
                if (next == 1 shl width && width < 12) width++
                next++
            } else {
                code(256)
                known.clear()
                next = 258
                width = 9
            }
            now = b
        }
        code(now)
        if (next == 1 shl width && width < 12) width++
        code(257)
        if (bits > 0) byte(held and 255)
        if (filled > 0) {
            out.write(filled)
            out.write(block, 0, filled)
        }
        out.write(0)
    }

    private companion object {
        val NOISE = intArrayOf(-7, 1, -5, 3, 5, -3, 7, -1, -4, 4, -6, 2, 8, 0, 6, -2)
    }
}
