// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The icons: one line, round ends, on a field of 24. */
enum class Sign(
    private val line: String,
    val thick: Float = 1.7f,
) {
    Back("M20 12H4M10 6l-6 6 6 6"),
    Down("M5.5 9l6.5 6.5L18.5 9", 2f),
    Next("M9 5.5l6.5 6.5L9 18.5", 2f),
    Search("M17.3 8A7 7 0 1 1 14.5 4.9M16.5 16.5L20.5 20.5"),
    Plus("M12 5v14M5 12h14"),
    Close("M6 6l12 12M18 6L6 18"),
    More("M12 5.5h.01M12 12h.01M12 18.5h.01", 3.4f),
    Home("M4 11l8-7 8 7v6.5a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3zM9.5 16h5"),
    Clean("M12 3.5a8.5 8.5 0 1 0 8.5 8.5H12zM16 3.9A8.5 8.5 0 0 1 20.1 8H16z"),
    Photos("M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM4.5 17l4.5-5 4 4 2.5-2.5 4 4M15.5 8.5h.01"),
    Copy("M10 8h7a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3h-7a3 3 0 0 1-3-3v-6a3 3 0 0 1 3-3zM4 14V7a3 3 0 0 1 3-3h7"),
    Move("M4 12h16M14 6l6 6-6 6"),
    Share("M12 14.5V4M8 7.5L12 3.5l4 4M4.5 13v4a3.5 3.5 0 0 0 3.5 3.5h8a3.5 3.5 0 0 0 3.5-3.5v-4"),
    Trash("M5 7h14M10 7V4h4v3M7 7l.7 10.5A3 3 0 0 0 10.7 20.5h2.6a3 3 0 0 0 3-3L17 7"),
    Edit("M5 19l1-4L15.5 5.5a2 2 0 0 1 3 3L9 18z"),
    Zip("M7 3.500h10a3 3 0 0 1 3 3v11a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-11a3 3 0 0 1 3-3zM12 3.500v2M12 8v2M12 12.500v3.500"),
    Pause("M8.3 6.5v11M15.7 6.5v11", 2.8f),
    Play("M8 5.5l10 6.500L8 18.500z", 2f),
    Check("M5 12.500l4.500 4.500L19 7.500", 2.6f),
    Clock("M12 3.500a8.500 8.500 0 1 1 0 17a8.500 8.500 0 0 1 0-17zM12 8v4.500l3 2"),
    Pin("M9 4h6l-.8 6 3.300 3.500H6.500L9.800 10zM12 13.500V20.500"),
    Rows("M9 6h11M9 12h11M9 18h11M4 6h.01M4 12h.01M4 18h.01", 2f),
    Tiles("M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1zM15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z"),
    Music("M9 18V6l10-2v12M9 18a2.500 2.500 0 1 1-5 0a2.500 2.500 0 0 1 5 0zM19 16a2.500 2.500 0 1 1-5 0a2.500 2.500 0 0 1 5 0z"),
    Film("M6.500 4h11a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3h-11a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM10.500 9v6l5-3z"),
    Paper("M7 3.500h7l5 5v9a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-11a3 3 0 0 1 3-3zM8 12.500h7M8 16h4.500"),
    App("M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM9 9h6v6H9z"),
    Folder("M3 8a3 3 0 0 1 3-3h3l2.500 3H18a3 3 0 0 1 3 3v5a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3z"),
    Lock("M8 11h8a2.500 2.500 0 0 1 2.500 2.500v4A2.500 2.500 0 0 1 16 20H8a2.500 2.500 0 0 1-2.500-2.500v-4A2.500 2.500 0 0 1 8 11zM8.500 11V8a3.500 3.500 0 0 1 7 0v3"),
    Eye("M2.500 12C5 7.500 8.300 5.500 12 5.500S19 7.500 21.500 12C19 16.500 15.700 18.500 12 18.500S5 16.500 2.500 12zM12 9.300a2.700 2.700 0 1 1 0 5.400a2.700 2.700 0 0 1 0-5.400z"),
    ;

    val path: Path by lazy { PathParser().parsePathString(line).toPath() }
}

@Composable
fun SignIcon(
    sign: Sign,
    side: Dp = 23.dp,
    color: Color = White,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(side)) {
        scale(size.width / 24f, size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(sign.path, color, style = Stroke(sign.thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
