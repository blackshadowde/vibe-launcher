// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.strings
import com.blackshadowde.foldo.engine.words
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What documents are printed on: a light sheet, or a dark one for the night. */
class Sheet(
    val ground: Color,
    val ink: Color,
    val faint: Color,
    val dark: Boolean,
    val size: Float = 1f,
)

fun sheetOf(
    dark: Boolean,
    size: Float,
) = if (dark) Sheet(Color(0xFF17191F), Color(0xFFE7E8EC), Color(0xFF9A9DA8), true, size) else Sheet(Color(0xFFFCFCFA), Color(0xFF1D1E22), Color(0xFF6B6E78), false, size)

/** A colour of the document, changed where it couldn't be read on this paper. */
private fun Sheet.fit(
    rgb: Long,
    on: Color = ground,
): Color {
    if (rgb < 0) return ink
    val color = Color(0xFF000000 or rgb)
    val apart = kotlin.math.abs(color.luminance() - on.luminance())
    return if (apart < 0.12f) if (on.luminance() < 0.4f) Color(0xFFE7E8EC) else Color(0xFF1D1E22) else color
}

/** The picture of a document that is open in the engine. */
@Composable
fun rememberInner(
    open: Long,
    id: Int,
): ImageBitmap? = produceState<ImageBitmap?>(null, open, id) { value = runCatching { Engine.bytes("picture", "open" to open, "id" to id).picture() }.getOrNull() }.value

/** What `bytes` of the engine gives for pictures. */
fun ByteArray.picture(): ImageBitmap? {
    if (isEmpty()) return null
    if (this[0].toInt() == 1) {
        val b = java.nio.ByteBuffer.wrap(this, 1, size - 1)
        val w = b.int
        val h = b.int
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        out.copyPixelsFromBuffer(b.slice())
        return out.asImageBitmap()
    }
    val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(this, 2, this.size - 2, size)
    var less = 1
    while (maxOf(size.outWidth, size.outHeight) / less > 2600) less *= 2
    val got = android.graphics.BitmapFactory.decodeByteArray(this, 2, this.size - 2, android.graphics.BitmapFactory.Options().apply { inSampleSize = less }) ?: return null
    val turn = mapOf(3 to 180f, 6 to 90f, 8 to 270f)[this[1].toInt()] ?: return got.asImageBitmap()
    return android.graphics.Bitmap.createBitmap(got, 0, 0, got.width, got.height, android.graphics.Matrix().apply { postRotate(turn) }, true).asImageBitmap()
}

/** Text of a document with its looks. [by]: how large a point is. */
fun JSONObject.styled(
    sheet: Sheet,
    by: Float,
    on: Color = sheet.ground,
    onLink: (String) -> Unit = {},
): AnnotatedString =
    buildAnnotatedString {
        val text = getString("x")
        val all = getJSONArray("s")
        val title = getInt("h") > 0
        for (i in 0 until all.length()) {
            val s = all.getJSONArray(i)
            val part = text.substring(s.getInt(0).coerceIn(0, text.length), s.getInt(1).coerceIn(0, text.length))
            val bits = s.getInt(2)
            val link = if (s.isNull(6)) null else s.getString(6)
            val lines = listOfNotNull(if (bits and 4 != 0) TextDecoration.Underline else null, if (bits and 8 != 0) TextDecoration.LineThrough else null)
            val back = s.getLong(5)
            val ground = if (back >= 0) Color(0xFF000000 or back) else on
            val style =
                SpanStyle(
                    color = if (link != null) (if (on.luminance() < 0.4f) Color(0xFF8FBCFF) else Color(0xFF1C5FC4)) else sheet.fit(s.getLong(4), ground),
                    fontSize = (s.getDouble(3).toFloat() * by).coerceIn(5f, 90f).sp,
                    fontWeight = if (bits and 1 != 0 || title) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (bits and 2 != 0) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = if (lines.isEmpty()) null else TextDecoration.combine(lines),
                    baselineShift = if (bits and 16 != 0) BaselineShift.Superscript else if (bits and 32 != 0) BaselineShift.Subscript else null,
                    fontFamily = if (bits and 64 != 0) FontFamily.Monospace else null,
                    background = if (back >= 0) ground else Color.Unspecified,
                )
            if (link != null && link.startsWith("http")) {
                withLink(LinkAnnotation.Clickable(link, TextLinkStyles(style)) { onLink(link) }) { append(part) }
            } else {
                pushStyle(style)
                append(part)
                pop()
            }
        }
    }

