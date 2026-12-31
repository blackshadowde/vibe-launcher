// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.fullDate
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.strings
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

private typealias Ends = @Composable RowScope.() -> Unit

// ---- letters

@Composable
fun LetterView(
    app: AppState,
    item: Item,
    l: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    val open = l.getLong("open")
    val scope = rememberCoroutineScope()
    PaperView(app, item.copy(name = l.words("title") ?: item.name), l, edges, onBack, ends) {
        Column(Modifier.padding(bottom = 16.dp)) {
            val ink = Color(0xFF6B6E78)
            BasicText(l.words("title") ?: "No subject", style = TextStyle(paperInk(app), 22.sp, FontWeight.Bold))
            for ((name, key) in listOf("From" to "from", "To" to "to", "Copy" to "copy")) l.words(key)?.let { BasicText("$name  $it", Modifier.padding(top = 4.dp), style = TextStyle(ink, 13.sp)) }
            if (!l.isNull("date")) BasicText(fullDate(l.getLong("date")), Modifier.padding(top = 4.dp), style = TextStyle(ink, 13.sp))
            if (l.optBoolean("sealed")) BasicText("This letter is encrypted. Only the one it was written to can read it.", Modifier.padding(top = 8.dp), style = TextStyle(ink, 13.sp))
            if (l.optInt("remote") > 0) BasicText("Pictures from the internet are left out, because they would tell the sender that you read this.", Modifier.padding(top = 8.dp), style = TextStyle(ink, 13.sp))
            val parts = l.getJSONArray("parts").objects()
            if (parts.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    parts.forEachIndexed { i, p ->
                        Row(
                            Modifier
                                .press {
                                    scope.launch {
                                        runCatching {
                                            val bytes = Engine.bytes("part", "open" to open, "at" to i)
                                            withContext(Dispatchers.IO) { app.opened(p.getString("name")).apply { writeBytes(bytes) } }
                                        }.onSuccess { app.openItem(it.item()) }.onFailure { app.say(it.words()) }
                                    }
                                }.clip(RoundedCornerShape(14.dp))
                                .background(Color(0x1F5A6480))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            Arrangement.spacedBy(8.dp),
                            Alignment.CenterVertically,
                        ) {
                            SignIcon(Sign.Paper, 18.dp, ink)
                            BasicText("${p.getString("name")}  ${sizeText(p.getLong("size"))}", style = TextStyle(paperInk(app), 13.sp, FontWeight.SemiBold))
                        }
                    }
                }
            }
        }
    }
}

private fun paperInk(app: AppState) = if (app.prefs.darkPaper) Color(0xFFE7E8EC) else Color(0xFF1D1E22)

@Composable
fun MailboxView(
    item: Item,
    box: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
    onOpen: (Long, Long) -> Unit,
) {
    val all = box.getJSONArray("letters").objects()
    TopLine(item.name, onBack, note = countText(all.size, "letter"), ends = ends)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 20.dp)) {
        items(all) { l ->
            Column(Modifier.press(depth = 0.98f) { onOpen(l.getLong("from"), l.getLong("length")) }.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row {
                    Words(l.optString("who").ifEmpty { "Unknown" }, 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                    if (!l.isNull("date")) Words(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(l.getLong("date") * 1000)), 12.sp, color = Soft)
                }
                Words(l.optString("subject").ifEmpty { "No subject" }, 14.sp, color = Soft, lines = 1)
            }
        }
    }
}

// ---- people and days

@Composable
fun ContactsView(
    app: AppState,
    item: Item,
    got: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    val all = got.getJSONArray("contacts").objects()
    TopLine(item.name, onBack, note = countText(all.size, "contact"), ends = ends)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 20.dp)) {
        items(all) { c ->
            val name = c.optString("name").ifEmpty { c.optString("nick").ifEmpty { "No name" } }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().pane(RoundedCornerShape(26.dp)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val face = remember(c) { c.words("photo")?.let { runCatching { val b = android.util.Base64.decode(it, 0); android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size) }.getOrNull() } }
                    Box(Modifier.size(58.dp).clip(Blob.Cookie).background(tintOf(name)), contentAlignment = Alignment.Center) {
                        if (face != null) Image(face.let { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Words(name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), 20.sp, FontWeight.ExtraBold, Color(0xFF16222A))
                    }
                    Column(Modifier.padding(start = 14.dp)) {
                        Words(name, 19.sp, FontWeight.ExtraBold, lines = 2)
                        c.words("work")?.let { Words(it, 14.sp, color = Soft, lines = 2) }
                    }
                }
                val facts = c.getJSONArray("facts")
                for (i in 0 until facts.length()) {
                    val f = facts.getJSONArray(i)
                    val kind = f.getString(0).replaceFirstChar { it.uppercase() }
                    Fact(if (f.getString(1).isEmpty()) kind else "$kind, ${f.getString(1)}", f.getString(2)) { app.copyText(it) }
                }
            }
        }
    }
}

