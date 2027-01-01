/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What was chosen, on its way to a device.
 *
 * A tap on the device lifts the pictures out of the list and gathers them. They hover while the other
 * side is asked, and fly off the moment it says yes. So the movement is never ahead of what really
 * happens. A no puts them back.
 */
class Flight {
    class Piece(
        val from: Rect,
        val image: ImageBitmap?,
        /** For things without a picture: the colour of their sheet, and what is on it. */
        val paper: Color,
        val ink: Color,
        val sign: Sign,
    )

    /** Seconds since the tap, or a negative number when nothing is on its way. */
    var time by mutableFloatStateOf(-1f)
        private set
    var pieces by mutableStateOf<List<Piece>>(emptyList())
        private set
    var target by mutableStateOf<String?>(null)
        private set

    /** Counts the flights, so that the clock starts again for each one. */
    var run by mutableIntStateOf(0)
        private set
    private var end = Rect.Zero

    /** Not onto the picture of the device but over the edge, to the real one. */
    private var drawnIn = false
    private var launchAt = Float.NaN
    private var returnAt = Float.NaN

    /** The first photo, which then shows on the other device. */
    var cover by mutableStateOf<ImageBitmap?>(null)
        private set

    val moving: Boolean get() = time >= 0f

    fun lift(
        to: String,
        at: Rect,
        what: List<Piece>,
        drawnIn: Boolean = false,
    ) {
        pieces = what
        this.drawnIn = drawnIn
        target = to
        end = at
        cover = what.firstNotNullOfOrNull { it.image }
        launchAt = Float.NaN
        returnAt = Float.NaN
        time = 0f
        run++
    }

    /** The other side has said yes. */
    fun launch() {
        if (time >= 0f && launchAt.isNaN()) launchAt = time
    }

    /** It didn't come to it. */
    fun putBack() {
        if (time >= 0f && launchAt.isNaN() && returnAt.isNaN()) returnAt = max(time, GATHER)
    }

    /** Forgets everything, once the result was shown. */
    fun rest() {
        time = -1f
        pieces = emptyList()
        target = null
        cover = null
    }

    internal fun step(seconds: Float) {
        if (time < 0f) return
        time += seconds
        if (!returnAt.isNaN() && time > returnAt + BACK) rest()
    }

    /** The moment piece [i] leaves the pile. The last one chosen goes first. */
    private fun leaves(i: Int): Float =
        if (launchAt.isNaN()) Float.MAX_VALUE else max(launchAt, GATHER - 0.06f) + DIP + (pieces.size - 1 - i) * GAP

    private fun hit(i: Int): Float = leaves(i) + FLY

    /** All of them have arrived, so nothing needs to be drawn over the screen. */
    val arrived: Boolean get() = pieces.isNotEmpty() && !launchAt.isNaN() && time > hit(0) + 0.05f

    /** Nothing moves any more, not even the device. */
    internal val still: Boolean get() = arrived && time > hit(0) + 1.5f

    /** How far the device is knocked by what lands on it: down in dp, and its size. */
    fun knock(): Pair<Float, Float> {
        if (launchAt.isNaN()) return 0f to 1f
        var y = 0f
        var s = 1f
        for (i in pieces.indices) {
            val q = time - hit(i)
            if (q > 0f && q < 1.5f) {
                val fade = exp(-7f * q)
                y -= 5f * fade * sin(19f * q)
                s += 0.022f * fade * cos(19f * q)
            }
        }
        return y to s
    }

    /** From 0 to 1 while the first photo lands. */
    fun landed(): Float = if (launchAt.isNaN()) 0f else part(hit(pieces.lastIndex) - 0.04f, hit(pieces.lastIndex) + 0.05f, time)

    internal class Spot(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val turn: Float,
        val fast: Boolean,
        val over: Boolean,
    )

    internal fun spot(
        i: Int,
        t: Float,
        screen: Size,
        dp: Float,
    ): Spot {
        val n = pieces.size
        val from = pieces[i].from
        val mid = i - (n - 1) / 2f
        val side = min(132f * dp, screen.width * 0.34f)
        val pileX = screen.width / 2 + mid * 26f * dp
        val pileY = screen.height * 0.56f + abs(mid) * 7f * dp
        val pileTurn = mid * 8f

        var a = out(part(i * 0.03f, GATHER + i * 0.03f, t))
        if (!returnAt.isNaN()) a *= 1f - smooth(part(returnAt, returnAt + BACK - 0.03f, t))
        var x = mix(from.center.x, pileX, a)
        var y = mix(from.center.y, pileY, a) - sin(a * PI.toFloat()) * 18f * dp
        var w = mix(from.width, side, a)
        var h = mix(from.height, side, a)
        var turn = pileTurn * a

        // Waiting for an answer: a slow breath, so that it doesn't look stuck.
        val leave = leaves(i)
        val calm = part(GATHER, GATHER + 0.5f, t) * a * (1f - part(leave - DIP, leave, t))
        y += sin((t - GATHER) * 2.3f + i * 0.7f) * 4f * dp * calm
        turn += sin((t - GATHER) * 1.7f + i) * 0.9f * calm

        // Drawn back a little before it goes.
        val pull = sin(part(leave - DIP, leave, t) * PI.toFloat() / 2) * 16f * dp
        y += pull

        val b = part(leave, leave + FLY, t)
        if (b > 0f) {
            val u = b.pow(1.7f) / (b.pow(1.7f) + (1f - b).pow(1.35f))
            val v = 1f - u
            val sx = pileX
            val sy = pileY + 16f * dp
            val d = end.center
            val way = Offset(d.x - sx, d.y - sy).getDistance() / (330f * dp)
            val bend = (if (d.x < screen.width / 2) 1f else -1f) * max(1f, way)
            val c1 = Offset(sx + bend * 120f * dp, sy - 74f * dp * max(1f, way))
            val c2 = Offset(d.x + bend * 100f * dp, d.y + 96f * dp)
            x = v * v * v * sx + 3 * v * v * u * c1.x + 3 * v * u * u * c2.x + u * u * u * d.x
            y = v * v * v * sy + 3 * v * v * u * c1.y + 3 * v * u * u * c2.y + u * u * u * d.y
            val k = smooth(u)
            w = mix(side, end.width * 0.95f, k)
            h = mix(side, end.height * 0.94f, k)
            turn = pileTurn * (1f - k) + bend * sin(u * PI.toFloat()) * 13f
            if (drawnIn) {
                // Straight up, narrower and longer, as if it was pulled through a gap.
                val q = b * b * b
                x = mix(sx, d.x, smooth(min(1f, b * 1.6f)))
                y = mix(sy, d.y - side * 0.7f, q)
                w = mix(side, end.width, smooth(b))
                h = side * (1f + 0.75f * smooth(b))
                turn = pileTurn * (1f - smooth(min(1f, b * 1.8f)))
            }
        }
        return Spot(x, y, w, h, turn, fast = b > 0.02f && b < 1f, over = b >= 1f)
    }

