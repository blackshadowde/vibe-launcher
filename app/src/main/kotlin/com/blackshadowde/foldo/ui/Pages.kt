// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Change
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.words
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File

/** A sentence in the middle, where there is nothing to show. */
@Composable
fun Empty(
    text: String,
    modifier: Modifier = Modifier,
) = Words(text, 15.sp, color = Soft, align = TextAlign.Center, modifier = modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp))

@Composable
fun Waiting(modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(56.dp), Arrangement.Center) { Melting(60.dp) }

// ---- names for many

/** One new name: the old one, what comes out, and what is wrong with it. */
data class NewName(
    val old: String,
    val name: String,
    val problem: String?,
    val changes: Boolean,
)

data class NameRule(
    val template: String = "",
    val find: String = "",
    val replace: String = "",
    val case: String = "keep",
    val regex: Boolean = false,
    val trim: Boolean = false,
    val extension: Boolean = false,
    val start: Int = 1,
)

@Composable
fun NamesPage(
    app: AppState,
    items: List<Item>,
    edges: PaddingValues,
) {
    var rule by remember { mutableStateOf(NameRule()) }
    var lines by remember { mutableStateOf(items.map { NewName(it.path, it.name, null, false) }) }
    var wrong by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rule) {
        delay(120)
        runCatching {
            val got = Engine.run("renamePlan", "sources" to items.map { it.path }, "template" to rule.template, "find" to rule.find, "replace" to rule.replace, "case" to rule.case, "regex" to rule.regex, "trim" to rule.trim, "extension" to rule.extension, "start" to rule.start)
            wrong = got.words("wrong")
            if (wrong == null) lines = got.optJSONArray("lines").objects().map { NewName(it.getString("old"), it.getString("name"), it.words("problem"), it.getBoolean("changes")) }
        }.onFailure { wrong = it.words() }
    }
    NamesScreen(items, rule, lines, wrong, edges, { app.back() }, { rule = it }) {
        app.back()
        app.renameAll(lines.filter { it.changes && it.problem == null }.map { it.old to File(File(it.old).parentFile, it.name).path })
    }
}

private val Pieces = listOf("{name}" to "Old name", "{nn}" to "Number", "{date}" to "Date changed", "{taken}" to "Date taken", "{artist}" to "Artist", "{title}" to "Song title", "{track}" to "Track", "{folder}" to "Folder")

@Composable
fun NamesScreen(
    items: List<Item>,
    rule: NameRule,
    lines: List<NewName>,
    wrong: String?,
    edges: PaddingValues,
    onBack: () -> Unit,
    onRule: (NameRule) -> Unit,
    onDone: () -> Unit,
) = Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding())) {
    val count = lines.count { it.changes && it.problem == null }
    TopLine("Rename ${countText(items.size, "file")}", onBack) { WideButton(if (count > 0) "Rename $count" else "Rename", strong = count > 0) { if (count > 0) onDone() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding())) {
        item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().pane(RoundedCornerShape(28.dp)).padding(14.dp)) {
                Input(rule.template, "New name, for example Trip {nn}", sign = Sign.Edit) { onRule(rule.copy(template = it)) }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 10.dp), Arrangement.spacedBy(7.dp)) {
                    for ((piece, name) in Pieces) Chip(name, piece in rule.template) { onRule(rule.copy(template = if (piece in rule.template) rule.template.replace(piece, "").trim() else (rule.template + " " + piece).trim())) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Input(rule.find, "Find", Modifier.weight(1f)) { onRule(rule.copy(find = it)) }
                    Input(rule.replace, "Replace with", Modifier.weight(1f)) { onRule(rule.copy(replace = it)) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), Arrangement.spacedBy(7.dp)) {
                    for ((key, name) in listOf("lower" to "lower case", "upper" to "UPPER CASE", "title" to "Every Word", "sentence" to "First word")) Chip(name, rule.case == key) { onRule(rule.copy(case = if (rule.case == key) "keep" else key)) }
                    Chip("Tidy spaces", rule.trim) { onRule(rule.copy(trim = !rule.trim)) }
                    Chip("With the ending", rule.extension) { onRule(rule.copy(extension = !rule.extension)) }
                    Chip("Regular expression", rule.regex) { onRule(rule.copy(regex = !rule.regex)) }
                }
                if (wrong != null) Words(wrong, 13.sp, color = LocalTones.current.accent, modifier = Modifier.padding(top = 10.dp))
            }
            Gap(8.dp)
        }
        items(lines.size, key = { lines[it].old }) { i ->
            val line = lines[i]
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                items.getOrNull(i)?.let { if (it.dir) FolderIcon(tintOf(it.name), null, 40.dp) else Picture(it, Modifier.size(44.dp), 14.dp) }
                Column(Modifier.weight(1f)) {
                    Words(line.name, 15.sp, FontWeight.SemiBold, if (line.problem != null) Coral else White, lines = 2)
                    Words(line.problem ?: if (line.changes) "was ${File(line.old).name}" else "stays as it is", 13.sp, color = Soft, lines = 1)
                }
            }
        }
    }
}

