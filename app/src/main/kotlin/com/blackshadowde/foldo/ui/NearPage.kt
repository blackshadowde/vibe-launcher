// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.Nearby
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.Passed
import com.blackshadowde.foldo.Visit
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Thumbs
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.dateText
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.data.sortedAs
import com.blackshadowde.foldo.share.Obstacle
import com.blackshadowde.foldo.share.OtherWays
import com.blackshadowde.foldo.share.Peer
import com.blackshadowde.foldo.share.Rights
import com.blackshadowde.foldo.share.Sending
import com.blackshadowde.foldo.share.Shape
import com.blackshadowde.foldo.stillThere
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** What can be seen on the page. */
data class NearView(
    val name: String,
    val devices: List<Peer>,
    /** Where the files below come from, and the files. Null while they are read. */
    val place: String,
    val files: List<Item>?,
    val chosen: List<Item>,
    val sending: Sending = Sending.Idle,
    val reason: String? = null,
    val obstacle: Obstacle? = null,
    val knock: Boolean = false,
    /** On tablets: what came in last, and its files that are still there. */
    val came: Passed? = null,
    val arrived: List<Item> = emptyList(),
)

@Stable
interface NearActions {
    fun back() {}

    fun choose(items: List<Item>) {}

    fun send(to: Peer) {}

    fun stop() {}

    /** The result was seen. */
    fun clear() {}

    fun places() {}

    fun otherWays() {}

    fun passed() {}

    fun settings() {}

    fun solve(what: Obstacle) {}

    fun open(folder: String) {}

    fun share(items: List<Item>) {}
}

/** Where the files for the page come from. */
private const val RECENT = ""
private const val GIVEN = "*"

@Composable
fun NearPage(
    app: AppState,
    items: List<Item>,
    edges: PaddingValues,
    wide: Boolean,
) {
    val near = app.nearby
    val context = LocalContext.current
    // What was chosen from different folders is shown by itself.
    val parents = remember(items) { items.map { it.file.parent }.distinct() }
    var place by rememberSaveable { mutableStateOf(if (items.isEmpty()) RECENT else parents.singleOrNull() ?: GIVEN) }
    var taken by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!taken && items.isNotEmpty()) near.choose(items)
        taken = true
    }
    LifecycleStartEffect(near) {
        near.open()
        onStopOrDispose { near.close(now = false) }
    }
    DisposableEffect(near) {
        onDispose {
            near.close(now = true)
            near.choose(emptyList())
        }
    }
    val files by produceState<List<Item>?>(null, place, app.recent, app.order) {
        value =
            when (place) {
                RECENT -> app.recent
                GIVEN -> items
                else -> withContext(Dispatchers.IO) { File(place).listFiles { f -> !f.isHidden }.orEmpty().map { it.item() }.sortedAs(app.order) }
            }
    }
    val arrived by produceState(emptyList<Item>(), near.came) { value = near.came?.let { stillThere(it) }.orEmpty() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { near.allowed() }
    val actions =
        remember(near) {
            object : NearActions {
                override fun back() {
                    app.back()
                }

                override fun choose(items: List<Item>) = near.choose(items)

                override fun send(to: Peer) = near.send(to)

                override fun stop() = near.stop()

                override fun clear() = near.clear()

                override fun places() = app.sheet { close -> PlacesSheet(app, place, items.isNotEmpty() && parents.size > 1, close) { place = it } }

                override fun otherWays() = app.sheet { close -> OtherWaysSheet(app, near, close) }

                override fun passed() = app.sheet { close -> PassedSheet(app, near, close) }

                override fun settings() = app.sheet { close -> NearSettings(app, near, close) }

                override fun solve(what: Obstacle) = if (what == Obstacle.Permission) ask.launch(Rights.nearby) else Rights.solve(context, what)

                override fun open(folder: String) = app.go(Page.Folder(folder))

                override fun share(items: List<Item>) = app.share(items)
            }
        }
    val flight = remember { Flight() }
    val title =
        when (place) {
            RECENT -> "Recent"
            GIVEN -> "Chosen"
            app.main?.path -> "Phone"
            else -> File(place).name
        }
    NearScreen(
        NearView(near.name, near.devices, title, files, near.chosen, near.sending, near.reason, near.obstacle, near.knocks, near.came, arrived),
        actions,
        edges,
        wide,
        flight,
        knocked = near.knocked?.to,
        onKnocked = { near.knocked = null },
    )
}

/** Where things are on the page, so that they can fly from one to the other. */
private class Spots {
    var page: LayoutCoordinates? = null
    val files = HashMap<String, LayoutCoordinates>()
    val devices = mutableStateMapOf<String, LayoutCoordinates>()
    var pile: LayoutCoordinates? = null

    fun of(what: LayoutCoordinates?): Rect? {
        val own = page?.takeIf { it.isAttached } ?: return null
        return what?.takeIf { it.isAttached }?.let { own.localBoundingBoxOf(it, clipBounds = false) }
    }
}

