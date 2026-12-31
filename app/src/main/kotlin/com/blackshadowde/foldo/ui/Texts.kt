// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

// ---- text

private val CODE = setOf("kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "c", "h", "cpp", "hpp", "cs", "rs", "go", "rb", "php", "swift", "sh", "bash", "zsh", "lua", "dart", "sql", "css", "scss", "gradle", "json", "yaml", "yml", "toml", "xml", "html", "ini", "conf", "properties")
private val HASHES = setOf("py", "sh", "bash", "zsh", "rb", "yaml", "yml", "toml", "ini", "conf", "properties")
private val WORDS =
    ("abstract as async await bool boolean break case catch char class const continue crate data def default delete do double else elif end enum export extends extern false final finally float fn for from fun func function if implements impl import in " +
        "inline instanceof int interface internal is lambda let long match mod mut namespace new nil none null object of open operator or out override package pass private protected pub public raise readonly return self short static struct super suspend " +
        "switch template then this throw throws trait true try type typedef union unsafe use using val var virtual void volatile when where while with yield and not select insert update into values set create table").split(' ').toSet()

/** Colours for one line of program text. Good enough for reading, without knowing the language in full. */
fun painted(
    line: String,
    ending: String,
): AnnotatedString {
    if (ending !in CODE || line.length > 4000) return AnnotatedString(line)
    return buildAnnotatedString {
        append(line)
        var i = 0
        val note = Color(0xFF8E9AAF)
        while (i < line.length) {
            val c = line[i]
            when {
                line.startsWith("//", i) && ending !in HASHES || c == '#' && ending in HASHES || line.startsWith("--", i) && (ending == "sql" || ending == "lua") -> {
                    addStyle(SpanStyle(note), i, line.length)
                    return@buildAnnotatedString
                }
                line.startsWith("/*", i) || line.startsWith("<!--", i) -> {
                    val end = line.indexOf(if (c == '/') "*/" else "-->", i + 2).let { if (it < 0) line.length else it + if (c == '/') 2 else 3 }
                    addStyle(SpanStyle(note), i, end)
                    i = end
                }
                c == '"' || c == '\'' || c == '`' -> {
                    var end = i + 1
                    while (end < line.length && line[end] != c) end += if (line[end] == '\\') 2 else 1
                    end = (end + 1).coerceAtMost(line.length)
                    addStyle(SpanStyle(Color(0xFFA9E5C4)), i, end)
                    i = end
                }
                c.isDigit() -> {
                    var end = i + 1
                    while (end < line.length && (line[end].isLetterOrDigit() || line[end] == '.' || line[end] == '_')) end++
                    addStyle(SpanStyle(Color(0xFFFFCF73)), i, end)
                    i = end
                }
                c.isLetter() || c == '_' || c == '@' -> {
                    var end = i + 1
                    while (end < line.length && (line[end].isLetterOrDigit() || line[end] == '_')) end++
                    val word = line.substring(i, end)
                    if (word in WORDS || word.lowercase() in WORDS && ending == "sql") {
                        addStyle(SpanStyle(Color(0xFFC9B4FF), fontWeight = FontWeight.SemiBold), i, end)
                    } else if (end < line.length && line[end] == '(') {
                        addStyle(SpanStyle(Color(0xFF9CCBFF)), i, end)
                    } else if (c == '@' || c.isUpperCase() && word.length > 1) {
                        addStyle(SpanStyle(Color(0xFFFFB9A3)), i, end)
                    }
                    i = end
                }
                else -> i++
            }
        }
    }
}

private fun loud(line: String): Color? {
    val head = line.take(200).uppercase()
    return when {
        "ERROR" in head || "FATAL" in head || " E/" in head || "EXCEPTION" in head -> Coral
        "WARN" in head || " W/" in head -> Amber
        "DEBUG" in head || "TRACE" in head || "VERBOSE" in head -> Color(0x99FFFFFF)
        else -> null
    }
}

/** Text to read, and to change when it isn't too long. */
@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
@Composable
fun TextView(
    app: AppState,
    item: Item,
    log: Boolean,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
) {
    var round by remember { mutableStateOf(0) }
    val got = asked(item.path, round) { Engine.run("text", "file" to item.path) }
    val text = got?.getOrNull()
    var edited by remember(got) { mutableStateOf<String?>(null) }
    var find by remember { mutableStateOf<String?>(null) }
    var bare by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val open = text?.optLong("open") ?: 0
    DisposableEffect(open) { onDispose { if (open > 0) kotlinx.coroutines.GlobalScope.launch { runCatching { Engine.run("close", "open" to open) } } } }
    val whole = text?.getString("text")
    val save = { anyway: Boolean ->
        val now = edited
        if (now != null) {
            scope.launch {
                runCatching { Engine.run("save", "open" to open, "text" to now, "anyway" to anyway) }
                    .onSuccess {
                        app.say("Saved")
                        round++
                    }.onFailure {
                        if ("Another app" in it.words()) app.ask = Ask.Sure("Save anyway?", it.words() + ". Its changes would be lost.", "Save") { scope.launch { runCatching { Engine.run("save", "open" to open, "text" to now, "anyway" to true) }.onSuccess { round++ } } } else app.say(it.words())
                    }
            }
        }
        Unit
    }
    val leave = {
        val now = edited
        if (now != null && now != whole) {
            app.ask = Ask.Sure("Throw away your changes?", "They haven't been saved.", "Throw away") { edited = null }
        } else if (now != null) {
            edited = null
        } else {
            onBack()
        }
    }
    androidx.activity.compose.BackHandler(edited != null) { leave() }
    TopLine(item.name, leave, note = if (text != null) listOfNotNull(sizeText(item.size), text.optString("coding"), if (text.optBoolean("cut")) "only the beginning" else null).joinToString(", ") else sizeText(item.size)) {
        if (edited != null) {
            WideButton("Save") { save(false) }
        } else {
            RoundButton(Sign.Search, "Find") { find = if (find == null) "" else null }
            if (text?.optBoolean("canSave") == true && !app.isCopy(item) && (whole?.length ?: 0) < 400_000) RoundButton(Sign.Edit, "Change the text") { edited = whole }
            ends()
        }
    }
    if (got == null) return Waiting()
    if (whole == null) return Empty(got.exceptionOrNull()?.words().orEmpty())
    val now = edited
    if (now != null) {
        Box(Modifier.fillMaxSize().imePadding().padding(horizontal = 10.dp).pane(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), 0.08f)) {
            BasicTextField(now, { edited = it }, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp).padding(bottom = 60.dp), textStyle = type(14.sp).copy(fontFamily = FontFamily.Monospace, lineHeight = 21.sp), cursorBrush = SolidColor(LocalTones.current.accent))
        }
        return
    }
    val words = find
    if (words != null) Input(words, if (log) "Only lines with these words" else "Find in the text", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), focus = true, sign = Sign.Search) { find = it }
    val secret = item.name.startsWith(".env") || item.extension == "env"
    val all = remember(whole) { whole.split('\n') }
    val lines = remember(all, words) { all.withIndex().filter { words.isNullOrBlank() || it.value.contains(words, ignoreCase = true) }.toList() }
    if (!words.isNullOrBlank()) Words(countText(lines.size, "line"), 13.sp, color = Soft, modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp))
    if (secret) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Chip("Show the secrets", bare) { bare = !bare } }
    val prose = item.extension !in CODE && !log
    val size = app.prefs.textSize
    val digits = all.size.toString().length
    SelectionContainer(Modifier.padding(horizontal = 10.dp).fillMaxSize().pane(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), 0.08f)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 14.dp, bottom = edges.calculateBottomPadding() + 40.dp)) {
            items(lines.size) { i ->
                val (n, line) = lines[i]
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    if (!prose) BasicText("${n + 1}", Modifier.width((digits * 8 + 10).dp).padding(end = 10.dp, top = 2.dp), style = type(11.sp, color = Color(0x66FFFFFF), align = TextAlign.End).copy(fontFamily = FontFamily.Monospace))
                    val seen = if (secret && !bare && '=' in line && !line.trimStart().startsWith("#")) line.substringBefore('=') + "=" + "\u2022".repeat(8) else line
                    BasicText(painted(seen.trimEnd('\r'), item.extension), Modifier.weight(1f), style = type((if (prose) 15 else 13).sp * size, color = if (log) loud(line) ?: White else White).copy(fontFamily = if (prose) null else FontFamily.Monospace, lineHeight = (if (prose) 23 else 19).sp * size))
                }
            }
        }
    }
}