// ---- what was done

@Composable
fun HistoryScreen(
    done: List<Change>,
    undone: List<Change>,
    edges: PaddingValues,
    onBack: () -> Unit,
    onUndo: (Change) -> Unit,
    onRedo: (Change) -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges) {
    item {
        TopLine("What was done", onBack)
        if (done.isEmpty() && undone.isEmpty()) Empty("Nothing yet. What you copy, move, rename or throw away shows up here and can be taken back, until the app is closed.")
    }
    items(undone.asReversed()) { Step(it, "Do again", faint = true) { onRedo(it) } }
    items(done.asReversed()) { Step(it, "Undo") { onUndo(it) } }
}

@Composable
private fun Step(
    change: Change,
    button: String,
    faint: Boolean = false,
    onClick: () -> Unit,
) = Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Words(change.label, 15.sp, FontWeight.SemiBold, if (faint) Soft else White, lines = 2)
        Words(dateText(change.at / 1000), 13.sp, color = Soft)
    }
    Chip(button, false, onClick = onClick)
}

// ---- the shelf

@Composable
fun ShelfScreen(
    items: List<Item>,
    edges: PaddingValues,
    onBack: () -> Unit,
    onOpen: (Item) -> Unit,
    onTake: (Item) -> Unit,
    onHold: (Boolean) -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges) {
    item {
        TopLine("Shelf", onBack, note = if (items.isEmpty()) null else "${countText(items.size, "item")}, ${sizeText(items.sumOf { it.size })}")
        if (items.isEmpty()) {
            Empty("Collect files from different folders here, then copy, move or share them together. Choose some and take More, then Put on the shelf.")
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Chip("Copy", false) { onHold(false) }
                Chip("Move", false) { onHold(true) }
                Chip("Share", false) { onShare() }
                Chip("Empty the shelf", false) { onClear() }
            }
        }
    }
    items(items, key = { it.path }) { item ->
        ItemRow(item, item.file.parentFile?.name.orEmpty(), Modifier.press(depth = 0.98f) { onOpen(item) }.padding(start = 20.dp, end = 8.dp)) { Box(Modifier.pressIcon("Take it off") { onTake(item) }.padding(12.dp)) { SignIcon(Sign.Close, 18.dp, Soft) } }
    }
}

// ---- what takes the room

/** A part of a folder. [kids]: the largest things in it. */
data class Room(
    val name: String,
    val size: Long,
    val files: Int,
    val dir: Boolean,
    val rest: Boolean,
    val kids: List<Pair<String, Long>>,
)

@Composable
fun MapPage(
    app: AppState,
    path: String,
    edges: PaddingValues,
    onOpen: (String) -> Unit,
) {
    val got = asked(path) { Engine.run("map", "root" to path) }
    val parts = remember(got) {
        got?.getOrNull()?.optJSONArray("parts").objects().map { p -> Room(p.getString("name"), p.getLong("size"), p.getInt("files"), p.getBoolean("dir"), p.optBoolean("rest"), p.optJSONArray("kids").objects().map { it.getString("name") to it.getLong("size") }) }
    }
    val root = app.drives.firstOrNull { it.path == path }
    MapScreen(root?.name ?: File(path).name, got?.getOrNull()?.getLong("size"), parts, got?.exceptionOrNull()?.words(), edges, { app.back() }) { part ->
        val file = File(path, part.name)
        if (part.dir) app.go(Page.Map(file.path)) else if (!part.rest) onOpen(file.path)
    }
}

