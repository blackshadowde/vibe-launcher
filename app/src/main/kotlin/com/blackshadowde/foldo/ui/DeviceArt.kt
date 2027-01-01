// Copyright 2026 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.blackshadowde.foldo.R
import com.blackshadowde.foldo.share.Shape
import kotlin.math.absoluteValue

private val Walls = intArrayOf(R.drawable.wall_reef, R.drawable.wall_dawn, R.drawable.wall_dusk, R.drawable.wall_moss, R.drawable.wall_clay, R.drawable.wall_night)

/** The same device always has the same wallpaper, here and in Closeby. */
@DrawableRes
fun wallOf(name: String): Int = Walls[(name.hashCode() * 31 xor (name.length * 7)).absoluteValue % Walls.size]

/** Its height for a width, so that a shelf can line devices up by their feet. */
fun heightOf(
    shape: Shape,
    width: Dp,
): Dp = if (shape == Shape.Phone) width * 2.08f else width * 0.655f

/** A device from the front. [cover] lies over the wallpaper: the photo that has just arrived there. */
@Composable
fun DeviceArt(
    shape: Shape,
    width: Dp,
    wall: Int,
    modifier: Modifier = Modifier,
    cover: ImageBitmap? = null,
    coverAlpha: () -> Float = { 0f },
) {
    val phone = shape == Shape.Phone
    val edge = (width * if (phone) 0.042f else 0.022f).coerceAtLeast(2.2.dp)
    val radius = width * if (phone) 0.19f else 0.05f
    val outer = RoundedCornerShape(radius)
    val inner = RoundedCornerShape((radius - edge).coerceAtLeast(1.dp))
    val black = Color(0xFF08090B)
    Box(
        modifier
            .size(width, heightOf(shape, width))
            .shadow(14.dp, outer, ambientColor = Color(0x80000000), spotColor = Color(0x99000000))
            .background(black, outer)
            .border(1.dp, Color(0x59FFFFFF), outer),
    ) {
        Box(Modifier.fillMaxSize().padding(edge).clip(inner)) {
            Image(painterResource(wall), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (cover != null) Image(cover, null, Modifier.fillMaxSize().graphicsLayer { alpha = coverAlpha() }, contentScale = ContentScale.Crop)
            when (shape) {
                Shape.Phone -> Box(Modifier.align(Alignment.TopCenter).offset(y = width * 0.055f).size(width * 0.085f).background(black, CircleShape))
                Shape.Tablet -> Unit
                Shape.Laptop -> Box(Modifier.align(Alignment.BottomCenter).width(width * 0.3f).height(edge).background(Color(0x66FFFFFF), CircleShape))
            }
        }
        if (shape == Shape.Tablet) Box(Modifier.align(Alignment.TopCenter).offset(y = edge * 0.3f).size(edge * 0.4f).background(Color(0xFF3B3E48), CircleShape))
    }
}