/** Blocks as the engine gives them: paragraphs, tables, pictures. */
@Composable
fun ColumnScope.Blocks(
    blocks: JSONArray,
    open: Long,
    sheet: Sheet,
    by: Float,
    on: Color = sheet.ground,
    slide: Boolean = false,
    onLink: (String) -> Unit = {},
) {
    for (block in blocks.objects()) {
        when (block.getString("t")) {
            "p" -> Paragraph(block, sheet, by, on, slide, onLink)
            "table" -> TableBlock(block, open, sheet, by, on, onLink)
            "pic" -> {
                val image = rememberInner(open, block.getInt("id"))
                val w = block.getDouble("w").toFloat() * by
                Box(Modifier.padding(vertical = 6.dp).align(Alignment.CenterHorizontally)) {
                    if (image != null) Image(image, block.optString("alt"), Modifier.widthIn(max = if (w > 24) w.dp else 600.dp).fillMaxWidth().aspectRatio(image.width.toFloat() / image.height).clip(RoundedCornerShape(6.dp)))
                }
            }
            "chart" -> ChartBlock(block, sheet, Modifier.fillMaxWidth().padding(vertical = 8.dp).height(230.dp))
            "rule" -> Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.dp).background(sheet.faint.copy(alpha = 0.4f)))
            "page" -> Gap(18.dp)
        }
    }
}

@Composable
private fun Paragraph(
    p: JSONObject,
    sheet: Sheet,
    by: Float,
    on: Color,
    slide: Boolean,
    onLink: (String) -> Unit,
) {
    val fill = p.optLong("f", -1)
    val ground = if (fill >= 0) Color(0xFF000000 or fill) else on
    val text = remember(p, sheet, by) { p.styled(sheet, by, ground, onLink) }
    val marker = p.words("m")
    val code = !p.isNull("c")
    val left = (p.getDouble("l").toFloat() * by).coerceIn(0f, 140f)
    val style =
        TextStyle(
            color = sheet.fit(-1, ground),
            fontSize = (11 * by).sp,
            lineHeight = if (slide) 1.18.em else 1.45.em,
            fontFamily = if (code) FontFamily.Monospace else null,
            textAlign = when (p.getInt("a")) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start },
            textDirection = if (p.optBoolean("r")) TextDirection.Rtl else TextDirection.Content,
        )
    val space = { key: String -> (p.getDouble(key).toFloat() * by).coerceIn(0f, 40f).dp }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = space("b"), bottom = space("e") + if (slide) 0.dp else 3.dp)
            .then(if (fill >= 0) Modifier.background(ground, RoundedCornerShape(if (code) 0.dp else 4.dp)) else if (code) Modifier.background(sheet.faint.copy(alpha = 0.12f)) else Modifier)
            .padding(start = if (marker != null) (left - 18 * by).coerceAtLeast(0f).dp else left.dp)
            .then(if (code) Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp) else Modifier),
    ) {
        if (marker != null) BasicText(marker, Modifier.widthIn(min = (18 * by).dp), style = style.copy(textAlign = TextAlign.Start, fontSize = ((p.getJSONArray("s").optJSONArray(0)?.getDouble(3)?.toFloat() ?: 11f) * by).sp))
        if (p.getString("x").isNotEmpty()) BasicText(text, if (code) Modifier else Modifier.weight(1f), style = style)
    }
}