/** Rectangles with the area of their numbers, as close to squares as they get. The numbers have to go down. */
fun squares(
    sizes: List<Long>,
    w: Float,
    h: Float,
): List<androidx.compose.ui.geometry.Rect> {
    val out = ArrayList<androidx.compose.ui.geometry.Rect>()
    var x = 0f
    var y = 0f
    var wide = w
    var high = h
    var left = sizes.sum().toDouble()
    var at = 0
    while (at < sizes.size) {
        if (left <= 0 || wide <= 0 || high <= 0) {
            out += androidx.compose.ui.geometry.Rect(x, y, x, y)
            at++
            continue
        }
        val short = minOf(wide, high)
        val unit = wide.toDouble() * high / left
        // As many beside each other as make the worst one better.
        var sum = 0.0
        var worst = Double.MAX_VALUE
        var end = at
        while (end < sizes.size) {
            val more = sum + sizes[end]
            val deep = more * unit / short
            val now = (at..end).maxOf { i -> val side = sizes[i] * unit / deep; if (side <= 0) Double.MAX_VALUE else maxOf(side / deep, deep / side) }
            if (now > worst) break
            worst = now
            sum = more
            end++
        }
        if (end == at) {
            sum = sizes[at].toDouble()
            end = at + 1
        }
        val deep = (sum * unit / short).toFloat()
        var along = 0f
        for (i in at until end) {
            val side = if (deep > 0) (sizes[i] * unit / deep).toFloat() else 0f
            out += if (wide >= high) androidx.compose.ui.geometry.Rect(x, y + along, x + deep, y + along + side) else androidx.compose.ui.geometry.Rect(x + along, y, x + along + side, y + deep)
            along += side
        }
        if (wide >= high) {
            x += deep
            wide -= deep
        } else {
            y += deep
            high -= deep
        }
        left -= sum
        at = end
    }
    return out
}

