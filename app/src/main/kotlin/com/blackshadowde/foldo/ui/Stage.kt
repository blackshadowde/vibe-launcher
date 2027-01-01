// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import com.blackshadowde.foldo.Held
import com.blackshadowde.foldo.data.GroupBy
import com.blackshadowde.foldo.data.Server
import com.blackshadowde.foldo.data.View
import com.blackshadowde.foldo.data.grouped
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.kindTitle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Card
import com.blackshadowde.foldo.Leftover
import com.blackshadowde.foldo.Open
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.Task
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Thumbs
import java.io.File

/** The whole app: the pages that are open, one grown out of the other, and what floats over them. */
@Composable
fun Stage(
    app: AppState,
    onAllow: () -> Unit,
    onLeave: () -> Unit,
) = CompositionLocalProvider(LocalThumbs provides app.thumbs, LocalApp provides app) {
    val edges = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    if (!app.allowed) {
        Wall(Evening) { WelcomeScreen(edges, onAllow) }
        return@CompositionLocalProvider
    }
    BackHandler { if (!app.back()) onLeave() }
    var menu by remember { mutableStateOf<Menu?>(null) }
    // The newest photo gives the first page its colours.
    val home = rememberTones(app.recent?.firstOrNull { it.kind == Kind.Photo }) ?: Evening
    var current by remember { mutableStateOf(home) }
    val behind = rememberBehind()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 700.dp
        val page = app.top.page
        val full = page.fullOn(wide)
        // Beside the camera and the bars of the system there is nothing to see or to touch.
        val way = LocalLayoutDirection.current
        val near = edges.calculateStartPadding(way)
        val end = edges.calculateEndPadding(way)
        val side = near + if (wide && !full) 124.dp else 0.dp
        val pair = app.pair.takeIf { wide && !full }
        val about = app.chosen.values.singleOrNull().takeIf { wide && pair == null && maxWidth >= 1000.dp && page.lists }
        val beside = end + if (about != null) 350.dp else 0.dp
        val room = (maxWidth - side - beside) / (if (pair == null) 1 else 2)
        val cells = ((room / 122.dp).toInt() - app.size).coerceIn(2, 12)
        val bar = barOf(app, wide)
        val floats = bar.chosen > 0 || bar.held != null
        val below = edges.calculateBottomPadding() + if (wide && !floats) 24.dp else if (bar.task != null || floats || bar.tabs.size > 1) 164.dp else 104.dp
        val inner = PaddingValues(top = edges.calculateTopPadding() + if (wide && app.sides.size > 1 && !full) 52.dp else 0.dp, bottom = below)
        val holder = rememberSaveableStateHolder()
        CompositionLocalProvider(LocalBehind provides behind) {
            Box(Modifier.fillMaxSize().seenBy(behind)) {
                val shown = if (pair == null) listOf(app.at) else listOf(pair.first, pair.second)
                Row(Modifier.fillMaxSize()) {
                    for (which in shown) {
                        val one = app.sides.getOrNull(which) ?: continue
                        key(one.id) {
                            val active = which == app.at
                            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().then(if (pair == null) Modifier else Modifier.touched { app.use(which) })) {
                                Growing(one.stack) { open, onTop ->
                                    val tones = tonesOf(open, home)
                                    if (onTop && active) LaunchedEffect(tones) { current = tones }
                                    val whole = open.page is Page.Look || open.page is Page.Play
                                    val start = if (whole || which != shown.first()) 0.dp else if (open.page.fullOn(wide)) near else side
                                    Wall(tones) {
                                        Box(Modifier.fillMaxSize().padding(start = start, end = if (whole || which != shown.last()) 0.dp else if (open.page.fullOn(wide)) end else beside)) {
                                            // Nothing on a page may look through itself.
                                            CompositionLocalProvider(LocalBehind provides null) {
                                                holder.SaveableStateProvider(open.id) { PageOf(app, open, inner, edges, cells, wide) { menu = it } }
                                            }
                                        }
                                    }
                                }
                                if (pair != null && !active) Box(Modifier.fillMaxSize().background(Color(0x38000000)))
                            }
                        }
                    }
                }
            }
            if (!full) {
                CompositionLocalProvider(LocalTones provides current) {
                    val actions = remember(app) { barActions(app) { menu = it } }
                    if (wide) Rail(bar, actions, Modifier.padding(edges).padding(18.dp))
                    if (wide && bar.tabs.size > 1) TabRow(bar, actions, Modifier.padding(start = side + 12.dp, top = edges.calculateTopPadding() + 10.dp))
                    if (about != null) AboutPane(app, about, Modifier.align(Alignment.CenterEnd).padding(edges).padding(18.dp))
                    FloatingBar(bar, actions, Modifier.align(Alignment.BottomCenter).padding(start = 14.dp + side, end = 14.dp + beside, bottom = edges.calculateBottomPadding() + 12.dp), pages = !wide)
                }
            }
            CompositionLocalProvider(LocalTones provides current) {
                Message(app.message, Modifier.align(Alignment.BottomCenter).padding(bottom = (if (full) edges.calculateBottomPadding() + 96.dp else below) + 8.dp)) { app.quiet() }
                MenuSheet(menu, edges) { menu = null }
                AskSheet(app.ask, edges) { app.ask = null }
            }
        }
    }
}