@Composable
fun NearScreen(
    view: NearView,
    actions: NearActions,
    edges: PaddingValues,
    wide: Boolean,
    flight: Flight = remember { Flight() },
    knocked: Peer? = null,
    onKnocked: () -> Unit = {},
) {
    val spots = remember { Spots() }
    val thumbs = LocalThumbs.current
    val moves = animationsOn()
    val density = LocalDensity.current

    /** What is dragged is here, or null. */
    var drag by remember { mutableStateOf<Offset?>(null) }
    val now by rememberUpdatedState(view)

    // The flight follows what really happens: it only leaves when the other side has said yes.
    LaunchedEffect(view.sending) {
        when (view.sending) {
            is Sending.Moving -> flight.launch()
            is Sending.Sent -> {
                flight.launch()
                delay(3600)
                actions.clear()
                actions.choose(emptyList())
            }
            is Sending.Declined, is Sending.Stopped, is Sending.Failed -> flight.putBack()
            Sending.Idle ->
                if (flight.arrived) {
                    // The photo on the other device fades out first.
                    delay(300)
                    flight.rest()
                } else {
                    flight.putBack()
                }
            else -> Unit
        }
    }
    val send = { to: Peer, across: Boolean, from: Rect? ->
        if (now.chosen.isNotEmpty() && now.sending !is Sending.Busy) {
            val target = spots.of(spots.devices[to.id])
            val page = spots.page
            if (moves && page != null && (target != null || across)) {
                // The last ones chosen lie on top. More than four can't be told apart in the air.
                val pieces =
                    now.chosen.takeLast(4).map { item ->
                        val (paper, ink) = if (item.dir) tintOf(item.name) to Color(0xFF2A1B33) else paperOf(item.kind)
                        val place = from ?: spots.of(spots.files[item.path]) ?: spots.of(spots.pile) ?: Rect(Offset(page.size.width / 2f, page.size.height.toFloat()), 1f)
                        Flight.Piece(place, thumbs?.ready(item, Thumbs.SMALL), paper, ink, signOf(item.kind))
                    }
                // Knocked devices touch at the top, and there it goes across.
                val over = with(density) { Rect(Offset(page.size.width / 2f - 20.dp.toPx(), -16.dp.toPx()), Size(40.dp.toPx(), 16.dp.toPx())) }
                flight.lift(to.id, if (across || target == null) over else target, pieces, drawnIn = across)
            }
            actions.send(to)
        }
    }
    LaunchedEffect(knocked) {
        val to = knocked ?: return@LaunchedEffect
        onKnocked()
        send(to, true, null)
    }

    fun under(at: Offset): Peer? = now.devices.firstOrNull { d -> spots.of(spots.devices[d.id])?.inflate(with(density) { 22.dp.toPx() })?.contains(at) == true }
    val drop = {
        val at = drag
        drag = null
        if (at != null) {
            val side = with(density) { 84.dp.toPx() }
            under(at)?.let { send(it, false, Rect(at - Offset(side / 2, side / 2), Size(side, side))) }
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { spots.page = it }) {
        val hot = drag?.let { under(it) }
        val list: @Composable (Modifier, Dp, Int) -> Unit = { modifier, below, cells ->
            Column(modifier) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.press("Choose another folder") { actions.places() }.height(40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Words(view.place, 19.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.widthIn(max = 240.dp))
                        SignIcon(Sign.Down, 16.dp)
                    }
                }
                Files(view, actions, spots, below, cells, { drag = it }, drop)
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding() + 18.dp, bottom = edges.calculateBottomPadding() + 18.dp, end = 18.dp)) {
                Column(Modifier.width(380.dp).fillMaxHeight().padding(end = 18.dp)) {
                    Head(view, actions)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 18.dp, bottom = 12.dp)) {
                        DeviceRows(view, flight, spots, hot) { send(it, false, null) }
                        Missing(view.obstacle, actions)
                    }
                    if (view.came != null && view.arrived.isNotEmpty()) Came(view.came, view.arrived, actions)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    list(Modifier.fillMaxSize().pane(RoundedCornerShape(34.dp)), 110.dp, 4)
                    Bar(view, actions, spots, Modifier.align(Alignment.BottomEnd).padding(14.dp))
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(top = edges.calculateTopPadding() + 10.dp)) {
                Head(view, actions, Modifier.padding(start = 20.dp, end = 16.dp))
                LazyRow(
                    Modifier.fillMaxWidth().height(206.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    items(view.devices, key = { it.id }) { OneDevice(it, view, flight, spots, false, it == hot, Modifier.animateItem()) { send(it, false, null) } }
                    if (view.devices.isEmpty()) item("looking") { Looking(view, Modifier.padding(bottom = 50.dp)) }
                }
                Missing(view.obstacle, actions, Modifier.padding(horizontal = 14.dp))
                list(Modifier.padding(top = 14.dp).weight(1f).fillMaxWidth().pane(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)), edges.calculateBottomPadding() + 118.dp, 3)
            }
            Bar(view, actions, spots, Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = edges.calculateBottomPadding() + 12.dp))
        }
        drag?.let { at ->
            Box(Modifier.offset { IntOffset((at.x - 46.dp.toPx()).toInt(), (at.y - 58.dp.toPx()).toInt()) }) {
                Pile(view.chosen, 92.dp)
                Box(Modifier.align(Alignment.TopEnd).offset(12.dp, (-12).dp).size(34.dp).clip(Blob.Sunny).background(LocalTones.current.accent), contentAlignment = Alignment.Center) {
                    Words("${view.chosen.size}", 14.sp, FontWeight.ExtraBold, LocalTones.current.onAccent)
                }
            }
        }
        FlightLayer(flight)
    }
}