@Composable
fun MapScreen(
    title: String,
    size: Long?,
    parts: List<Room>,
    problem: String?,
    edges: PaddingValues,
    onBack: () -> Unit,
    onOpen: (Room) -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges) {
    item {
        TopLine(title, onBack, note = size?.let { "${sizeText(it)} altogether" })
        when {
            problem != null -> Empty(problem)
            size == null -> Waiting()
            parts.isEmpty() -> Empty("Nothing in here")
            else ->
                BoxWithConstraints(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().height(400.dp)) {
                    val big = parts.filter { it.size > 0 }.sortedByDescending { it.size }.take(24)
                    val places = remember(parts, maxWidth) { squares(big.map { it.size }, maxWidth.value, maxHeight.value) }
                    big.zip(places).forEach { (part, at) ->
                        if (at.width < 6 || at.height < 6) return@forEach
                        val color = if (part.rest) Color(0xFF8E93A6) else FolderTints[parts.indexOf(part) % FolderTints.size]
                        Box(
                            Modifier
                                .offset(at.left.dp, at.top.dp)
                                .size(at.width.dp, at.height.dp)
                                .padding(1.5.dp)
                                .press(depth = 0.97f) { onOpen(part) }
                                .clip(RoundedCornerShape(minOf(16f, at.width / 4, at.height / 4).dp))
                                .background(color.copy(alpha = if (part.dir) 0.92f else 0.6f)),
                        ) {
                            if (at.width > 62 && at.height > 40) {
                                Column(Modifier.padding(9.dp)) {
                                    Words(part.name, if (at.width > 150) 16.sp else 12.sp, FontWeight.ExtraBold, Color(0xFF14161F), lines = if (at.height > 70) 2 else 1)
                                    Words(sizeText(part.size), if (at.width > 150) 14.sp else 11.sp, FontWeight.SemiBold, Color(0xCC14161F), lines = 1)
                                }
                            }
                        }
                    }
                }
        }
    }
    items(parts.size) { i ->
        val part = parts[i]
        Row(Modifier.press(depth = 0.98f) { onOpen(part) }.fillMaxWidth().padding(horizontal = 20.dp, vertical = 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            if (part.dir) FolderIcon(FolderTints[i % FolderTints.size], null, 38.dp) else Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { SignIcon(Sign.Paper, 22.dp, Soft) }
            Column(Modifier.weight(1f)) {
                Row {
                    Words(part.name, 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                    Words(sizeText(part.size), 14.sp, FontWeight.SemiBold)
                }
                ThinBar(if ((size ?: 0) > 0) part.size.toFloat() / size!! else 0f, Modifier.padding(top = 7.dp), if (part.rest) Soft else FolderTints[i % FolderTints.size])
            }
        }
    }
}

// ---- two folders

data class Apart(
    val path: String,
    val state: String,
    val act: String,
    val toRight: Boolean,
    val safe: Boolean,
    val bytes: Long,
    val dir: Boolean,
)

@Composable
fun ComparePage(
    app: AppState,
    left: String,
    right: String,
    edges: PaddingValues,
) {
    var way by remember { mutableStateOf("both") }
    var contents by remember { mutableStateOf(false) }
    var round by remember { mutableStateOf(0) }
    val got = asked(left, right, way, contents, round) { Engine.run("compare", "left" to left, "right" to right, "way" to way, "contents" to contents, "hidden" to app.hidden) }
    val found = remember(got) {
        got?.getOrNull()?.optJSONArray("found").objects().map { d ->
            val any = d.optJSONObject("left") ?: d.optJSONObject("right")
            Apart(d.getString("path"), d.getString("state"), d.getString("act"), d.getBoolean("toRight"), d.getBoolean("safe"), maxOf(d.getLong("bytes"), any?.optLong("size") ?: 0), any?.optBoolean("dir") == true)
        }
    }
    var ticked by remember(got) { mutableStateOf(found.filter { it.safe }.map { it.path }.toSet()) }
    CompareScreen(File(left).name, File(right).name, if (got == null) null else found, got?.getOrNull()?.optInt("same") ?: 0, got?.exceptionOrNull()?.words(), way, contents, ticked, edges, { app.back() }, { way = it }, { contents = it }, { ticked = if (it in ticked) ticked - it else ticked + it }) {
        app.change("bringInStep", "left" to left, "right" to right, "way" to way, "contents" to contents, "hidden" to app.hidden, "ticked" to ticked.toList()) { round++ }
    }
}

@Composable
fun CompareScreen(
    left: String,
    right: String,
    found: List<Apart>?,
    same: Int,
    problem: String?,
    way: String,
    contents: Boolean,
    ticked: Set<String>,
    edges: PaddingValues,
    onBack: () -> Unit,
    onWay: (String) -> Unit,
    onContents: (Boolean) -> Unit,
    onTick: (String) -> Unit,
    onDone: () -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = edges) {
    item {
        TopLine("$left and $right", onBack, note = if (found == null) "Comparing" else "${countText(found.size, "difference")}, ${countText(same, "file")} the same")
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().pane(RoundedCornerShape(28.dp)).padding(14.dp)) {
            Pick(listOf("both", "right", "left"), way, { mapOf("both" to "Both get everything", "right" to "$right like $left", "left" to "$left like $right")[it].orEmpty() }) { onWay(it) }
            Toggle("Compare what is in the files", contents, note = "Slower. Otherwise size and date decide.") { onContents(it) }
            WideButton(if (ticked.isEmpty()) "Nothing is ticked" else "Bring ${ticked.size} in step", Modifier.fillMaxWidth(), strong = ticked.isNotEmpty()) { if (ticked.isNotEmpty()) onDone() }
        }
        when {
            problem != null -> Empty(problem)
            found == null -> Waiting()
            found.isEmpty() -> Empty("The two folders are the same")
        }
        Gap(8.dp)
    }
    items(found.orEmpty(), key = { it.path }) { d ->
        val to = if (d.toRight) right else left
        Row(Modifier.press(depth = 0.98f) { if (d.act != "leave") onTick(d.path) }.fillMaxWidth().padding(horizontal = 20.dp, vertical = 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            SignIcon(if (d.act == "remove") Sign.Trash else if (d.act == "leave") Sign.Compare else if (d.toRight) Sign.Move else Sign.Back, 22.dp, if (d.act == "remove") Coral else White)
            Column(Modifier.weight(1f)) {
                Words(d.path, 15.sp, FontWeight.SemiBold, lines = 2)
                val where = when (d.state) { "left" -> "Only in $left"; "right" -> "Only in $right"; "leftNewer" -> "Newer in $left"; "rightNewer" -> "Newer in $right"; else -> "Different, with the same date" }
                val then = when (d.act) { "copy" -> "copy to $to"; "replace" -> "replace in $to"; "remove" -> "delete from $to"; else -> "stays as it is" }
                Words("$where, $then", 13.sp, color = Soft, lines = 2)
            }
            if (d.act != "leave") Tick(d.path in ticked)
        }
    }
}

// ---- two texts

/** One line of a comparison. */
data class DiffLine(
    val kind: String,
    val a: Int?,
    val b: Int?,
    val x: String?,
    val y: String?,
    val p: Pair<Int, Int>?,
    val q: Pair<Int, Int>?,
    val gap: Int,
)

fun JSONObject.diffLine() =
    DiffLine(
        getString("k"),
        if (has("a")) getInt("a") else null,
        if (has("b")) getInt("b") else null,
        if (has("x")) getString("x") else null,
        if (has("y")) getString("y") else null,
        optJSONArray("p")?.let { it.getInt(0) to it.getInt(1) },
        optJSONArray("q")?.let { it.getInt(0) to it.getInt(1) },
        optInt("n"),
    )

@Composable
fun DiffScreen(
    left: String,
    right: String,
    lines: List<DiffLine>?,
    changed: Int,
    problem: String?,
    edges: PaddingValues,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding())) {
    TopLine("$left and $right", onBack, note = if (lines == null) null else if (changed == 0) "Both are the same" else "${countText(changed, "line")} different")
    if (problem != null) return@Column Empty(problem)
    if (lines == null) return@Column Waiting()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp).pane(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), 0.08f), contentPadding = PaddingValues(top = 12.dp, bottom = edges.calculateBottomPadding())) {
        items(lines.size) { i ->
            val line = lines[i]
            when (line.kind) {
                "gap" -> Words(countText(line.gap, "line that is the same", "lines that are the same"), 12.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
                "same" -> CodeLine(line.a, line.x.orEmpty(), null, null)
                else -> {
                    if (line.x != null) CodeLine(line.a, line.x, Color(0x40FF7A6B), line.p?.takeIf { line.kind == "changed" })
                    if (line.y != null) CodeLine(line.b, line.y, Color(0x3857D98A), line.q?.takeIf { line.kind == "changed" })
                }
            }
        }
    }
}

