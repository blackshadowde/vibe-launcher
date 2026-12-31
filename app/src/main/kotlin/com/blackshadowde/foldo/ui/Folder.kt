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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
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
import com.blackshadowde.foldo.data.View
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.data.sortedAs

/** The inside of a folder, of an archive, or everything of one kind. */
data class FolderView(
    val title: String,
    val items: List<Item>?,
    val problem: String? = null,
    val chosen: Set<String> = emptySet(),
    val look: View = View.Tiles,
    val groups: List<Pair<String, List<Item>>>? = null,
    /** What the names have to have; null while nobody filters. */
    val filter: String? = null,
    /** The folders from the drive down to this one, for columns. */
    val above: List<Item> = emptyList(),
    /** Files of different folders, so each one says where it is. */
    val mixed: Boolean = false,
    /** A large picture at the top. */
    val hero: ImageBitmap? = null,
    val archive: Boolean = false,
    val canChange: Boolean = true,
    val order: String = "",
    val wide: Int = 3,
    /** Larger cells than usual when above 0, smaller ones below. */
    val cell: Int = 0,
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

    fun look()

    fun filter(text: String?) {}

    fun menu(item: Item) {}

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
    if (view.look == View.Columns && view.above.isNotEmpty() && view.filter == null) return ColumnsScreen(view, actions, edges)
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(view.wide), Modifier.fillMaxSize().seenBy(list), state, contentPadding = PaddingValues(bottom = edges.calculateBottomPadding())) {
            whole("head") { Head(view, folders.size, files, actions, edges) }
            when {
                view.problem != null -> whole("problem") { Note(view.problem) }
                items == null -> whole("wait") { Row(Modifier.fillMaxWidth().padding(56.dp), Arrangement.Center) { Melting(60.dp) } }
                items.isEmpty() -> whole("empty") { Note(if (view.filter.isNullOrBlank()) "Nothing in here yet" else "No name here has this in it") }
            }
            val flat = view.look != View.Tiles
            for ((title, all) in view.groups ?: listOf("" to (folders + files))) {
                if (title.isNotEmpty()) whole("g$title") { Title(title, Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp)) }
                if (flat) {
                    val small = view.look == View.Compact
                    val half = view.wide > 5 || (small && view.wide > 2)
                    items(all, key = { it.path }, span = { GridItemSpan(if (half) maxLineSpan / 2 else maxLineSpan) }) { item ->
                        val spot = remember { Spot() }
                        val touched = Modifier.press(depth = 0.98f, onLong = { actions.choose(item) }) { touch(item, spot.rect) }.spot(spot).animateItem()
                        if (small) SmallRow(item, touched, if (choosing) item.path in view.chosen else null) else ItemRow(item, noteOf(item, view.mixed), touched.padding(horizontal = 20.dp), if (choosing) item.path in view.chosen else null, end = { Dots(LocalApp.current, item.path) })
                    }
                } else {
                    val inside = if (view.groups == null) folders else all.filter { it.dir }
                    val rest = if (view.groups == null) files else all.filter { !it.dir }
                    val icon = if (view.wide <= 2 && view.cell > 0) 96.dp else if (view.cell > 0) 82.dp else if (view.cell < 0) 52.dp else 68.dp
                    items(inside, key = { it.path }) { item -> FolderCell(item, null, null, Modifier.animateItem(), if (choosing) item.path in view.chosen else null, icon, { actions.choose(item) }) { touch(item, it) } }
                    if (inside.isNotEmpty() && rest.isNotEmpty()) whole("between$title") { Gap(8.dp) }
                    items(rest, key = { it.path }) { item -> FileCell(item, gallery, if (choosing) item.path in view.chosen else null, Modifier.animateItem(), { actions.choose(item) }) { touch(item, it) } }
                }
            }
        }
        CompositionLocalProvider(LocalBehind provides list) { TopButtons(view, far, actions, Modifier.padding(top = edges.calculateTopPadding())) }
    }
}