// ---- bytes

/** The bytes of a file, in base 16 and as letters. */
@Composable
fun BytesView(
    item: Item,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
    note: String? = null,
) = Column(Modifier.fillMaxSize()) {
    TopLine(item.name, onBack, note = note ?: sizeText(item.size), ends = ends)
    BoxWithConstraints(Modifier.padding(horizontal = 10.dp).fillMaxSize().pane(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), 0.08f)) {
        val across = if (maxWidth > 700.dp) 16 else 8
        val size = File(item.path).length()
        val pages = remember(item) { mutableStateMapOf<Long, ByteArray>() }
        var wanted by remember { mutableStateOf(0L) }
        LaunchedEffect(item, wanted) {
            withContext(Dispatchers.IO) {
                runCatching {
                    RandomAccessFile(item.path, "r").use { f ->
                        for (p in listOf(wanted, wanted + 1)) {
                            if (p in pages || p * PAGE >= size) continue
                            f.seek(p * PAGE)
                            val got = ByteArray(PAGE)
                            val n = f.read(got).coerceAtLeast(0)
                            pages[p] = got.copyOf(n)
                        }
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 14.dp, bottom = edges.calculateBottomPadding() + 30.dp)) {
            items(((size + across - 1) / across).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) { i ->
                val from = i.toLong() * across
                val page = from / PAGE
                val bytes = pages[page]
                if (bytes == null || (page + 1) !in pages && from % PAGE > PAGE / 2) wanted = page
                val at = (from % PAGE).toInt()
                val row = bytes?.let { it.copyOfRange(at.coerceAtMost(it.size), (at + across).coerceAtMost(it.size)) } ?: ByteArray(0)
                val mono = type(12.sp).copy(fontFamily = FontFamily.Monospace)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), Arrangement.spacedBy(12.dp)) {
                    BasicText(String.format("%08X", from), style = mono.copy(color = Color(0x73FFFFFF)))
                    BasicText(row.joinToString(" ") { String.format("%02X", it) }, Modifier.weight(1f), style = mono, maxLines = 1)
                    BasicText(row.map { b -> val c = b.toInt() and 0xFF; if (c in 32..126) c.toChar() else '\u00b7' }.joinToString(""), style = mono.copy(color = Mint), maxLines = 1)
                }
            }
        }
    }
}

