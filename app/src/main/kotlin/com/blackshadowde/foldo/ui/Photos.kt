// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Doing
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.Task
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Pictures
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

// ---- looking at photos

@Composable
fun LookScreen(
    photos: List<Item>,
    start: Int,
    edges: PaddingValues,
    onBack: () -> Unit,
    onShare: (Item) -> Unit,
    onEdit: (Item) -> Unit,
    onMore: (Item) -> Unit,
    /** One after the other, by itself. */
    slides: Boolean = false,
    onSlidesEnd: () -> Unit = {},
    onTrash: (Item) -> Unit,
) = Box(Modifier.fillMaxSize().background(Color.Black)) {
    val pages = rememberPagerState(start.coerceIn(0, photos.lastIndex)) { photos.size }
    var bars by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val behind = rememberBehind()
    LaunchedEffect(slides) {
        if (!slides) return@LaunchedEffect
        bars = false
        while (true) {
            delay(3800)
            if (pages.currentPage == photos.lastIndex) pages.scrollToPage(0) else pages.animateScrollToPage(pages.currentPage + 1)
        }
    }
    HorizontalPager(pages, Modifier.fillMaxSize().seenBy(behind), key = { photos[it].path }, beyondViewportPageCount = 1, userScrollEnabled = !zoomed) { at ->
        Photo(photos[at], pages.currentPage == at, {
            if (slides) onSlidesEnd()
            bars = !bars
        }) { if (pages.currentPage == at) zoomed = it }
    }
    val now = photos[pages.currentPage.coerceIn(0, photos.lastIndex)]
    if (bars) {
        CompositionLocalProvider(LocalBehind provides behind) {
            Row(Modifier.fillMaxWidth().padding(top = edges.calculateTopPadding() + 10.dp, start = 14.dp, end = 14.dp), Arrangement.spacedBy(10.dp)) {
                RoundButton(Sign.Back, "Back", side = 48.dp, frosted = true, onClick = onBack)
                Column(Modifier.weight(1f).height(48.dp).frosted(CircleShape).padding(horizontal = 20.dp), Arrangement.Center) {
                    Words(now.name, 14.sp, FontWeight.SemiBold, lines = 1)
                    Words("${dateText(now.modified)}, ${sizeText(now.size)}", 11.sp, color = Soft, lines = 1)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = edges.calculateBottomPadding() + 14.dp).widthIn(max = 420.dp).fillMaxWidth().frosted(RoundedCornerShape(30.dp)).padding(8.dp)) {
                Act(Sign.Share, "Share", Modifier.weight(1f)) { onShare(now) }
                Act(Sign.Edit, "Edit", Modifier.weight(1f)) { onEdit(now) }
                Act(Sign.Trash, "Trash", Modifier.weight(1f)) { onTrash(now) }
                Act(Sign.More, "More", Modifier.weight(1f)) { onMore(now) }
            }
        }
    }
}

@Composable
private fun Photo(
    item: Item,
    current: Boolean,
    onTap: () -> Unit,
    onZoom: (Boolean) -> Unit,
) {
    val thumbs = LocalThumbs.current
    val small = rememberThumb(item)
    var large by remember(item.path) { mutableStateOf<ImageBitmap?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(item.path) { large = thumbs?.large(item.file) }
    LaunchedEffect(current) {
        if (!current) {
            scale = 1f
            move = Offset.Zero
        }
    }
    LaunchedEffect(scale > 1f, current) { if (current) onZoom(scale > 1f) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            var lastTap = 0L
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false)
                var moved = false
                do {
                    val event = awaitPointerEvent()
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    if (event.changes.size > 1 || scale > 1f) {
                        if (zoom != 1f || pan.getDistance() > 1f) moved = true
                        scale = (scale * zoom).coerceIn(1f, 8f)
                        val most = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
                        move = Offset((move.x + pan.x).coerceIn(-most.x, most.x), (move.y + pan.y).coerceIn(-most.y, most.y))
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } else if (event.changes.any { (it.position - first.position).getDistance() > viewConfiguration.touchSlop }) {
                        moved = true
                    }
                } while (event.changes.any { it.pressed })
                if (!moved) {
                    val at = first.uptimeMillis
                    if (at - lastTap < 300) {
                        scale = if (scale > 1f) 1f else 2.6f
                        move = Offset.Zero
                        lastTap = 0
                    } else {
                        lastTap = at
                        onTap()
                    }
                }
            }
        },
    ) {
        val image = large ?: small
        if (image != null) {
            Image(
                image,
                item.name,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = move.x
                    translationY = move.y
                },
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Melting(56.dp) }
        }
    }
}

