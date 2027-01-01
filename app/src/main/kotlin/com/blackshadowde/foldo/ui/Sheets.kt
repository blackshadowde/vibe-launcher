// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.Packing
import com.blackshadowde.foldo.data.GroupBy
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Tint
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.fullDate
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.kindTitle
import com.blackshadowde.foldo.data.matches
import com.blackshadowde.foldo.data.nameProblem
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.data.sortedAs
import com.blackshadowde.foldo.data.sortedPlace
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.strings
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Asks the engine something for as long as the caller is on the screen. Null while it is thinking. */
@Composable
fun asked(
    vararg keys: Any?,
    ask: suspend () -> JSONObject,
): Result<JSONObject>? = produceState<Result<JSONObject>?>(null, *keys) { value = runCatching { ask() } }.value

/** Two buttons at the end of a sheet. */
@Composable
fun SheetEnd(
    button: String,
    onClose: () -> Unit,
    ready: Boolean = true,
    onDone: () -> Unit,
) = Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(8.dp)) {
    WideButton("Cancel", Modifier.weight(1f), strong = false, onClick = onClose)
    WideButton(button, Modifier.weight(1f), strong = ready) { if (ready) onDone() }
}

/** Something with the same name is there already. */
@Composable
fun ConflictSheet(
    items: List<Item>,
    place: String,
    onClose: () -> Unit,
    onAnswer: (String) -> Unit,
) = Column {
    SheetTitle(if (items.size == 1) "${items[0].name} is already in $place" else "${items.size} names are already in $place", "Keep both adds a number to the new ones. Replace overwrites what is there, folders are merged.")
    for (item in items.take(3)) ItemRow(item, if (item.dir) "Folder" else sizeText(item.size))
    if (items.size > 3) Words("and ${items.size - 3} more", 13.sp, color = Soft)
    Gap(12.dp)
    WideButton("Keep both", Modifier.fillMaxWidth()) { onAnswer("both") }
    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
        WideButton("Skip", Modifier.weight(1f), strong = false) { onAnswer("skip") }
        WideButton("Replace", Modifier.weight(1f), strong = false) { onAnswer("replace") }
    }
    WideButton("Cancel", Modifier.padding(top = 8.dp).fillMaxWidth(), strong = false, onClick = onClose)
}

private val Formats = listOf("zip", "7z", "tar.gz", "tar.xz", "tar.zst", "tar")

/** Into which archive, how small, with a password or in parts. */
@Composable
fun PackSheet(
    items: List<Item>,
    dir: File,
    onClose: () -> Unit,
    onDone: (String, Packing) -> Unit,
) = Column {
    var format by remember { mutableStateOf("zip") }
    var name by remember { mutableStateOf(if (items.size == 1) items[0].name.let { if (items[0].dir) it else it.substringBeforeLast('.') } else dir.name) }
    var level by remember { mutableStateOf("normal") }
    var password by remember { mutableStateOf("") }
    var split by remember { mutableStateOf(0L) }
    val safe = format == "zip" || format == "7z"
    SheetTitle("Pack ${if (items.size == 1) items[0].name else countText(items.size, "item")}")
    Input(name, "Name") { name = it }
    Gap(12.dp)
    Pick(Formats, format, { ".$it" }) { format = it }
    Gap(12.dp)
    Pick(listOf("fast", "normal", "best"), level, { mapOf("fast" to "Fast", "normal" to "Normal", "best" to "Smallest")[it].orEmpty() }) { level = it }
    if (safe) {
        Gap(12.dp)
        Input(password, "Password, if you want one", secret = true, sign = Sign.Lock) { password = it }
        Gap(12.dp)
        Pick(listOf(0L, 25_000_000L, 100_000_000L, 1_000_000_000L), split, { if (it == 0L) "In one file" else "Parts of ${sizeText(it)}" }) { split = it }
    }
    val wrong = nameProblem(name.trim(), dir)?.takeIf { "already" !in it }
    if (wrong != null) Words(wrong, 14.sp, color = LocalTones.current.accent, modifier = Modifier.padding(top = 10.dp))
    SheetEnd("Pack", onClose, wrong == null) {
        val file = freeName(File(dir, "${name.trim().removeSuffix(".$format")}.$format"))
        onDone(file.path, Packing(format, password.takeIf { safe && it.isNotEmpty() }, level, split.takeIf { safe && it > 0 }))
    }
}

