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
    Undo("M8 5L4 9l4 4M4 9h10a5.500 5.500 0 0 1 0 11H9"),
    Info("M12 3.500a8.500 8.500 0 1 1 0 17a8.500 8.500 0 0 1 0-17zM12 11v5M12 7.800h.01"),
    Tag("M4 6a2 2 0 0 1 2-2h5.500L20 12.500a1.800 1.800 0 0 1 0 2.600L15 20a1.800 1.800 0 0 1-2.600 0L4 11.500zM8.300 8.300h.01"),
    Star("M12 3.800l2.500 5.200 5.700.8-4.100 4 1 5.700L12 16.800 6.900 19.500l1-5.700-4.100-4 5.700-.8z"),
    Text("M5 7V5h14v2M12 5v14M9.500 19h5"),
    Side("M6.500 4.500h11a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-11a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3zM12 4.500v15"),
    Tabs("M8 8h9a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3v-6a3 3 0 0 1 3-3zM7.500 5h9"),
    Shelf("M3.500 17.500h17M6 17.500V7.500a1 1 0 0 1 1-1h2a1 1 0 0 1 1 1v10M10 10h3.500a1 1 0 0 1 1 1v6.500M16 17.500v-4a1 1 0 0 1 1-1h.8a1 1 0 0 1 1 1v4M3.500 20.500h17"),
    Filter("M4 6h16M7 12h10M10 18h4"),
    Sort("M8 5v14M4.500 15.500L8 19l3.500-3.500M16 19V5M12.500 8.500L16 5l3.500 3.500"),
    Map("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM13 4v16M13 11h7M4 14.500h9"),
    Compare("M8.500 4v16M15.500 4v16M4 8.500l2.500-2.500M4 8.500l2.500 2.500M20 15.500l-2.500-2.500M20 15.500l-2.500 2.500"),
    Link("M10 14a4 4 0 0 0 5.700 0l3-3a4 4 0 0 0-5.700-5.700l-1 1M14 10a4 4 0 0 0-5.700 0l-3 3a4 4 0 0 0 5.700 5.700l1-1"),
    Phone("M8.500 3h7A2.500 2.500 0 0 1 18 5.500v13a2.500 2.500 0 0 1-2.500 2.500h-7A2.500 2.500 0 0 1 6 18.500v-13A2.500 2.500 0 0 1 8.500 3zM11 18h2"),
    Tablet("M6.500 3.500h11a3 3 0 0 1 3 3v11a3 3 0 0 1-3 3h-11a3 3 0 0 1-3-3v-11a3 3 0 0 1 3-3zM10.500 17h3"),
    Code("M5 4h4v4H5zM15 4h4v4h-4zM5 16h4v4H5zM12.500 4v4M4.500 12h4M12.500 12h3M19.500 12v3.500M12.500 16v4M16 19.500h3.500M16 15.500h.01"),
    Pair("M4 12.500l4.500 4.500L16 7.500M11.500 16l1 1L20.500 7.500", 2f),
    Server("M6 4h12a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM6 13h12a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2zM7.500 7.500h.01M7.500 16.500h.01"),
    Turn("M19.500 12a7.500 7.500 0 1 1-2.200-5.300L19.500 9M19.500 4.500V9H15"),
    Crop("M7 3v11a3 3 0 0 0 3 3h11M3 7h11a3 3 0 0 1 3 3v11"),
    Sun("M12 8a4 4 0 1 1 0 8a4 4 0 0 1 0-8zM12 3v1.500M12 19.500V21M3 12h1.500M19.500 12H21M5.600 5.600l1.100 1.100M17.300 17.300l1.100 1.100M5.600 18.400l1.100-1.100M17.300 6.700l1.100-1.100"),
    Pen("M4 20c2.500 0 3-1.500 3-3s1-2.500 2.500-2.500S12 15.700 12 17c0 2.200-2 3-4 3zM11 14.500L19 5.200a1.400 1.400 0 0 0-2-2L8.500 11.500"),
    Drop("M12 3.500s6 6.200 6 10.500a6 6 0 0 1-12 0C6 9.700 12 3.500 12 3.500z"),
    Sound("M4 10v4h3.500L12 18V6L7.500 10zM15.500 9a4 4 0 0 1 0 6M18 6.500a7.500 7.500 0 0 1 0 11"),
    Cut("M7 5.500a2.300 2.300 0 1 1 0 4.600a2.300 2.300 0 0 1 0-4.600zM7 13.900a2.300 2.300 0 1 1 0 4.600a2.300 2.300 0 0 1 0-4.600zM8.900 9.200L20 17M8.900 14.800L20 7"),
    Words("M5 6.500h14M5 11h14M5 15.500h9"),
    Clouds("M7.500 18.500a4 4 0 0 1-.5-8a5.500 5.500 0 0 1 10.600 1.200a3.500 3.500 0 0 1-.6 6.800z"),
    Tree("M6 4v13a2 2 0 0 0 2 2h4M6 9h6M14.500 7h3a1.500 1.500 0 0 1 1.500 1.500v1a1.500 1.500 0 0 1-1.500 1.500h-3A1.500 1.500 0 0 1 13 9.500v-1A1.500 1.500 0 0 1 14.500 7zM14.500 17h3a1.500 1.500 0 0 1 1.500 1.500v.5a1.500 1.500 0 0 1-1.500 1.500h-3A1.500 1.500 0 0 1 13 19v-.5a1.500 1.500 0 0 1 1.500-1.500z"),
    Small("M5 5h4v4H5zM5 11h4v4H5zM13 5h6M13 8h4M13 11h6M13 14h4M5 18h14"),
    Columns("M6 4.500h12a2.500 2.500 0 0 1 2.500 2.500v10a2.500 2.500 0 0 1-2.500 2.500H6A2.500 2.500 0 0 1 3.500 17V7A2.500 2.500 0 0 1 6 4.500zM9.200 4.500v15M14.800 4.500v15"),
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