private fun whenText(w: JSONObject?): String? {
    if (w == null) return null
    // The clock of the event itself, wherever that is.
    val at = Date(w.getLong("at") * 1000)
    val zone = TimeZone.getTimeZone("UTC")
    val day = DateFormat.getDateInstance(DateFormat.FULL).apply { timeZone = zone }.format(at)
    if (w.getBoolean("day")) return day
    return "$day, ${DateFormat.getTimeInstance(DateFormat.SHORT).apply { timeZone = zone }.format(at)}" + (w.words("zone")?.let { " ($it)" } ?: "")
}

@Composable
fun CalendarView(
    item: Item,
    got: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    val all = got.getJSONArray("events").objects()
    TopLine(got.words("title") ?: item.name, onBack, note = countText(all.size, "entry", "entries"), ends = ends)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 20.dp)) {
        items(all) { e ->
            val start = e.optJSONObject("start")
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().pane(RoundedCornerShape(26.dp)).padding(16.dp), Arrangement.spacedBy(14.dp)) {
                val day = start?.let { java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = it.getLong("at") * 1000 } }
                Column(Modifier.width(54.dp).clip(RoundedCornerShape(18.dp)).background(LocalTones.current.accent).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (day == null) {
                        SignIcon(Sign.Check, 24.dp, LocalTones.current.onAccent)
                    } else {
                        Words(day.getDisplayName(java.util.Calendar.MONTH, java.util.Calendar.SHORT, java.util.Locale.getDefault()).orEmpty(), 12.sp, FontWeight.SemiBold, LocalTones.current.onAccent)
                        Words("${day.get(java.util.Calendar.DAY_OF_MONTH)}", 22.sp, FontWeight.ExtraBold, LocalTones.current.onAccent)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Words(e.optString("title").ifEmpty { "No title" } + if (e.optBoolean("cancelled")) " (cancelled)" else if (e.optBoolean("done")) " (done)" else "", 17.sp, FontWeight.ExtraBold)
                    whenText(start)?.let { Words(it, 14.sp, color = Soft) }
                    whenText(e.optJSONObject("end"))?.let { Words("until $it", 13.sp, color = Soft) }
                    e.optJSONArray("every")?.let { Words(if (it.getInt(0) == 1) "Every ${it.getString(1)}" else "Every ${it.getInt(0)} ${it.getString(1)}s", 13.sp, color = Soft) }
                    e.words("place")?.let { Fact("Place", it) }
                    e.words("about")?.let { Fact("", it) }
                    e.words("link")?.let { Fact("Link", it) }
                    val guests = e.getJSONArray("guests").strings()
                    if (guests.isNotEmpty()) Fact("Guests", guests.joinToString("\n"))
                }
            }
        }
    }
}

// ---- colours

/** One colour, written in every way a program might want it. */
@Composable
fun ColourSheet(
    app: AppState,
    rgb: Int,
    name: String,
    onClose: () -> Unit,
) = Column {
    val color = Color(0xFF000000 or rgb.toLong())
    Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(24.dp)).background(color).padding(16.dp), contentAlignment = Alignment.BottomStart) { Words(name.ifEmpty { String.format("#%06X", rgb and 0xFFFFFF) }, 22.sp, FontWeight.ExtraBold, if (color.luminance() > 0.4f) Color(0xFF14161F) else White) }
    Gap(10.dp)
    val forms = asked(rgb) { Engine.run("writeColour", "colour" to (rgb and 0xFFFFFF)) }?.getOrNull()?.getJSONArray("forms")
    if (forms != null) for (i in 0 until forms.length()) Fact(forms.getJSONArray(i).getString(0), forms.getJSONArray(i).getString(1), mono = true) { app.copyText(it) }
    WideButton("Done", Modifier.padding(top = 10.dp).fillMaxWidth(), strong = false, onClick = onClose)
}

