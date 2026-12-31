// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Line
import com.blackshadowde.foldo.data.Pictures
import com.blackshadowde.foldo.data.Retouch
import com.blackshadowde.foldo.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private enum class Tool(
    val sign: Sign,
    val label: String,
) {
    Crop(Sign.Crop, "Crop"),
    Light(Sign.Sun, "Light"),
    Pen(Sign.Pen, "Draw"),
}

private val Inks = listOf(0xFFFFFFFF, 0xFF16181F, 0xFFFF5C4D, 0xFFFFC93C, 0xFF36C275, 0xFF3D8BFF, 0xFFB06BFF)
private val Ratios = listOf("Free" to 0f, "Square" to 1f, "4:3" to 4f / 3, "3:2" to 1.5f, "16:9" to 16f / 9, "3:4" to 0.75f, "9:16" to 9f / 16)

/** Cutting, turning, brightening a photo and drawing on it. A copy is saved; the photo itself stays. */
@Composable
fun RetouchPage(
    app: AppState,
    item: Item,
    edges: PaddingValues,
) {
    val photo by produceState<Result<android.graphics.Bitmap>?>(null, item) { value = withContext(Dispatchers.IO) { runCatching { Pictures.read(item.file, 1800) } } }
    var how by remember { mutableStateOf(Retouch()) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    RetouchScreen(photo?.getOrNull(), photo?.exceptionOrNull()?.words(), how, saving, edges, { app.back() }, { how = it }) {
        if (saving) return@RetouchScreen
        saving = true
        scope.launch {
            val end = if (item.extension in setOf("jpg", "jpeg", "png", "webp")) item.extension else "jpg"
            val to = beside(item, " edited", end)
            runCatching { withContext(Dispatchers.IO) { Pictures.retouch(item.file, to, how) } }
                .onSuccess {
                    app.back()
                    app.changed(listOf(to.path))
                    app.say("Saved as ${to.name}")
                }.onFailure { app.say(it.words()) }
            saving = false
        }
    }
}

@Composable
fun RetouchScreen(
    photo: android.graphics.Bitmap?,
    problem: String?,
    how: Retouch,
    saving: Boolean,
    edges: PaddingValues,
    onBack: () -> Unit,
    onChange: (Retouch) -> Unit,
    onSave: () -> Unit,
) = Column(Modifier.fillMaxSize().background(Color(0xFF0C0D11)).padding(edges)) {
    var tool by remember { mutableStateOf(Tool.Crop) }
    var ink by remember { mutableStateOf(Inks[2]) }
    var thick by remember { mutableStateOf(0.012f) }
    var ratio by remember { mutableStateOf(0f) }
    val now by rememberUpdatedState(how)
    TopLine("Edit", onBack) {
        if (tool == Tool.Pen && how.lines.isNotEmpty()) RoundButton(Sign.Undo, "Take back the last line") { onChange(how.copy(lines = how.lines.dropLast(1))) }
        if (!how.nothing) RoundButton(Sign.Close, "Start over") { onChange(Retouch()) }
        WideButton("Save", strong = !how.nothing, busy = saving) { if (!how.nothing) onSave() }
    }
    if (problem != null) return@Column Empty(problem)
    if (photo == null) return@Column Waiting()
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        val (fw, fh) = how.frame(photo.width, photo.height)
        val by = minOf(maxWidth.value / fw, maxHeight.value / fh)
        val w = (fw * by).dp
        val h = (fh * by).dp
        Canvas(
            Modifier.size(w, h).pointerInput(tool, ink, thick, ratio, how.quarters) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    val x = first.position.x / size.width
                    val y = first.position.y / size.height
                    if (tool == Tool.Pen) {
                        var points = listOf(x to y)
                        val before = now.lines
                        onChange(now.copy(lines = before + Line(ink.toInt(), thick, points)))
                        drag(first.id) {
                            it.consume()
                            points = points + ((it.position.x / size.width) to (it.position.y / size.height))
                            onChange(now.copy(lines = before + Line(ink.toInt(), thick, points)))
                        }
                    } else if (tool == Tool.Crop) {
                        val near = 34.dp.toPx()
                        val old = now
                        val l = abs(x - old.left) * size.width < near
                        val r = abs(x - old.right) * size.width < near
                        val t = abs(y - old.top) * size.height < near
                        val b = abs(y - old.bottom) * size.height < near
                        val inside = x in old.left..old.right && y in old.top..old.bottom
                        if (!l && !r && !t && !b && !inside) return@awaitEachGesture
                        val least = 0.06f
                        drag(first.id) {
                            it.consume()
                            val dx = it.position.x / size.width - x
                            val dy = it.position.y / size.height - y
                            if (!l && !r && !t && !b) {
                                val mx = dx.coerceIn(-old.left, 1 - old.right)
                                val my = dy.coerceIn(-old.top, 1 - old.bottom)
                                onChange(old.copy(left = old.left + mx, right = old.right + mx, top = old.top + my, bottom = old.bottom + my))
                            } else {
                                var left = if (l) (old.left + dx).coerceIn(0f, old.right - least) else old.left
                                val right = if (r && !l) (old.right + dx).coerceIn(left + least, 1f) else old.right
                                var top = if (t) (old.top + dy).coerceIn(0f, old.bottom - least) else old.top
                                var bottom = if (b && !t) (old.bottom + dy).coerceIn(top + least, 1f) else old.bottom
                                if (ratio > 0) {
                                    // The height follows the width, as far as there is room.
                                    val high = (right - left) * size.width / ratio / size.height
                                    if (t) top = bottom - high else bottom = top + high
                                    if (top < 0 || bottom > 1) {
                                        val room = if (t) bottom else 1 - top
                                        if (t) top = 0f else bottom = 1f
                                        val wide = room * size.height * ratio / size.width
                                        if (l) left = right - wide else return@drag
                                    }
                                }
                                onChange(old.copy(left = left, right = right, top = top, bottom = bottom))
                            }
                        }
                    }
                }
            },
        ) {
            drawIntoCanvas { how.draw(it.nativeCanvas, photo, size.width, size.height) }
            val a = Offset(how.left * size.width, how.top * size.height)
            val b = Offset(how.right * size.width, how.bottom * size.height)
            val shade = Color.Black.copy(alpha = if (tool == Tool.Crop) 0.62f else 1f)
            drawRect(shade, Offset.Zero, Size(size.width, a.y))
            drawRect(shade, Offset(0f, b.y), Size(size.width, size.height - b.y))
            drawRect(shade, Offset(0f, a.y), Size(a.x, b.y - a.y))
            drawRect(shade, Offset(b.x, a.y), Size(size.width - b.x, b.y - a.y))
            if (tool == Tool.Crop) {
                drawRect(Color(0xCCFFFFFF), a, Size(b.x - a.x, b.y - a.y), style = Stroke(1.dp.toPx()))
                for (i in 1..2) {
                    drawLine(Color(0x47FFFFFF), Offset(a.x + (b.x - a.x) * i / 3, a.y), Offset(a.x + (b.x - a.x) * i / 3, b.y))
                    drawLine(Color(0x47FFFFFF), Offset(a.x, a.y + (b.y - a.y) * i / 3), Offset(b.x, a.y + (b.y - a.y) * i / 3))
                }
                val long = 20.dp.toPx()
                val line = 4.dp.toPx()
                for ((x, sx) in listOf(a.x to 1f, b.x to -1f)) for ((y, sy) in listOf(a.y to 1f, b.y to -1f)) {
                    drawLine(White, Offset(x, y), Offset(x + long * sx, y), line, StrokeCap.Round)
                    drawLine(White, Offset(x, y), Offset(x, y + long * sy), line, StrokeCap.Round)
                }
            }
        }
    }
    Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 14.dp).heightIn(min = 190.dp).pane(RoundedCornerShape(30.dp)).padding(14.dp)) {
        when (tool) {
            Tool.Crop -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Words("Straighten", 13.sp, color = Soft, modifier = Modifier.width(82.dp))
                    Slide(how.angle, Modifier.weight(1f), "Straighten", -30f, 30f, 0f) { onChange(how.copy(angle = if (abs(it) < 0.6f) 0f else it)) }
                    Words("${Math.round(how.angle)}°", 13.sp, FontWeight.SemiBold, align = TextAlign.End, modifier = Modifier.width(40.dp))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(7.dp)) {
                    val turned = { by: Int -> onChange(how.copy(quarters = (how.quarters + by).mod(4), left = 0f, top = 0f, right = 1f, bottom = 1f, lines = emptyList())) }
                    RoundButton(Sign.Turn, "Turn right", side = 38.dp) { turned(1) }
                    RoundButton(Sign.Compare, "Mirror", side = 38.dp) { onChange(how.copy(mirrored = !how.mirrored)) }
                    for ((name, r) in Ratios) {
                        Chip(name, ratio == r) {
                            ratio = r
                            if (r > 0) {
                                val (fw, fh) = how.frame(photo.width, photo.height)
                                val own = fw.toFloat() / fh
                                val wide = if (r > own) 1f else r / own
                                val high = if (r > own) own / r else 1f
                                onChange(how.copy(left = (1 - wide) / 2, right = (1 + wide) / 2, top = (1 - high) / 2, bottom = (1 + high) / 2))
                            } else {
                                onChange(how.copy(left = 0f, top = 0f, right = 1f, bottom = 1f))
                            }
                        }
                    }
                }
            }
            Tool.Light -> {
                for ((name, value, put) in listOf<Triple<String, Float, (Float) -> Retouch>>(
                    Triple("Light", how.light) { how.copy(light = it) },
                    Triple("Contrast", how.contrast) { how.copy(contrast = it) },
                    Triple("Colour", how.colour) { how.copy(colour = it) },
                    Triple("Warmth", how.warmth) { how.copy(warmth = it) },
                )) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Words(name, 13.sp, color = Soft, modifier = Modifier.width(82.dp))
                        Slide(value, Modifier.weight(1f), name, -1f, 1f, 0f) { onChange(put(if (abs(it) < 0.03f) 0f else it)) }
                    }
                }
            }
            Tool.Pen -> {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceBetween) {
                    for (c in Inks) Box(Modifier.pressIcon("Colour") { ink = c }.size(38.dp).clip(if (c == ink) Blob.Cookie else CircleShape).background(Color(c)).then(if (c == ink) Modifier else Modifier.border(1.dp, Color(0x55FFFFFF), CircleShape)))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Words("Thickness", 13.sp, color = Soft, modifier = Modifier.width(82.dp))
                    Slide(thick, Modifier.weight(1f), "Thickness", 0.003f, 0.05f) { thick = it }
                }
            }
        }
        Box(Modifier.weight(1f, fill = false))
        Row(Modifier.fillMaxWidth()) { for (one in Tool.entries) Act(one.sign, one.label, Modifier.weight(1f), one == tool) { tool = one } }
    }
}