/** Pages that take the whole screen, without the bar. */
private val Page.full: Boolean get() = this is Page.Look || this == Page.Copying || this is Page.Show || this is Page.Play || this is Page.Two || this is Page.Names || this is Page.Retouch || this is Page.Near || this is Page.Compare

/** On tablets there is room for the pages at the side while something is sent. */
private fun Page.fullOn(wide: Boolean): Boolean = full && !(wide && this is Page.Near)

/** Pages with files that can be chosen. */
private val Page.lists: Boolean get() = this is Page.Folder || this is Page.Group || this is Page.Below || this is Page.Tagged

/** Tells when a finger comes down, before anything below hears of it. */
private fun Modifier.touched(onTouch: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            onTouch()
        }
    }

/** On tablets: everything about the one thing that is chosen. */
@Composable
private fun AboutPane(
    app: AppState,
    item: Item,
    modifier: Modifier,
) = Column(modifier.width(320.dp).fillMaxHeight().frosted(RoundedCornerShape(34.dp)).verticalScroll(rememberScrollState()).padding(18.dp)) {
    val large = rememberThumb(item, Thumbs.WIDE)
    if (large != null) Image(large, null, Modifier.fillMaxWidth().aspectRatio((large.width.toFloat() / large.height).coerceIn(0.7f, 1.8f)).clip(RoundedCornerShape(22.dp)), contentScale = ContentScale.Crop)
    Gap(14.dp)
    key(item.path) { DetailsSheet(app, listOf(item)) { app.chosen = emptyMap() } }
}

@Composable
private fun rememberTones(item: Item?): Tones? {
    val image = rememberThumb(item)
    return remember(image) { image?.let { runCatching { tones(it) }.getOrNull() } }
}

/** The first photo of a folder gives it its colours. */
@Composable
private fun tonesOf(
    open: Open,
    home: Tones,
): Tones {
    val cover = coverOf(open)
    val from = rememberTones(cover)
    return from ?: home
}

private fun coverOf(open: Open): Item? =
    when (val page = open.page) {
        is Page.Folder, is Page.Group, is Page.Below, is Page.Tagged -> {
            // One picture among many other files doesn't speak for the folder.
            val files = open.items.orEmpty().filter { !it.dir }
            val photos = files.count { it.kind == Kind.Photo }
            if (photos * 3 >= files.size) files.firstOrNull { it.kind == Kind.Photo } else null
        }
        is Page.Look -> page.photos.getOrNull(page.at)
        else -> null
    }