@Composable
fun SwatchesView(
    app: AppState,
    item: Item,
    got: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    val all = got.getJSONArray("swatches").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { Triple(it.getInt(0), it.getString(1), it.getString(2)) } } }
    TopLine(got.words("title") ?: item.name, onBack, note = countText(all.size, "colour"), ends = ends)
    LazyVerticalGrid(GridCells.Adaptive(104.dp), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = edges.calculateBottomPadding() + 20.dp)) {
        items(all.size) { i ->
            val (rgb, name, _) = all[i]
            Column(Modifier.press { app.sheet { ColourSheet(app, rgb, name, it) } }.padding(5.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.15f).clip(RoundedCornerShape(20.dp)).background(Color(0xFF000000 or rgb.toLong())))
                Words(name.ifEmpty { String.format("#%06X", rgb) }, 12.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp))
            }
        }
    }
}

// ---- fonts

@Composable
fun FontView(
    app: AppState,
    item: Item,
    f: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    var words by remember { mutableStateOf(f.words("sample") ?: "Sphinx of black quartz, judge my vow") }
    val axes = f.getJSONArray("axes").objects()
    val at = remember { mutableStateMapOf<String, Float>().apply { axes.forEach { put(it.getString("tag"), it.getDouble("usual").toFloat()) } } }
    val file by produceState<File?>(null, item) {
        value =
            runCatching {
                // Fonts made for web pages are unpacked first.
                if (!f.optBoolean("packed")) item.file else Engine.bytes("font", "file" to item.path).let { bytes -> withContext(Dispatchers.IO) { app.opened("font.ttf").apply { writeBytes(bytes) } } }
            }.getOrNull()
    }
    val settings = axes.joinToString(", ") { "'${it.getString("tag")}' ${at[it.getString("tag")]}" }
    val face = remember(file, settings) { file?.let { runCatching { Typeface.Builder(it).apply { if (axes.isNotEmpty()) setFontVariationSettings(settings) }.build() }.getOrNull() }?.let { FontFamily(it) } }
    val characters = f.optString("characters").codePoints().toArray()
    TopLine(f.words("title") ?: item.name, onBack, note = "${countText(f.getInt("count"), "character")}, ${sizeText(item.size)}", ends = ends)
    LazyVerticalGrid(GridCells.Adaptive(58.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = edges.calculateBottomPadding() + 20.dp)) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column {
                Input(words, "Your own words", sign = Sign.Edit) { words = it }
                Gap(10.dp)
                for (axis in axes) {
                    val tag = axis.getString("tag")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Words(axis.getString("name"), 13.sp, color = Soft, lines = 1, modifier = Modifier.width(96.dp))
                        Slide(at[tag] ?: 0f, Modifier.weight(1f), axis.getString("name"), axis.getDouble("least").toFloat(), axis.getDouble("most").toFloat()) { at[tag] = it }
                        Words("${(at[tag] ?: 0f).toInt()}", 13.sp, FontWeight.SemiBold, align = TextAlign.End, modifier = Modifier.width(44.dp))
                    }
                }
                val styles = f.getJSONArray("styles").objects()
                if (styles.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), Arrangement.spacedBy(7.dp)) {
                        for (style in styles) Chip(style.getString("name"), false) { style.getJSONArray("at").let { a -> axes.forEachIndexed { i, axis -> if (i < a.length()) at[axis.getString("tag")] = a.getDouble(i).toFloat() } } }
                    }
                }
                for (size in listOf(52, 36, 26, 19, 14)) BasicText(words, Modifier.padding(vertical = 6.dp), style = TextStyle(White, size.sp, fontFamily = face, lineHeight = (size * 1.25f).sp))
                for (i in 0 until f.getJSONArray("facts").length()) f.getJSONArray("facts").getJSONArray(i).let { Fact(it.getString(0), it.getString(2)) { t -> app.copyText(t) } }
                Title("Characters", Modifier.padding(top = 14.dp, bottom = 6.dp))
            }
        }
        items(characters.size) { i ->
            val letter = String(Character.toChars(characters[i]))
            Box(Modifier.press { app.copyText(letter, "$letter was copied") }.padding(3.dp).aspectRatio(1f).pane(RoundedCornerShape(14.dp), 0.09f), contentAlignment = Alignment.Center) { BasicText(letter, style = TextStyle(White, 24.sp, fontFamily = face)) }
        }
    }
}

// ---- 3D

