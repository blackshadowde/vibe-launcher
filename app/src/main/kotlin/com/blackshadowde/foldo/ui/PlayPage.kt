// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Doing
import com.blackshadowde.foldo.Task
import com.blackshadowde.foldo.data.Films
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Pictures
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.engine.words
import kotlinx.coroutines.delay
import java.io.File

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

/** What the screen needs to know about what plays. */
data class PlayView(
    val item: Item,
    val playing: Boolean = false,
    val at: Long = 0,
    val length: Long = 0,
    val speed: Float = 1f,
    val again: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val problem: String? = null,
    /** The part that is marked, in milliseconds. */
    val from: Long? = null,
    val until: Long? = null,
    val many: Boolean = false,
)

interface PlayActions {
    fun back()

    fun toggle()

    fun seek(ms: Long)

    fun step(by: Int)

    fun speed()

    fun again()

    fun more()

    fun mark(end: Boolean)

    fun unmark()

    fun save()
}

@Composable
fun PlayPage(
    app: AppState,
    items: List<Item>,
    start: Int,
    edges: PaddingValues,
    show: (Menu) -> Unit,
) {
    val context = LocalContext.current
    val player =
        remember {
            ExoPlayer.Builder(context).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).setHandleAudioBecomingNoisy(true).build().apply {
                setMediaItems(items.map { MediaItem.fromUri(android.net.Uri.fromFile(it.file)) }, start, 0)
                prepare()
                playWhenReady = true
            }
        }
    var at by remember { mutableStateOf(start) }
    var playing by remember { mutableStateOf(true) }
    var place by remember { mutableLongStateOf(0) }
    var length by remember { mutableLongStateOf(0) }
    var ratio by remember { mutableFloatStateOf(16f / 9) }
    var speed by remember { mutableFloatStateOf(1f) }
    var again by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var from by remember { mutableStateOf<Long?>(null) }
    var until by remember { mutableStateOf<Long?>(null) }
    var subtitles by remember { mutableStateOf<List<Triple<Long, Long, String>>>(emptyList()) }
    var later by remember { mutableLongStateOf(0) }
    val item = items[at.coerceIn(0, items.lastIndex)]
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying || player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
                }

                override fun onMediaItemTransition(
                    mediaItem: MediaItem?,
                    reason: Int,
                ) {
                    at = player.currentMediaItemIndex
                    from = null
                    until = null
                    problem = null
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
                }

                override fun onPlayerError(error: PlaybackException) {
                    problem = "This can't be played here. Another app may know this format."
                    playing = false
                }
            }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LaunchedEffect(player) {
        while (true) {
            place = player.currentPosition
            length = player.duration.coerceAtLeast(0)
            // A marked part that repeats begins again at its start.
            val end = until
            if (again && from != null && end != null && place >= end) player.seekTo(from ?: 0)
            delay(120)
        }
    }
    LaunchedEffect(item) {
        subtitles = emptyList()
        later = 0
        if (item.kind == Kind.Video) runCatching { Engine.run("subtitles", "film" to item.path).getJSONArray("files").let { if (it.length() > 0) subtitles = readSubtitles(it.getJSONArray(0).getString(1)) } }
    }
    // Films go on only while they are seen; a song may go on in another app.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner, item) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && item.kind == Kind.Video) player.pause() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    val window = LocalActivity.current?.window
    DisposableEffect(window, item.kind, playing) {
        if (item.kind == Kind.Video && playing) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val song = if (item.kind == Kind.Music) asked(item) { Engine.run("song", "file" to item.path) }?.getOrNull() else null
    var texture by remember { mutableStateOf<TextureView?>(null) }
    val actions =
        object : PlayActions {
            override fun back() {
                app.back()
            }

            override fun toggle() {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.playWhenReady = !player.isPlaying
            }

            override fun seek(ms: Long) = player.seekTo(ms.coerceIn(0, length.coerceAtLeast(0)))

            override fun step(by: Int) {
                if (by > 0) player.seekToNextMediaItem() else if (player.currentPosition > 4000 || at == 0) player.seekTo(0) else player.seekToPreviousMediaItem()
            }

            override fun speed() =
                show(
                    Menu(
                        "Speed",
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f).map { s ->
                            Choice(Sign.Clock, "$s".removeSuffix(".0") + "x", s == speed) {
                                speed = s
                                player.playbackParameters = PlaybackParameters(s)
                            }
                        },
                    ),
                )

            override fun again() {
                again = !again
                player.repeatMode = if (again) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            }

            override fun mark(end: Boolean) {
                if (end) until = place.takeIf { it > (from ?: 0) } else from = place
            }

            override fun unmark() {
                from = null
                until = null
            }

            override fun save() {
                val a = from ?: 0
                val b = until ?: length
                show(partMenu(app, item, a, b))
            }

            override fun more() =
                show(
                    Menu(
                        item.name,
                        listOfNotNull(
                            if (item.kind == Kind.Video) {
                                Choice(Sign.Photos, "Save this picture") {
                                    val shot = texture?.bitmap
                                    if (shot != null) {
                                        runCatching {
                                            val to = beside(item, " ${clock(place).replace(':', '.')}", "png")
                                            Pictures.write(shot, to)
                                            app.changed(listOf(to.path))
                                            app.say("Saved as ${to.name}")
                                        }
                                    }
                                }
                            } else {
                                null
                            },
                            if (item.kind == Kind.Video) Choice(Sign.Back, "One picture back") { player.pause(); player.seekTo((place - 40).coerceAtLeast(0)) } else null,
                            if (item.kind == Kind.Video) Choice(Sign.Move, "One picture on") { player.pause(); player.seekTo(place + 40) } else null,
                            if (subtitles.isNotEmpty()) Choice(Sign.Words, "Subtitles half a second earlier") { later -= 500 } else null,
                            if (subtitles.isNotEmpty()) Choice(Sign.Words, "Subtitles half a second later") { later += 500 } else null,
                            if (subtitles.isNotEmpty()) Choice(Sign.Close, "No subtitles") { subtitles = emptyList() } else null,
                            Choice(Sign.Cut, "Save all of it as", more = true) { show(partMenu(app, item, 0, length)) },
                            if (item.kind == Kind.Music) Choice(Sign.Edit, "Music details") { app.sheet { SongSheet(app, listOf(item), it) } } else null,
                            Choice(Sign.Info, "Details") { app.sheet { DetailsSheet(app, listOf(item), it) } },
                            Choice(Sign.Share, "Share") { app.share(listOf(item)) },
                            Choice(Sign.App, "Open with another app") { player.pause(); app.openOutside(item) },
                        ),
                    ),
                )
        }
    val view = PlayView(item, playing, place, length, speed, again, song?.words("title"), listOfNotNull(song?.words("artist"), song?.words("album")).joinToString(", ").ifEmpty { null }, problem, from, until, items.size > 1)
    if (item.kind == Kind.Video) {
        FilmScreen(view, actions, edges, subtitles.firstOrNull { place - later in it.first..it.second }?.third) {
            AndroidView({ TextureView(it).also { t -> texture = t; player.setVideoTextureView(t) } }, Modifier.aspectRatio(ratio.coerceIn(0.2f, 5f)))
        }
    } else {
        SongScreen(view, actions, edges, rememberThumb(item, 800) ?: rememberThumb(item), items) { player.seekTo(it, 0) }
    }
}

