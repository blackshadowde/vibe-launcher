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
        whole("title") { Words("Files", 34.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 12.dp)) }
        whole("room") {
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                for (drive in view.drives) Room(drive) { actions.go(Page.Folder(drive.path), it) }
            }
        }
        whole("groups") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
                for ((name, kind) in Groups) Chip(name, false) { actions.go(Page.Group(kind)) }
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
        if (!recent.isNullOrEmpty()) {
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
    onLong: () -> Unit,
    onOpen: (Rect?) -> Unit,
) {
    val spot = remember { Spot() }
    Column(modifier.press(onLong = onLong) { onOpen(spot.rect) }.spot(spot).padding(horizontal = 4.dp, vertical = 9.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.Box {
            FolderIcon(tintOf(item.name), rememberThumb(cover), 68.dp)
            if (chosen != null) Tick(chosen, Modifier.align(Alignment.TopEnd))
        }
        Words(item.name, 14.sp, FontWeight.SemiBold, lines = 1, align = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (note != null) Words(note, 12.sp, color = Soft, lines = 1)
    }
}