@Composable
private fun TableBlock(
    t: JSONObject,
    open: Long,
    sheet: Sheet,
    by: Float,
    on: Color,
    onLink: (String) -> Unit,
) {
    val columns = t.getInt("columns").coerceIn(1, 60)
    val said = t.getJSONArray("widths")
    val widths = List(columns) { i -> said.optDouble(i, 0.0).toFloat().let { if (it > 4) it else 72f } }
    val line = sheet.faint.copy(alpha = 0.35f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        // As wide as the page, or wider when the words would be squeezed.
        val least = columns * 74f * by
        val all = maxOf(maxWidth.value, least)
        val scroll = rememberScrollState()
        Column(Modifier.then(if (all > maxWidth.value) Modifier.horizontalScroll(scroll) else Modifier).width(all.dp).border(1.dp, line)) {
            for (row in t.getJSONArray("rows").objects()) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    var next = 0
                    for (cell in row.getJSONArray("cells").objects()) {
                        val from = cell.getInt("c").coerceIn(0, columns - 1)
                        val wide = cell.getInt("w").coerceIn(1, columns - from)
                        if (from > next) Box(Modifier.width((widths.subList(next, from).sum() / widths.sum() * all).dp))
                        next = from + wide
                        val fill = cell.optLong("f", -1)
                        val ground = if (fill >= 0) Color(0xFF000000 or fill) else on
                        Column(Modifier.width((widths.subList(from, next).sum() / widths.sum() * all).dp).fillMaxHeight().background(ground).border(0.5.dp, line).padding(horizontal = 6.dp, vertical = 4.dp)) { Blocks(cell.getJSONArray("b"), open, sheet, by, ground, onLink = onLink) }
                    }
                }
            }
        }
    }
}

// ---- charts