private suspend fun readSubtitles(path: String): List<Triple<Long, Long, String>> = Engine.run("subtitles", "file" to path).getJSONArray("lines").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { Triple(it.getLong(0), it.getLong(1), it.getString(2)) } } }

/** What a part of a film or song can be saved as. */
private fun partMenu(
    app: AppState,
    item: Item,
    from: Long,
    until: Long,
): Menu {
    val span = " ${clock(from).replace(':', '.')}-${clock(until).replace(':', '.')}"
    val folder = if (item.path.contains("/cache/")) app.main?.let { File(it.path, "Movies") } else item.file.parentFile
    val run = { end: () -> String, act: (File, Task) -> Unit ->
        app.work.add(
            Task(Doing.Convert, listOf(item), folder?.path, json(), own = { task ->
                val to = com.blackshadowde.foldo.data.freeName(File(folder, "${item.name.substringBeforeLast('.')}$span.${end()}"))
                act(to, task)
                json("made" to listOf(to.path))
            }) { app.changed(it) },
        )
    }
    return Menu(
        "Save ${clock(from)} to ${clock(until)}",
        listOfNotNull(
            if (item.kind == Kind.Video) Choice(Sign.Cut, "As a film, without loss") { run({ if (item.extension == "webm") "webm" else "mp4" }) { to, task -> Films.cut(item.file, to, from * 1000, until * 1000, false, { task.stopped }) { p -> task.show(p) { to.name } } } } else null,
            Choice(Sign.Sound, "Only its sound") { run({ Films.soundEnd(item.file) }) { to, task -> Films.cut(item.file, to, from * 1000, until * 1000, true, { task.stopped }) { p -> task.show(p) { to.name } } } },
            if (item.kind == Kind.Video && until - from <= 30_000) Choice(Sign.Photos, "As a GIF") { run({ "gif" }) { to, task -> Films.gif(item.file, to, from * 1000, until * 1000, 420, { task.stopped }) { p -> task.show(p) { to.name } } } } else null,
        ),
    )
}