private fun noteOf(item: Item, place: Boolean = false) = if (place) listOf(item.file.parentFile?.name.orEmpty(), sizeText(item.size)).filter { it.isNotEmpty() }.joinToString(", ") else if (item.dir) dateText(item.modified).ifEmpty { "Folder" } else listOf(sizeText(item.size), dateText(item.modified)).filter { it.isNotEmpty() }.joinToString(", ")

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
    RoundButton(Sign.More, "More", frosted = true) { actions.more() }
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
            if (!view.archive) Box(Modifier.pressIcon("Filter by name") { actions.filter(if (view.filter == null) "" else null) }.padding(10.dp)) { SignIcon(Sign.Filter, 22.dp) }
            Box(Modifier.pressIcon("Change the view") { actions.look() }.padding(10.dp)) { SignIcon(signOf(view.look), 22.dp) }
        }
        if (view.filter != null) {
            Input(view.filter, "Part of the name, or *.jpg", Modifier.padding(end = 8.dp, top = 2.dp), focus = view.filter.isEmpty(), sign = Sign.Filter, end = { Box(Modifier.pressIcon("Close") { actions.filter(null) }.padding(12.dp)) { SignIcon(Sign.Close, 18.dp) } }) { actions.filter(it) }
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
            Dots(LocalApp.current, item.path, Modifier.align(Alignment.BottomStart).padding(7.dp))
            if (chosen != null) Tick(chosen, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
        if (!gallery) Words(item.name, 13.sp, FontWeight.Medium, lines = 2, align = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
    }
}

fun signOf(view: View): Sign =
    when (view) {
        View.Tiles -> Sign.Tiles
        View.Rows -> Sign.Rows
        View.Compact -> Sign.Small
        View.Columns -> Sign.Columns
    }

/** A line in a compact list. */
@Composable
private fun SmallRow(
    item: Item,
    modifier: Modifier,
    chosen: Boolean?,
) = Row(modifier.fillMaxWidth().height(46.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    if (item.dir) FolderIcon(tintFor(item), null, 28.dp) else Picture(item, Modifier.size(30.dp), 9.dp)
    Words(item.name, 14.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
    Dots(LocalApp.current, item.path)
    if (chosen != null) Tick(chosen)
}

/** The folders from the drive down, each in a column of its own. For wide screens. */
@Composable
private fun ColumnsScreen(
    view: FolderView,
    actions: FolderActions,
    edges: PaddingValues,
) = Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding())) {
    TopLine(view.title, { actions.back() }) {
        RoundButton(Sign.Columns, "Change the view") { actions.look() }
        RoundButton(Sign.More, "More") { actions.more() }
    }
    val far = androidx.compose.foundation.rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(view.above.size, far.maxValue) { far.animateScrollTo(far.maxValue) }
    Row(Modifier.weight(1f).horizontalScroll(far).padding(horizontal = 12.dp)) {
        view.above.forEachIndexed { i, folder ->
            val last = i == view.above.lastIndex
            val next = view.above.getOrNull(i + 1)
            val rows = if (last) view.items else rememberListing(folder)
            LazyColumn(Modifier.width(280.dp).fillMaxHeight().padding(horizontal = 4.dp).pane(RoundedCornerShape(24.dp), 0.07f), contentPadding = PaddingValues(vertical = 8.dp)) {
                if (rows == null) item { Row(Modifier.fillMaxWidth().padding(30.dp), Arrangement.Center) { Melting(40.dp) } }
                items(rows.orEmpty(), key = { it.path }) { item ->
                    val on = item.path == next?.path
                    val chosen = if (view.chosen.isNotEmpty() && last) item.path in view.chosen else null
                    Row(
                        Modifier.padding(horizontal = 6.dp).then(if (on) Modifier.pane(RoundedCornerShape(15.dp), 0.2f) else Modifier).press(depth = 0.98f, onLong = { if (last) actions.choose(item) }) { if (chosen != null) actions.choose(item) else actions.open(item, null) }.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
                        Arrangement.spacedBy(11.dp),
                        Alignment.CenterVertically,
                    ) {
                        if (item.dir) FolderIcon(tintFor(item), null, 30.dp) else Picture(item, Modifier.size(32.dp), 10.dp)
                        Words(item.name, 14.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                        if (chosen != null) Tick(chosen) else if (item.dir) SignIcon(Sign.Next, 14.dp, Soft)
                    }
                }
            }
        }
    }
    Gap(edges.calculateBottomPadding())
}

@Composable
fun rememberListing(folder: Item): List<Item>? {
    val app = LocalApp.current
    return androidx.compose.runtime.produceState<List<Item>?>(null, folder.path, app?.order, app?.hidden) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { java.io.File(folder.path).listFiles().orEmpty().filter { app?.hidden == true || !it.isHidden }.map { it.item() }.sortedAs(app?.order ?: com.blackshadowde.foldo.data.Order.Name) }
    }.value
}