// ---- choosing

@Composable
fun SelectSheet(
    app: AppState,
    onClose: () -> Unit,
) = Column {
    var pattern by remember { mutableStateOf("") }
    val all = app.shown(app.top)
    val hits = if (pattern.isBlank()) 0 else all.count { matches(pattern, it.name) }
    SheetTitle("Select", "* stands for anything: *.jpg, IMG_*")
    Input(pattern, "Part of the name", focus = true) { pattern = it }
    val kinds = all.map { it.kind }.distinct().sortedBy { it.ordinal }
    if (kinds.size > 1) {
        Gap(12.dp)
        Pick<Kind?>(kinds, null, { kindTitle(it!!) }) { kind ->
            app.chooseWhere { it.kind == kind }
            onClose()
        }
    }
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        WideButton("Everything", Modifier.weight(1f), strong = false) {
            app.chooseWhere { true }
            onClose()
        }
        WideButton("All others", Modifier.weight(1f), strong = false) {
            app.chooseOthers()
            onClose()
        }
    }
    SheetEnd(if (hits > 0) "Select $hits" else "Select", onClose, hits > 0) {
        app.chooseWhere { matches(pattern, it.name) }
        onClose()
    }
}

/** Tags, stars and a comment. */
@Composable
fun MarkSheet(
    app: AppState,
    items: List<Item>,
    onClose: () -> Unit,
) = Column {
    val first = remember { app.marks.of(items[0].path) }
    var tints by remember { mutableStateOf(first.tints) }
    var stars by remember { mutableStateOf(first.stars) }
    var comment by remember { mutableStateOf(if (items.size == 1) first.comment else "") }
    SheetTitle(if (items.size == 1) items[0].name else countText(items.size, "item"))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        for (tint in Tint.entries) {
            val on = tint in tints
            Box(Modifier.pressIcon(tint.label) { tints = if (on) tints - tint else tints + tint }.size(46.dp).clip(if (on) Blob.Cookie else CircleShape).background(Color(tint.rgb)), contentAlignment = Alignment.Center) {
                if (on) SignIcon(Sign.Check, 21.dp, Color(0xFF1A1A22))
            }
        }
    }
    Row(Modifier.padding(vertical = 12.dp).fillMaxWidth(), Arrangement.Center) {
        for (n in 1..5) Box(Modifier.pressIcon("$n stars") { stars = if (stars == n) 0 else n }.padding(8.dp)) { StarIcon(n <= stars, 30.dp) }
    }
    if (items.size == 1) Input(comment, "Comment", lines = 4) { comment = it }
    SheetEnd("Save", onClose) {
        app.mark(items) { it.copy(tints = tints, stars = stars, comment = if (items.size == 1) comment.trim() else it.comment) }
        app.chosen = emptyMap()
        onClose()
    }
}

@Composable
fun StarIcon(
    full: Boolean,
    side: androidx.compose.ui.unit.Dp,
) = Box(contentAlignment = Alignment.Center) {
    val color = if (full) Color(0xFFFFDC6B) else Color(0x66FFFFFF)
    if (full) androidx.compose.foundation.Canvas(Modifier.size(side)) { scale(size.width / 24f, size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) { drawPath(Sign.Star.path, color) } }
    SignIcon(Sign.Star, side, color)
}

/** Into folders by month, type or letter, seen before it happens. */
@Composable
fun SortSheet(
    app: AppState,
    items: List<Item>,
    folder: String,
    onClose: () -> Unit,
) = Column {
    var by by remember { mutableStateOf(GroupBy.Type) }
    val files = items.filter { !it.dir }
    val places = remember(by) { files.groupBy { sortedPlace(it, by) }.toSortedMap() }
    SheetTitle("Sort into folders", "${countText(files.size, "file")} into ${countText(places.size, "folder")} in ${File(folder).name}")
    Pick(listOf(GroupBy.Type, GroupBy.Date, GroupBy.Letter), by, { mapOf(GroupBy.Type to "By type", GroupBy.Date to "By month", GroupBy.Letter to "By first letter")[it].orEmpty() }) { by = it }
    LazyColumn(Modifier.padding(top = 12.dp).heightIn(max = 260.dp)) {
        items(places.entries.toList(), key = { it.key }) { (name, all) ->
            Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                FolderIcon(tintOf(name), rememberThumb(all.firstOrNull { it.kind == Kind.Photo }), 36.dp)
                Words(name, 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                Words(countText(all.size, "file"), 13.sp, color = Soft)
            }
        }
    }
    SheetEnd("Sort", onClose, files.isNotEmpty()) {
        app.renameAll(files.map { it.path to File(File(folder, sortedPlace(it, by)), it.name).path }.filter { it.first != it.second }, sort = true)
        onClose()
    }
}