@Composable
fun ModelView(
    item: Item,
    m: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    val open = m.getLong("open")
    val size = m.getJSONArray("size")
    val unit = m.words("unit")?.let { " $it" }.orEmpty()
    TopLine(item.name, onBack, note = (0..2).joinToString(" x ") { String.format(java.util.Locale.getDefault(), "%.4g", size.getDouble(it)) } + "$unit, ${countText(m.getInt("triangles"), "triangle")}", ends = ends)
    var turn by remember { mutableFloatStateOf(-0.6f) }
    var tilt by remember { mutableFloatStateOf(0.45f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var held by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    val color = LocalTones.current.accent.toArgb() and 0xFFFFFF
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = edges.calculateBottomPadding())) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        LaunchedEffect(open, w, h) {
            // Only the latest view is drawn; those in between are left out when the phone can't keep up.
            androidx.compose.runtime.snapshotFlow { listOf(turn, tilt, zoom, if (held) 1f else 0f) }.collect { (a, b, z, moving) ->
                val by = if (moving > 0) 2.4f else 1f
                runCatching { image = Engine.bytes("model", "open" to open, "turn" to a, "tilt" to b, "zoom" to z, "w" to (w / by).toInt(), "h" to (h / by).toInt(), "colour" to color, "moving" to (moving > 0)).picture() }
            }
        }
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    held = true
                    do {
                        val event = awaitPointerEvent()
                        val pan = event.calculatePan()
                        turn += pan.x / 220f
                        tilt = (tilt + pan.y / 220f).coerceIn(-1.5f, 1.5f)
                        zoom = (zoom * event.calculateZoom()).coerceIn(0.4f, 12f)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    held = false
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            val shown = image
            if (shown != null) Image(shown, item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else Melting(60.dp)
        }
        Words("Turn it with a finger, zoom with two", 13.sp, color = Soft, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

// ---- pictures of other programs

/** Photoshop, GIMP, Krita, raw photos and so on, with their layers. */
@Composable
fun RasterView(
    item: Item,
    got: JSONObject,
    edges: PaddingValues,
    onBack: () -> Unit,
    ends: Ends,
) {
    val image by produceState<Result<ImageBitmap?>?>(null, item) { value = runCatching { Engine.bytes("raster", "file" to item.path, "want" to 2200).picture() } }
    val layers = got.getJSONArray("layers").let { a -> List(a.length()) { a.getJSONArray(it) } }
    var seen by remember { mutableStateOf(false) }
    TopLine(item.name, onBack, note = if (layers.isNotEmpty()) "${sizeText(item.size)}, ${countText(layers.size, "layer")}" else sizeText(item.size)) {
        if (layers.isNotEmpty()) RoundButton(Sign.Rows, "Layers") { seen = !seen }
        ends()
    }
    if (seen) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 20.dp)) {
            items(layers) { l ->
                Row(Modifier.fillMaxWidth().padding(start = (20 + l.getInt(1) * 20).dp, end = 20.dp).height(46.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    SignIcon(if (l.getBoolean(2)) Sign.Folder else Sign.Photos, 19.dp, if (l.getBoolean(3)) White else Color(0x66FFFFFF))
                    Words(l.getString(0).ifEmpty { "Layer" }, 15.sp, FontWeight.SemiBold, if (l.getBoolean(3)) White else Color(0x66FFFFFF), lines = 1)
                }
            }
        }
        return
    }
    val shown = image?.getOrNull()
    when {
        image == null -> Waiting()
        shown == null -> Empty(image?.exceptionOrNull()?.words() ?: "This picture can't be read")
        else -> Zoomed(Modifier.fillMaxSize().padding(bottom = edges.calculateBottomPadding())) { Image(shown, item.name, it.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

/** Something that can be made larger with two fingers and moved with one. */
@Composable
fun Zoomed(
    modifier: Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    scale = (scale * event.calculateZoom()).coerceIn(1f, 10f)
                    val most = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
                    val pan = event.calculatePan()
                    move = Offset((move.x + pan.x).coerceIn(-most.x, most.x), (move.y + pan.y).coerceIn(-most.y, most.y))
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        content(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = move.x
                translationY = move.y
            },
        )
    }
}

/** A file next to [item] that isn't there yet. */
fun beside(
    item: Item,
    note: String,
    end: String = item.extension,
): File = freeName(File(item.file.parentFile, "${item.name.substringBeforeLast('.')}$note.$end"))