/** Where it is, with the marked part. */
@Composable
private fun Position(
    view: PlayView,
    actions: PlayActions,
) = Column {
    var held by remember { mutableStateOf<Float?>(null) }
    val length = view.length.coerceAtLeast(1)
    Slide(held ?: (view.at.toFloat() / length).coerceIn(0f, 1f), Modifier.fillMaxWidth(), "Position", onDone = {
        held?.let { actions.seek((it * length).toLong()) }
        held = null
    }) { held = it }
    Row(Modifier.padding(horizontal = 11.dp)) {
        Words(clock(held?.let { (it * length).toLong() } ?: view.at), 12.sp, color = Soft, modifier = Modifier.weight(1f))
        if (view.from != null || view.until != null) Words("${clock(view.from ?: 0)} to ${clock(view.until ?: view.length)}", 12.sp, FontWeight.SemiBold, LocalTones.current.accent, align = TextAlign.Center, modifier = Modifier.weight(1f))
        Words(clock(view.length), 12.sp, color = Soft, align = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Buttons(
    view: PlayView,
    actions: PlayActions,
    large: Boolean,
) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
    if (view.many) RoundButton(Sign.Back, "The one before") { actions.step(-1) }
    Box(Modifier.pressIcon("Ten seconds back") { actions.seek(view.at - 10_000) }.padding(10.dp)) { Words("-10", 16.sp, FontWeight.ExtraBold) }
    val side = if (large) 84.dp else 64.dp
    Box(Modifier.pressIcon(if (view.playing) "Pause" else "Play") { actions.toggle() }.size(side).clip(if (view.playing) Blob.Cookie else CircleShape).background(LocalTones.current.accent), contentAlignment = Alignment.Center) { SignIcon(if (view.playing) Sign.Pause else Sign.Play, side * 0.42f, LocalTones.current.onAccent) }
    Box(Modifier.pressIcon("Ten seconds on") { actions.seek(view.at + 10_000) }.padding(10.dp)) { Words("+10", 16.sp, FontWeight.ExtraBold) }
    if (view.many) RoundButton(Sign.Move, "The next one") { actions.step(1) }
}

@Composable
private fun Extras(
    view: PlayView,
    actions: PlayActions,
) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp), Arrangement.spacedBy(7.dp)) {
    Chip("${view.speed}".removeSuffix(".0") + "x", view.speed != 1f) { actions.speed() }
    Chip("Again", view.again) { actions.again() }
    Chip("Part begins here", view.from != null) { actions.mark(false) }
    Chip("Part ends here", view.until != null) { actions.mark(true) }
    if (view.from != null || view.until != null) {
        Chip("Save the part", true) { actions.save() }
        Chip("Forget it", false) { actions.unmark() }
    }
}