/** When something was changed last. */
@Composable
fun DatesSheet(
    app: AppState,
    items: List<Item>,
    onClose: () -> Unit,
) = Column {
    val old = remember { items[0].modified }
    var day by remember { mutableStateOf(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(old * 1000))) }
    var time by remember { mutableStateOf(java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(old * 1000))) }
    var shift by remember { mutableStateOf(false) }
    var hours by remember { mutableStateOf("") }
    val at = remember(day, time) { runCatching { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).apply { isLenient = false }.parse("$day $time")!!.time / 1000 }.getOrNull() }
    val by = hours.replace(',', '.').toDoubleOrNull()
    SheetTitle("Change the date", if (items.size == 1) items[0].name else countText(items.size, "item"))
    Pick(listOf(false, true), shift, { if (it) "Move by hours" else "Set it" }) { shift = it }
    Gap(12.dp)
    if (shift) {
        Input(hours, "Hours, for example -2 or 1.5", focus = true) { hours = it }
        Words("For a camera whose clock was wrong.", 13.sp, color = Soft, modifier = Modifier.padding(top = 8.dp))
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Input(day, "Year-month-day", Modifier.weight(1.4f)) { day = it }
            Input(time, "Time", Modifier.weight(1f)) { time = it }
        }
        Words(at?.let { fullDate(it) } ?: "Write it like 2027-01-31 and 18:30", 13.sp, color = Soft, modifier = Modifier.padding(top = 8.dp))
    }
    SheetEnd("Change", onClose, if (shift) by != null && by != 0.0 else at != null) {
        app.chosen = emptyMap()
        app.change("dates", "sources" to items.map { it.path }, "modified" to (if (shift) JSONObject().put("shift", (by!! * 3600).toLong()) else JSONObject().put("at", at)))
        onClose()
    }
}

/** What a song says about itself. With several songs only the filled fields change. */
@Composable
fun SongSheet(
    app: AppState,
    items: List<Item>,
    onClose: () -> Unit,
) = Column {
    val names = listOf("title" to "Title", "artist" to "Artist", "album" to "Album", "albumArtist" to "Album artist", "genre" to "Genre", "track" to "Track", "year" to "Year")
    val old = asked(items) { Engine.run("song", "file" to items[0].path) }
    val fields = remember { mutableStateMapOf<String, String>() }
    val one = items.size == 1
    LaunchedEffect(old) { if (one) old?.getOrNull()?.let { got -> names.forEach { (key, _) -> fields[key] = got.optString(key) } } }
    SheetTitle("Music details", if (one) items[0].name else "${countText(items.size, "song")}: only what you fill in is changed")
    if (old == null) {
        Melting(44.dp)
    } else if (old.isFailure) {
        Words(old.exceptionOrNull()!!.words(), 15.sp, color = Soft)
    }
    for ((key, name) in names.filter { one || it.first != "title" && it.first != "track" }) {
        Words(name, 13.sp, color = Soft, modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 3.dp))
        Input(fields[key].orEmpty(), name, number = key == "track" || key == "year") { fields[key] = it }
    }
    SheetEnd("Save", onClose, old?.isSuccess == true) {
        val got = old!!.getOrThrow()
        val changed = JSONObject()
        for ((key, value) in fields) if (if (one) value != got.optString(key) else value.isNotBlank()) changed.put(key, value)
        app.chosen = emptyMap()
        if (changed.length() > 0) app.change("tagSongs", "sources" to items.map { it.path }, "fields" to changed)
        onClose()
    }
}

