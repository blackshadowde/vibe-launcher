// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.Card
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.data.Drive
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Server
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.sizeText
import java.io.File

/** Everything the first page shows. */
data class HomeView(
    val drives: List<Drive>,
    val cards: List<Card>?,
    val recent: List<Item>?,
    /** Cells beside each other. */
    val wide: Int = 3,
    /** Something waits for a place, so only places are shown. */
    val holding: Boolean = false,
    val shelf: List<Item> = emptyList(),
    val servers: List<Server> = emptyList(),
)

interface HomeActions {
    fun go(
        page: Page,
        from: Rect? = null,
    )

    fun open(
        item: Item,
        from: Rect?,
    )

    fun menu(card: Card)

    fun tools() {}

    fun server(server: Server) {}
}

private val Groups = listOf("Photos" to Kind.Photo, "Videos" to Kind.Video, "Music" to Kind.Music, "Documents" to Kind.Paper, "Archives" to Kind.Archive, "Apps" to Kind.App)

@Composable
fun HomeScreen(
    view: HomeView,
    actions: HomeActions,
    edges: PaddingValues,
) {
    val own = view.drives.firstOrNull { it.own } ?: view.drives.firstOrNull()
    val shown = if (view.wide > 4) view.wide * 2 else 6
    LazyVerticalGrid(GridCells.Fixed(view.wide), Modifier.fillMaxSize(), contentPadding = edges) {
        whole("title") {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Words("Files", 34.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.weight(1f))
                RoundButton(Sign.More, "More") { actions.tools() }
            }
        }
        whole("room") {
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                for (drive in view.drives) Room(drive) { actions.go(Page.Folder(drive.path), it) }
                for (server in view.servers) ServerRow(server) { actions.server(server) }
            }
        }
        if (view.holding) {
            whole("where") { Title("Where to?", Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp)) }
        } else {
            whole("groups") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
                for ((name, kind) in Groups) Chip(name, false) { actions.go(Page.Group(kind)) }
            }
            }
        }
        if (view.shelf.isNotEmpty() && !view.holding) {
            whole("shelf") {
                Row(Modifier.press(depth = 0.98f) { actions.go(Page.Shelf) }.padding(horizontal = 16.dp).padding(bottom = 10.dp).fillMaxWidth().pane(RoundedCornerShape(24.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) { for (item in view.shelf.take(4)) if (item.dir) FolderIcon(tintOf(item.name), null, 40.dp) else Picture(item, Modifier.size(42.dp), 14.dp) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Words("Shelf", 15.sp, FontWeight.SemiBold)
                        Words(countText(view.shelf.size, "item"), 13.sp, color = Soft)
                    }
                    SignIcon(Sign.Next, 18.dp, Soft)
                }
            }
        }
        val cards = view.cards
        if (cards == null) {
            whole("wait") { Row(Modifier.fillMaxWidth().padding(40.dp), Arrangement.Center) { Melting(56.dp) } }
        } else {
            items(cards.take(shown), key = { it.item.path }) { FolderCell(it.item, countText(it.count, "item"), it.cover, onLong = { actions.menu(it) }) { at -> actions.open(it.item, at) } }
            if (cards.size > shown && own != null) {
                whole("more") {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.Center) {
                        Words("All ${cards.size} folders", 14.sp, FontWeight.SemiBold, LocalTones.current.accent, modifier = Modifier.press { actions.go(Page.Folder(own.path)) }.padding(horizontal = 16.dp, vertical = 12.dp))
                    }
                }
            }
        }
        val recent = view.recent
        if (!recent.isNullOrEmpty() && !view.holding) {
            whole("recent") { Title("Recent", Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp)) }
            val two = view.wide > 5
            items(recent, key = { "r" + it.path }, span = { GridItemSpan(if (two) maxLineSpan / 2 else maxLineSpan) }) { item ->
                val spot = remember { Spot() }
                ItemRow(
                    item,
                    listOf(File(item.path).parentFile?.name.orEmpty(), dateText(item.modified)).filter { it.isNotEmpty() }.joinToString(", "),
                    Modifier.press(depth = 0.98f) { actions.open(item, spot.rect) }.spot(spot).padding(horizontal = 20.dp),
                )
            }
        }
    }
}

internal fun androidx.compose.foundation.lazy.grid.LazyGridScope.whole(
    key: String,
    content: @Composable () -> Unit,
) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** A folder on another computer. */
@Composable
private fun ServerRow(
    server: Server,
    onOpen: () -> Unit,
) = Row(Modifier.press(depth = 0.98f, onClick = onOpen).fillMaxWidth().pane(RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    SignIcon(Sign.Server, 24.dp)
    Column(Modifier.weight(1f)) {
        Words(server.name, 16.sp, FontWeight.SemiBold, lines = 1)
        Words(server.host, 13.sp, color = Soft, lines = 1)
    }
    SignIcon(Sign.Next, 18.dp, Soft)
}

/** How full a drive is. */
@Composable
private fun Room(
    drive: Drive,
    onOpen: (Rect?) -> Unit,
) {
    val spot = remember { Spot() }
    Column(Modifier.press(depth = 0.98f) { onOpen(spot.rect) }.spot(spot).fillMaxWidth().pane(RoundedCornerShape(28.dp)).padding(horizontal = 18.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
            Words(if (drive.own) "${sizeText(drive.free)} free" else drive.name, 22.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.weight(1f))
            Words(if (drive.own) "${sizeText(drive.total - drive.free)} of ${sizeText(drive.total)}" else "${sizeText(drive.free)} free", 14.sp, color = Soft)
        }
        ThinBar(if (drive.total > 0) (drive.total - drive.free).toFloat() / drive.total else 0f)
    }
}

/** A folder with its name below. */
@Composable
fun FolderCell(
    item: Item,
    note: String?,
    cover: Item?,
    modifier: Modifier = Modifier,
    chosen: Boolean? = null,
    icon: androidx.compose.ui.unit.Dp = 68.dp,
    onLong: () -> Unit,
    onOpen: (Rect?) -> Unit,
) {
    val spot = remember { Spot() }
    Column(modifier.press(onLong = onLong) { onOpen(spot.rect) }.spot(spot).padding(horizontal = 4.dp, vertical = 9.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.Box {
            FolderIcon(tintFor(item), rememberThumb(cover), icon)
            Dots(LocalApp.current, item.path, Modifier.align(Alignment.BottomStart).padding(5.dp))
            if (chosen != null) Tick(chosen, Modifier.align(Alignment.TopEnd))
        }
        Words(item.name, 14.sp, FontWeight.SemiBold, lines = 1, align = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (note != null) Words(note, 12.sp, color = Soft, lines = 1)
    }
}

/** A folder with a tag has the colour of that tag. */
@Composable
fun tintFor(item: Item): androidx.compose.ui.graphics.Color {
    val app = LocalApp.current
    app?.noted
    return app?.marks?.of(item.path)?.tints?.minByOrNull { it.ordinal }?.let { androidx.compose.ui.graphics.Color(it.rgb) } ?: tintOf(item.name)
}
