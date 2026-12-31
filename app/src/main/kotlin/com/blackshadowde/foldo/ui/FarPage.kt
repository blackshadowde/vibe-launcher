// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Protocol
import com.blackshadowde.foldo.data.Remote
import com.blackshadowde.foldo.data.Secrets
import com.blackshadowde.foldo.data.Server
import com.blackshadowde.foldo.data.child
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.data.sortedAs
import com.blackshadowde.foldo.words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

/** A folder on another computer. */
@Composable
fun FarPage(
    app: AppState,
    server: Server,
    path: String,
    edges: PaddingValues,
    @Suppress("UNUSED_PARAMETER") cells: Int,
    show: (Menu) -> Unit,
) {
    var items by remember { mutableStateOf<List<Item>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val main = app.main?.path.orEmpty()
    LaunchedEffect(server.id, path, round, app.farChanged) {
        try {
            items = app.lines.with(server) { it.list(path) }.sortedAs(app.order)
            problem = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.words()
        }
    }
    val act = { what: (Remote) -> Unit ->
        scope.launch { runCatching { app.lines.with(server) { what(it) } }.onSuccess { round++ }.onFailure { app.say(it.words()) } }
        Unit
    }
    val name = { it: String -> if (it.isBlank() || '/' in it) "Type a name" else null }
    val title = if (path == server.path) server.name else path.trimEnd('/').substringAfterLast('/')
    FarScreen(title, server, items, problem, edges, { app.back() }, {
        show(
            Menu(
                server.name,
                listOf(
                    Choice(Sign.Plus, "New folder") { app.ask = Ask.Name("New folder", "", "Create", name) { n -> act { it.folder(path.child(n.trim())) } } },
                    Choice(Sign.Turn, "Read it again") { round++ },
                    Choice(Sign.Edit, "Change this connection") { app.sheet { ServerSheet(app, server, it) } },
                    Choice(Sign.Trash, "Remove this connection") { app.ask = Ask.Sure("Remove ${server.name}?", "Only the connection is removed. The files over there stay.", "Remove") { app.dropServer(server) } },
                ),
            ),
        )
    }, {
        problem = null
        round++
    }, { item ->
        show(
            Menu(
                item.name,
                listOf(
                    Choice(Sign.Down, "Save to Download") { app.fromFar(server, listOf(item), "$main/Download") },
                    Choice(Sign.Move, "Save to") { app.sheet { close -> PlaceSheet(app, "Save to", "Save", main, close) { app.fromFar(server, listOf(item), it) } } },
                    Choice(Sign.Edit, "Rename") { app.ask = Ask.Name("Rename", item.name, "Rename", name) { n -> act { it.rename(item.path, item.path.substringBeforeLast('/').child(n.trim())) } } },
                    Choice(Sign.Trash, "Delete") { app.ask = Ask.Sure("Delete ${item.name}?", "There is no trash on the other computer. This can't be undone.", "Delete") { act { it.delete(item) } } },
                ),
            ),
        )
    }) { item ->
        if (item.dir) {
            app.go(Page.Far(server, item.path))
        } else {
            val to = app.opened(item.name)
            app.fromFar(server, listOf(item), to.parent!!) { made -> made.firstOrNull()?.let { app.openItem(File(it).item()) } }
        }
    }
}

@Composable
fun FarScreen(
    title: String,
    server: Server,
    items: List<Item>?,
    problem: String?,
    edges: PaddingValues,
    onBack: () -> Unit,
    onMore: () -> Unit,
    onAgain: () -> Unit,
    onMenu: (Item) -> Unit,
    onOpen: (Item) -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges) {
    item {
        TopLine(title, onBack, note = "${server.kind.label}, ${server.host}" + if (items != null) ", ${countText(items.size, "item")}" else "") { RoundButton(Sign.More, "More") { onMore() } }
        if (problem != null) {
            Empty(problem)
            Row(Modifier.fillMaxWidth(), Arrangement.Center) { WideButton("Try again") { onAgain() } }
        } else if (items == null) {
            Waiting()
        } else if (items.isEmpty()) {
            Empty("Nothing in here yet")
        }
    }
    if (problem == null) {
        items(items.orEmpty(), key = { it.path }) { item ->
            // No small pictures: each one would have to be fetched whole.
            ItemRow(item, if (item.dir) "Folder" else listOf(sizeText(item.size), dateText(item.modified)).filter { it.isNotEmpty() }.joinToString(", "), Modifier.press(depth = 0.98f, onLong = { onMenu(item) }) { onOpen(item) }.padding(horizontal = 20.dp)) { RoundButton(Sign.More, "More about ${item.name}", side = 36.dp) { onMenu(item) } }
        }
    }
}

/** Where another computer is, and as whom to go there. */
@Composable
fun ServerSheet(
    app: AppState,
    old: Server?,
    onClose: () -> Unit,
) = Column {
    var kind by remember { mutableStateOf(old?.kind ?: Protocol.Smb) }
    var host by remember { mutableStateOf(old?.let { if (it.port != it.kind.port) "${it.host}:${it.port}" else it.host }.orEmpty()) }
    var user by remember { mutableStateOf(old?.user.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var path by remember { mutableStateOf(old?.path.orEmpty()) }
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var plain by remember { mutableStateOf(old?.plain ?: false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    SheetTitle(if (old == null) "Add a network folder" else "Change ${old.name}")
    Pick(Protocol.entries, kind, { it.label }) { kind = it }
    Gap(12.dp)
    Input(host, if (kind == Protocol.WebDav) "cloud.example.com" else "Name or address, such as 192.168.1.20") { host = it }
    Gap(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(user, "User", Modifier.weight(1f)) { user = it }
        Input(password, if (old != null && old.secret.isNotEmpty()) "Password as before" else "Password", Modifier.weight(1f), secret = true) { password = it }
    }
    Gap(8.dp)
    Input(path, "Folder over there, if not the first one") { path = it }
    Gap(8.dp)
    Input(name, "What to call it here") { name = it }
    if (kind == Protocol.WebDav) Toggle("Without encryption (http)", plain, note = "Only for boxes at home. Others in the network could read the password.") { plain = it }
    if (kind == Protocol.Ftp) Words("FTP sends the password so that others in the network could read it.", 13.sp, color = Soft, modifier = Modifier.padding(top = 8.dp))
    if (problem != null) Words(problem.orEmpty(), 14.sp, color = Coral, modifier = Modifier.padding(top = 12.dp))
    SheetEnd(if (busy) "Connecting" else "Connect", onClose, host.isNotBlank() && !busy) {
        busy = true
        problem = null
        scope.launch {
            val clean = host.trim().removePrefix("https://").removePrefix("http://").removePrefix("smb://").removePrefix("sftp://").removePrefix("ftp://").trimEnd('/')
            val where = clean.substringBefore('/')
            val inside = path.trim().ifEmpty { if ('/' in clean) clean.substringAfter('/') else "" }.trim('/')
            val alone = where.substringBeforeLast(':', where)
            val port = where.substringAfterLast(':', "").toIntOrNull() ?: if (kind == Protocol.WebDav && plain) 80 else kind.port
            runCatching {
                val server = Server(old?.id ?: java.util.UUID.randomUUID().toString(), name.trim().ifEmpty { alone }, kind, alone, port, user.trim(), if (password.isEmpty() && old != null) old.secret else Secrets.lock(password), "/$inside", plain, if (old?.host == alone) old.known else "")
                app.lines.drop(server.id)
                // It is only kept when it works.
                var known = server.known
                app.lines.with(server) { it.list(server.path) }
                app.servers.firstOrNull { it.id == server.id }?.let { known = it.known }
                server.copy(known = known)
            }.onSuccess {
                app.putServer(it)
                onClose()
                app.say("${it.name} is on the first page")
            }.onFailure { problem = it.words() }
            busy = false
        }
    }
}
