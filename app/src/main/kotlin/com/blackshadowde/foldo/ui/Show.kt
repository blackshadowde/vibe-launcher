// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.words
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Ways to look at any file, whatever it is. */
private enum class Way { Best, Text, Bytes }

private val DATABASES = setOf("db", "sqlite", "sqlite3", "db3", "s3db", "sl3")

/** One file, shown by the app itself. What it is, the engine finds out. */
@Composable
fun ShowPage(
    app: AppState,
    item: Item,
    letter: Pair<Long, Long>?,
    edges: PaddingValues,
    show: (Menu) -> Unit,
) {
    var way by remember { mutableStateOf(Way.Best) }
    // Counts how often it was changed here, so that it is read again.
    var round by remember { mutableStateOf(0) }
    val menu = {
        show(
            Menu(
                item.name,
                listOfNotNull(
                    Choice(Sign.App, if (item.kind == Kind.App) "Install" else "Open with another app") { app.openOutside(item) },
                    Choice(Sign.Share, "Share") { app.share(listOf(item)) },
                    Choice(Sign.Phone, "Send nearby") { app.go(Page.Near(listOf(item))) },
                    Choice(Sign.Info, "Details") { app.sheet { DetailsSheet(app, listOf(item), it) } },
                    if (way != Way.Best) Choice(Sign.Eye, "Show it as usual") { way = Way.Best } else null,
                    if (way != Way.Text) Choice(Sign.Words, "Show it as text") { way = Way.Text } else null,
                    if (way != Way.Bytes) Choice(Sign.Tiles, "Show its bytes") { way = Way.Bytes } else null,
                    Choice(Sign.Trash, "Move to the trash") {
                        app.back()
                        app.throwAway(listOf(item))
                    },
                ),
            ),
        )
    }
    Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding())) {
        val ends: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { RoundButton(Sign.More, "More") { menu() } }
        val back = { app.back(); Unit }
        when {
            way == Way.Bytes -> BytesView(item, edges, back, ends)
            way == Way.Text -> TextView(app, item, false, edges, back, ends)
            letter != null -> {
                val got = asked(item, letter) { Engine.run("show", "file" to item.path, "from" to letter.first, "length" to letter.second) }
                Opened(app, item, got, edges, back, ends, menu) { round++ }
            }
            item.extension == "pdf" -> PdfView(app, item, edges, back, ends)
            item.extension in DATABASES -> DatabaseView(item, edges, back, ends)
            else -> {
                val got = asked(item.path, round) { Engine.run("show", "file" to item.path) }
                Opened(app, item, got, edges, back, ends, menu) { round++ }
            }
        }
    }
}

@OptIn(DelicateCoroutinesApi::class)
@Composable
private fun Opened(
    app: AppState,
    item: Item,
    got: Result<JSONObject>?,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
    onMenu: () -> Unit,
    onChanged: () -> Unit,
) {
    val it = got?.getOrNull()
    val open = it?.optLong("open") ?: 0
    // The engine keeps what it read until the page is closed, also when the page goes away in the middle of something.
    DisposableEffect(open) { onDispose { if (open > 0) GlobalScope.launch { runCatching { Engine.run("close", "open" to open) } } } }
    if (got == null) {
        TopLine(item.name, onBack, note = sizeText(item.size), ends = ends)
        return Waiting()
    }
    if (it == null) {
        TopLine(item.name, onBack, note = sizeText(item.size), ends = ends)
        return Column {
            Empty(got.exceptionOrNull()?.words().orEmpty())
            WideButton("Open with another app", Modifier.padding(horizontal = 40.dp)) { app.openOutside(item) }
        }
    }
    when (it.getString("as")) {
        "paper" -> PaperView(app, item, it, edges, onBack, ends)
        "deck" -> DeckView(app, item, it, edges, onBack, ends)
        "sheets" -> SheetsView(app, item, it, edges, onBack, ends, onChanged)
        "tree" -> TreeView(app, item, it, edges, onBack, ends)
        "facts" -> FactsView(app, item, it, edges, onBack, ends)
        "letter" -> LetterView(app, item, it, edges, onBack, ends)
        "mailbox" -> MailboxView(item, it, edges, onBack, ends) { from, length -> app.go(Page.Show(item, from to length)) }
        "contacts" -> ContactsView(app, item, it, edges, onBack, ends)
        "calendar" -> CalendarView(item, it, edges, onBack, ends)
        "swatches" -> SwatchesView(app, item, it, edges, onBack, ends)
        "font" -> FontView(app, item, it, edges, onBack, ends)
        "model" -> ModelView(item, it, edges, onBack, ends)
        "picture" -> RasterView(item, it, edges, onBack, ends)
        "text" -> TextView(app, item, it.optBoolean("log"), edges, onBack, ends)
        else -> Box { BytesView(item, edges, onBack, ends, it.words("title")) }
    }
}