/** A list of what is in a folder, as a file. */
@Composable
fun ListingSheet(
    app: AppState,
    folder: String,
    items: List<Item>,
    onClose: () -> Unit,
) = Column {
    var form by remember { mutableStateOf("txt") }
    SheetTitle("Save a list", "Names, sizes and dates of ${countText(items.size, "item")}")
    Pick(listOf("txt", "csv", "html"), form, { mapOf("txt" to "Text", "csv" to "Table (CSV)", "html" to "Web page")[it].orEmpty() }) { form = it }
    SheetEnd("Save", onClose, items.isNotEmpty()) {
        val rows = org.json.JSONArray(items.map { org.json.JSONArray(listOf(it.name, kindTitle(it.kind), if (it.dir) "" else sizeText(it.size), fullDate(it.modified))) })
        val to = freeName(File(folder, "${File(folder).name} list.$form"))
        app.change("listing", "to" to to.path, "title" to File(folder).name, "form" to form, "head" to listOf("Name", "Type", "Size", "Changed"), "rows" to rows)
        onClose()
    }
}

/** Finds a folder without leaving the page. */
@Composable
fun PlaceSheet(
    app: AppState,
    title: String,
    button: String,
    start: String,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) = Column {
    var at by remember { mutableStateOf(start) }
    val folders by produceState<List<Item>?>(null, at) { value = withContext(Dispatchers.IO) { File(at).listFiles { f -> f.isDirectory && !f.isHidden }.orEmpty().map { it.item() }.sortedAs(com.blackshadowde.foldo.data.Order.Name) } }
    val root = app.drives.firstOrNull { at == it.path || at.startsWith(it.path + "/") }
    SheetTitle(title)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Sign.Back, "One folder up") { if (root != null && at != root.path) File(at).parent?.let { at = it } else app.drives.firstOrNull { it != root }?.let { at = it.path } }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Words(if (at == root?.path) root.name else File(at).name, 16.sp, FontWeight.ExtraBold, lines = 1)
            Words(if (root != null) at.removePrefix(root.path).ifEmpty { "${sizeText(root.free)} free" } else at, 12.sp, color = Soft, lines = 1)
        }
    }
    LazyColumn(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 160.dp, max = 330.dp)) {
        if (folders?.isEmpty() == true) item { Words("No folders in here", 14.sp, color = Soft, modifier = Modifier.padding(vertical = 24.dp)) }
        items(folders.orEmpty(), key = { it.path }) { item ->
            Row(Modifier.press(depth = 0.98f) { at = item.path }.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                FolderIcon(tintOf(item.name), null, 36.dp)
                Words(item.name, 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                SignIcon(Sign.Next, 16.dp, Soft)
            }
        }
    }
    SheetEnd(button, onClose) {
        onClose()
        onDone(at)
    }
}

// ---- everything about something

@Composable
fun DetailsSheet(
    app: AppState,
    items: List<Item>,
    onClose: () -> Unit,
) = Column {
    val one = items.singleOrNull()
    val sum = asked(items) { Engine.run("measure", "sources" to items.map { it.path }) }?.getOrNull()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (one != null) {
            if (one.dir) FolderIcon(tintOf(one.name), null, 58.dp) else Picture(one, Modifier.size(68.dp), 20.dp, big = true)
            GapWide(16.dp)
        }
        Column(Modifier.weight(1f)) {
            Words(one?.name ?: "${items.size} selected", 19.sp, FontWeight.ExtraBold, lines = 3)
            Words(if (one != null) if (one.dir) "Folder" else kindTitle(one.kind).let { if (one.extension.isNotEmpty()) "$it, ${one.extension.uppercase()}" else it } else "Together", 14.sp, color = Soft)
        }
    }
    Gap(10.dp)
    val copy = { text: String -> app.copyText(text) }
    val size = sum?.let { listOfNotNull(sizeText(it.getLong("bytes")), if (one == null || one.dir) countText(it.getInt("files"), "file") else null, it.getInt("folders").let { n -> if (one == null || one.dir) (n - items.count { i -> i.dir }).takeIf { r -> r > 0 }?.let { r -> countText(r, "folder") } else null }).joinToString(", ") } ?: "Counting"
    Fact("Size", size, onCopy = copy)
    if (one != null) {
        Fact("Changed", fullDate(one.modified), onCopy = copy)
        Fact("Place", one.file.parent.orEmpty(), onCopy = copy)
        val mark = app.marks.of(one.path)
        if (!mark.nothing) Fact("Notes", listOfNotNull(mark.tints.joinToString(", ") { it.label }.ifEmpty { null }, if (mark.stars > 0) countText(mark.stars, "star") else null, mark.comment.ifEmpty { null }).joinToString("\n"))
        if (one.kind == Kind.Archive) ArchiveFacts(one)
        if (one.kind == Kind.Music) {
            asked(one) { Engine.run("song", "file" to one.path) }?.getOrNull()?.let { s ->
                val said = listOf("title", "artist", "album", "year").mapNotNull { s.words(it) }
                if (said.isNotEmpty()) Fact("Song", said.joinToString("\n"), onCopy = copy)
            }
        }
        if (one.kind == Kind.Photo) PhotoFacts(one, copy)
        if (!one.dir) Sums(one, copy)
    }
    Gap(12.dp)
    WideButton("Done", Modifier.fillMaxWidth(), strong = false, onClick = onClose)
}