@Composable
private fun CodeLine(
    number: Int?,
    text: String,
    ground: Color?,
    strong: Pair<Int, Int>?,
) = Row(Modifier.fillMaxWidth().then(if (ground != null) Modifier.background(ground) else Modifier).padding(horizontal = 12.dp, vertical = 1.5.dp)) {
    Words(number?.toString().orEmpty(), 11.sp, color = Soft, align = TextAlign.End, modifier = Modifier.padding(top = 2.dp, end = 10.dp).widthIn(min = 26.dp))
    val shown = buildAnnotatedString {
        if (strong == null || strong.first >= strong.second || strong.second > text.length) {
            append(text)
        } else {
            append(text.substring(0, strong.first))
            withStyle(SpanStyle(background = Color(0x59FFFFFF), textDecoration = TextDecoration.None)) { append(text.substring(strong.first, strong.second)) }
            append(text.substring(strong.second))
        }
    }
    BasicText(shown, Modifier.weight(1f), style = type(13.sp).copy(fontFamily = FontFamily.Monospace, lineHeight = 18.sp))
}

/** Two files: photos side by side, everything else line by line. */
@Composable
fun TwoPage(
    app: AppState,
    left: Item,
    right: Item,
    edges: PaddingValues,
    bare: PaddingValues,
) {
    if (left.kind == com.blackshadowde.foldo.data.Kind.Photo && right.kind == com.blackshadowde.foldo.data.Kind.Photo) return BesideScreen(left, right, bare) { app.back() }
    val got = asked(left, right) { Engine.run("diff", "left" to left.path, "right" to right.path) }
    val lines = remember(got) { got?.getOrNull()?.optJSONArray("rows").objects().map { it.diffLine() } }
    DiffScreen(left.name, right.name, if (got == null) null else lines, got?.getOrNull()?.optInt("changed") ?: 0, got?.exceptionOrNull()?.words(), edges) { app.back() }
}

