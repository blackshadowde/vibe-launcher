// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.Device
import com.blackshadowde.foldo.Visit
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.sizeText
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.launch

@Composable
fun NearPage(
    app: AppState,
    items: List<Item>,
    edges: PaddingValues,
) {
    val near = app.nearby
    DisposableEffect(Unit) {
        near.open()
        onDispose { near.close() }
    }
    NearScreen(items, app.prefs.name, near.devices, near.link, near.visits, near.problem, edges, { app.back() }, {
        app.ask = Ask.Name("What others see", app.prefs.name, "Save", { if (it.isBlank()) "Type a name" else null }) {
            app.prefs.name = it.trim()
            near.close()
            near.open()
        }
    }, { near.send(items, it) }, { on -> if (on) near.showPage(items, true) else near.hidePage() }, { near.takeFiles(it) }) { app.copyText(it) }
}

private class Spots {
    var from = Offset.Zero
    val to = mutableStateMapOf<String, Offset>()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearScreen(
    items: List<Item>,
    name: String,
    devices: List<Device>,
    link: String?,
    visits: List<Visit>,
    problem: String?,
    edges: PaddingValues,
    onBack: () -> Unit,
    onName: () -> Unit,
    onSend: (Device) -> Unit,
    onPage: (Boolean) -> Unit,
    onTake: (Boolean) -> Unit,
    onCopy: (String) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    val scope = rememberCoroutineScope()
    val spots = remember { Spots() }
    val flight = remember { Animatable(0f) }
    var target by remember { mutableStateOf<Device?>(null) }
    var take by remember { mutableStateOf(true) }
    var own by remember { mutableStateOf(Offset.Zero) }
    Column(Modifier.fillMaxSize().onGloballyPositioned { own = it.positionInRoot() }.padding(top = edges.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(bottom = edges.calculateBottomPadding() + 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TopLine(if (items.isEmpty()) "Nearby" else "Send ${if (items.size == 1) items[0].name else countText(items.size, "item")}", onBack, note = "Seen as $name") { RoundButton(Sign.Edit, "Change the name") { onName() } }
        Column(Modifier.padding(horizontal = 16.dp).widthIn(max = 640.dp).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(32.dp)).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Title("Devices in this Wi-Fi", Modifier.weight(1f))
                    Melting(24.dp)
                }
                if (problem != null) Words(problem, 14.sp, color = Coral, modifier = Modifier.padding(top = 8.dp))
                if (devices.isEmpty()) {
                    Words("Phones and computers with Foldo, Obsidra or LocalSend show up here while they are looking, too.", 14.sp, color = Soft, modifier = Modifier.padding(vertical = 14.dp))
                } else {
                    FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(12.dp)) {
                        for (device in devices) {
                            val tint = tintOf(device.name)
                            Column(
                                Modifier
                                    .press("Send to ${device.name}") {
                                        if (items.isEmpty() || flight.isRunning) return@press
                                        target = device
                                        scope.launch {
                                            flight.snapTo(0f)
                                            flight.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
                                            flight.snapTo(0f)
                                            target = null
                                            onSend(device)
                                        }
                                    }.width(94.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Swells a little when the files arrive.
                                val swell = if (target == device) (flight.value - 0.8f).coerceAtLeast(0f) else 0f
                                Box(
                                    Modifier
                                        .size(74.dp)
                                        .graphicsLayer {
                                            scaleX = 1 + swell * 0.7f
                                            scaleY = 1 + swell * 0.7f
                                        }.onGloballyPositioned { spots.to[device.id] = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
                                        .clip(Blob.Cookie12)
                                        .background(tint),
                                    contentAlignment = Alignment.Center,
                                ) { SignIcon(if (device.kind == "mobile") Sign.Phone else Sign.Server, 30.dp, Color(0xFF16222A)) }
                                Words(device.name, 13.sp, FontWeight.SemiBold, lines = 2, align = TextAlign.Center, modifier = Modifier.padding(top = 7.dp))
                                if (device.model.isNotEmpty()) Words(device.model, 11.sp, color = Soft, lines = 1)
                            }
                        }
                    }
                }
                if (items.isNotEmpty()) {
                    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.onGloballyPositioned { spots.from = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }) { Pile(items, 58.dp) }
                        Column(Modifier.padding(start = 16.dp)) {
                            Words(if (devices.isEmpty()) "Ready to go" else "Tap a device to send", 15.sp, FontWeight.SemiBold)
                            Words("${countText(items.size, "item")}, ${sizeText(items.sumOf { it.size })}", 13.sp, color = Soft)
                        }
                    }
                }
            }
            if (items.isNotEmpty()) {
                Column(Modifier.padding(top = 12.dp).fillMaxWidth().pane(RoundedCornerShape(32.dp)).padding(18.dp)) {
                    Toggle("Page for any browser", link != null, note = "For devices without an app. Everyone in this Wi-Fi who has the link can open it, and it isn't encrypted.") { onPage(it) }
                    if (link != null) {
                        Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.Center) { QrCode(link, 210.dp) }
                        Words(link, 14.sp, FontWeight.SemiBold, align = TextAlign.Center, modifier = Modifier.press("Copy the link") { onCopy(link) }.fillMaxWidth().padding(vertical = 14.dp))
                        Toggle("Others may send files here", take) {
                            take = it
                            onTake(it)
                        }
                        for (visit in visits) {
                            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                SignIcon(Sign.Phone, 22.dp)
                                Column(Modifier.weight(1f)) {
                                    Words(visit.device, 15.sp, FontWeight.SemiBold, lines = 1)
                                    Words(if (visit.file == null) "Has the page open" else (if (visit.incoming) "Sends " else "Gets ") + visit.file, 13.sp, color = Soft, lines = 1)
                                    if (visit.part != null) ThinBar(visit.part, Modifier.padding(top = 5.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                Words("Leave this page open to receive files. They go to Download, Foldo. To send something, choose files and take More, then Send nearby.", 14.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
            }
        }
    }
    val to = target?.let { spots.to[it.id] }
    if (to != null && flight.value > 0f) {
        // Drawn out towards the device while it gets faster, and swallowed at the end.
        val t = flight.value
        val at = spots.from + (to - spots.from) * t - own
        Box(
            Modifier.offset { IntOffset((at.x - 29.dp.toPx()).toInt(), (at.y - 29.dp.toPx() - kotlin.math.sin(t * Math.PI).toFloat() * 46.dp.toPx()).toInt()) }.graphicsLayer {
                val small = 1 - t * t * 0.86f
                scaleX = small * (1 - kotlin.math.sin(t * Math.PI).toFloat() * 0.22f)
                scaleY = small * (1 + kotlin.math.sin(t * Math.PI).toFloat() * 0.4f)
                alpha = ((1 - t) * 8).coerceIn(0f, 1f)
            },
        ) { Pile(items, 58.dp) }
    }
}

/** The first few things, one half behind the other. */
@Composable
private fun Pile(
    items: List<Item>,
    side: Dp,
) = Box(Modifier.size(side)) {
    items.take(3).reversed().forEachIndexed { i, item ->
        val back = minOf(items.size, 3) - 1 - i
        Box(
            Modifier.size(side).graphicsLayer {
                rotationZ = back * 9f
                translationX = back * 7.dp.toPx()
                scaleX = 1 - back * 0.07f
                scaleY = 1 - back * 0.07f
            },
            contentAlignment = Alignment.Center,
        ) { if (item.dir) FolderIcon(tintOf(item.name), null, side) else Picture(item, Modifier.fillMaxSize(), 17.dp, big = true) }
    }
}

/** A QR code with round dots, dark on light so that every camera reads it. */
@Composable
fun QrCode(
    text: String,
    side: Dp,
) {
    val code = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)) }
    Canvas(Modifier.size(side).clip(RoundedCornerShape(26.dp)).background(Color.White).padding(18.dp).semantics { contentDescription = "QR code with the link" }) {
        val n = code.width
        val cell = size.width / n
        val ink = Color(0xFF15161C)
        fun eye(x: Int, y: Int) = x < 7 && y < 7 || x >= n - 7 && y < 7 || x < 7 && y >= n - 7
        for (x in 0 until n) for (y in 0 until n) if (code[x, y] && !eye(x, y)) drawCircle(ink, cell * 0.47f, Offset((x + 0.5f) * cell, (y + 0.5f) * cell))
        for ((x, y) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            val at = Offset(x * cell, y * cell)
            drawRoundRect(ink, at, Size(cell * 7, cell * 7), CornerRadius(cell * 2.1f))
            drawRoundRect(Color.White, at + Offset(cell, cell), Size(cell * 5, cell * 5), CornerRadius(cell * 1.4f))
            drawRoundRect(ink, at + Offset(cell * 2, cell * 2), Size(cell * 3, cell * 3), CornerRadius(cell))
        }
    }
}