// ---- the head

@Composable
private fun Head(
    view: NearView,
    actions: NearActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Words("Nearby", 34.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.weight(1f))
        RoundButton(Sign.Code, "iPhone, computer and other apps") { actions.otherWays() }
        RoundButton(Sign.Clock, "Earlier transfers") { actions.passed() }
        RoundButton(Sign.Close, "Close") { actions.back() }
    }
    Row(Modifier.press("Name and settings", 0.98f) { actions.settings() }.heightIn(min = 40.dp).fillMaxWidth(), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        val glow by rememberInfiniteTransition(label = "looks").animateFloat(0.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "glow")
        Box(Modifier.size(8.dp).graphicsLayer { alpha = glow }.background(if (view.obstacle == null) Mint else Amber, CircleShape))
        Words(
            when {
                // While this device looks for others, it isn't announced itself.
                view.chosen.isNotEmpty() && view.knock && view.devices.isNotEmpty() -> "Tap a device, or knock it with this one"
                view.chosen.isNotEmpty() -> "Looking around as ${view.name}"
                else -> "Others see ${view.name}"
            },
            14.sp,
            color = Soft,
            lines = 1,
            modifier = Modifier.weight(1f, fill = false),
        )
        SignIcon(Sign.Edit, 15.dp, Soft)
    }
}

/** What has to be switched on or allowed first. */
@Composable
private fun Missing(
    what: Obstacle?,
    actions: NearActions,
    modifier: Modifier = Modifier,
) = AnimatedVisibility(what != null, modifier) {
    var last by remember { mutableStateOf(what) }
    if (what != null) last = what
    val shown = last ?: return@AnimatedVisibility
    Row(Modifier.padding(top = 14.dp).fillMaxWidth().pane(RoundedCornerShape(24.dp), 0.16f).padding(start = 18.dp, end = 10.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Words(if (shown == Obstacle.Permission && android.os.Build.VERSION.SDK_INT <= 32) "${shown.text} Android asks for the location for that, which Foldo doesn't use." else shown.text, 14.sp, modifier = Modifier.weight(1f))
        WideButton(shown.action) { actions.solve(shown) }
    }
}

// ---- the devices

private fun widthOf(
    shape: Shape,
    big: Boolean,
): Dp =
    when (shape) {
        Shape.Phone -> if (big) 80.dp else 58.dp
        else -> if (big) 170.dp else 146.dp
    }

private fun noteOf(device: Peer): String =
    when {
        device.chooses -> "Choosing too"
        device.id.startsWith(Nearby.LOCAL) -> "LocalSend"
        device.shape == Shape.Phone -> "Phone"
        device.shape == Shape.Tablet -> "Tablet"
        else -> "Computer"
    }

/** Phones stand next to each other, and a tablet takes the place of two. */
@Composable
private fun DeviceRows(
    view: NearView,
    flight: Flight,
    spots: Spots,
    hot: Peer?,
    send: (Peer) -> Unit,
) {
    val rows =
        remember(view.devices) {
            val out = ArrayList<MutableList<Peer>>()
            var used = 0f
            for (d in view.devices) {
                val need = maxOf(widthOf(d.shape, true).value, 104f) + 16f
                if (out.isEmpty() || used + need > 378f) {
                    out += mutableListOf(d)
                    used = need
                } else {
                    out.last() += d
                    used += need
                }
            }
            out
        }
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) { for (d in row) OneDevice(d, view, flight, spots, true, d == hot, Modifier) { send(d) } }
        if (view.devices.isEmpty()) Looking(view, Modifier)
    }
}

