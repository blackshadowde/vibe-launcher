// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.Found
import com.blackshadowde.foldo.Leftover
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Shares
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.sizeText
import java.io.File

// ---- searching

@Composable
fun SearchScreen(
    query: String,
    inside: Boolean,
    searching: Boolean,
    hits: List<Item>,
    edges: PaddingValues,
    onSearch: (String, Boolean) -> Unit,
    onMenu: (Item) -> Unit,
    onOpen: (Item, Rect?) -> Unit,
) = Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding())) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val tones = LocalTones.current
    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(58.dp).pane(CircleShape).padding(start = 20.dp, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        SignIcon(Sign.Search)
        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (query.isEmpty()) Words(if (inside) "Words inside files" else "Names of files and folders", 17.sp, color = Soft, lines = 1)
            BasicTextField(
                query,
                { onSearch(it, inside) },
                Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = type(17.sp, FontWeight.SemiBold),
                singleLine = true,
                cursorBrush = SolidColor(tones.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            )
        }
        if (query.isNotEmpty()) RoundButton(Sign.Close, "Clear") { onSearch("", inside) }
    }
    Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
        Chip("Names", !inside) { onSearch(query, false) }
        Chip("Inside files", inside) { onSearch(query, true) }
    }
    if (searching && hits.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(104.dp).clip(CircleShape).background(tones.accent), contentAlignment = Alignment.Center) { Melting(62.dp, tones.onAccent) }
            Words(if (inside) "Reading inside your files" else "Searching", 20.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 16.dp))
        }
    } else if (hits.isEmpty()) {
        Words(
            when {
                query.trim().length < 2 -> "Type at least two letters.\nWith ext:pdf or size:>10mb you can narrow it down."
                else -> "Nothing found"
            },
            15.sp,
            color = Soft,
            align = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 56.dp),
        )
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = edges.calculateBottomPadding())) {
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    if (searching) Melting(20.dp)
                    Words(countText(hits.size, "result"), 14.sp, color = Soft)
                }
            }
            items(hits, key = { it.path }) { item ->
                val spot = remember { Spot() }
                ItemRow(item, listOfNotNull(File(item.path).parentFile?.name, if (item.dir) null else sizeText(item.size)).joinToString(", "), Modifier.press(depth = 0.98f, onLong = { onMenu(item) }) { onOpen(item, spot.rect) }.spot(spot).padding(horizontal = 20.dp))
            }
        }
    }
}

// ---- cleaning up

@Composable
fun CleanScreen(
    shares: Shares,
    cover: ImageBitmap?,
    found: Map<Leftover, Found>,
    looking: Boolean,
    edges: PaddingValues,
    onOpen: (Leftover, Rect?) -> Unit,
    onAgain: () -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges, horizontalAlignment = Alignment.CenterHorizontally) {
    item {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Words("Clean up", 34.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.weight(1f))
        }
    }
    item { Blobs(shares, cover) }
    item {
        Column(Modifier.padding(horizontal = 14.dp).widthIn(max = 620.dp).fillMaxWidth().pane(RoundedCornerShape(30.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Title("Safe to review", Modifier.weight(1f))
                if (looking) Melting(22.dp)
            }
            Line(Sign.Copy, Mint, Leftover.Duplicates, found, "The same file more than once", onOpen)
            Line(Sign.Paper, Violet, Leftover.Large, found, "100 MB and more", onOpen)
            Line(Sign.Folder, Amber, Leftover.Empty, found, "With nothing in them", onOpen)
            Line(Sign.Trash, Coral, Leftover.Trash, found, "Emptied after 30 days", onOpen)
            Gap(8.dp)
            WideButton(if (looking) "Looking through your files" else "Look again", Modifier.fillMaxWidth(), strong = !looking, busy = looking) { if (!looking) onAgain() }
        }
    }
}