/** What can be done with a photo. */
fun photoMenu(
    app: AppState,
    item: Item,
    page: Page.Look,
): Menu {
    val turns = item.extension == "jpg" || item.extension == "jpeg"
    val at = page.photos.indexOfFirst { it.path == item.path }
    val next = page.photos.getOrNull(at + 1) ?: page.photos.getOrNull(at - 1)
    return Menu(
        item.name,
        listOfNotNull(
            Choice(Sign.Info, "Details and colours") { app.sheet { PictureSheet(app, item, it) } },
            Choice(Sign.Drop, "Pick a colour") { app.sheet { PickSheet(app, item, it) } },
            if (page.photos.size > 1) Choice(Sign.Play, "Slide show") { app.slides = true } else null,
            if (next != null) Choice(Sign.Compare, "Beside ${next.name}") { app.go(Page.Two(item, next)) } else null,
            if (turns) Choice(Sign.Turn, "Turn right, without loss") { app.change("turn", "file" to item.path, "clockwise" to true) { app.fresh(page) } } else null,
            Choice(Sign.Zip, "Convert and resize") { app.sheet { ConvertSheet(app, listOf(item), it) } },
            if (item.extension in setOf("jpg", "jpeg", "png", "webp")) Choice(Sign.Lock, "Take out place and camera") { app.change("strip", "file" to item.path) { if (it.isEmpty()) app.say("There was nothing personal in it") } } else null,
            Choice(Sign.Phone, "Send nearby") { app.go(Page.Near(listOf(item))) },
            Choice(Sign.Photos, "Use as wallpaper or contact photo") { app.useAs(item) },
            Choice(Sign.App, "Open with another app") { app.openOutside(item) },
        ),
    )
}

/** Everything about a photo: camera, size, its colours and how bright it is. */
@Composable
fun PictureSheet(
    app: AppState,
    item: Item,
    onClose: () -> Unit,
) = Column {
    SheetTitle(item.name, "${sizeText(item.size)}, ${dateText(item.modified)}")
    val got = asked(item) { Engine.run("colours", "file" to Pictures.plain(app, item).path, "count" to 7) }?.getOrNull()
    if (got != null) {
        val colours = got.getJSONArray("colours").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.getInt(0) to it.getDouble(1).toFloat() } } }
        Row(Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(20.dp))) { for ((rgb, part) in colours) Box(Modifier.weight(part.coerceAtLeast(0.07f)).fillMaxHeight().background(Color(0xFF000000 or rgb.toLong())).press(depth = 1f) { app.sheet { ColourSheet(app, rgb, "", it) } }) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 9.dp), Arrangement.spacedBy(8.dp)) {
            Chip("Copy the colours", false) { app.copyText(colours.joinToString("\n") { String.format("#%06X", it.first) }) }
            Chip("Save as a palette", false) {
                onClose()
                app.change("savePalette", "to" to beside(item, " colours", "gpl").path, "name" to item.name, "colours" to colours.map { it.first }) { app.say("The palette is beside the photo") }
            }
        }
        val counts = got.getJSONArray("counts").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { c -> FloatArray(c.length()) { n -> c.getDouble(n).toFloat() } } } }
        Histogram(counts, Modifier.padding(top = 16.dp).fillMaxWidth().height(96.dp))
    } else {
        Row(Modifier.fillMaxWidth().height(58.dp), Arrangement.Center, Alignment.CenterVertically) { Melting(34.dp) }
    }
    val facts by produceState<List<Pair<String, String>>>(emptyList(), item) { value = withContext(Dispatchers.IO) { runCatching { com.blackshadowde.foldo.data.photoFacts(item.file) }.getOrDefault(emptyList()) } }
    for ((name, value) in facts) Fact(name, value) { app.copyText(it) }
    Fact("Place", item.file.parent.orEmpty()) { app.copyText(it) }
    WideButton("Done", Modifier.padding(top = 10.dp).fillMaxWidth(), strong = false, onClick = onClose)
}

