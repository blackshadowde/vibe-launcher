// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The colours of a page. They come from a picture, so the app changes with what is on the phone. */
data class Tones(
    val accent: Color,
    val onAccent: Color,
    val ground: Color,
    val wall: ImageBitmap,
)

val LocalTones = compositionLocalOf { Evening }

val White = Color.White
val Soft = Color(0xBDFFFFFF)
val Mint = Color(0xFFB5F5DA)
val OnMint = Color(0xFF03362E)
val Coral = Color(0xFFF0968A)
val Violet = Color(0xFFA996F0)
val Amber = Color(0xFFE6BB74)
val Teal = Color(0xFF6FBCC0)
val Green = Color(0xFF8CC4A0)
val Blue = Color(0xFF8DB2EA)
val FolderTints = listOf(Coral, Violet, Teal, Amber, Green, Blue)

/** Without any picture: an evening sky. */
val Evening: Tones by lazy { tones(evening()) }

private fun evening(): Bitmap {
    val stops = listOf(0f to intArrayOf(0x2B, 0x1B, 0x52), 0.4f to intArrayOf(0x7C, 0x3A, 0x7D), 0.62f to intArrayOf(0xB8, 0x5C, 0x6A), 1f to intArrayOf(0x24, 0x14, 0x36))
    val out = Bitmap.createBitmap(32, 64, Bitmap.Config.ARGB_8888)
    for (y in 0 until 64) {
        for (x in 0 until 32) {
            val t = (y / 63f * 0.86f + x / 31f * 0.14f)
            val i = stops.indexOfLast { it.first <= t }.coerceIn(0, stops.size - 2)
            val (a, from) = stops[i]
            val (b, to) = stops[i + 1]
            val k = ((t - a) / (b - a)).coerceIn(0f, 1f)
            val c = IntArray(3) { (from[it] + (to[it] - from[it]) * k).toInt() }
            out.setPixel(x, y, android.graphics.Color.rgb(c[0], c[1], c[2]))
        }
    }
    return out
}

fun tones(picture: ImageBitmap): Tones = tones(picture.asAndroidBitmap())

/** Looks for the strongest colour, and makes a soft wall out of the picture. */
private fun tones(picture: Bitmap): Tones {
    val readable = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
    val small = Bitmap.createScaledBitmap(readable, 32, 64, true)
    val pixels = IntArray(32 * 64)
    small.getPixels(pixels, 0, 32, 0, 0, 32, 64)
    val weight = FloatArray(24)
    val hues = FloatArray(24)
    val hsv = FloatArray(3)
    for (p in pixels) {
        android.graphics.Color.colorToHSV(p, hsv)
        val w = hsv[1] * hsv[1] * hsv[2]
        val at = (hsv[0] / 15f).toInt().coerceIn(0, 23)
        weight[at] += w
        hues[at] += hsv[0] * w
    }
    val best = weight.indices.maxBy { weight[it] + 0.5f * (weight[(it + 1) % 24] + weight[(it + 23) % 24]) }
    val grey = weight.sum() < 32 * 64 * 0.012f
    val hue = if (weight[best] > 0) hues[best] / weight[best] else 340f
    val s = if (grey) 0.06f else 1f
    return Tones(
        accent = Color.hsl(hue, 0.86f * s, 0.84f),
        onAccent = Color.hsl(hue, 0.6f * s, 0.15f),
        ground = Color.hsl(hue, 0.34f * s, 0.10f),
        wall = soften(pixels, 32, 64).asImageBitmap(),
    )
}

/** Box blur, three times. The picture is tiny, so this takes no time and works on every phone. */
private fun soften(
    pixels: IntArray,
    w: Int,
    h: Int,
): Bitmap {
    var from = pixels
    repeat(3) {
        for (along in listOf(true, false)) {
            val to = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    var r = 0
                    var g = 0
                    var b = 0
                    for (d in -4..4) {
                        val p = if (along) from[y * w + min(w - 1, max(0, x + d))] else from[min(h - 1, max(0, y + d)) * w + x]
                        r += p shr 16 and 255
                        g += p shr 8 and 255
                        b += p and 255
                    }
                    to[y * w + x] = android.graphics.Color.rgb(r / 9, g / 9, b / 9)
                }
            }
            from = to
        }
    }
    return Bitmap.createBitmap(from, w, h, Bitmap.Config.ARGB_8888)
}

/** The soft picture that lies under a page. */
@Composable
fun Wall(
    tones: Tones,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val accent by animateColorAsState(tones.accent, tween(500), label = "accent")
    val shown = tones.copy(accent = accent)
    CompositionLocalProvider(LocalTones provides shown) {
        Box(
            modifier.fillMaxSize().drawBehind {
                val a = tones.wall.width.toFloat() / tones.wall.height
                val b = size.width / size.height
                // Fills the page like a wallpaper.
                val k = if (b > a) size.width / tones.wall.width else size.height / tones.wall.height
                val to = IntSize((tones.wall.width * k).toInt() + 1, (tones.wall.height * k).toInt() + 1)
                drawImage(
                    tones.wall,
                    dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - to.width) / 2).toInt(), ((size.height - to.height) / 2).toInt()),
                    dstSize = to,
                    filterQuality = FilterQuality.High,
                )
                drawRect(tones.ground.copy(alpha = 0.58f))
            },
        ) { content() }
    }
}

fun tintOf(name: String): Color = FolderTints[abs(name.lowercase().hashCode() * 31 xor name.length * 7) % FolderTints.size]

fun Color.over(under: Color): Color {
    val a = alpha
    return Color(red * a + under.red * (1 - a), green * a + under.green * (1 - a), blue * a + under.blue * (1 - a))
}