private const val PAGE = 4096

// ---- PDF

/** Pages of a PDF. Only one can be drawn at a time, which is why they wait for each other. */
private class Pages(
    file: File,
) : AutoCloseable {
    private val open = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val pdf = PdfRenderer(open)
    private val gate = Mutex()
    val sizes: List<Pair<Int, Int>> = (0 until pdf.pageCount).map { i -> if (i < 40) pdf.openPage(i).use { it.width to it.height } else 0 to 0 }

    suspend fun draw(
        at: Int,
        wide: Int,
    ): ImageBitmap? =
        gate.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    pdf.openPage(at).use { page ->
                        val out = Bitmap.createBitmap(wide, (wide.toLong() * page.height / page.width).toInt().coerceIn(1, 8000), Bitmap.Config.ARGB_8888)
                        out.eraseColor(android.graphics.Color.WHITE)
                        page.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out.asImageBitmap()
                    }
                }.getOrNull()
            }
        }

    override fun close() {
        runCatching { pdf.close() }
        runCatching { open.close() }
    }
}

@Composable
fun PdfView(
    app: AppState,
    item: Item,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
) {
    val got by produceState<Result<Pages>?>(null, item) { value = withContext(Dispatchers.IO) { runCatching { Pages(item.file) } } }
    val pages = got?.getOrNull()
    // Closes the one that was open here, not the one that is open by then.
    DisposableEffect(pages) { onDispose { pages?.close() } }
    var dark by remember { mutableStateOf(app.prefs.darkPaper) }
    var beside by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val count = pages?.sizes?.size ?: 0
    val at by remember { derivedStateOf { state.firstVisibleItemIndex } }
    val now = (if (beside) at * 2 else at) + 1
    TopLine(item.name, onBack, note = if (count > 0) "Page $now of $count" else sizeText(item.size)) {
        RoundButton(Sign.Eye, "How it looks") {
            app.sheet { close ->
                Column {
                    SheetTitle("Pages")
                    var night by remember { mutableStateOf(dark) }
                    var two by remember { mutableStateOf(beside) }
                    var to by remember { mutableStateOf("") }
                    Toggle("Dark paper", night) {
                        night = it
                        dark = it
                        app.prefs.darkPaper = it
                    }
                    Toggle("Two pages side by side", two) {
                        two = it
                        beside = it
                    }
                    Input(to, "Go to page, 1 to $count", number = true) { to = it.filter { c -> c.isDigit() } }
                    val page = to.toIntOrNull()?.takeIf { it in 1..count }
                    SheetEnd("Go", close, page != null) {
                        close()
                        scope.launch { state.scrollToItem(if (beside) (page!! - 1) / 2 else page!! - 1) }
                    }
                }
            }
        }
        ends()
    }
    if (got == null) return Waiting()
    if (pages == null) {
        return Column {
            Empty("This PDF can't be opened. It may be damaged or protected with a password.")
            WideButton("Open with another app", Modifier.padding(horizontal = 40.dp)) { app.openOutside(item) }
        }
    }
    var scale by remember { mutableStateOf(1f) }
    val side = rememberScrollState()
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            // Two fingers make it larger; one finger scrolls as usual.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1) {
                        scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        val wide = maxWidth
        Box(Modifier.fillMaxSize().horizontalScroll(side)) {
            LazyColumn(Modifier.width(wide * scale), state, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = edges.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                items(if (beside) (count + 1) / 2 else count) { i ->
                    Row(Modifier.widthIn(max = 1000.dp * scale), Arrangement.spacedBy(8.dp)) {
                        for (page in if (beside) listOf(i * 2, i * 2 + 1).filter { it < count } else listOf(i)) PdfPage(pages, page, dark, scale, Modifier.weight(1f))
                        if (beside && i * 2 + 1 >= count) Box(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private val Night = ColorMatrix(floatArrayOf(-0.86f, 0f, 0f, 0f, 240f, 0f, -0.86f, 0f, 0f, 241f, 0f, 0f, -0.84f, 0f, 243f, 0f, 0f, 0f, 1f, 0f))

@Composable
private fun PdfPage(
    pages: Pages,
    at: Int,
    dark: Boolean,
    scale: Float,
    modifier: Modifier,
) = BoxWithConstraints(modifier) {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.roundToPx() }.coerceIn(100, 3000)
    // Drawn anew only in steps, not with every movement of the fingers.
    val step = (px / 400) * 400 + 400
    val image by produceState<ImageBitmap?>(null, pages, at, step) { value = pages.draw(at, step.coerceAtMost(3000)) ?: value }
    val (w, h) = pages.sizes[at].let { if (it.first > 0) it else (image?.width ?: 595) to (image?.height ?: 842) }
    Box(Modifier.fillMaxWidth().aspectRatio(w.toFloat() / h).clip(RoundedCornerShape((6 * scale).coerceAtMost(12f).dp)).background(if (dark) Color(0xFF17191F) else Color.White)) {
        val shown = image
        if (shown != null) Image(shown, "Page ${at + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = if (dark) ColorFilter.colorMatrix(Night) else null) else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Melting(40.dp, Color(0xFFB9BCC8)) }
    }
}