/** A chart out of a document, with the numbers the document keeps. */
@Composable
fun ChartBlock(
    c: JSONObject,
    sheet: Sheet,
    modifier: Modifier,
) = Column(modifier) {
    val series = c.getJSONArray("series").objects()
    val names = c.getJSONArray("names").strings()
    val ink = sheet.ink
    c.words("title")?.let { BasicText(it, Modifier.fillMaxWidth().padding(bottom = 6.dp), style = TextStyle(ink, 14.sp, FontWeight.Bold, textAlign = TextAlign.Center)) }
    val values = series.map { s -> s.getJSONArray("values").let { a -> List(a.length()) { if (a.isNull(it)) null else a.getDouble(it).toFloat() } } }
    val colors = series.map { Color(0xFF000000 or it.getLong("colour")) }
    val kind = c.getString("kind")
    Canvas(Modifier.weight(1f).fillMaxWidth()) {
        if (values.isEmpty() || values.all { it.isEmpty() }) return@Canvas
        if (kind == "Pie" || kind == "Ring") {
            val parts = values[0].map { kotlin.math.abs(it ?: 0f) }
            val each = series[0].getJSONArray("each").let { a -> List(a.length()) { Color(0xFF000000 or a.getLong(it)) } }
            val sum = parts.sum().coerceAtLeast(1e-6f)
            val side = minOf(size.width, size.height)
            val at = Offset((size.width - side) / 2, (size.height - side) / 2)
            var from = -90f
            parts.forEachIndexed { i, part ->
                val sweep = part / sum * 360f
                val color = each.getOrNull(i) ?: Color.hsv(i * 47f % 360, 0.55f, 0.85f)
                if (kind == "Ring") drawArc(color, from, sweep, false, at + Offset(side * 0.12f, side * 0.12f), Size(side * 0.76f, side * 0.76f), style = Stroke(side * 0.2f)) else drawArc(color, from, sweep, true, at, Size(side, side))
                from += sweep
            }
            return@Canvas
        }
        val stacked = c.getBoolean("stacked")
        val count = values.maxOf { it.size }
        val tops = if (stacked) (0 until count).map { i -> values.sumOf { (it.getOrNull(i) ?: 0f).toDouble() }.toFloat() } else values.flatten().filterNotNull()
        val most = maxOf(tops.maxOrNull() ?: 1f, 0f)
        val least = minOf(tops.minOrNull() ?: 0f, 0f)
        val span = (most - least).coerceAtLeast(1e-6f)
        val y = { v: Float -> size.height * (1 - (v - least) / span) }
        for (i in 0..4) drawLine(sheet.faint.copy(alpha = 0.25f), Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
        if (kind == "Bars" || kind == "Columns") {
            val flat = kind == "Bars"
            val room = (if (flat) size.height else size.width) / count
            for (i in 0 until count) {
                var base = 0f
                values.forEachIndexed { s, all ->
                    val v = all.getOrNull(i) ?: return@forEachIndexed
                    val wide = if (stacked) room * 0.7f else room * 0.76f / values.size
                    val at = room * i + room * 0.12f + if (stacked) 0f else wide * s
                    val a = if (stacked) base else 0f
                    val b = a + v
                    base = b
                    if (flat) {
                        val x = { n: Float -> size.width * (n - least) / span }
                        drawRoundRect(colors[s], Offset(minOf(x(a), x(b)), at), Size(kotlin.math.abs(x(b) - x(a)), wide * 0.92f), CornerRadius(3.dp.toPx()))
                    } else {
                        drawRoundRect(colors[s], Offset(at, minOf(y(a), y(b))), Size(wide * 0.92f, kotlin.math.abs(y(b) - y(a))), CornerRadius(3.dp.toPx()))
                    }
                }
            }
        } else {
            values.forEachIndexed { s, all ->
                val across = series[s].getJSONArray("across").let { a -> List(a.length()) { a.getDouble(it).toFloat() } }
                val low = across.minOrNull() ?: 0f
                val wide = ((across.maxOrNull() ?: 1f) - low).coerceAtLeast(1e-6f)
                val x = { i: Int -> if (kind == "Points" && i < across.size) size.width * (across[i] - low) / wide else size.width * (i + 0.5f) / count }
                val line = Path()
                var begun = false
                all.forEachIndexed { i, v ->
                    if (v == null) return@forEachIndexed
                    if (kind == "Points") drawCircle(colors[s], 4.dp.toPx(), Offset(x(i), y(v)))
                    if (begun) line.lineTo(x(i), y(v)) else line.moveTo(x(i), y(v))
                    begun = true
                }
                if (kind == "Area" && begun) {
                    val area = Path().apply { addPath(line); lineTo(x(all.lastIndex), y(0f)); lineTo(x(0), y(0f)); close() }
                    drawPath(area, colors[s].copy(alpha = 0.45f))
                }
                if (kind != "Points") drawPath(line, colors[s], style = Stroke(2.5.dp.toPx()))
            }
        }
    }
    val pie = kind == "Pie" || kind == "Ring"
    if (names.isNotEmpty() && !pie) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) { for (name in names.take(12)) BasicText(name, Modifier.weight(1f), style = TextStyle(sheet.faint, 9.sp, textAlign = TextAlign.Center), maxLines = 1) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
        val marks = if (pie) names.mapIndexed { i, n -> n to (series.firstOrNull()?.getJSONArray("each")?.optLong(i, -1)?.takeIf { it >= 0 }?.let { Color(0xFF000000 or it) } ?: Color.hsv(i * 47f % 360, 0.55f, 0.85f)) } else series.mapIndexed { i, s -> s.getString("name") to colors[i] }
        for ((name, color) in marks) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(color))
                BasicText(name, style = TextStyle(sheet.faint, 11.sp))
            }
        }
    }
}

// ---- a document

/** Buttons for the size of the letters and the paper. */
@Composable
private fun RowScope.PaperButtons(
    app: AppState,
    dark: Boolean,
    onSize: (Float) -> Unit,
    onDark: (Boolean) -> Unit,
) {
    RoundButton(Sign.Text, "Size of the letters") {
        app.sheet { close ->
            Column {
                var size by remember { mutableStateOf(app.prefs.textSize) }
                SheetTitle("How it looks")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Words("A", 14.sp, FontWeight.ExtraBold)
                    Slide(size, Modifier.weight(1f).padding(horizontal = 8.dp), "Size of the letters", 0.6f, 2f) {
                        size = it
                        onSize(it)
                    }
                    Words("A", 26.sp, FontWeight.ExtraBold)
                }
                var night by remember { mutableStateOf(dark) }
                Toggle("Dark paper", night) {
                    night = it
                    onDark(it)
                }
                Gap(10.dp)
                WideButton("Done", Modifier.fillMaxWidth(), strong = false, onClick = close)
            }
        }
    }
}

