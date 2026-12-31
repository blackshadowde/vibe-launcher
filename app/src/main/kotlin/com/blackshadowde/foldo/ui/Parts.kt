// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A field to type in, with a [hint] while it is empty. */
@Composable
fun Input(
    value: String,
    hint: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    number: Boolean = false,
    lines: Int = 1,
    focus: Boolean = false,
    sign: Sign? = null,
    end: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    val asks = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    if (focus) LaunchedEffect(Unit) { runCatching { asks.requestFocus() } }
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x1FFFFFFF)).padding(start = 16.dp, end = if (end == null) 16.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sign != null) {
            SignIcon(sign, 20.dp, Soft)
            GapWide(12.dp)
        }
        Box(Modifier.weight(1f).padding(vertical = 13.dp)) {
            if (value.isEmpty()) Words(hint, 16.sp, color = Soft, lines = lines)
            BasicTextField(
                value,
                onChange,
                Modifier.fillMaxWidth().focusRequester(asks).semantics { contentDescription = hint },
                textStyle = type(16.sp, FontWeight.SemiBold),
                singleLine = lines == 1,
                maxLines = lines,
                cursorBrush = SolidColor(LocalTones.current.accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else if (number) KeyboardType.Number else KeyboardType.Text, imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default),
                keyboardActions =
                    KeyboardActions(onDone = {
                        keyboard?.hide()
                        onDone?.invoke()
                    }),
            )
        }
        end?.invoke()
    }
}

/** On or off. */
@Composable
fun Toggle(
    text: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    note: String? = null,
    onChange: (Boolean) -> Unit,
) {
    val tones = LocalTones.current
    val ground by animateColorAsState(if (on) tones.accent else Color(0x33FFFFFF), label = "ground")
    val at by animateDpAsState(if (on) 21.dp else 3.dp, spring(0.7f, 700f), label = "knob")
    Row(modifier.press(depth = 0.98f) { onChange(!on) }.semantics { stateDescription = if (on) "On" else "Off" }.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Words(text, 15.sp, FontWeight.SemiBold)
            if (note != null) Words(note, 13.sp, color = Soft)
        }
        Box(Modifier.size(46.dp, 28.dp).clip(CircleShape).background(ground)) { Box(Modifier.offset(at, 3.dp).size(22.dp).clip(CircleShape).background(if (on) tones.onAccent else White)) }
    }
}

/** One of several, as chips that wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Pick(
    all: List<T>,
    now: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onPick: (T) -> Unit,
) = FlowRow(modifier, Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) { for (one in all) Chip(label(one), one == now) { onPick(one) } }

/** A value between two others. A thin line with a round knob. */
@Composable
fun Slide(
    value: Float,
    modifier: Modifier = Modifier,
    label: String = "",
    from: Float = 0f,
    to: Float = 1f,
    /** The line is filled from here: from the middle for things that go both ways. */
    origin: Float = from,
    onDone: () -> Unit = {},
    onChange: (Float) -> Unit,
) {
    val color = LocalTones.current.accent
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    var held by remember { mutableStateOf(false) }
    val knob by animateDpAsState(if (held) 11.dp else 7.5.dp, label = "knob")
    Canvas(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(from, to), from..to)
                setProgress {
                    change(it.coerceIn(from, to))
                    done()
                    true
                }
            }.pointerInput(from, to) {
                val put = { x: Float -> change(from + (to - from) * ((x - 11.dp.toPx()) / (size.width - 22.dp.toPx())).coerceIn(0f, 1f)) }
                awaitEachGesture {
                    val first = awaitFirstDown()
                    held = true
                    put(first.position.x)
                    drag(first.id) {
                        it.consume()
                        put(it.position.x)
                    }
                    held = false
                    done()
                }
            },
    ) {
        val edge = 11.dp.toPx()
        val line = 4.dp.toPx()
        val room = size.width - edge * 2
        val part = { v: Float -> edge + room * if (to > from) ((v - from) / (to - from)).coerceIn(0f, 1f) else 0f }
        val y = size.height / 2
        val round = androidx.compose.ui.geometry.CornerRadius(line / 2)
        drawRoundRect(Color(0x38FFFFFF), Offset(edge, y - line / 2), Size(room, line), round)
        val a = part(origin)
        val b = part(value)
        drawRoundRect(color, Offset(minOf(a, b), y - line / 2), Size(kotlin.math.abs(b - a), line), round)
        drawCircle(color, knob.toPx(), Offset(b, y))
    }
}

/** A name and what it is, below each other. A tap copies it. */
@Composable
fun Fact(
    name: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    onCopy: ((String) -> Unit)? = null,
) = Column((if (onCopy != null) modifier.press("Copy", 0.98f) { onCopy(value) } else modifier).fillMaxWidth().padding(vertical = 7.dp)) {
    if (name.isNotEmpty()) Words(name, 13.sp, color = Soft)
    if (mono) {
        androidx.compose.foundation.text.BasicText(value, style = type(13.sp).copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
    } else {
        Words(value, 15.sp, FontWeight.SemiBold)
    }
}

/** The title of a sheet. */
@Composable
fun SheetTitle(
    text: String,
    note: String? = null,
) = Column(Modifier.padding(bottom = 14.dp)) {
    Words(text, 20.sp, FontWeight.ExtraBold, lines = 2)
    if (note != null) Words(note, 14.sp, color = Soft, lines = 3, modifier = Modifier.padding(top = 2.dp))
}

/** A page with a way back and a title, for everything that is no folder. */
@Composable
fun TopLine(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
    ends: @Composable RowScope.() -> Unit = {},
) = Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    RoundButton(Sign.Back, "Back", onClick = onBack)
    Column(Modifier.weight(1f).padding(start = 4.dp)) {
        Words(title, 17.sp, FontWeight.ExtraBold, lines = 1)
        if (note != null) Words(note, 13.sp, color = Soft, lines = 1)
    }
    ends()
}