@Composable
private fun OneDevice(
    device: Peer,
    view: NearView,
    flight: Flight,
    spots: Spots,
    big: Boolean,
    hot: Boolean,
    modifier: Modifier,
    send: () -> Unit,
) {
    val width = widthOf(device.shape, big)
    val busy = (view.sending as? Sending.Busy)?.takeIf { it.to.id == device.id }
    val over = (view.sending as? Sending.Over)?.takeIf { it.to.id == device.id }
    val covered by animateFloatAsState(if (busy is Sending.Moving || over is Sending.Sent) 1f else 0f, tween(260), label = "cover")
    val dim by animateFloatAsState(if (view.sending is Sending.Busy && busy == null) 0.38f else 1f, label = "dim")
    val swell by animateFloatAsState(if (hot) 1.06f else 1f, spring(0.5f, 600f), label = "hot")
    val accent = LocalTones.current.accent
    DisposableEffect(device.id) { onDispose { spots.devices.remove(device.id) } }
    Column(
        modifier
            .graphicsLayer {
                alpha = dim
                scaleX = swell
                scaleY = swell
            }.then(if (hot) Modifier.border(2.dp, accent, RoundedCornerShape(26.dp)).background(accent.copy(alpha = 0.16f), RoundedCornerShape(26.dp)) else Modifier)
            .press("Send", 0.95f) { send() }
            .semantics(mergeDescendants = true) { contentDescription = "Send to ${device.name}, ${noteOf(device)}" }
            .padding(vertical = if (big) 10.dp else 4.dp)
            .widthIn(min = if (big) 104.dp else 90.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DeviceArt(
            device.shape,
            width,
            wallOf(device.name),
            Modifier.onGloballyPositioned { spots.devices[device.id] = it }.graphicsLayer {
                if (flight.target == device.id && flight.moving) {
                    val (y, s) = flight.knock()
                    translationY = y.dp.toPx()
                    scaleX = s
                    scaleY = s
                }
            },
            cover = if (flight.target == device.id) flight.cover else null,
            coverAlpha = { covered * flight.landed() },
        )
        Words(device.name, 14.sp, FontWeight.SemiBold, lines = 1, align = TextAlign.Center, modifier = Modifier.padding(top = 11.dp).widthIn(max = maxOf(width, if (big) 130.dp else 108.dp)))
        Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
            val moving = busy as? Sending.Moving
            if (moving != null && moving.total > 0) {
                ThinBar(moving.done.toFloat() / moving.total, Modifier.width(72.dp))
            } else {
                val (note, ink) =
                    when {
                        hot -> "Let go to send" to accent
                        busy is Sending.Asking -> "Asking" to Soft
                        busy != null -> "Connecting" to Soft
                        over is Sending.Sent -> "Sent" to Mint
                        over is Sending.Declined -> "Said no" to Coral
                        over is Sending.Failed -> (if (over.connected) "Broke off" else "Not reached") to Coral
                        else -> noteOf(device) to Soft
                    }
                Words(note, 12.5.sp, color = ink, lines = 1)
            }
        }
    }
}

/** While nobody is there. */
@Composable
private fun Looking(
    view: NearView,
    modifier: Modifier,
) = Row(modifier.widthIn(max = 340.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
    if (view.obstacle != Obstacle.Permission) Melting(54.dp)
    Column(Modifier.weight(1f)) {
        Words(if (view.obstacle == Obstacle.Permission) "No devices yet" else "Looking for devices", 16.sp, FontWeight.SemiBold)
        Words("Open this page or Closeby on the other device. With Quick Share, open it there and let everyone see it.", 13.5.sp, color = Soft, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---- what can be sent

@Composable
private fun Files(
    view: NearView,
    actions: NearActions,
    spots: Spots,
    below: Dp,
    cells: Int,
    onDrag: (Offset?) -> Unit,
    onDrop: () -> Unit,
) {
    val files = view.files
    if (files == null) {
        Row(Modifier.fillMaxWidth().padding(40.dp), Arrangement.Center) { Melting(44.dp) }
        return
    }
    if (files.isEmpty()) {
        Words("Nothing in here", 15.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(40.dp))
        return
    }
    val chosen = remember(view.chosen) { view.chosen.mapTo(HashSet()) { it.path } }
    // Begins where the first chosen one is.
    val state = rememberLazyGridState(remember { ((files.indexOfFirst { it.path in chosen } / cells) * cells).coerceAtLeast(0) })
    val now by rememberUpdatedState(view)
    LazyVerticalGrid(
        GridCells.Fixed(cells),
        Modifier.fillMaxSize(),
        state,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = below),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(files, key = { it.path }) { item ->
            val on = item.path in chosen
            val fit by animateFloatAsState(if (on) 0.9f else 1f, spring(0.55f, 500f), label = "fit")
            val dim by animateFloatAsState(if (on && view.sending is Sending.Busy) 0.26f else 1f, label = "dim")
            DisposableEffect(item.path) { onDispose { spots.files.remove(item.path) } }
            // Letting go after holding it is no tap.
            val held = remember { booleanArrayOf(false) }
            val touch = LocalHapticFeedback.current
            Box(
                Modifier
                    .animateItem()
                    .aspectRatio(1f)
                    // Held for a moment, it can be carried to a device.
                    .pointerInput(item.path) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { at ->
                                held[0] = true
                                if (now.sending is Sending.Busy) return@detectDragGesturesAfterLongPress
                                touch.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (now.chosen.none { it.path == item.path }) actions.choose(now.chosen + item)
                                val own = spots.of(spots.files[item.path]) ?: return@detectDragGesturesAfterLongPress
                                onDrag(own.topLeft + at)
                            },
                            onDragEnd = {
                                held[0] = false
                                onDrop()
                            },
                            onDragCancel = {
                                held[0] = false
                                onDrag(null)
                            },
                        ) { change, _ ->
                            change.consume()
                            val own = spots.of(spots.files[item.path]) ?: return@detectDragGesturesAfterLongPress
                            if (now.sending !is Sending.Busy) onDrag(own.topLeft + change.position)
                        }
                    }.press(if (on) "Leave it out" else "Choose", 0.95f) {
                        if (now.sending !is Sending.Busy && !held[0]) actions.choose(if (on) now.chosen.filter { it.path != item.path } else now.chosen + item)
                    }.semantics(mergeDescendants = true) {
                        contentDescription = item.name
                        selected = on
                    }.onGloballyPositioned { spots.files[item.path] = it },
            ) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = fit
                        scaleY = fit
                        alpha = dim
                    },
                ) {
                    if (item.dir) {
                        Column(Modifier.fillMaxSize().pane(RoundedCornerShape(20.dp), 0.08f).padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                            FolderIcon(tintOf(item.name), null, 46.dp)
                            Words(item.name, 12.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 7.dp))
                        }
                    } else {
                        Picture(item, Modifier.fillMaxSize(), 20.dp, big = true)
                        // A photo speaks for itself.
                        if (item.kind != Kind.Photo && item.kind != Kind.Video) {
                            Words(item.name, 11.sp, FontWeight.SemiBold, Color(0xFF2A2F3C), lines = 1, align = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp))
                        }
                    }
                }
                if (on) Tick(true, Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = dim })
            }
        }
    }
}