    internal companion object {
        const val GATHER = 0.42f
        const val DIP = 0.16f
        const val GAP = 0.085f
        const val FLY = 0.5f
        const val BACK = 0.4f

        fun part(
            from: Float,
            to: Float,
            t: Float,
        ): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

        fun mix(
            a: Float,
            b: Float,
            t: Float,
        ): Float = a + (b - a) * t

        fun out(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

        fun smooth(t: Float): Float = t * t * (3f - 2f * t)
    }
}

@Composable
fun FlightLayer(flight: Flight) {
    // Read here only as yes or no, otherwise everything would be laid out anew for each picture.
    val moving by remember(flight) { derivedStateOf { flight.moving } }
    LaunchedEffect(flight.run) {
        if (!flight.moving) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (flight.moving && !flight.still) {
            withFrameNanos { now ->
                flight.step(min(0.05f, (now - last) / 1e9f))
                last = now
            }
        }
    }
    if (!moving) return
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val t = flight.time
        if (t < 0f || flight.arrived) return@Canvas
        flight.pieces.forEachIndexed { i, piece ->
            val now = flight.spot(i, t, size, density)
            if (now.fast) {
                // Its own blur: fainter copies of where it was a moment ago.
                for (k in 11 downTo 1) {
                    val was = flight.spot(i, t - k * 0.0065f, size, density)
                    if (was.fast) piece(was, piece, path, 0.15f * (1f - k / 13f))
                }
            }
            if (!now.over) {
                shade(now, path)
                piece(now, piece, path, 1f)
            }
        }
    }
}

private fun DrawScope.shade(
    at: Flight.Spot,
    path: Path,
) {
    // A soft edge below, from a few faint layers. A real blur would be too slow here on older phones.
    val low = 6f * density
    for (k in 1..4) {
        val grow = k * 3f * density
        withTransform({
            translate(at.x, at.y + low)
            rotate(at.turn, Offset.Zero)
        }) {
            path.reset()
            path.addRoundRect(
                RoundRect(
                    Rect(-at.w / 2 - grow, -at.h / 2 - grow, at.w / 2 + grow, at.h / 2 + grow),
                    CornerRadius(min(18f * density, at.w * 0.13f) + grow),
                ),
            )
            drawPath(path, Color(0xFF0A0E1C), alpha = 0.045f)
        }
    }
}

private fun DrawScope.piece(
    at: Flight.Spot,
    piece: Flight.Piece,
    path: Path,
    alpha: Float,
) {
    withTransform({
        translate(at.x, at.y)
        rotate(at.turn, Offset.Zero)
    }) {
        val box = Rect(-at.w / 2, -at.h / 2, at.w / 2, at.h / 2)
        path.reset()
        path.addRoundRect(RoundRect(box, CornerRadius(min(18f * density, at.w * 0.13f))))
        val image = piece.image
        if (image == null) {
            drawPath(path, piece.paper, alpha = alpha)
            val k = min(at.w, at.h) * 0.36f / 24f
            withTransform({
                translate(-12f * k, -12f * k)
                scale(k, k, Offset.Zero)
            }) { drawPath(piece.sign.path, piece.ink, alpha = alpha, style = Stroke(piece.sign.thick, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        } else {
            clipPath(path) {
                // The middle of the picture, as in the list.
                val k = max(at.w / image.width, at.h / image.height)
                val sw = min(image.width.toFloat(), at.w / k)
                val sh = min(image.height.toFloat(), at.h / k)
                drawImage(
                    image,
                    srcOffset = IntOffset(((image.width - sw) / 2).roundToInt(), ((image.height - sh) / 2).roundToInt()),
                    srcSize = IntSize(sw.roundToInt().coerceAtLeast(1), sh.roundToInt().coerceAtLeast(1)),
                    dstOffset = IntOffset(box.left.roundToInt(), box.top.roundToInt()),
                    dstSize = IntSize(at.w.roundToInt().coerceAtLeast(1), at.h.roundToInt().coerceAtLeast(1)),
                    alpha = alpha,
                )
            }
        }
    }
}