/** Gets the blocks of a document in pieces, as far as they are looked at. */
@Composable
private fun rememberBlocks(
    open: Long,
    count: Int,
): (Int) -> JSONArray? {
    val got = remember(open) { mutableStateMapOf<Int, JSONArray>() }
    var wanted by remember(open) { mutableStateOf(0) }
    val piece = 40
    LaunchedEffect(open, wanted) {
        for (p in listOf(wanted, wanted + 1)) {
            if (p in got || p * piece >= count) continue
            runCatching { got[p] = Engine.run("blocks", "open" to open, "from" to p * piece, "count" to piece).getJSONArray("blocks") }
        }
    }
    return { at ->
        val p = at / piece
        if (p !in got || (p + 1) !in got && at % piece > piece / 2) wanted = p
        got[p]?.optJSONArray(at % piece)
    }
}

@Composable
fun PaperView(
    app: AppState,
    item: Item,
    about: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
    head: (@Composable () -> Unit)? = null,
) {
    val open = about.getLong("open")
    val count = about.getInt("count")
    val contents = about.optJSONArray("contents")
    var size by remember { mutableStateOf(app.prefs.textSize) }
    var dark by remember { mutableStateOf(app.prefs.darkPaper) }
    val sheet = remember(size, dark) { sheetOf(dark, size) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val blocks = rememberBlocks(open, count)
    val words = about.optInt("words")
    TopLine(item.name, onBack, note = if (words > 0) "${countText(words, "word")}, ${sizeText(item.size)}" else sizeText(item.size)) {
        if ((contents?.length() ?: 0) > 1) {
            RoundButton(Sign.Rows, "Contents") {
                app.sheet { close ->
                    Column {
                        SheetTitle("Contents")
                        LazyColumn(Modifier.height(420.dp)) {
                            items(contents!!.length()) { i ->
                                val c = contents.getJSONArray(i)
                                Words(
                                    c.getString(1),
                                    if (c.getInt(0) <= 1) 16.sp else 14.sp,
                                    if (c.getInt(0) <= 1) FontWeight.SemiBold else FontWeight.Medium,
                                    lines = 2,
                                    modifier =
                                        Modifier
                                            .press(depth = 0.98f) {
                                                close()
                                                scope.launch { state.scrollToItem(c.getInt(2) + 1) }
                                            }.fillMaxWidth()
                                            .padding(start = ((c.getInt(0) - 1) * 16).coerceIn(0, 80).dp, top = 9.dp, bottom = 9.dp),
                                )
                            }
                        }
                        WideButton("Done", Modifier.padding(top = 12.dp).fillMaxWidth(), strong = false, onClick = close)
                    }
                }
            }
        }
        PaperButtons(app, dark, {
            size = it
            app.prefs.textSize = it
        }) {
            dark = it
            app.prefs.darkPaper = it
        }
        ends()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        SelectionContainer(Modifier.widthIn(max = 820.dp).padding(horizontal = 10.dp).fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(sheet.ground)) {
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 22.dp, bottom = edges.calculateBottomPadding() + 40.dp)) {
                item { head?.invoke() }
                items(count) { i ->
                    val block = blocks(i)
                    Column(Modifier.fillMaxWidth()) { if (block == null) Gap(24.dp) else Blocks(block, open, sheet, 1.38f * size, onLink = { app.openLink(it) }) }
                }
                about.words("trouble")?.let { item { BasicText(it, Modifier.padding(top = 20.dp), style = TextStyle(sheet.faint, 13.sp)) } }
            }
        }
    }
}

// ---- slides