// ---- the bar

@Composable
private fun Bar(
    view: NearView,
    actions: NearActions,
    spots: Spots,
    modifier: Modifier,
) {
    val sends = view.sending != Sending.Idle
    AnimatedVisibility(view.chosen.isNotEmpty() || sends, modifier, enter = slideInVertically(spring(0.75f, 420f)) { it } + fadeIn(tween(120)), exit = slideOutVertically { it } + fadeOut(tween(200))) {
        var chosen by remember { mutableStateOf(view.chosen) }
        if (view.chosen.isNotEmpty()) chosen = view.chosen
        var last by remember { mutableStateOf(view.sending) }
        if (sends) last = view.sending
        Box(Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(LocalTones.current.ground.copy(alpha = 0.93f)).pane(RoundedCornerShape(32.dp), 0.07f).heightIn(min = 78.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(
                sends,
                transitionSpec = {
                    (slideInVertically { if (targetState) it / 4 else -it / 4 } + fadeIn(tween(180))).togetherWith(slideOutVertically { if (targetState) -it / 4 else it / 4 } + fadeOut(tween(140))).using(SizeTransform(clip = false))
                },
                label = "bar",
            ) { sending ->
                if (sending) {
                    SendLine(last, view.reason, chosen, actions)
                } else {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.padding(end = 20.dp).onGloballyPositioned { spots.pile = it }) { Pile(chosen, 46.dp) }
                        Column(Modifier.weight(1f)) {
                            Words(nameOf(chosen), 16.sp, FontWeight.SemiBold, lines = 1)
                            val bytes = chosen.sumOf { it.size }
                            Words(if (bytes > 0) "${sizeText(bytes)}, tap a device" else "Tap a device to send", 13.sp, color = Soft, lines = 1)
                        }
                        Words("Clear", 15.sp, FontWeight.SemiBold, LocalTones.current.accent, modifier = Modifier.press { actions.choose(emptyList()) }.padding(14.dp))
                    }
                }
            }
        }
    }
}

private fun nameOf(items: List<Item>): String =
    when {
        items.size == 1 -> items[0].name
        items.all { it.kind == Kind.Photo } -> countText(items.size, "photo")
        items.all { it.kind == Kind.Video } -> countText(items.size, "video")
        else -> countText(items.size, "item")
    }

@Composable
private fun SendLine(
    now: Sending,
    reason: String?,
    chosen: List<Item>,
    actions: NearActions,
) = Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val moving = now as? Sending.Moving
    when {
        now is Sending.Sent -> Box(Modifier.size(50.dp).clip(Blob.Sunny).background(Mint), contentAlignment = Alignment.Center) { SignIcon(Sign.Check, 24.dp, OnMint) }
        now is Sending.Over -> Box(Modifier.size(50.dp).clip(CircleShape).background(Coral.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) { SignIcon(Sign.Close, 22.dp, Color(0xFF3A0D08)) }
        moving == null || moving.total <= 0 -> Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) { Melting(38.dp) }
        else -> ThinRing(moving.done.toFloat() / moving.total, 50.dp) { chosen.lastOrNull()?.let { if (it.dir) FolderIcon(tintOf(it.name), null, 26.dp) else Picture(it, Modifier.size(38.dp), 19.dp) } }
    }
    Column(Modifier.weight(1f)) {
        val (title, note) = wordsFor(now, reason)
        Words(title, 16.sp, FontWeight.SemiBold, lines = 1)
        Words(note, 13.sp, color = Soft, lines = 3)
    }
    if (now is Sending.Busy) RoundButton(Sign.Close, "Stop") { actions.stop() } else if (now !is Sending.Sent) RoundButton(Sign.Close, "Close this") { actions.clear() }
}