/** How often each brightness is there, for red, green and blue. */
@Composable
private fun Histogram(
    counts: List<FloatArray>,
    modifier: Modifier,
) = Canvas(modifier.clip(RoundedCornerShape(16.dp)).background(Color(0x40000000))) {
    val colors = listOf(Color(0xFFFF6B5E), Color(0xFF4FD07A), Color(0xFF5E9BFF))
    // The ends are often far above everything else, and would press the rest down.
    val most = counts.take(3).maxOfOrNull { c -> c.drop(2).dropLast(2).maxOrNull() ?: 1f }?.coerceAtLeast(1f) ?: 1f
    counts.take(3).forEachIndexed { i, c ->
        val path = Path().apply { moveTo(0f, size.height) }
        c.forEachIndexed { x, n -> path.lineTo(size.width * x / 255f, size.height * (1 - (n / most).coerceAtMost(1f) * 0.94f)) }
        path.lineTo(size.width, size.height)
        path.close()
        drawPath(path, colors[i].copy(alpha = 0.75f), blendMode = BlendMode.Screen)
    }
}

/** A magnifier over the photo that says which colour is under it. */
@Composable
fun PickSheet(
    app: AppState,
    item: Item,
    onClose: () -> Unit,
) = Column {
    val image by produceState<ImageBitmap?>(null, item) { value = app.thumbs.large(item.file, 1800) }
    val bitmap = remember(image) { image?.readable() }
    var at by remember { mutableStateOf<Offset?>(null) }
    var rgb by remember { mutableStateOf<Int?>(null) }
    var kept by remember { mutableStateOf(listOf<Int>()) }
    SheetTitle("Pick a colour", "Move your finger over the photo")
    val shown = image
    if (shown == null || bitmap == null) return@Column Waiting()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val ratio = shown.width.toFloat() / shown.height
        val h = minOf(maxWidth / ratio, 430.dp)
        val w = h * ratio
        Canvas(
            Modifier
                .align(Alignment.Center)
                .size(w, h)
                .clip(RoundedCornerShape(18.dp))
                .pointerInput(shown) {
                    awaitEachGesture {
                        val put = { p: Offset ->
                            val spot = Offset(p.x.coerceIn(0f, size.width - 1f), p.y.coerceIn(0f, size.height - 1f))
                            at = spot
                            rgb = bitmap.getPixel((spot.x / size.width * bitmap.width).toInt().coerceIn(0, bitmap.width - 1), (spot.y / size.height * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)) and 0xFFFFFF
                        }
                        put(awaitFirstDown().position)
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            put(event.changes[0].position)
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            drawImage(shown, IntOffset.Zero, IntSize(shown.width, shown.height), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            val spot = at ?: return@Canvas
            val r = 58.dp.toPx()
            // Above the finger, or below it at the top.
            val middle = Offset(spot.x.coerceIn(r, size.width - r), if (spot.y > r * 2.3f) spot.y - r * 1.5f else spot.y + r * 1.5f)
            val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(middle, r)) }
            val many = 11
            val x = (spot.x / size.width * shown.width).toInt()
            val y = (spot.y / size.height * shown.height).toInt()
            clipPath(circle) {
                val cell = r * 2 / many
                for (i in 0 until many) for (j in 0 until many) {
                    val px = x + i - many / 2
                    val py = y + j - many / 2
                    val c = if (px in 0 until bitmap.width && py in 0 until bitmap.height) Color(bitmap.getPixel(px, py)) else Color.Black
                    drawRect(c, Offset(middle.x - r + i * cell, middle.y - r + j * cell), Size(cell + 0.7f, cell + 0.7f))
                }
                drawRect(White, Offset(middle.x - cell / 2, middle.y - cell / 2), Size(cell, cell), style = Stroke(2.dp.toPx()))
            }
            drawPath(circle, White, style = Stroke(3.dp.toPx()))
        }
    }
    val now = rgb
    Row(Modifier.padding(top = 14.dp).fillMaxWidth().height(52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(Blob.Cookie).background(if (now == null) Color(0x33FFFFFF) else Color(0xFF000000 or now.toLong())))
        Words(if (now == null) "No colour yet" else String.format("#%06X", now), 19.sp, FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        if (now != null) Chip("Keep", false) { kept = (kept + now).distinct() }
        if (now != null) Chip("Copy", true) { app.copyText(String.format("#%06X", now)) }
    }
    if (kept.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { for (c in kept) Box(Modifier.press { app.sheet { ColourSheet(app, c, "", it) } }.size(38.dp).clip(CircleShape).background(Color(0xFF000000 or c.toLong())).border(1.dp, Color(0x55FFFFFF), CircleShape)) }
    WideButton("Done", Modifier.padding(top = 14.dp).fillMaxWidth(), strong = false, onClick = onClose)
}

/** Two photos that are made larger and moved together. */
@Composable
fun BesideScreen(
    left: Item,
    right: Item,
    edges: PaddingValues,
    onBack: () -> Unit,
) = Box(Modifier.fillMaxSize().background(Color.Black)) {
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    scale = (scale * event.calculateZoom()).coerceIn(1f, 12f)
                    val most = size.width * (scale - 1) / 2
                    val pan = event.calculatePan()
                    move = Offset((move.x + pan.x).coerceIn(-most, most), (move.y + pan.y).coerceIn(-most, most))
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        val wide = maxWidth > maxHeight
        val one: @Composable (Item, Modifier) -> Unit = { item, modifier ->
            val thumbs = LocalThumbs.current
            val small = rememberThumb(item)
            val image by produceState<ImageBitmap?>(null, item) { value = thumbs?.large(item.file) }
            Box(modifier.clipToBounds()) {
                val shown = image ?: small
                if (shown != null) {
                    Image(
                        shown,
                        item.name,
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = move.x
                            translationY = move.y
                        },
                        contentScale = ContentScale.Fit,
                    )
                }
                Box(Modifier.align(Alignment.BottomStart).padding(12.dp).padding(bottom = if (wide) edges.calculateBottomPadding() else 0.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 7.dp)) { Words("${item.name}, ${sizeText(item.size)}", 12.sp, FontWeight.SemiBold, lines = 1) }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(3.dp)) {
                one(left, Modifier.weight(1f).fillMaxHeight())
                one(right, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(3.dp)) {
                one(left, Modifier.weight(1f).fillMaxWidth())
                one(right, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
    Box(Modifier.padding(edges).padding(14.dp)) { RoundButton(Sign.Back, "Back", side = 48.dp, onClick = onBack) }
}

// ---- other formats

/** Many photos at once into another format or size. */
@Composable
fun ConvertSheet(
    app: AppState,
    items: List<Item>,
    onClose: () -> Unit,
) = Column {
    var end by remember { mutableStateOf("jpg") }
    var side by remember { mutableStateOf(0) }
    var quality by remember { mutableFloatStateOf(0.88f) }
    var keep by remember { mutableStateOf(false) }
    var sign by remember { mutableStateOf("") }
    SheetTitle("Convert ${if (items.size == 1) items[0].name else countText(items.size, "photo")}", "The originals stay as they are")
    Pick(listOf("jpg", "png", "webp", "pdf"), end, { it.uppercase() }) { end = it }
    Gap(12.dp)
    Pick(listOf(0, 3840, 1920, 1280, 720), side, { if (it == 0) "Full size" else "$it pixels" }) { side = it }
    if (end == "jpg" || end == "webp") {
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Words("Quality", 14.sp, color = Soft, modifier = Modifier.padding(end = 8.dp))
            Slide(quality, Modifier.weight(1f), "Quality", 0.3f) { quality = it }
            Words("${(quality * 100).toInt()}", 14.sp, FontWeight.SemiBold)
        }
    }
    Gap(8.dp)
    Input(sign, "Words in the corner, if you want some") { sign = it }
    if (end != "pdf") Toggle("Keep date, place and camera", keep) { keep = it }
    SheetEnd("Convert", onClose) {
        onClose()
        app.chosen = emptyMap()
        app.work.add(
            Task(Doing.Convert, items, items[0].file.parent, json(), own = { task ->
                val made = ArrayList<String>()
                if (end == "pdf") {
                    val to = freeName(File(items[0].file.parentFile, (if (items.size == 1) items[0].name.substringBeforeLast('.') else items[0].file.parentFile?.name ?: "Photos") + ".pdf"))
                    Pictures.pdf(items.map { it.file }, to, if (side == 0) 2400 else side) { task.show(it) { items[0].name } }
                    made += to.path
                } else {
                    items.forEachIndexed { i, item ->
                        if (task.stopped) return@forEachIndexed
                        task.show(i.toFloat() / items.size) { item.name }
                        val to = freeName(File(item.file.parentFile, "${item.name.substringBeforeLast('.')}${if (side > 0) " $side" else ""}.$end"))
                        Pictures.convert(item.file, to, side, quality, keep, sign.trim())
                        made += to.path
                    }
                }
                json("made" to made)
            }) { app.changed(it) },
        )
    }
}