@Composable
private fun Line(
    sign: Sign,
    color: Color,
    what: Leftover,
    found: Map<Leftover, Found>,
    note: String,
    onOpen: (Leftover, Rect?) -> Unit,
) {
    val spot = remember { Spot() }
    val got = found[what]
    val count = got?.groups?.sumOf { it.size } ?: 0
    Row(Modifier.press(depth = 0.98f) { if (count > 0) onOpen(what, spot.rect) }.spot(spot).fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(Blob.Cookie).background(color), contentAlignment = Alignment.Center) { SignIcon(sign, 21.dp, Color(0xFF16222A)) }
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Words(what.title, 15.sp, FontWeight.SemiBold, lines = 1)
            Words(if (got == null) note else if (count == 0) "Nothing here" else countText(count, "item"), 13.sp, color = Soft, lines = 1)
        }
        if (got != null && count > 0) Words(if (what == Leftover.Empty) "$count" else sizeText(got.bytes), 17.sp, FontWeight.ExtraBold)
    }
}

/** What takes the room, as shapes: the more, the larger. */
@Composable
private fun Blobs(
    shares: Shares,
    cover: ImageBitmap?,
) = BoxWithConstraints(Modifier.widthIn(max = 460.dp).fillMaxWidth().height(330.dp)) {
    val all =
        listOf(
            Triple("Photos", shares.photos, 0),
            Triple("Videos", shares.videos, 1),
            Triple("Apps and more", shares.rest, 2),
            Triple("Music", shares.music, 3),
        ).sortedByDescending { it.second }
    val most = all[0].second.coerceAtLeast(1)
    // The area shows the size, but never so small that it can't be read.
    val sides = all.map { (kotlin.math.sqrt(it.second.toDouble() / most) * 204).dp.coerceIn(100.dp, 204.dp) }
    val w = maxWidth
    val middles = listOf(0.29f to 108.dp, 0.75f to 82.dp, 0.76f to 226.dp, 0.36f to 262.dp)
    val shapes = listOf(Blob.Cookie12, Blob.Burst, Blob.Clover, Blob.Pentagon)
    val colors = listOf(Color(0xFF2E7F94) to White, Color(0xFFC9B4FF) to Color(0xFF26105E), Color(0xFFFFCF73) to Color(0xFF422500), Color(0xFFFF9D87) to Color(0xFF4A120A))
    val limits = listOf(204.dp, 156.dp, 138.dp, 118.dp)
    all.forEachIndexed { i, (name, bytes, id) ->
        val side = minOf(sides[i], limits[i])
        val (x, y) = middles[i]
        val (paper, ink) = colors[id]
        Box(Modifier.offset(w * x - side / 2, y - side / 2).size(side).clip(shapes[i]).background(paper), contentAlignment = Alignment.Center) {
            val picture = cover.takeIf { id == 0 }
            if (picture != null) {
                Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color(0x59031E28)))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Words(sizeText(bytes), if (side > 170.dp) 28.sp else if (side > 130.dp) 21.sp else 17.sp, FontWeight.ExtraBold, if (picture != null) White else ink, lines = 1)
                Words(name, 13.sp, FontWeight.SemiBold, if (picture != null) White else ink, lines = 1)
            }
        }
    }
}