private fun timeText(seconds: Long): String =
    when {
        seconds < 90 -> countText(seconds.toInt(), "second")
        seconds < 5400 -> countText(((seconds + 30) / 60).toInt(), "minute")
        else -> countText(((seconds + 1800) / 3600).toInt(), "hour")
    }

/** What is going on, in words. */
internal fun wordsFor(
    now: Sending,
    reason: String? = null,
): Pair<String, String> =
    when (now) {
        Sending.Idle -> "" to ""
        is Sending.Connecting -> "Connecting to ${now.to.name}" to "This can take a few seconds"
        is Sending.Asking -> "Asking ${now.to.name}" to if (now.code.isEmpty()) "Accept it there" else "Accept it there. Both show ${now.code}"
        is Sending.Moving ->
            when {
                now.waiting -> "Waiting for ${now.to.name}" to "${sizeText(now.done)} of ${sizeText(now.total)}. It goes on by itself"
                else -> (if (now.overBluetooth) "Sending over Bluetooth" else "Sending to ${now.to.name}") to "${sizeText(now.done)} of ${sizeText(now.total)}" + (now.secondsLeft?.takeIf { it > 1 }?.let { ", ${timeText(it)} left" } ?: "")
            }
        is Sending.Sent -> "Sent to ${now.to.name}" to "${sizeText(now.total)} in ${timeText(now.seconds)}"
        is Sending.Declined -> "${now.to.name} said no" to if (now.byItself) "It doesn't take anything at the moment" else "Nothing was sent"
        is Sending.Stopped -> (if (now.here) "Stopped" else "${now.to.name} stopped it") to if (now.kept) "Tap the device to go on from there" else "Tap the device to start again"
        is Sending.Failed ->
            when {
                reason != null -> "${now.to.name} didn't take it" to reason
                now.kept -> "The connection broke off" to "What has arrived is kept. Tap the device to go on"
                now.why == Sending.Why.WifiOff -> "No way to ${now.to.name}" to "Turn on the Wi-Fi. It doesn't have to be joined to a network"
                now.why == Sending.Why.NoDirect -> "No direct connection" to "Join the same Wi-Fi with both, or hold them closer together"
                now.connected -> "The connection broke off" to "Tap the device to try again"
                else -> "${now.to.name} wasn't reached" to "Hold both close together and tap it again"
            }
    }

/** On tablets: what has just come in. */
@Composable
private fun Came(
    came: Passed,
    files: List<Item>,
    actions: NearActions,
) = Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(32.dp), 0.14f).padding(16.dp)) {
    Words("From ${came.device}", 18.sp, FontWeight.ExtraBold, lines = 1)
    val folder = files[0].file.parentFile
    Words("${came.what}, saved in ${folder?.name}", 14.sp, color = Soft, lines = 1)
    val shown = files.filter { it.kind == Kind.Photo || it.kind == Kind.Video }.take(3)
    if (shown.isNotEmpty()) Row(Modifier.padding(top = 12.dp).height(104.dp), Arrangement.spacedBy(8.dp)) { for (one in shown) Picture(one, Modifier.weight(1f).fillMaxHeight(), 18.dp, big = true) }
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
        WideButton("Open folder", Modifier.weight(1.2f)) { folder?.let { actions.open(it.path) } }
        WideButton("Share", Modifier.weight(1f), strong = false) { actions.share(files) }
    }
}

/** The first few things, one half behind the other. */
@Composable
internal fun Pile(
    items: List<Item>,
    side: Dp,
) = Box(Modifier.size(side)) {
    items.takeLast(3).forEachIndexed { i, item ->
        val back = minOf(items.size, 3) - 1 - i
        Box(
            Modifier.size(side).graphicsLayer {
                rotationZ = back * 9f
                translationX = back * 7.dp.toPx()
                scaleX = 1 - back * 0.07f
                scaleY = 1 - back * 0.07f
            },
            contentAlignment = Alignment.Center,
        ) { if (item.dir) FolderIcon(tintOf(item.name), null, side) else Picture(item, Modifier.fillMaxSize(), side * 0.28f) }
    }
}

// ---- sheets