@Composable
fun FilmScreen(
    view: PlayView,
    actions: PlayActions,
    edges: PaddingValues,
    line: String?,
    picture: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize().background(Color.Black)) {
    var bars by remember { mutableStateOf(true) }
    LaunchedEffect(bars, view.playing) {
        if (bars && view.playing) {
            delay(4500)
            bars = false
        }
    }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { bars = !bars }, contentAlignment = Alignment.Center) { picture() }
    if (line != null) {
        Box(Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = edges.calculateBottomPadding() + if (bars) 236.dp else 36.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp)) { Words(line, 18.sp, FontWeight.SemiBold, align = TextAlign.Center) }
    }
    if (view.problem != null) Empty(view.problem, Modifier.align(Alignment.Center))
    if (bars) {
        // The film lies in a view of its own, which can't be seen through, so these panels are plain.
        CompositionLocalProvider(LocalBehind provides null) {
            Row(Modifier.fillMaxWidth().padding(top = edges.calculateTopPadding() + 10.dp, start = 14.dp, end = 14.dp), Arrangement.spacedBy(10.dp)) {
                RoundButton(Sign.Back, "Back", side = 48.dp, frosted = true) { actions.back() }
                Column(Modifier.weight(1f).height(48.dp).frosted(CircleShape).padding(horizontal = 20.dp), Arrangement.Center) { Words(view.item.name, 14.sp, FontWeight.SemiBold, lines = 1) }
                RoundButton(Sign.More, "More", side = 48.dp, frosted = true) { actions.more() }
            }
            Column(Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = edges.calculateBottomPadding() + 14.dp).widthIn(max = 620.dp).fillMaxWidth().frosted(RoundedCornerShape(30.dp)).padding(14.dp)) {
                Buttons(view, actions, false)
                Position(view, actions)
                Extras(view, actions)
            }
        }
    }
}

@Composable
fun SongScreen(
    view: PlayView,
    actions: PlayActions,
    edges: PaddingValues,
    cover: ImageBitmap?,
    all: List<Item>,
    onPick: (Int) -> Unit,
) = Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
    TopLine(view.title ?: view.item.name.substringBeforeLast('.'), { actions.back() }, note = view.artist ?: sizeText(view.item.size)) { RoundButton(Sign.More, "More") { actions.more() } }
    LazyColumn(Modifier.widthIn(max = 620.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = edges.calculateBottomPadding() + 20.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.padding(vertical = 18.dp).size(230.dp).clip(Blob.Cookie12).background(LocalTones.current.accent), contentAlignment = Alignment.Center) {
                    if (cover != null) androidx.compose.foundation.Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else SignIcon(Sign.Music, 84.dp, LocalTones.current.onAccent)
                }
                if (view.problem != null) Words(view.problem, 14.sp, color = Coral, align = TextAlign.Center)
                Position(view, actions)
                Gap(8.dp)
                Buttons(view, actions, true)
                Extras(view, actions)
            }
            if (all.size > 1) Title("In this folder", Modifier.padding(start = 20.dp, top = 22.dp, bottom = 4.dp))
        }
        if (all.size > 1) itemsIndexed(all, key = { _, it -> it.path }) { i, item -> ItemRow(item, sizeText(item.size), Modifier.press(depth = 0.98f) { onPick(i) }.padding(horizontal = 20.dp)) { if (item.path == view.item.path) SignIcon(Sign.Sound, 20.dp, LocalTones.current.accent) } }
    }
}
