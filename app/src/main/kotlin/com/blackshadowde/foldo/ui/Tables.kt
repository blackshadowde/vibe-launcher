// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.fullDate
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.strings
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One cell. [bits]: 1 bold, 2 slanted, 4 underlined, 8 struck out. [to]: 0 left, 1 middle, 2 right. */
data class Cell(
    val text: String,
    val bits: Int = 0,
    val to: Int = 0,
    val ink: Long = -1,
    val fill: Long = -1,
)

/** A table of any size, of which only the rows on the screen are in memory. */
data class Table(
    val name: String,
    val rows: Int,
    val columns: Int,
    val heads: List<String>,
    val widths: List<Float>,
    /** Rows that say what is below them. */
    val frozen: Int = 0,
)

/** "A" for 0, "AA" for 26. */
fun columnName(n: Int): String {
    var at = n
    var out = ""
    while (true) {
        out = ('A' + at % 26) + out
        if (at < 26) return out
        at = at / 26 - 1
    }
}

/** Shows a table. Both ways it can be moved with the finger, and the names of the columns stay at the top. */
@Composable
fun TableScreen(
    table: Table,
    edges: PaddingValues,
    row: (Int) -> Map<Int, Cell>?,
    onCell: ((Int, Int, String) -> Unit)? = null,
) {
    val sheet = remember { sheetOf(false, 1f) }
    val far = rememberScrollState()
    val line = sheet.faint.copy(alpha = 0.22f)
    val digits = table.rows.toString().length
    val numbers = (18 + digits * 8).dp
    val widths = table.widths.map { it.coerceIn(0f, 360f).dp }
    Column(Modifier.padding(horizontal = 10.dp).fillMaxSize().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(sheet.ground)) {
        Row(Modifier.background(Color(0xFFEFF0F4)).height(38.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(numbers))
            Row(Modifier.horizontalScroll(far)) {
                for (c in 0 until table.columns) BasicText(table.heads.getOrElse(c) { columnName(c) }, Modifier.width(widths[c]).padding(horizontal = 9.dp), style = TextStyle(sheet.faint, 12.sp, FontWeight.Bold, textAlign = if (table.heads.isEmpty()) TextAlign.Center else TextAlign.Start), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 24.dp)) {
            items(table.rows) { r ->
                val cells = row(r)
                Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width, size.height)) }, verticalAlignment = Alignment.CenterVertically) {
                    BasicText("${r + 1}", Modifier.width(numbers).padding(end = 6.dp), style = TextStyle(sheet.faint, 11.sp, textAlign = TextAlign.End))
                    Row(Modifier.horizontalScroll(far)) {
                        for (c in 0 until table.columns) {
                            val cell = cells?.get(c)
                            val ground = if (cell != null && cell.fill >= 0) Color(0xFF000000 or cell.fill) else null
                            Box(
                                Modifier
                                    .width(widths[c])
                                    .heightIn(min = 34.dp)
                                    .then(if (ground != null) Modifier.background(ground) else Modifier)
                                    .drawBehind { drawLine(line, Offset(size.width, 0f), Offset(size.width, size.height)) }
                                    .then(if (onCell != null || cell != null) Modifier.press(depth = 1f) { onCell?.invoke(r, c, cell?.text.orEmpty()) } else Modifier)
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                contentAlignment = when (cell?.to) { 2 -> Alignment.CenterEnd; 1 -> Alignment.Center; else -> Alignment.CenterStart },
                            ) {
                                if (cell != null) {
                                    val dark = ground != null && ground.red * 0.3f + ground.green * 0.6f + ground.blue * 0.1f < 0.45f
                                    BasicText(
                                        cell.text,
                                        style = TextStyle(if (cell.ink >= 0) Color(0xFF000000 or cell.ink) else if (dark) White else sheet.ink, 13.sp, if (cell.bits and 1 != 0 || r < table.frozen) FontWeight.Bold else FontWeight.Normal, if (cell.bits and 2 != 0) FontStyle.Italic else FontStyle.Normal),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Gets rows in pieces, as far as they are looked at. */
@Composable
private fun rememberRows(
    vararg keys: Any?,
    get: suspend (Int, Int) -> List<Map<Int, Cell>>,
): (Int) -> Map<Int, Cell>? {
    val got = remember(*keys) { mutableStateMapOf<Int, List<Map<Int, Cell>>>() }
    var wanted by remember(*keys) { mutableStateOf(0) }
    LaunchedEffect(*keys, wanted) { for (p in listOf(wanted, wanted + 1)) if (p !in got) runCatching { got[p] = get(p * PIECE, PIECE) } }
    return { at ->
        val p = at / PIECE
        if (p !in got || (p + 1) !in got && at % PIECE > PIECE / 2) wanted = p
        got[p]?.getOrNull(at % PIECE)
    }
}

private const val PIECE = 80

@Composable
private fun Names(
    names: List<String>,
    now: Int,
    onPick: (Int) -> Unit,
) {
    if (names.size < 2) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { names.forEachIndexed { i, name -> Chip(name, i == now) { onPick(i) } } }
}

@Composable
fun SheetsView(
    app: AppState,
    item: Item,
    about: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
    onChanged: () -> Unit,
) {
    val open = about.getLong("open")
    val all = about.getJSONArray("sheets").objects()
    val shown = all.indices.filter { !all[it].optBoolean("hidden") }.ifEmpty { all.indices.toList() }
    var at by remember { mutableStateOf(shown.firstOrNull { it == about.optInt("first") } ?: shown[0]) }
    val sheet = all[at.coerceIn(0, all.lastIndex)]
    val csv = about.has("canChange")
    val columns = sheet.getInt("columns")
    val scope = rememberCoroutineScope()
    TopLine(item.name, onBack, note = "${countText(sheet.getInt("rows"), "row")}, ${countText(columns, "column")}", ends = ends)
    Names(shown.map { all[it].getString("name") }, shown.indexOf(at)) { at = shown[it] }
    val rows =
        rememberRows(open, at) { from, count ->
            Engine.run("cells", "open" to open, "sheet" to at, "from" to from, "count" to count).getJSONArray("rows").objects().map { r ->
                val cells = r.getJSONArray("cells")
                (0 until cells.length()).associate { i -> cells.getJSONArray(i).let { it.getInt(0) to Cell(it.getString(1), it.getInt(2), it.getInt(3), it.getLong(4), it.getLong(5)) } }
            }
        }
    val said = sheet.getJSONArray("widths")
    val table = remember(open, at) { Table(sheet.getString("name"), sheet.getInt("rows"), columns, emptyList(), List(columns) { if (it < said.length()) (said.getDouble(it).toFloat() * 1.55f).let { w -> if (w <= 0f) 0f else w.coerceIn(34f, 320f) } else 128f }, if (csv) 1 else sheet.optInt("frozen")) }
    TableScreen(table, edges, rows) { r, c, text ->
        if (about.optBoolean("canChange") && !app.isCopy(item)) {
            app.ask =
                Ask.Name("${columnName(c)}${r + 1}", text, "Save", { null }) { new ->
                    scope.launch {
                        runCatching { Engine.run("setCell", "file" to item.path, "row" to r, "column" to c, "text" to new) }.onSuccess { onChanged() }.onFailure { app.say(it.words()) }
                    }
                }
        } else if (text.isNotEmpty()) {
            app.sheet { close ->
                Column {
                    SheetTitle("${columnName(c)}${r + 1}")
                    Words(text, 16.sp)
                    SheetEnd("Copy", close) {
                        app.copyText(text)
                        close()
                    }
                }
            }
        }
    }
}

/** A SQLite database, opened so that nothing in it can change. */
@Composable
fun DatabaseView(
    item: Item,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
) {
    val app = LocalApp.current
    val base by produceState<Result<SQLiteDatabase>?>(null, item) { value = withContext(Dispatchers.IO) { runCatching { SQLiteDatabase.openDatabase(item.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS) { } } } }
    val db = base?.getOrNull()
    DisposableEffect(db) { onDispose { db?.close() } }
    val tables by produceState<Result<List<Table>>?>(null, db) { if (db != null) value = withContext(Dispatchers.IO) { runCatching { tablesOf(db) } } }
    var at by remember { mutableStateOf(0) }
    val all = tables?.getOrNull()
    val table = all?.getOrNull(at)
    TopLine(item.name, onBack, note = if (table != null) "${table.name}: ${countText(table.rows, "row")}" else sizeText(item.size), ends = ends)
    val wrong = base?.exceptionOrNull() ?: tables?.exceptionOrNull()
    if (wrong != null) return Empty("This is no database, or it is damaged or locked.")
    if (all == null) return Waiting()
    if (table == null) return Empty("There are no tables in it")
    Names(all.map { it.name }, at) { at = it }
    val rows =
        rememberRows(db, at) { from, count ->
            withContext(Dispatchers.IO) {
                db!!.rawQuery("SELECT * FROM ${quoted(table.name)} LIMIT $count OFFSET $from", null).use { c -> generateSequence { if (c.moveToNext()) c else null }.map { row -> (0 until minOf(row.columnCount, 200)).associateWith { cellOf(row, it) } }.toList() }
            }
        }
    TableScreen(table, edges, rows) { r, c, text ->
        app?.sheet { close ->
            Column {
                SheetTitle(table.heads[c], "Row ${r + 1}")
                Words(text.ifEmpty { "Empty" }, 16.sp)
                SheetEnd("Copy", close) {
                    app.copyText(text)
                    close()
                }
            }
        }
    }
}

private fun quoted(name: String) = "\"" + name.replace("\"", "\"\"") + "\""

private fun tablesOf(db: SQLiteDatabase): List<Table> {
    val names = db.rawQuery("SELECT name FROM sqlite_master WHERE type IN ('table', 'view') AND name NOT LIKE 'sqlite_%' ORDER BY type, name", null).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
    return names.mapNotNull { name ->
        runCatching {
            val heads = db.rawQuery("SELECT * FROM ${quoted(name)} LIMIT 0", null).use { it.columnNames.toList().take(200) }
            val count = db.rawQuery("SELECT COUNT(*) FROM ${quoted(name)}", null).use { if (it.moveToFirst()) it.getLong(0) else 0 }
            Table(name, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), heads.size, heads, heads.map { if (it.equals("id", ignoreCase = true)) 64f else 34f + maxOf(it.length * 9f, 86f).coerceAtMost(220f) })
        }.getOrNull()
    }
}

private fun cellOf(
    row: Cursor,
    at: Int,
): Cell =
    when (row.getType(at)) {
        Cursor.FIELD_TYPE_NULL -> Cell("")
        Cursor.FIELD_TYPE_BLOB -> Cell("${sizeText(row.getBlob(at).size.toLong())} of data", 2, ink = 0x8A8D98)
        Cursor.FIELD_TYPE_INTEGER, Cursor.FIELD_TYPE_FLOAT -> Cell(row.getString(at), to = 2)
        else -> Cell(row.getString(at).take(2000))
    }

// ---- structure

private class Knot(
    val key: String,
    val what: String,
    val text: String,
    val value: String?,
    val folds: Boolean,
    val id: Long,
    val depth: Int,
    val path: String,
)

/** JSON, YAML, TOML and XML as a tree that unfolds. */
@Composable
fun TreeView(
    app: AppState,
    item: Item,
    about: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
) {
    var asText by remember { mutableStateOf(false) }
    if (asText) {
        BackHandler { asText = false }
        return TextView(app, item, false, edges, { asText = false }, ends)
    }
    val open = about.getLong("open")
    val rows = remember(open) { mutableStateListOf<Knot>() }
    var unfolded by remember(open) { mutableStateOf(setOf<Long>()) }
    val scope = rememberCoroutineScope()
    suspend fun kids(
        of: Long?,
        depth: Int,
        above: String,
    ) = Engine.run("kids", "open" to open, "of" to of, "most" to 2000).getJSONArray("kids").objects().map { k ->
        val key = k.get("key")
        val name = key.toString()
        val path = if (key is Int) "$above[$name]" else if (name.all { it.isLetterOrDigit() || it == '_' }) (if (above.isEmpty()) name else "$above.$name") else "$above[\"$name\"]"
        Knot(name, k.getString("what"), k.getString("text"), k.words("value"), k.getBoolean("folds"), k.getLong("id"), depth, path)
    }
    LaunchedEffect(open) { if (rows.isEmpty()) runCatching { rows += kids(null, 0, "") } }
    TopLine(item.name, onBack, note = sizeText(item.size)) {
        RoundButton(Sign.Words, "Show the text") { asText = true }
        ends()
    }
    about.optJSONObject("flaw")?.let { Words("Line ${it.getInt("line")}: ${it.getString("what")}", 14.sp, FontWeight.SemiBold, Coral, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 24.dp)) {
        items(rows, key = { "${it.id}/${it.path}" }) { k ->
            val on = k.id in unfolded
            Row(
                Modifier
                    .press(depth = 0.99f, onLong = { app.copyText(k.path, "The path was copied") }) {
                        if (!k.folds) {
                            app.sheet { close ->
                                Column {
                                    SheetTitle(k.key, k.path)
                                    Words(k.value ?: k.text, 16.sp)
                                    SheetEnd("Copy", close) {
                                        app.copyText(k.value ?: k.text)
                                        close()
                                    }
                                }
                            }
                        } else if (on) {
                            val at = rows.indexOf(k)
                            var end = at + 1
                            while (end < rows.size && rows[end].depth > k.depth) end++
                            unfolded = unfolded - rows.subList(at, end).map { it.id }.toSet()
                            rows.removeRange(at + 1, end)
                        } else {
                            unfolded = unfolded + k.id
                            scope.launch { runCatching { rows.addAll(rows.indexOf(k) + 1, kids(k.id, k.depth + 1, k.path)) } }
                        }
                    }.fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .padding(start = (18 + k.depth * 18).coerceAtMost(200).dp, end = 18.dp),
                Arrangement.spacedBy(9.dp),
                Alignment.CenterVertically,
            ) {
                Box(Modifier.width(16.dp)) { if (k.folds) SignIcon(if (on) Sign.Down else Sign.Next, 14.dp, Soft) }
                Words(k.key, 14.sp, FontWeight.SemiBold, if (k.what == "side") Mint else White, lines = 1, modifier = Modifier.widthIn(max = 190.dp))
                if (!k.folds || !on) {
                    val color = when (k.what) { "number" -> Color(0xFFFFCF73); "word" -> Color(0xFFC9B4FF); "text", "side" -> Color(0xFFA9E5C4); else -> Soft }
                    Words(k.text.replace('\n', ' '), 14.sp, color = color, lines = 1, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// ---- facts

/** What there is to know about programs, certificates, packages, torrents and the like. */
@Composable
fun FactsView(
    app: AppState,
    item: Item,
    about: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
) {
    val cards = about.getJSONArray("cards").objects()
    val tables = about.optJSONArray("tables").objects()
    TopLine(item.name, onBack, note = sizeText(item.size), ends = ends)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 24.dp)) {
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Picture(item, Modifier.width(72.dp).height(72.dp), 22.dp, big = true)
                Column {
                    Words(about.optString("title").ifEmpty { item.name }, 24.sp, FontWeight.ExtraBold, lines = 3)
                    about.words("line")?.let { Words(it, 15.sp, color = Soft) }
                }
            }
        }
        items(cards) { card ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().pane(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
                card.words("title")?.let { Title(it) }
                card.words("note")?.let { Words(it, 14.sp, FontWeight.SemiBold, when (card.optString("tone")) { "bad" -> Coral; "warning" -> Amber; else -> Mint }, modifier = Modifier.padding(vertical = 6.dp)) }
                val facts = card.getJSONArray("facts")
                for (i in 0 until facts.length()) {
                    val f = facts.getJSONArray(i)
                    Fact(f.getString(0), said(f), mono = f.getString(1) == "code") { app.copyText(it) }
                }
            }
        }
        for (table in tables) {
            item { Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)) { Title(table.getString("name"), Modifier.weight(1f)); Words("${table.getInt("count")}", 15.sp, FontWeight.SemiBold, Soft) } }
            val wide = table.getInt("wide")
            val heads = table.getJSONArray("heads").strings()
            items(table.getJSONArray("rows").let { r -> List(r.length()) { r.getJSONArray(it) } }) { row ->
                val all = List(row.length()) { said(row.getJSONArray(it)) }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                    BasicText(all.getOrElse(wide) { "" }, style = type(14.sp, FontWeight.SemiBold).copy(fontFamily = if (row.optJSONArray(wide)?.getString(1) == "code") FontFamily.Monospace else Round))
                    val rest = all.filterIndexed { i, t -> i != wide && t.isNotEmpty() }
                    if (rest.isNotEmpty()) Words(all.mapIndexedNotNull { i, t -> if (i == wide || t.isEmpty()) null else if (heads.size > 2) "${heads.getOrElse(i) { "" }} $t" else t }.joinToString(", "), 13.sp, color = Soft)
                }
            }
        }
    }
}

private fun said(f: JSONArray): String =
    if (f.isNull(2)) {
        ""
    } else {
        when (f.getString(1)) {
            "time" -> fullDate(f.getLong(2))
            "size" -> sizeText(f.getLong(2))
            "number" -> String.format(java.util.Locale.getDefault(), "%,d", f.getLong(2))
            else -> f.getString(2)
        }
    }