/** Where the files for sending come from. */
@Composable
private fun PlacesSheet(
    app: AppState,
    now: String,
    given: Boolean,
    onClose: () -> Unit,
    onPick: (String) -> Unit,
) {
    var other by remember { mutableStateOf(false) }
    if (other) {
        PlaceSheet(app, "Send from", "Open", now.takeIf { it.startsWith("/") } ?: app.main?.path ?: "/", onClose, onPick)
        return
    }
    Column {
        SheetTitle("Send from")
        val row: @Composable (Boolean, String, () -> Unit, @Composable () -> Unit) -> Unit = { on, name, go, icon ->
            Row(Modifier.press(depth = 0.98f, onClick = go).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) { icon() }
                Words(name, 16.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                if (on) SignIcon(Sign.Check, 20.dp, LocalTones.current.accent)
            }
        }
        val pick = { path: String ->
            onClose()
            onPick(path)
        }
        if (given) row(now == GIVEN, "What you chose", { pick(GIVEN) }) { SignIcon(Sign.Check, 24.dp) }
        row(now == RECENT, "Recent files", { pick(RECENT) }) { SignIcon(Sign.Clock, 24.dp) }
        for (card in app.cards.orEmpty().take(7)) row(now == card.item.path, card.item.name, { pick(card.item.path) }) { FolderIcon(tintOf(card.item.name), rememberThumb(card.cover), 36.dp) }
        row(false, "Another folder", { other = true }) { SignIcon(Sign.Folder, 24.dp) }
    }
}

/** For devices without an app that speaks with this one. */
@Composable
private fun OtherWaysSheet(
    app: AppState,
    near: Nearby,
    onClose: () -> Unit,
) = Column {
    val context = LocalContext.current
    val items = near.chosen
    SheetTitle("iPhone, computer and others", if (items.isEmpty()) "Choose files first to send them this way" else nameOf(items))
    BrowserPage(near.link, near.visits, near.problem, { on -> if (on) near.showPage(near.chosen, true) else near.hidePage() }, { near.takeFiles(it) }) { app.copyText(it) }
    val files = items.filter { !it.dir }
    if (files.isNotEmpty()) {
        Gap(8.dp)
        val huawei = remember { OtherWays.hasHuaweiShare(context) }
        val airDrop = remember { OtherWays.airDrop(context) }
        if (airDrop != null) {
            OtherWay(Sign.Phone, "AirDrop, through Quick Share") {
                onClose()
                app.share(files) { component = airDrop }
                app.say("On the iPhone, set AirDrop to Everyone for 10 minutes")
            }
        }
        if (huawei) {
            OtherWay(Sign.Tablet, "Huawei Share") {
                onClose()
                app.share(files) { setPackage(OtherWays.HUAWEI) }
            }
        }
        OtherWay(Sign.Share, "Other apps") {
            onClose()
            app.share(files)
        }
    }
}

@Composable
private fun OtherWay(
    sign: Sign,
    text: String,
    onClick: () -> Unit,
) = Row(Modifier.press(depth = 0.98f, onClick = onClick).fillMaxWidth().heightIn(min = 54.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    SignIcon(sign, 23.dp)
    Words(text, 16.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
    SignIcon(Sign.Next, 16.dp, Soft)
}

/** The link and the code for a page that every browser can open. */
@Composable
internal fun BrowserPage(
    link: String?,
    visits: List<Visit>,
    problem: String?,
    onPage: (Boolean) -> Unit,
    onTake: (Boolean) -> Unit,
    onCopy: (String) -> Unit,
) = Column(Modifier.fillMaxWidth()) {
    var take by remember { mutableStateOf(true) }
    Toggle("Page for any browser", link != null, note = "Everyone in this Wi-Fi who has the link can open it, and it isn't encrypted.") {
        take = true
        onPage(it)
    }
    if (problem != null) Words(problem, 14.sp, color = Coral, modifier = Modifier.padding(vertical = 6.dp))
    if (link == null) return@Column
    Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.Center) { QrCode(link, 210.dp) }
    Words(link, 14.sp, FontWeight.SemiBold, align = TextAlign.Center, modifier = Modifier.press("Copy the link") { onCopy(link) }.fillMaxWidth().padding(vertical = 14.dp))
    Toggle("Others may send files here", take) {
        take = it
        onTake(it)
    }
    for (visit in visits) {
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            SignIcon(Sign.Phone, 22.dp)
            Column(Modifier.weight(1f)) {
                Words(visit.device, 15.sp, FontWeight.SemiBold, lines = 1)
                Words(if (visit.file == null) "Has the page open" else (if (visit.incoming) "Sends " else "Gets ") + visit.file, 13.sp, color = Soft, lines = 1)
                if (visit.part != null) ThinBar(visit.part, Modifier.padding(top = 5.dp))
            }
        }
    }
}