@Composable
private fun ArchiveFacts(item: Item) {
    val got = asked(item) { Engine.run("details", "file" to item.path) } ?: return
    val d = got.getOrNull() ?: return
    val unpacked = d.getLong("size")
    val packed = d.getLong("packed").coerceAtLeast(1)
    Fact("Inside", "${countText(d.getInt("files"), "file")}, ${sizeText(unpacked)} unpacked" + if (unpacked > packed) ", ${100 - packed * 100 / unpacked}% saved" else "")
    val how = d.optJSONArray("methods").strings().joinToString(", ")
    if (how.isNotEmpty()) Fact("Packed with", how + if (d.optBoolean("locked")) ", with a password" else "")
    d.words("comment")?.let { Fact("Comment", it) }
}

@Composable
private fun PhotoFacts(
    item: Item,
    copy: (String) -> Unit,
) {
    val facts by produceState<List<Pair<String, String>>>(emptyList(), item) { value = withContext(Dispatchers.IO) { runCatching { com.blackshadowde.foldo.data.photoFacts(item.file) }.getOrDefault(emptyList()) } }
    for ((name, value) in facts) Fact(name, value, onCopy = copy)
}

/** Checksums, which take a while for large files, so only when they are asked for. */
@Composable
private fun Sums(
    item: Item,
    copy: (String) -> Unit,
) {
    var wanted by remember(item) { mutableStateOf(false) }
    var given by remember(item) { mutableStateOf("") }
    if (!wanted) {
        WideButton("Checksums", Modifier.padding(top = 10.dp).fillMaxWidth(), strong = false, sign = Sign.Check) { wanted = true }
        return
    }
    val got = asked(item) { Engine.run("sums", "file" to item.path) }
    if (got == null) {
        Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Melting(26.dp)
            Words("Reading the whole file", 14.sp, color = Soft)
        }
        return
    }
    val all = got.getOrNull()?.optJSONArray("sums")
    if (all == null) {
        Words(got.exceptionOrNull()?.words().orEmpty(), 14.sp, color = Soft)
        return
    }
    val sums = List(all.length()) { all.getJSONArray(it).let { a -> a.getString(0) to a.getString(1) } }
    Input(given, "Paste a checksum to compare") { given = it }
    val same = sums.firstOrNull { it.second.equals(given.trim(), ignoreCase = true) }
    if (given.isNotBlank()) Words(if (same != null) "It fits: ${same.first}" else "It fits none of these", 14.sp, FontWeight.SemiBold, if (same != null) Mint else Coral, modifier = Modifier.padding(top = 6.dp))
    for ((name, sum) in sums) Fact(name, sum, mono = true, onCopy = copy)
}

/** The tags of a file, as small dots. */
@Composable
fun Dots(
    app: AppState?,
    path: String,
    modifier: Modifier = Modifier,
) {
    val mark = app?.let {
        it.noted
        it.marks.of(path)
    } ?: return
    if (mark.nothing) return
    // On a ground of its own, because files are light and folders have every colour.
    Row(modifier.clip(CircleShape).background(Color(0x99101218)).padding(horizontal = 6.dp, vertical = 3.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        for (tint in mark.tints) Box(Modifier.size(9.dp).clip(CircleShape).background(Color(tint.rgb)).border(1.dp, Color(0x40000000), CircleShape))
        if (mark.stars > 0) {
            StarIcon(true, 12.dp)
            Words("${mark.stars}", 11.sp, FontWeight.SemiBold)
        }
    }
}

fun AppState.sheet(content: @Composable (close: () -> Unit) -> Unit) {
    ask = Ask.Sheet(content)
}

val LocalApp = androidx.compose.runtime.staticCompositionLocalOf<AppState?> { null }
