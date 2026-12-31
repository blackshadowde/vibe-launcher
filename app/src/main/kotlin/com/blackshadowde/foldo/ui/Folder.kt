// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.sizeText

/** The inside of a folder, of an archive, or everything of one kind. */
data class FolderView(
    val title: String,
    val items: List<Item>?,
    val problem: String? = null,
    val chosen: Set<String> = emptySet(),
    val rows: Boolean = false,
    /** A large picture at the top. */
    val hero: ImageBitmap? = null,
    val archive: Boolean = false,
    val canChange: Boolean = true,
    val order: String = "",
    val wide: Int = 3,
)

interface FolderActions {
    fun back()

    fun open(
        item: Item,
        from: Rect?,
    )

    fun choose(item: Item)

    fun more()

    fun sort()

    fun look(rows: Boolean)

    fun extract()
}

private val Hero = 300.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderScreen(
    view: FolderView,
    actions: FolderActions,
    edges: PaddingValues,
) {
    val items = view.items
    val folders = remember(items) { items.orEmpty().filter { it.dir } }
    val files = remember(items) { items.orEmpty().filter { !it.dir } }
    // Mostly photos: they need no names.
    val gallery = remember(files) { files.isNotEmpty() && files.count { it.kind == Kind.Photo || it.kind == Kind.Video } > files.size * 0.7f }
    val choosing = view.chosen.isNotEmpty()
    val state = rememberLazyGridState()
    val far by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 420 } }
    val touch = { item: Item, from: Rect? -> if (choosing) actions.choose(item) else actions.open(item, from) }
    // The buttons only see the list. A panel that saw itself would never finish drawing.
    val list = rememberBehind()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(view.wide), Modifier.fillMaxSize().seenBy(list), state, contentPadding = PaddingValues(bottom = edges.calculateBottomPadding())) {
            whole("head") { Head(view, folders.size, files, actions, edges) }
            when {
                view.problem != null -> whole("problem") { Note(view.problem) }
                items == null -> whole("wait") { Row(Modifier.fillMaxWidth().padding(56.dp), Arrangement.Center) { Melting(60.dp) } }
                items.isEmpty() -> whole("empty") { Note("Nothing in here yet") }
            }
            if (view.rows) {
                items(folders + files, key = { it.path }, span = { GridItemSpan(if (view.wide > 5) maxLineSpan / 2 else maxLineSpan) }) { item ->
                    val spot = remember { Spot() }
                    ItemRow(item, noteOf(item), Modifier.press(depth = 0.98f, onLong = { actions.choose(item) }) { touch(item, spot.rect) }.spot(spot).animateItem().padding(horizontal = 20.dp), if (choosing) item.path in view.chosen else null)
                }
            } else {
                items(folders, key = { it.path }) { item -> FolderCell(item, null, null, Modifier.animateItem(), if (choosing) item.path in view.chosen else null, { actions.choose(item) }) { touch(item, it) } }
                if (folders.isNotEmpty() && files.isNotEmpty()) whole("between") { Gap(8.dp) }
                items(files, key = { it.path }) { item -> FileCell(item, gallery, if (choosing) item.path in view.chosen else null, Modifier.animateItem(), { actions.choose(item) }) { touch(item, it) } }
            }
        }
        CompositionLocalProvider(LocalBehind provides list) { TopButtons(view, far, actions, Modifier.padding(top = edges.calculateTopPadding())) }
    }
}

private fun noteOf(item: Item) = if (item.dir) dateText(item.modified).ifEmpty { "Folder" } else listOf(sizeText(item.size), dateText(item.modified)).filter { it.isNotEmpty() }.joinToString(", ")

@Composable
private fun TopButtons(
    view: FolderView,
    far: Boolean,
    actions: FolderActions,
    modifier: Modifier,
) = Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    RoundButton(Sign.Back, "Back", frosted = true) { actions.back() }
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        if (far) {
            Box(Modifier.frosted(androidx.compose.foundation.shape.CircleShape).padding(horizontal = 18.dp, vertical = 11.dp)) { Words(view.title, 15.sp, FontWeight.SemiBold, lines = 1) }
        }
    }
    if (view.canChange || view.archive) RoundButton(Sign.More, "More", frosted = true) { actions.more() }
}

@Composable
private fun Head(
    view: FolderView,
    folders: Int,
    files: List<Item>,
    actions: FolderActions,
    edges: PaddingValues,
) = Box(Modifier.fillMaxWidth()) {
    if (view.hero != null) {
        Image(
            view.hero,
            null,
            Modifier
                .fillMaxWidth()
                .height(Hero)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // Melts into the page below.
                    drawRect(Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                },
            contentScale = ContentScale.Crop,
        )
    }
    Column(Modifier.fillMaxWidth().padding(top = if (view.hero != null) Hero - 104.dp else edges.calculateTopPadding() + 72.dp, start = 20.dp, end = 12.dp, bottom = 10.dp)) {
        Words(view.title, 34.sp, FontWeight.ExtraBold, lines = 2)
        val bytes = remember(files) { files.sumOf { it.size } }
        val parts = listOfNotNull(if (folders > 0) countText(folders, "folder") else null, if (files.isNotEmpty()) countText(files.size, "file") else null, if (bytes > 0) sizeText(bytes) else null)
        if (view.items != null && parts.isNotEmpty()) Words(parts.joinToString(", "), 15.sp, lines = 1, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (view.archive) {
                WideButton("Extract all", Modifier.padding(end = 8.dp, top = 4.dp, bottom = 4.dp)) { actions.extract() }
                Box(Modifier.weight(1f))
            } else {
                Row(Modifier.press { actions.sort() }.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(view.order, 14.sp, FontWeight.SemiBold)
                    GapWide(5.dp)
                    SignIcon(Sign.Down, 15.dp)
                }
                Box(Modifier.weight(1f))
            }
            Box(Modifier.press("Change the view") { actions.look(!view.rows) }.padding(10.dp)) { SignIcon(if (view.rows) Sign.Tiles else Sign.Rows, 22.dp) }
        }
    }
}

@Composable
private fun Note(text: String) = Words(text, 15.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp))

@Composable
private fun FileCell(
    item: Item,
    gallery: Boolean,
    chosen: Boolean?,
    modifier: Modifier,
    onLong: () -> Unit,
    onOpen: (Rect?) -> Unit,
) {
    val spot = remember { Spot() }
    val shrink by androidx.compose.animation.core.animateFloatAsState(if (chosen == true) 0.9f else 1f, label = "chosen")
    Column(modifier.press(onLong = onLong) { onOpen(spot.rect) }.padding(3.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.spot(spot).padding(if (gallery) 0.dp else 5.dp)) {
            Picture(
                item,
                Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer {
                    scaleX = shrink
                    scaleY = shrink
                },
                if (gallery) 18.dp else 20.dp,
                big = true,
            )
            if (chosen != null) Tick(chosen, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
        if (!gallery) Words(item.name, 13.sp, FontWeight.Medium, lines = 2, align = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
    }
}