/** The two uppermost pages. A new one grows out of the thing that was tapped, and shrinks back into it. */
@Composable
private fun Growing(
    stack: List<Open>,
    content: @Composable (Open, Boolean) -> Unit,
) {
    val moves = animationsOn()
    val leaving = remember { mutableStateListOf<Open>() }
    var before by remember { mutableStateOf(stack.toList()) }
    val now = stack.toList()
    if (now != before) {
        val gone = before.lastOrNull()
        // Only one step back is shown as such. Changing to another main page happens at once.
        if (gone != null && gone !in now && now.lastOrNull() == before.getOrNull(before.size - 2) && gone.from != null) leaving += gone
        before = now
    }
    val shown = now.takeLast(2) + leaving.filter { it !in now }
    for (open in shown) {
        key(open.id) {
            val away = open in leaving && open !in now
            val grown = remember { Animatable(if (open.from == null || !moves) 1f else 0f) }
            LaunchedEffect(away) {
                if (!away) {
                    grown.animateTo(1f, spring(0.86f, 260f))
                } else {
                    grown.animateTo(0f, spring(1f, 420f))
                    leaving -= open
                }
            }
            var corner by remember { mutableStateOf(Offset.Zero) }
            Box(
                Modifier.fillMaxSize().onGloballyPositioned { corner = it.positionInWindow() }.graphicsLayer {
                    val t = grown.value
                    val from = open.from?.translate(-corner.x, -corner.y)
                    if (from != null && t < 0.999f) {
                        clip = true
                        shape = Window(from, t.coerceIn(0f, 1f))
                        alpha = (t * 8f).coerceIn(0f, 1f)
                    }
                },
            ) { content(open, open == now.last()) }
        }
    }
}

/** An opening that grows from a small thing to the whole screen. */
private class Window(
    val from: Rect,
    val t: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        fun mix(
            a: Float,
            b: Float,
        ) = a + (b - a) * t
        val round = with(density) { mix(22.dp.toPx(), 0f) }
        return Outline.Rounded(RoundRect(mix(from.left, 0f), mix(from.top, 0f), mix(from.right, size.width), mix(from.bottom, size.height), CornerRadius(round)))
    }
}

