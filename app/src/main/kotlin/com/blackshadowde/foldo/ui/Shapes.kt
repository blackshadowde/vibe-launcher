// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val STEPS = 120

/** A round shape as its distance from the middle in every direction, so that any two can melt into each other. */
class Blob private constructor(
    internal val reach: FloatArray,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Generic(Path().apply { trace(reach, null, 0f, size) })

    companion object {
        private fun of(at: (Float) -> Float): Blob {
            val all = FloatArray(STEPS) { at(it * 2 * PI.toFloat() / STEPS) }
            val most = all.max()
            return Blob(FloatArray(STEPS) { all[it] / most })
        }

        private fun waves(
            n: Int,
            depth: Float,
            turn: Float = 0f,
        ) = of { 1 + depth * cos(n * it + turn) }

        private fun corners(n: Int): Blob {
            val part = 2 * PI.toFloat() / n
            val sharp = FloatArray(STEPS) { cos(part / 2) / cos(((it * 2 * PI.toFloat() / STEPS + PI.toFloat() / 2) % part) - part / 2) }
            var soft = sharp
            repeat(12) { val old = soft; soft = FloatArray(STEPS) { (old[(it + STEPS - 1) % STEPS] + 2 * old[it] + old[(it + 1) % STEPS]) / 4 } }
            return of { soft[(it / (2 * PI.toFloat()) * STEPS).toInt().coerceIn(0, STEPS - 1)] }
        }

        private fun oval(flat: Float) = of { 1 / sqrt(cos(it - 0.78f) * cos(it - 0.78f) + sin(it - 0.78f) * sin(it - 0.78f) / (flat * flat)) }

        val Burst = waves(10, 0.15f)
        val Cookie = waves(9, 0.075f)
        val Cookie12 = waves(12, 0.055f)
        val Pentagon = corners(5)
        val Pill = oval(0.58f)
        val Sunny = waves(8, 0.11f)
        val Clover = waves(4, 0.13f)
        val Oval = oval(0.74f)
        internal val Turns = listOf(Burst, Cookie, Pentagon, Pill, Sunny, Clover, Oval)
    }
}

private fun Path.trace(
    a: FloatArray,
    b: FloatArray?,
    t: Float,
    size: Size,
) {
    reset()
    val r = min(size.width, size.height) / 2
    for (i in 0 until STEPS) {
        val at = i * 2 * PI.toFloat() / STEPS
        val far = r * if (b == null) a[i] else a[i] + (b[i] - a[i]) * t
        val x = size.width / 2 + far * cos(at)
        val y = size.height / 2 + far * sin(at)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Goes a little too far and swings back. */
private fun springy(t: Float): Float = 1 - exp(-7f * t) * cos(9f * t)

/** Shows that something is looked for: a shape that melts into the next one while it turns. */
@Composable
fun Melting(
    side: Dp = 48.dp,
    color: Color = LocalTones.current.accent,
    modifier: Modifier = Modifier,
) {
    val time by rememberInfiniteTransition(label = "melting").animateFloat(
        0f,
        Blob.Turns.size.toFloat(),
        infiniteRepeatable(tween(Blob.Turns.size * 650, easing = LinearEasing), RepeatMode.Restart),
        label = "time",
    )
    val path = remember { Path() }
    Canvas(modifier.size(side).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        val now = floor(time).toInt() % Blob.Turns.size
        path.trace(Blob.Turns[now].reach, Blob.Turns[(now + 1) % Blob.Turns.size].reach, springy(time - floor(time)), size)
        rotate(time * 360f / Blob.Turns.size * 2, Offset(size.width / 2, size.height / 2)) { drawPath(path, color) }
    }
}