@Composable
fun ReviewScreen(
    what: Leftover,
    found: Found?,
    chosen: Set<String>,
    edges: PaddingValues,
    onBack: () -> Unit,
    onCopies: () -> Unit,
    onOpen: (Item) -> Unit,
    onChoose: (Item) -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges) {
    item {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { RoundButton(Sign.Back, "Back", onClick = onBack) }
        Words(what.title, 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 20.dp))
        Words(
            when (what) {
                Leftover.Duplicates -> "The oldest of each is most likely the original. One always stays."
                Leftover.Large -> "Tap to open, hold to choose"
                Leftover.Empty -> "They take no room, but they are in the way"
                Leftover.Trash -> "Put things back, or delete them for good"
            },
            15.sp,
            color = Soft,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (what == Leftover.Duplicates) WideButton("Choose all copies", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), strong = false) { onCopies() }
        Gap(6.dp)
    }
    if (found == null) {
        item { Row(Modifier.fillMaxWidth().padding(48.dp), Arrangement.Center) { Melting(56.dp) } }
    } else if (found.groups.isEmpty()) {
        item { Words("All tidy", 15.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(48.dp)) }
    }
    for ((g, group) in found?.groups.orEmpty().withIndex()) {
        if (what == Leftover.Duplicates) item(key = "g$g") { Words("${countText(group.size, "copy", "copies")}, ${sizeText(group[0].size)} each", 13.sp, FontWeight.SemiBold, LocalTones.current.accent, modifier = Modifier.padding(start = 20.dp, top = 14.dp)) }
        items(group, key = { it.path }) { item ->
            val place = File(item.path).parentFile?.name.orEmpty()
            ItemRow(
                item,
                if (what == Leftover.Trash) sizeText(item.size) else listOf(place, if (item.dir) "" else if (what == Leftover.Duplicates) dateText(item.modified) else sizeText(item.size)).filter { it.isNotEmpty() }.joinToString(", "),
                Modifier.press(depth = 0.98f, onLong = { onChoose(item) }) { if (chosen.isNotEmpty() || what != Leftover.Large) onChoose(item) else onOpen(item) }.padding(horizontal = 20.dp),
                item.path in chosen,
            )
        }
    }
}

// ---- photos

@Composable
fun LookScreen(
    photos: List<Item>,
    start: Int,
    edges: PaddingValues,
    onBack: () -> Unit,
    onShare: (Item) -> Unit,
    onOpen: (Item) -> Unit,
    onTrash: (Item) -> Unit,
) = Box(Modifier.fillMaxSize().background(Color.Black)) {
    val pages = rememberPagerState(start.coerceIn(0, photos.lastIndex)) { photos.size }
    var bars by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val behind = rememberBehind()
    HorizontalPager(pages, Modifier.fillMaxSize().seenBy(behind), key = { photos[it].path }, beyondViewportPageCount = 1, userScrollEnabled = !zoomed) { at ->
        Photo(photos[at], pages.currentPage == at, { bars = !bars }) { if (pages.currentPage == at) zoomed = it }
    }
    val now = photos[pages.currentPage.coerceIn(0, photos.lastIndex)]
    if (bars) {
        androidx.compose.runtime.CompositionLocalProvider(LocalBehind provides behind) {
            Row(Modifier.fillMaxWidth().padding(top = edges.calculateTopPadding() + 10.dp, start = 14.dp, end = 14.dp), Arrangement.spacedBy(10.dp)) {
                RoundButton(Sign.Back, "Back", side = 48.dp, frosted = true, onClick = onBack)
                Column(Modifier.weight(1f).height(48.dp).frosted(CircleShape).padding(horizontal = 20.dp), Arrangement.Center) {
                    Words(now.name, 14.sp, FontWeight.SemiBold, lines = 1)
                    Words("${dateText(now.modified)}, ${sizeText(now.size)}", 11.sp, color = Soft, lines = 1)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = edges.calculateBottomPadding() + 14.dp).widthIn(max = 420.dp).fillMaxWidth().frosted(RoundedCornerShape(30.dp)).padding(8.dp)) {
                Act(Sign.Share, "Share", Modifier.weight(1f)) { onShare(now) }
                Act(Sign.Edit, "Open with", Modifier.weight(1f)) { onOpen(now) }
                Act(Sign.Trash, "Trash", Modifier.weight(1f)) { onTrash(now) }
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

/** A sign with a word below, in a bar. */
@Composable
fun Act(
    sign: Sign,
    text: String,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    side: Dp = 23.dp,
    onClick: () -> Unit,
) = Column(
    modifier.press(onClick = onClick).height(54.dp).then(if (on) Modifier.pane(RoundedCornerShape(22.dp), 0.18f) else Modifier),
    Arrangement.Center,
    Alignment.CenterHorizontally,
) {
    SignIcon(sign, side)
    Words(text, 12.sp, if (on) FontWeight.SemiBold else FontWeight.Medium, lines = 1, modifier = Modifier.padding(top = 2.dp))
}