/** Some people have animations switched off for the whole device. */
@Composable
fun animationsOn(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

@Composable
private fun PageOf(
    app: AppState,
    open: Open,
    edges: PaddingValues,
    bare: PaddingValues,
    cells: Int,
    wide: Boolean,
    show: (Menu) -> Unit,
) {
    when (val page = open.page) {
        Page.Home ->
            HomeScreen(
                HomeView(app.drives, app.cards, app.recent, cells, app.held != null, app.shelf, app.servers),
                object : HomeActions {
                    override fun go(
                        page: Page,
                        from: Rect?,
                    ) = app.go(page, from)

                    override fun open(
                        item: Item,
                        from: Rect?,
                    ) = app.openItem(item, from, app.recent.orEmpty())

                    override fun tools() = show(toolsMenu(app, wide, show))

                    override fun server(server: Server) = app.go(Page.Far(server, server.path))

                    override fun menu(card: Card) =
                        show(
                            Menu(
                                card.item.name,
                                listOf(
                                    Choice(Sign.Pin, if (card.pinned) "Take off the first places" else "Keep at the top") { app.pin(card.item) },
                                    Choice(Sign.Edit, "Rename") { app.rename(card.item) },
                                    Choice(Sign.Tabs, "Open in a new tab") { app.newTab(Page.Folder(card.item.path)) },
                                    Choice(Sign.Zip, "Pack") { app.pack(listOf(card.item), card.item.file.parent.orEmpty()) },
                                    Choice(Sign.Info, "Details") { app.sheet { DetailsSheet(app, listOf(card.item), it) } },
                                    Choice(Sign.Trash, "Move to the trash") { app.throwAway(listOf(card.item)) },
                                ),
                            ),
                        )
                },
                edges,
            )
        is Page.Folder, is Page.Group, is Page.Packed, is Page.Below, is Page.Tagged -> {
            val hero = heroOf(open)
            val title =
                when (page) {
                    is Page.Folder -> if (page.path == app.main?.path) "Phone" else app.drives.firstOrNull { it.path == page.path }?.name ?: File(page.path).name
                    is Page.Group -> mapOf(Kind.Photo to "Photos", Kind.Video to "Videos", Kind.Music to "Music", Kind.Paper to "Documents", Kind.Archive to "Archives", Kind.App to "Apps")[page.kind] ?: "Files"
                    is Page.Below -> "Below ${File(page.path).name}"
                    is Page.Tagged -> page.tint?.label ?: "With stars"
                    is Page.Packed -> if (page.inner.isEmpty()) page.archive.name else File(page.inner).name
                    else -> ""
                }
            val top = open == app.top
            val shown = remember(open.items, open.filter) { if (open.items == null) null else app.shown(open) }
            val look = if (page is Page.Packed) View.Rows else if (app.view == View.Columns && (!wide || page !is Page.Folder || app.pair != null)) View.Rows else app.view
            val groups = remember(shown, app.groupBy, app.noted) { if (shown == null || app.groupBy == GroupBy.Nothing || page is Page.Packed) null else shown.grouped(app.groupBy, app.marks::of) }
            FolderScreen(
                FolderView(
                    title,
                    shown,
                    open.problem,
                    if (top) app.chosen.keys else emptySet(),
                    look,
                    groups,
                    open.filter,
                    if (page is Page.Folder && look == View.Columns) above(app, page.path) else emptyList(),
                    mixed = page is Page.Below || page is Page.Tagged || page is Page.Group,
                    hero = hero,
                    archive = page is Page.Packed,
                    canChange = page is Page.Folder,
                    order = app.order.label,
                    wide = cells,
                    cell = app.size,
                ),
                object : FolderActions {
                    override fun back() {
                        app.back()
                    }

                    override fun open(
                        item: Item,
                        from: Rect?,
                    ) = app.openItem(item, from, open.items.orEmpty())

                    override fun choose(item: Item) {
                        if (page is Page.Packed) show(memberMenu(app, page, item)) else app.choose(item)
                    }

                    override fun more() = show(pageMenu(app, page, wide, show))

                    override fun sort() = show(sortMenu(app))

                    override fun look() = show(viewMenu(app, wide, show))

                    override fun filter(text: String?) {
                        open.filter = text
                    }

                    override fun extract() = app.extract((page as Page.Packed).archive)
                },
                edges,
            )
        }
        Page.Search ->
            SearchScreen(
                app.query,
                app.inside,
                app.searching,
                app.hits,
                edges,
                { text, inside -> app.search(text, inside) },
                { item -> show(itemMenu(app, item, show)) },
                app.searches,
                { app.keepSearch(it) },
                if (app.query.trim().length < 2) emptyList() else commands(app, wide).filter { c -> app.query.trim().lowercase().split(' ').all { it in c.text.lowercase() } }.take(4),
            ) { item, from -> app.openItem(item, from, app.hits) }
        Page.Clean -> {
            LaunchedEffect(app.main) { app.lookForLeftovers() }
            CleanScreen(app.shares, rememberThumb(app.recent?.firstOrNull { it.kind == Kind.Photo }), app.found, app.looking, edges, { what, from -> app.go(Page.Review(what), from) }) { app.lookForLeftovers(true) }
        }
        is Page.Review ->
            ReviewScreen(page.what, app.found[page.what], app.chosen.keys, edges, { app.back() }, { app.chooseCopies() }, { app.openItem(it) }) { app.choose(it) }
        is Page.Look ->
            LookScreen(page.photos, page.at, bare, { app.back() }, { app.share(listOf(it)) }, { app.go(Page.Retouch(it)) }, { show(photoMenu(app, it, page)) }, app.slides, { app.slides = false }) {
                app.back()
                app.throwAway(listOf(it))
            }
        is Page.Show -> ShowPage(app, page.item, page.letter, bare, show)
        is Page.Play -> PlayPage(app, page.items, page.at, bare, show)
        is Page.Names -> NamesPage(app, page.items, bare)
        is Page.Compare -> ComparePage(app, page.left, page.right, bare)
        is Page.Two -> TwoPage(app, page.left, page.right, bare, bare)
        is Page.Map -> MapPage(app, page.path, edges) { app.openItem(File(it).item()) }
        Page.History -> HistoryScreen(app.past.done, app.past.undone, edges, { app.back() }, { app.undo(it) }) { app.redo(it) }
        Page.Shelf ->
            ShelfScreen(app.shelf, edges, { app.back() }, { app.openItem(it) }, { app.shelf = app.shelf - it }, { move ->
                app.held = Held(app.shelf, move)
                if (move) app.shelf = emptyList()
                app.back()
            }, { app.share(app.shelf) }) { app.shelf = emptyList() }
        is Page.Retouch -> RetouchPage(app, page.item, bare)
        is Page.Near -> NearPage(app, page.items, bare, wide)
        is Page.Far -> FarPage(app, page.server, page.path, edges, cells, show)
        Page.Copying -> CopyingScreen(app.work.running, app.work.waiting, bare, { app.back() }, app.work::pause, app.work::stop)
    }
}

@Composable
private fun heroOf(open: Open): ImageBitmap? {
    val cover = coverOf(open)
    // The small one is there at once, and the large one takes its place.
    val small = rememberThumb(cover)
    return rememberThumb(cover, Thumbs.WIDE) ?: small
}

/** The folders from the drive down to [path]. */
private fun above(
    app: AppState,
    path: String,
): List<Item> {
    val root = app.drives.firstOrNull { path == it.path || path.startsWith(it.path + "/") } ?: return emptyList()
    val out = ArrayList<Item>()
    var at: File? = File(path)
    while (at != null && at.path.length >= root.path.length) {
        out += Item(at.path, if (at.path == root.path) root.name else at.name, true, 0, 0)
        at = at.parentFile
    }
    return out.asReversed()
}

private fun barOf(
    app: AppState,
    wide: Boolean,
): BarView {
    val page = app.top.page
    val chosen = app.chosen
    return BarView(
        page,
        app.work.shown,
        app.work.waiting.size,
        chosen.size,
        chosen.values.sumOf { it.size },
        app.held,
        canPut = page is Page.Folder || page is Page.Far,
        trash = page == Page.Review(Leftover.Trash),
        canChange = page.lists,
        single = chosen.size == 1,
        across = wide && app.across != null,
        tabs = if (app.sides.size > 1) app.sides.map { tabName(app, it.stack.last().page) } else emptyList(),
        tab = app.at,
    )
}

private fun tabName(
    app: AppState,
    page: Page,
): String =
    when (page) {
        is Page.Folder -> if (page.path == app.main?.path) "Phone" else File(page.path).name
        is Page.Packed -> page.archive.name
        is Page.Below -> File(page.path).name
        is Page.Group -> kindTitle(page.kind)
        is Page.Map -> File(page.path).name
        is Page.Far -> page.server.name
        Page.Search -> "Search"
        Page.Clean, is Page.Review -> "Clean up"
        else -> "Files"
    }

private fun barActions(
    app: AppState,
    show: (Menu) -> Unit,
) = object : BarActions {
    override fun switchTo(page: Page) = app.switchTo(page)

    override fun showTask() = app.go(if (app.work.beside != null) Page.Near(emptyList()) else Page.Copying)

    override fun pause(
        task: Task,
        on: Boolean,
    ) = app.work.pause(task, on)

    override fun copy() = app.hold(false)

    override fun move() = app.hold(true)

    override fun share() = app.share(app.chosen.values.toList())

    override fun trash() {
        val page = app.top.page
        if (page is Page.Review) app.clean(page.what) else app.throwAway(app.chosen.values.toList())
    }

    override fun more() {
        val items = app.chosen.values.toList()
        if (items.isNotEmpty()) show(choiceMenu(app, items, show))
    }

    override fun across(move: Boolean) = app.sendAcross(move)

    override fun toTab(which: Int) = app.toTab(which)

    override fun closeTab(which: Int) = app.closeTab(which)

    override fun clear() {
        app.chosen = emptyMap()
    }

    override fun all() {
        val page = app.top.page
        if (page is Page.Review) {
            val every = app.found[page.what]?.groups.orEmpty()
            if (page.what == Leftover.Duplicates) app.chooseCopies() else app.chosen = every.flatten().associateBy { it.path }
        } else {
            app.chooseAll()
        }
    }

    override fun put() {
        when (val page = app.top.page) {
            is Page.Folder -> app.put(page.path)
            is Page.Far -> app.putFar(page.server, page.path)
            else -> {}
        }
    }

    override fun drop() {
        app.held = null
    }

    override fun restore() = app.restore()
}