/** What went out and what came in. */
@Composable
private fun PassedSheet(
    app: AppState,
    near: Nearby,
    onClose: () -> Unit,
) = Column {
    SheetTitle("Earlier transfers")
    if (near.passed.isEmpty()) Words("What you send and receive is listed here.", 15.sp, color = Soft, modifier = Modifier.padding(bottom = 10.dp))
    for (one in near.passed.take(30)) {
        PassedRow(one) {
            val folder = one.paths.firstOrNull()?.let { File(it).parentFile }?.takeIf { it.isDirectory }
            if (folder == null) {
                app.say("It isn't there any more")
            } else {
                onClose()
                app.go(Page.Folder(folder.path))
            }
        }
    }
    if (near.passed.isNotEmpty()) WideButton("Clear the list", Modifier.padding(top = 12.dp).fillMaxWidth(), strong = false) { near.forgetPassed() }
}

@Composable
internal fun PassedRow(
    one: Passed,
    onClick: () -> Unit,
) = Row(Modifier.press("Open the folder", 0.98f, onClick = onClick).fillMaxWidth().heightIn(min = 58.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Box(Modifier.size(42.dp).clip(Blob.Cookie12).background((if (one.problem != null) Coral else if (one.sent) Blue else Green).copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
        SignIcon(Sign.Move, 20.dp, Color(0xFF16222A), Modifier.graphicsLayer { rotationZ = if (one.sent) -45f else 135f })
    }
    Column(Modifier.weight(1f)) {
        Words(one.what, 15.sp, FontWeight.SemiBold, lines = 1)
        Words("${if (one.sent) "To" else "From"} ${one.device}, ${one.problem?.lowercase() ?: sizeText(one.bytes)}, ${dateText(one.at)}", 13.sp, color = Soft, lines = 1)
    }
}

@Composable
private fun NearSettings(
    app: AppState,
    near: Nearby,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var folder by remember { mutableStateOf(false) }
    if (folder) {
        PlaceSheet(app, "Save received files to", "Save here", near.into.path.takeIf { File(it).isDirectory } ?: app.main?.path ?: "/", onClose) { near.saveTo(it) }
        return
    }
    Column {
        SheetTitle("Nearby")
        Value("Others see", near.name) { app.ask = Ask.Name("What others see", near.name, "Save", { if (it.isBlank()) "Type a name" else null }) { near.rename(it) } }
        Value("Received files go to", near.intoName) { folder = true }
        Toggle(
            "Receive while Foldo is closed",
            near.always,
            note = if (remember { OtherWays.hasCloseby(context) }) "Closeby is on this device as well. Leave it to one of them, or both answer." else "Shows a quiet notice, as Android wants it. You are asked before anything is saved.",
        ) { near.receiveAlways(it) }
        Toggle("Knock to send", near.knocks, note = "With files chosen, knock this device gently against the other one.") { near.knocking(it) }
        val friends by produceState(near.trusts.flow.value) { near.trusts.flow.collect { value = it } }
        if (friends.isNotEmpty()) Title("Always accepted", Modifier.padding(top = 14.dp, bottom = 4.dp))
        for (one in friends) {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                SignIcon(if (one.shape == Shape.Phone) Sign.Phone else Sign.Tablet, 23.dp)
                Words(one.name, 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f))
                Words("Ask again", 14.sp, FontWeight.SemiBold, LocalTones.current.accent, modifier = Modifier.press { near.trusts.forget(one) }.padding(10.dp))
            }
        }
    }
}

/** Something with a value that can be changed. */
@Composable
internal fun Value(
    text: String,
    value: String,
    onClick: () -> Unit,
) = Row(Modifier.press("Change", 0.98f, onClick = onClick).fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Words(text, 15.sp, FontWeight.SemiBold)
    Words(value, 15.sp, color = Soft, lines = 1, align = TextAlign.End, modifier = Modifier.weight(1f))
    SignIcon(Sign.Next, 15.dp, Soft)
}

/** A QR code with round dots, dark on light so that every camera reads it. */
@Composable
fun QrCode(
    text: String,
    side: Dp,
) {
    val code = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)) }
    Canvas(Modifier.size(side).clip(RoundedCornerShape(26.dp)).background(Color.White).padding(18.dp).semantics { contentDescription = "QR code with the link" }) {
        val n = code.width
        val cell = size.width / n
        val ink = Color(0xFF15161C)
        fun eye(x: Int, y: Int) = x < 7 && y < 7 || x >= n - 7 && y < 7 || x < 7 && y >= n - 7
        for (x in 0 until n) for (y in 0 until n) if (code[x, y] && !eye(x, y)) drawCircle(ink, cell * 0.47f, Offset((x + 0.5f) * cell, (y + 0.5f) * cell))
        for ((x, y) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            val at = Offset(x * cell, y * cell)
            drawRoundRect(ink, at, Size(cell * 7, cell * 7), CornerRadius(cell * 2.1f))
            drawRoundRect(Color.White, at + Offset(cell, cell), Size(cell * 5, cell * 5), CornerRadius(cell * 1.4f))
            drawRoundRect(ink, at + Offset(cell * 2, cell * 2), Size(cell * 3, cell * 3), CornerRadius(cell))
        }
    }
}