@Composable
fun DeckView(
    app: AppState,
    item: Item,
    about: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: @Composable RowScope.() -> Unit,
) {
    val open = about.getLong("open")
    val count = about.getInt("count")
    val slides = remember(open) { mutableStateMapOf<Int, JSONObject>() }
    var one by remember { mutableStateOf<Int?>(null) }
    TopLine(item.name, { if (one != null) one = null else onBack() }, note = countText(count, "slide"), ends = ends)
    androidx.activity.compose.BackHandler(one != null) { one = null }
    val ratio = (about.getDouble("width") / about.getDouble("height")).toFloat().coerceIn(0.3f, 4f)
    val shown = one
    if (shown != null) {
        val pages = rememberPagerState(shown) { count }
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(pages, Modifier.weight(1f), pageSpacing = 12.dp, contentPadding = PaddingValues(horizontal = 10.dp)) { at ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.Center) {
                    Box(Modifier.fillMaxWidth().aspectRatio(ratio)) { Slide(open, at, slides, about) }
                    val notes = slides[at]?.optJSONArray("notes")
                    if (notes != null && notes.length() > 0) {
                        Column(Modifier.padding(top = 14.dp).fillMaxWidth().pane(RoundedCornerShape(22.dp)).padding(16.dp)) {
                            Title("Notes")
                            Blocks(notes, open, sheetOf(true, 1f), 1.25f, Color.Black)
                        }
                    }
                }
            }
            Words("${pages.currentPage + 1} of $count", 14.sp, FontWeight.SemiBold, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp).padding(bottom = edges.calculateBottomPadding()))
        }
        return
    }
    val titles = about.getJSONArray("titles").strings()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val across = (maxWidth / 420.dp).toInt().coerceIn(1, 4)
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(across), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = edges.calculateBottomPadding() + 20.dp)) {
            items(count) { at ->
                Column(Modifier.padding(6.dp).press(depth = 0.98f) { one = at }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(ratio)) { Slide(open, at, slides, about) }
                    Words("${at + 1}  ${titles.getOrElse(at) { "" }}", 13.sp, color = Soft, lines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp))
                }
            }
        }
    }
}

@Composable
private fun Slide(
    open: Long,
    at: Int,
    kept: SnapshotStateMap<Int, JSONObject>,
    about: JSONObject,
) {
    LaunchedEffect(open, at) { if (at !in kept) runCatching { kept[at] = Engine.run("slide", "open" to open, "at" to at) } }
    val slide = kept[at]
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color.White)) {
        if (slide == null) return@BoxWithConstraints Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Melting(36.dp, Color(0xFFB9BCC8)) }
        val by = maxWidth.value / about.getDouble("width").toFloat()
        val ground = Filled(slide.optJSONObject("back"), open, Modifier.fillMaxSize())
        for (shape in slide.getJSONArray("shapes").objects()) ShapeOn(shape, open, by, 0f, 0f, 1f, 1f, ground)
    }
}

/** Draws what an area is filled with. Returns its colour, for the letters on it. */
@Composable
private fun Filled(
    fill: JSONObject?,
    open: Long,
    modifier: Modifier,
): Color {
    if (fill == null) return Color.White
    if (fill.has("c")) {
        val color = Color(0xFF000000 or fill.getLong("c")).copy(alpha = fill.getDouble("a").toFloat())
        Box(modifier.background(color))
        return color
    }
    if (fill.has("stops")) {
        Box(modifier.background(brushOf(fill)))
        return Color(0xFF000000 or fill.getJSONArray("stops").getJSONArray(0).getLong(1))
    }
    val image = rememberInner(open, fill.getInt("pic"))
    if (image != null) Image(image, null, modifier, contentScale = ContentScale.Crop)
    return Color.Gray
}

private fun brushOf(fill: JSONObject): Brush {
    val stops = fill.getJSONArray("stops").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.getDouble(0).toFloat().coerceIn(0f, 1f) to Color(0xFF000000 or it.getLong(1)).copy(alpha = it.getDouble(2).toFloat()) } } }.sortedBy { it.first }
    val all = if (stops.size == 1) stops + stops else stops
    if (fill.isNull("angle")) return Brush.radialGradient(*all.toTypedArray())
    val turn = Math.toRadians(fill.getDouble("angle"))
    return object : androidx.compose.ui.graphics.ShaderBrush() {
        override fun createShader(size: Size): androidx.compose.ui.graphics.Shader {
            val x = kotlin.math.cos(turn).toFloat() * size.width / 2
            val y = kotlin.math.sin(turn).toFloat() * size.height / 2
            return androidx.compose.ui.graphics.LinearGradientShader(Offset(size.width / 2 - x, size.height / 2 - y), Offset(size.width / 2 + x, size.height / 2 + y), all.map { it.second }, all.map { it.first })
        }
    }
}

@Composable
private fun ShapeOn(
    s: JSONObject,
    open: Long,
    by: Float,
    left: Float,
    top: Float,
    kx: Float,
    ky: Float,
    under: Color,
) {
    val x = left + s.getDouble("x").toFloat() * kx
    val y = top + s.getDouble("y").toFloat() * ky
    val w = s.getDouble("w").toFloat() * kx
    val h = s.getDouble("h").toFloat() * ky
    val fill = s.optJSONObject("fill")
    val line = s.optJSONArray("line")
    val turn = s.getDouble("turn").toFloat()
    var ground = under
    Box(Modifier.offset((x * by).dp, (y * by).dp).size((w * by).coerceAtLeast(0f).dp, (h * by).coerceAtLeast(0f).dp).graphicsLayer { rotationZ = turn }) {
        val path = remember(s) { s.words("form")?.let { runCatching { PathParser().parsePathString(it).toPath() }.getOrNull() } }
        val brush = remember(s) { if (fill == null || fill.has("pic")) null else if (fill.has("c")) androidx.compose.ui.graphics.SolidColor(Color(0xFF000000 or fill.getLong("c")).copy(alpha = fill.getDouble("a").toFloat())) else brushOf(fill) }
        if (fill?.has("c") == true && fill.getDouble("a") > 0.5) ground = Color(0xFF000000 or fill.getLong("c"))
        if (fill?.has("pic") == true) rememberInner(open, fill.getInt("pic"))?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        if (brush != null || line != null) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = if (s.getBoolean("fx")) -1f else 1f; scaleY = if (s.getBoolean("fy")) -1f else 1f }) {
                val own = path ?: Path().apply { addRect(androidx.compose.ui.geometry.Rect(0f, 0f, w, h)) }
                val dots = density
                withTransform({ scale(by * dots, by * dots, Offset.Zero) }) {
                    if (brush != null) drawPath(own, brush)
                    if (line != null) drawPath(own, Color(0xFF000000 or line.getLong(1)).copy(alpha = line.getDouble(2).toFloat()), style = Stroke(line.getDouble(0).toFloat().coerceAtLeast(0.4f)))
                }
            }
        }
        if (!s.isNull("pic")) {
            val image = rememberInner(open, s.getInt("pic"))
            val crop = s.getJSONArray("crop")
            if (image != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val cut = List(4) { crop.getDouble(it).toFloat().coerceIn(0f, 0.95f) }
                    val from = androidx.compose.ui.unit.IntOffset((image.width * cut[3]).toInt(), (image.height * cut[0]).toInt())
                    val part = androidx.compose.ui.unit.IntSize((image.width * (1 - cut[3] - cut[1])).toInt().coerceAtLeast(1), (image.height * (1 - cut[0] - cut[2])).toInt().coerceAtLeast(1))
                    drawImage(image, from, part, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()))
                }
            }
        }
        s.optJSONObject("text")?.let { t ->
            val pad = t.getJSONArray("pad")
            val side = { i: Int -> (pad.getDouble(i).toFloat() * by).coerceAtLeast(0f).dp }
            Column(Modifier.fillMaxSize().padding(start = side(3), top = side(0), end = side(1), bottom = side(2)), when (t.getInt("stand")) { 1 -> Arrangement.Center; 2 -> Arrangement.Bottom; else -> Arrangement.Top }) { Blocks(t.getJSONArray("b"), open, sheetOf(false, 1f), by, ground, slide = true) }
        }
        s.optJSONObject("table")?.let { Column(Modifier.fillMaxSize()) { TableBlock(it, open, sheetOf(false, 1f), by, ground) {} } }
        s.optJSONObject("chart")?.let { ChartBlock(it, sheetOf(false, 1f), Modifier.fillMaxSize()) }
    }
    for (kid in s.optJSONArray("kids").objects()) ShapeOn(kid, open, by, x, y, kx, ky, under)
}
