// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.blackshadowde.foldo.data.Drive
import com.blackshadowde.foldo.data.GroupBy
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Mark
import com.blackshadowde.foldo.data.Marks
import com.blackshadowde.foldo.data.Order
import com.blackshadowde.foldo.data.Places
import com.blackshadowde.foldo.data.Prefs
import com.blackshadowde.foldo.data.Server
import com.blackshadowde.foldo.data.Shares
import com.blackshadowde.foldo.data.Thumbs
import com.blackshadowde.foldo.data.Tint
import com.blackshadowde.foldo.data.Trash
import com.blackshadowde.foldo.data.View
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.matches
import com.blackshadowde.foldo.data.mimeOf
import com.blackshadowde.foldo.data.nameProblem
import com.blackshadowde.foldo.data.download
import com.blackshadowde.foldo.data.sortedAs
import com.blackshadowde.foldo.data.upload
import com.blackshadowde.foldo.data.written
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.Job
import com.blackshadowde.foldo.engine.Locked
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.strings
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.ui.ConflictSheet
import com.blackshadowde.foldo.ui.PackSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What can be cleaned up. */
enum class Leftover(
    val title: String,
) {
    Duplicates("Duplicates"),
    Large("Large files"),
    Empty("Empty folders"),
    Trash("Trash"),
}

sealed interface Page {
    data object Home : Page

    data class Folder(
        val path: String,
    ) : Page

    /** Everything of one kind, wherever it is. */
    data class Group(
        val kind: Kind,
    ) : Page

    /** Inside of an archive. */
    data class Packed(
        val archive: Item,
        val inner: String,
    ) : Page

    data object Search : Page

    data object Clean : Page

    data class Review(
        val what: Leftover,
    ) : Page

    data class Look(
        val photos: List<Item>,
        val at: Int,
    ) : Page

    data object Copying : Page

    /** One file, shown by the app itself. [letter]: which one of a mailbox. */
    data class Show(
        val item: Item,
        val letter: Pair<Long, Long>? = null,
    ) : Page

    /** Films and songs. */
    data class Play(
        val items: List<Item>,
        val at: Int,
    ) : Page

    /** New names for many. */
    data class Names(
        val items: List<Item>,
    ) : Page

    /** Two folders beside each other. */
    data class Compare(
        val left: String,
        val right: String,
    ) : Page

    /** Two files, line by line or picture by picture. */
    data class Two(
        val left: Item,
        val right: Item,
    ) : Page

    /** What takes the room in a folder. */
    data class Map(
        val path: String,
    ) : Page

    /** Everything below a folder in one list. */
    data class Below(
        val path: String,
    ) : Page

    /** Everything with one tag, or with stars. */
    data class Tagged(
        val tint: Tint?,
    ) : Page

    data object History : Page

    data object Shelf : Page

    /** Drawing on a photo, cutting and turning it. */
    data class Retouch(
        val item: Item,
    ) : Page

    /** A folder on another computer. */
    data class Far(
        val server: Server,
        val path: String,
    ) : Page

    /** Sending and receiving nearby. */
    data class Near(
        val items: List<Item>,
    ) : Page
}

/** A tab: pages that were opened one out of the other. */
class Side(
    val id: Int,
    first: Open,
) {
    val stack = mutableStateListOf(first)
}

/** What is said at the bottom, and what can be done about it. */
class Said(
    val text: String,
    val button: String? = null,
    val action: () -> Unit = {},
)

/** A page that is open, and where it grew from. */
class Open(
    val id: Int,
    val page: Page,
    val from: Rect?,
) {
    var items by mutableStateOf<List<Item>?>(null)
    var problem by mutableStateOf<String?>(null)

    /** Only what has these letters in its name; null while nobody filters. */
    var filter by mutableStateOf<String?>(null)
}

/** A folder on the first page. */
data class Card(
    val item: Item,
    val count: Int,
    val cover: Item?,
    val pinned: Boolean,
)

/** Chosen to be copied or moved, waiting for a place. */
data class Held(
    val items: List<Item>,
    val move: Boolean,
)

/** Something to be asked. */
sealed interface Ask {
    data class Name(
        val title: String,
        val old: String,
        val button: String,
        val problem: (String) -> String?,
        val onDone: (String) -> Unit,
    ) : Ask

    data class Sure(
        val title: String,
        val text: String,
        val button: String,
        val onNo: () -> Unit = {},
        val onDone: () -> Unit,
    ) : Ask

    /** A sheet with a look of its own. */
    class Sheet(
        val content: @Composable (close: () -> Unit) -> Unit,
    ) : Ask

    data class Password(
        val name: String,
        val wrong: Boolean,
        val onDone: (String) -> Unit,
    ) : Ask
}

/** Things to go through, in groups. In a group of duplicates one has to stay. */
data class Found(
    val groups: List<List<Item>>,
    val bytes: Long,
)

class AppState(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    val prefs = Prefs(context)
    val thumbs = Thumbs(context)
    private val places = Places(context)
    private val trash = Trash { drives.map { it.path } }
    val marks = Marks(context)
    val past = Past()
    val work: Work = Work(scope, ::say, ::unlockFor, ::busy) { did(it) }

    var allowed by mutableStateOf(false)
        private set
    var drives by mutableStateOf<List<Drive>>(emptyList())
        private set
    var shares by mutableStateOf(Shares())
        private set
    var recent by mutableStateOf<List<Item>?>(null)
        private set
    var cards by mutableStateOf<List<Card>?>(null)
        private set

    private var ids = 1

    /** The tabs, and the one that is used. */
    val sides = mutableStateListOf(Side(0, Open(0, Page.Home, null)))
    var at by mutableStateOf(0)
        private set

    /** With two tabs beside each other: the one on the left and the one on the right. */
    var pair by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    val stack get() = sides[at.coerceIn(0, sides.lastIndex)].stack
    val top: Open get() = stack.last()

    var chosen by mutableStateOf<Map<String, Item>>(emptyMap())
    var held by mutableStateOf<Held?>(null)
    var ask by mutableStateOf<Ask?>(null)
    var message by mutableStateOf<Said?>(null)
        private set
    private var messages = 0

    var order by mutableStateOf(prefs.order)
        private set
    var view by mutableStateOf(prefs.view)
        private set
    var size by mutableStateOf(prefs.size)
        private set
    var groupBy by mutableStateOf(prefs.groupBy)
        private set
    var searches by mutableStateOf(prefs.searches)
        private set

    /** Collected from different folders. */
    var shelf by mutableStateOf<List<Item>>(emptyList())

    /** The photos of a page follow each other by themselves. */
    var slides by mutableStateOf(false)

    /** Counts changes of tags, so that lists show them. */
    var noted by mutableStateOf(0)
        private set
    var hidden by mutableStateOf(prefs.hidden)
        private set

    val main: Drive? get() = drives.firstOrNull { it.own } ?: drives.firstOrNull()

    // ---- what is there

    /** Called whenever the app comes to the front: files change while it is away. */
    fun wake() {
        allowed = Environment.isExternalStorageManager()
        if (!allowed) return
        refresh()
        nearby.wake()
    }

    fun refresh() {
        scope.launch {
            val found = withContext(Dispatchers.IO) { places.drives() }
            drives = found
            for (side in sides) load(side.stack.last())
            shelf = withContext(Dispatchers.IO) { shelf.filter { it.file.exists() } }
            val own = main ?: return@launch
            cards = withContext(Dispatchers.IO) { cardsOf(own.path) }
            recent = withContext(Dispatchers.IO) { runCatching { places.recent() }.getOrDefault(emptyList()) }
            shares = withContext(Dispatchers.IO) { runCatching { places.shares(own.total - own.free) }.getOrDefault(Shares()) }
            withContext(Dispatchers.IO) { trash.tidy() }
        }
    }

    private fun cardsOf(root: String): List<Card> {
        val pins = prefs.pinned
        val all = File(root).listFiles { f -> f.isDirectory && !f.isHidden && f.name != "Android" }.orEmpty().map { it.path }
        return (pins.filter { File(it).isDirectory } + all.filter { it !in pins })
            .mapNotNull { path ->
                val inside = File(path).listFiles { f -> !f.isHidden }.orEmpty()
                if (inside.isEmpty() && path !in pins) return@mapNotNull null
                // The camera keeps its photos one folder further down.
                val newest =
                    inside.filter { it.isFile }.map { it.item() }.filter { it.kind == Kind.Photo || it.kind == Kind.Video }.maxByOrNull { it.modified }
                        ?: inside.filter { it.isDirectory }.take(6).firstNotNullOfOrNull { d -> d.listFiles()?.filter { it.isFile }?.map { it.item() }?.filter { it.kind == Kind.Photo }?.maxByOrNull { it.modified } }
                Card(File(path).item(), inside.size, newest, path in pins)
            }.sortedWith(compareByDescending<Card> { it.pinned }.thenByDescending { it.count })
    }

    private fun load(open: Open) {
        scope.launch {
            try {
                open.items =
                    withContext(Dispatchers.IO) {
                        when (val page = open.page) {
                            is Page.Folder -> {
                                val all = File(page.path).listFiles() ?: error("This folder can't be opened. Android keeps it to itself.")
                                all.filter { hidden || !it.name.startsWith(".") }.map { it.item() }.sortedAs(order)
                            }
                            is Page.Group -> places.all(page.kind).sortedAs(order)
                            is Page.Packed ->
                                Engine.run("entries", "file" to page.archive.path, "inner" to page.inner).optJSONArray("entries").objects().map { it.item(inside = true) }.sortedAs(Order.Name)
                            is Page.Below -> Engine.run("below", "root" to page.path, "hidden" to hidden).optJSONArray("entries").objects().map { it.item() }.sortedAs(order)
                            is Page.Tagged -> marks.every().filter { (_, m) -> if (page.tint == null) m.stars > 0 else page.tint in m.tints }.keys.map { File(it) }.filter { it.exists() }.map { it.item() }.sortedAs(order)
                            else -> open.items.orEmpty()
                        }
                    }
                open.problem = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Locked) {
                val page = open.page as Page.Packed
                open.items = emptyList()
                open.problem = "This archive is locked with a password. Go back and open it again to type it."
                askPassword(page.archive, e.wrong) { load(open) }
            } catch (e: Exception) {
                open.items = emptyList()
                open.problem = e.words()
            }
        }
    }

    // ---- going around

    fun go(
        page: Page,
        from: Rect? = null,
    ) {
        chosen = emptyMap()
        val open = Open(ids++, page, from)
        stack += open
        load(open)
    }

    // ---- tabs

    fun newTab(
        page: Page,
        beside: Boolean = false,
    ) {
        chosen = emptyMap()
        val first = Open(ids++, Page.Home, null)
        val side = Side(ids++, first)
        val old = at
        sides += side
        at = sides.lastIndex
        if (page != Page.Home) go(page) else load(first)
        if (beside) pair = old to at
    }

    fun toTab(which: Int) {
        if (which == at || which !in sides.indices) return
        chosen = emptyMap()
        if (pair != null && pair?.first != which && pair?.second != which) pair = null
        at = which
        load(top)
    }

    /** One of the two sides was touched. */
    fun use(which: Int) {
        if (which == at || which !in sides.indices) return
        chosen = emptyMap()
        at = which
    }

    fun closeTab(which: Int) {
        if (sides.size < 2 || which !in sides.indices) return
        chosen = emptyMap()
        pair = null
        sides.removeAt(which)
        at = (if (at > which || at > sides.lastIndex) at - 1 else at).coerceIn(0, sides.lastIndex)
        load(top)
    }

    fun split(on: Boolean) {
        if (!on) {
            pair = null
        } else if (sides.size > 1) {
            pair = at to if (at == 0) 1 else at - 1
        } else {
            newTab((top.page as? Page.Folder) ?: Page.Home, beside = true)
        }
    }

    /** The folder on the other side. */
    val across: String? get() = pair?.let { (a, b) -> (sides.getOrNull(if (at == a) b else a)?.stack?.last()?.page as? Page.Folder)?.path }

    /** Copies or moves what is chosen to the other side. */
    fun sendAcross(move: Boolean) {
        val to = across ?: return
        val items = chosen.values.toList()
        chosen = emptyMap()
        transfer(items, to, move)
    }

    /** One of the main pages: everything else is closed. */
    fun switchTo(page: Page) {
        if (top.page == page) return
        chosen = emptyMap()
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (page != Page.Home) go(page)
    }

    /** False when there is nothing left to go back from. */
    fun back(): Boolean {
        when {
            ask != null -> ask = null
            chosen.isNotEmpty() -> chosen = emptyMap()
            slides -> slides = false
            top.filter != null -> top.filter = null
            stack.size > 1 -> {
                stopSearch()
                stack.removeAt(stack.lastIndex)
                load(top)
            }
            held != null -> held = null
            else -> return false
        }
        return true
    }

    fun openItem(
        item: Item,
        from: Rect? = null,
        near: List<Item> = emptyList(),
    ) {
        val page = top.page
        when {
            item.inside && page is Page.Packed ->
                if (item.dir) go(Page.Packed(page.archive, item.path.removePrefix(page.archive.path + "/")), from) else openMember(page.archive, item)
            item.dir -> go(Page.Folder(item.path), from)
            item.kind == Kind.Photo -> {
                val photos = near.filter { it.kind == Kind.Photo }.ifEmpty { listOf(item) }
                go(Page.Look(photos, photos.indexOfFirst { it.path == item.path }.coerceAtLeast(0)), from)
            }
            item.kind == Kind.Video || item.kind == Kind.Music -> {
                val same = near.filter { it.kind == item.kind }.ifEmpty { listOf(item) }
                go(Page.Play(same, same.indexOfFirst { it.path == item.path }.coerceAtLeast(0)), from)
            }
            item.extension in COMICS -> openComic(item)
            item.kind == Kind.Archive -> go(Page.Packed(item, ""), from)
            else -> go(Page.Show(item), from)
        }
    }

    /** The pages of a comic are pictures in an archive. */
    private fun openComic(item: Item) {
        val to = File(context.cacheDir, "opened/${System.nanoTime()}").apply { mkdirs() }
        work.extract(item, to.path) { made ->
            val order = java.text.Collator.getInstance()
            val pages = made.flatMap { File(it).walk().filter { f -> f.isFile }.map { f -> f.item() }.toList() }.filter { it.kind == Kind.Photo }.sortedWith { a, b -> com.blackshadowde.foldo.data.naturally(a.path, b.path, order) }
            if (pages.isEmpty()) go(Page.Packed(item, "")) else go(Page.Look(pages, 0))
        }
    }

    private fun openMember(
        archive: Item,
        item: Item,
    ) {
        val to = File(context.cacheDir, "opened/${System.nanoTime()}").apply { mkdirs() }
        work.extract(archive, to.path, listOf(item.path.removePrefix(archive.path + "/"))) { made -> made.firstOrNull()?.let { openItem(File(it).item()) } }
    }

    /** A place for something that is only opened, which nobody sees and which is empty after the next start. */
    fun opened(name: String): File = File(context.cacheDir, "opened/${System.nanoTime()}").apply { mkdirs() }.resolve(name.replace('/', '_').ifBlank { "file" })

    /** Out of an archive or from another computer: changes to it would get lost. */
    fun isCopy(item: Item): Boolean = item.path.startsWith(context.cacheDir.path)

    private fun share(item: Item) = FileProvider.getUriForFile(context, "${context.packageName}.files", item.file)

    fun openOutside(item: Item) {
        val intent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(share(item), mimeOf(item.name))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            say("No app here opens ${if (item.extension.isEmpty()) "this file" else ".${item.extension} files"}")
        }
    }

    /** Shows a page with photos again, after one of them was changed. */
    fun fresh(page: Page.Look) {
        val at = stack.indexOfFirst { it.page === page }
        if (at < 0) return
        val now = page.photos.map { if (it.file.exists()) it.file.item() else it }
        stack[at] = Open(ids++, Page.Look(now, page.at), null)
    }

    /** As wallpaper, or as the photo of a contact: the phone knows which apps can do that. */
    fun useAs(item: Item) {
        val intent = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(share(item), mimeOf(item.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun openLink(link: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            copyText(link, "No app here opens this link. It was copied.")
        }
    }

    fun share(
        items: List<Item>,
        /** Straight to one app, instead of asking which one. */
        straight: (Intent.() -> Unit)? = null,
    ) {
        val files = items.filter { !it.dir }
        if (files.isEmpty()) return say("Folders can't be shared. Pack them into a zip first.")
        val uris = ArrayList(files.map { share(it) })
        val types = files.map { mimeOf(it.name) }.distinct()
        val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        if (straight != null && runCatching { context.startActivity(intent.apply(straight).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        context.startActivity(Intent.createChooser(intent.setPackage(null).setComponent(null), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        chosen = emptyMap()
    }

    // ---- choosing

    fun choose(item: Item) {
        chosen = if (item.path in chosen) chosen - item.path else chosen + (item.path to item)
    }

    fun chooseAll() {
        val all = shown(top)
        chosen = if (chosen.size == all.size) emptyMap() else all.associateBy { it.path }
    }

    /** Turns the choice around. */
    fun chooseOthers() {
        chosen = shown(top).filter { it.path !in chosen }.associateBy { it.path }
    }

    fun chooseWhere(which: (Item) -> Boolean) {
        val hit = shown(top).filter(which)
        chosen = chosen + hit.associateBy { it.path }
        if (hit.isEmpty()) say("Nothing here fits")
    }

    /** What is on the page once it is filtered. */
    fun shown(open: Open): List<Item> {
        val all = open.items.orEmpty()
        val words = open.filter?.trim().orEmpty()
        return if (words.isEmpty()) all else all.filter { matches(words, it.name) }
    }

    fun hold(move: Boolean) {
        held = Held(chosen.values.toList(), move)
        chosen = emptyMap()
    }

    fun put(folder: String) {
        val what = held ?: return
        held = null
        transfer(what.items, folder, what.move)
    }

    private fun transfer(
        items: List<Item>,
        folder: String,
        move: Boolean,
    ) {
        val begin = { taken: String ->
            work.copy(items, folder, move, taken) { made ->
                if (move) items.forEach { if (File(folder, it.name).exists() && !it.file.exists()) marks.moved(it.path, "$folder/${it.name}") }
                changed(made + if (move) items.map { i -> i.path } else emptyList())
            }
        }
        val twice = items.filter { it.file.parent != folder && File(folder, it.name).exists() }
        if (twice.isEmpty()) return begin("both")
        ask =
            Ask.Sheet { close ->
                ConflictSheet(twice, File(folder).name, close) {
                    close()
                    begin(it)
                }
            }
    }

    // ---- changing

    fun newFolder(folder: String) {
        val dir = File(folder)
        ask = Ask.Name("New folder", "", "Create", { nameProblem(it.trim(), dir) }) { name -> change("newFolder", "path" to File(dir, name.trim()).path) }
    }

    fun newFile(folder: String) {
        val dir = File(folder)
        ask =
            Ask.Name("New text file", "Notes.txt", "Create", { nameProblem(it.trim(), dir) }) { name ->
                val file = File(dir, name.trim())
                change("newFile", "path" to file.path, "text" to "") { if (file.exists()) go(Page.Show(file.item())) }
            }
    }

    /** Lets the engine change something, remembers how to turn it around, and shows what is new. */
    fun change(
        what: String,
        vararg args: Pair<String, Any?>,
        then: (List<String>) -> Unit = {},
    ) {
        scope.launch {
            try {
                val got = Engine.run(what, *args)
                val failed = got.optJSONArray("failed").objects()
                if (failed.isNotEmpty()) say("${File(failed[0].getString("path")).name}: ${failed[0].getString("why")}")
                got.words("undo")?.let { did(Change(got.words("label") ?: "Change", it), quiet = failed.isNotEmpty() || what.startsWith("new")) }
                val made = got.optJSONArray("made").strings()
                changed(made)
                then(made)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.words())
            }
        }
    }

    // ---- taking back

    private fun did(
        change: Change,
        quiet: Boolean = false,
    ) {
        past.add(change)
        if (!quiet) say(Said(change.label, "Undo") { undo(change) })
    }

    fun undo(change: Change? = past.done.lastOrNull()) = turn(change, past.done, past.undone)

    fun redo(change: Change? = past.undone.lastOrNull()) = turn(change, past.undone, past.done)

    private fun turn(
        change: Change?,
        from: MutableList<Change>,
        to: MutableList<Change>,
    ) {
        if (change == null || past.busy || change !in from) return
        past.busy = true
        chosen = emptyMap()
        scope.launch {
            try {
                from -= change
                if (change.steps != null) {
                    val got = Engine.run("undo", "undo" to change.steps)
                    val failed = got.optJSONArray("failed").objects()
                    got.words("undo")?.let { to += Change(change.label, it) }
                    say(if (failed.isEmpty()) if (from === past.done) "Taken back" else "Done again" else "${File(failed[0].getString("path")).name}: ${failed[0].getString("why")}")
                    follow(got.words("undo"))
                } else {
                    val there = withContext(Dispatchers.IO) { change.thrown.filter { File(it).exists() } }
                    if (there.size == change.thrown.size) {
                        withContext(Dispatchers.IO) { trash.throwAway(there) }
                        say("Done again")
                    } else {
                        withContext(Dispatchers.IO) { trash.restore(trash.last(change.thrown)) }
                        say("${countText(change.thrown.size, "item")} back in place")
                    }
                    to += Change(change.label, thrown = change.thrown)
                }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.words())
            } finally {
                past.busy = false
            }
        }
    }

    /** Tags follow what was moved. The steps say from where to where. */
    private fun follow(steps: String?) {
        val all = runCatching { org.json.JSONObject(steps ?: return).optJSONArray("steps").objects() }.getOrDefault(emptyList())
        for (one in all) one.optJSONObject("Moved")?.let { marks.moved(android.net.Uri.decode(it.getString("from")), android.net.Uri.decode(it.getString("to"))) }
    }

    fun rename(item: Item) {
        val dir = item.file.parentFile ?: return
        ask =
            Ask.Name("Rename", item.name, "Rename", { nameProblem(it.trim(), dir, item.name) }) { name ->
                val to = File(dir, name.trim())
                chosen = emptyMap()
                if (to.path == item.path) return@Name
                renameAll(listOf(item.path to to.path))
            }
    }

    /** Old and new places of files. */
    fun renameAll(
        pairs: List<Pair<String, String>>,
        sort: Boolean = false,
    ) {
        chosen = emptyMap()
        val given = org.json.JSONArray(pairs.map { org.json.JSONArray(listOf(it.first, it.second)) })
        scope.launch {
            try {
                val got = Engine.run(if (sort) "sort" else "rename", "pairs" to given)
                val failed = got.optJSONArray("failed").objects()
                follow(got.words("undo"))
                got.words("undo")?.let { did(Change(got.words("label") ?: "Rename", it), quiet = failed.isNotEmpty()) }
                if (failed.isNotEmpty()) say("${File(failed[0].getString("path")).name}: ${failed[0].getString("why")}")
                changed(pairs.flatMap { listOf(it.first, it.second) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.words())
            }
        }
    }

    fun duplicate(items: List<Item>) {
        chosen = emptyMap()
        change("duplicate", "sources" to items.map { it.path })
    }

    fun mark(
        items: List<Item>,
        how: (Mark) -> Mark,
    ) {
        for (item in items) marks.set(item.path, how(marks.of(item.path)))
        noted++
    }

    fun putOnShelf(items: List<Item>) {
        shelf = (shelf + items).distinctBy { it.path }
        chosen = emptyMap()
        say(Said("${countText(shelf.size, "item")} on the shelf", "Show") { go(Page.Shelf) })
    }

    fun copyText(
        text: String,
        said: String = "Copied",
    ) {
        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Foldo", text))
        // Newer versions of Android say so themselves.
        if (android.os.Build.VERSION.SDK_INT < 33) say(said)
    }

    /** Searches that are kept on the search page. */
    fun keepSearch(words: String) {
        searches = if (words in searches) searches - words else (listOf(words) + searches).take(20)
        prefs.searches = searches
    }

    fun pack(
        items: List<Item>,
        folder: String,
    ) {
        val dir = File(folder)
        ask =
            Ask.Sheet { close ->
                PackSheet(items, dir, close) { file, how ->
                    close()
                    chosen = emptyMap()
                    work.pack(items, file, how) { changed(it) }
                }
            }
    }

    /** Makes an archive of another kind, beside the old one. */
    fun repack(
        archive: Item,
        end: String,
    ) {
        val to = freeName(File(archive.file.parentFile, archive.name.substringBeforeLast('.').removeSuffix(".tar") + "." + end))
        chosen = emptyMap()
        work.add(Task(Doing.Convert, listOf(archive), to.parent, json("file" to archive.path, "to" to to.path, "format" to end)) { changed(it) })
    }

    fun cut(
        item: Item,
        bytes: Long,
    ) {
        chosen = emptyMap()
        work.add(Task(Doing.Split, listOf(item), item.file.parent, json("file" to item.path, "size" to bytes)) { changed(it) })
    }

    fun join(item: Item) {
        chosen = emptyMap()
        work.add(Task(Doing.Join, listOf(item), item.file.parent, json("file" to item.path)) { changed(it) })
    }

    fun test(archive: Item) {
        chosen = emptyMap()
        work.add(Task(Doing.Test, listOf(archive), null, json("file" to archive.path)) {})
    }

    /** Changes something in an archive and shows it again. */
    fun changeArchive(
        archive: Item,
        vararg args: Pair<String, Any?>,
    ) = change("changeArchive", "file" to archive.path, *args) { load(top) }

    /** Copies out of an archive, into the folder that is picked. */
    fun extractTo(
        archive: Item,
        folder: String,
        members: List<String> = emptyList(),
        ownFolder: Boolean = false,
        broken: Boolean = false,
    ) = work.add(Task(Doing.Extract, listOf(archive), folder, json("file" to archive.path, "to" to folder, "members" to members, "ownFolder" to ownFolder, "broken" to broken)) { changed(it) })

    fun extract(archive: Item) {
        val to = archive.file.parent ?: return
        // What was opened out of another archive lies in a place nobody sees.
        val place = if (to.startsWith(context.cacheDir.path)) File(main?.path ?: return, "Download").path else to
        work.extract(archive, place) { made ->
            changed(made)
            made.firstOrNull()?.let { first ->
                while (stack.size > 1 && top.page is Page.Packed) stack.removeAt(stack.lastIndex)
                val open = File(first).takeIf { made.size == 1 && it.isDirectory }?.path ?: place
                if ((top.page as? Page.Folder)?.path != open) go(Page.Folder(open)) else load(top)
            }
        }
    }

    fun throwAway(items: List<Item>) {
        chosen = emptyMap()
        scope.launch {
            val failed = withContext(Dispatchers.IO) { trash.throwAway(items.map { it.path }) }
            val gone = items.size - failed.size
            val went = items.map { it.path } - failed.toSet()
            if (gone > 0) did(Change("${countText(gone, "item")} in the trash for 30 days", thrown = went)) else say("It couldn't be moved to the trash")
            changed(items.map { it.path })
        }
    }

    fun pin(item: Item) {
        prefs.pinned = if (item.path in prefs.pinned) prefs.pinned - item.path else prefs.pinned + item.path
        chosen = emptyMap()
        say(if (item.path in prefs.pinned) "Pinned to the first page" else "No longer pinned")
        refresh()
    }

    fun sortBy(value: Order) {
        order = value
        prefs.order = value
        load(top)
    }

    fun look(value: View) {
        view = value
        prefs.view = value
    }

    /** Larger or smaller pictures. */
    fun resize(by: Int) {
        size = (size + by).coerceIn(-2, 3)
        prefs.size = size
    }

    fun groupBy(value: GroupBy) {
        groupBy = value
        prefs.groupBy = value
    }

    fun reload() = load(top)

    fun showHidden(value: Boolean) {
        hidden = value
        prefs.hidden = value
        load(top)
    }

    /** Lets the gallery and other apps know, and shows it here. */
    fun changed(paths: List<String>) {
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context, paths.take(500).toTypedArray(), null, null)
        found = found - Leftover.Trash
        refresh()
    }

    // ---- archives with a password

    private fun askPassword(
        archive: Item,
        wrong: Boolean,
        then: () -> Unit,
    ) {
        ask =
            Ask.Password(archive.name, wrong) { given ->
                scope.launch {
                    try {
                        Engine.run("unlock", "file" to archive.path, "password" to given)
                        then()
                    } catch (e: Locked) {
                        askPassword(archive, true, then)
                    } catch (e: Exception) {
                        say(e.words())
                    }
                }
            }
    }

    private fun unlockFor(
        task: Task,
        wrong: Boolean,
    ) {
        askPassword(task.sources[0], wrong) { work.add(task) }
    }

    // ---- other computers

    var servers by mutableStateOf(com.blackshadowde.foldo.data.readServers(prefs.servers))
        private set
    val lines =
        Lines { server, key ->
            scope.launch { putServer((servers.firstOrNull { it.id == server.id } ?: server).copy(known = key)) }
        }
    val nearby = Nearby(this, context, scope)

    fun putServer(server: Server) {
        servers = if (servers.any { it.id == server.id }) servers.map { if (it.id == server.id) server else it } else servers + server
        prefs.servers = servers.written()
    }

    fun dropServer(server: Server) {
        lines.drop(server.id)
        servers = servers.filter { it.id != server.id }
        prefs.servers = servers.written()
        while (stack.size > 1 && (top.page as? Page.Far)?.server?.id == server.id) stack.removeAt(stack.lastIndex)
    }

    /** What is held goes to another computer. */
    fun putFar(
        server: Server,
        path: String,
    ) {
        val what = held ?: return
        held = null
        work.add(
            Task(Doing.Send, what.items, server.name, json(), own = { task ->
                lines.with(server) { far -> far.upload(what.items.map { it.file }, path, { task.stopped }) { done, total, name -> task.show(done, total); task.show(if (total > 0) done.toFloat() / total else null) { name } } }
                // Only what has arrived is taken away here.
                if (what.move) trash.throwAway(what.items.map { it.path })
                json("made" to emptyList<String>())
            }) {
                changed(what.items.map { it.path })
                farChanged++
            },
        )
    }

    /** Counts changes on other computers, so that their lists are read again. */
    var farChanged by mutableStateOf(0)

    fun fromFar(
        server: Server,
        items: List<Item>,
        folder: String,
        then: (List<String>) -> Unit = {},
    ) = work.add(
        Task(Doing.Receive, items, folder, json(), own = { task ->
            json("made" to lines.with(server) { far -> far.download(items, File(folder), { task.stopped }) { done, total, name -> task.show(done, total); task.show(if (total > 0) done.toFloat() / total else null) { name } } })
        }) {
            changed(it)
            then(it)
        },
    )

    // ---- searching

    var query by mutableStateOf("")
        private set
    var inside by mutableStateOf(false)
        private set
    var searching by mutableStateOf(false)
        private set
    var hits by mutableStateOf<List<Item>>(emptyList())
        private set
    private var search: kotlinx.coroutines.Job? = null

    fun search(
        text: String,
        inFiles: Boolean = inside,
    ) {
        val same = text.trim() == query.trim() && inFiles == inside
        query = text
        inside = inFiles
        if (same) return
        stopSearch()
        hits = emptyList()
        if (text.trim().length < 2) return
        search =
            scope.launch {
                delay(250)
                searching = true
                val job = Engine.job()
                try {
                    val watch =
                        launch {
                            while (true) {
                                delay(120)
                                take(job)
                            }
                        }
                    for (drive in drives) job.run("search", json("root" to drive.path, "query" to text.trim(), "contents" to inFiles))
                    watch.cancel()
                    take(job)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    say(e.words())
                } finally {
                    searching = false
                    job.forget()
                }
            }
    }

    private fun take(job: Job) {
        val more = job.progress().optJSONArray("found").objects().map { it.item() }
        if (more.isNotEmpty()) hits = hits + more
    }

    private fun stopSearch() {
        search?.cancel()
        search = null
        searching = false
    }

    // ---- cleaning up

    var found by mutableStateOf<Map<Leftover, Found>>(emptyMap())
        private set
    var looking by mutableStateOf(false)
        private set
    private var thrown: List<Trash.Thrown> = emptyList()

    /** Goes through the whole storage, so only when it is asked for. */
    fun lookForLeftovers(again: Boolean = false) {
        val root = main?.path ?: return
        if (looking || (!again && Leftover.Duplicates in found && Leftover.Trash in found)) return
        looking = true
        scope.launch {
            try {
                thrown = withContext(Dispatchers.IO) { trash.list() }
                found = found + (Leftover.Trash to Found(listOf(thrown.map { it.item }).filter { it.isNotEmpty() }, thrown.sumOf { it.item.size }))
                if (!again && Leftover.Duplicates in found) return@launch
                val keep = listOf("DCIM", "Pictures", "Download", "Documents", "Movies", "Music", "Android", "Alarms", "Notifications", "Ringtones", "Podcasts", "Recordings", "Audiobooks").map { "$root/$it" }
                val left = Engine.run("leftovers", "root" to root, "size" to (100L shl 20), "keep" to keep).optJSONArray("found").objects()
                val large = left.filter { it.getString("kind") == "large" }.map { File(it.getString("path")).item() }.sortedByDescending { it.size }
                val empty = left.filter { it.getString("kind") == "folder" }.map { File(it.getString("path")).item() }
                found = found + (Leftover.Large to Found(listOf(large).filter { it.isNotEmpty() }, large.sumOf { it.size })) + (Leftover.Empty to Found(listOf(empty).filter { it.isNotEmpty() }, 0))
                val same = Engine.run("duplicates", "root" to root)
                val groups = same.optJSONArray("groups").objects().map { g -> g.optJSONArray("files").objects().map { File(it.getString("path")).item() }.sortedBy { it.modified } }
                found = found + (Leftover.Duplicates to Found(groups, same.getLong("wasted")))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.words())
            } finally {
                looking = false
            }
        }
    }

    /** All copies but the oldest, which is most likely the original. */
    fun chooseCopies() {
        val copies = found[Leftover.Duplicates]?.groups.orEmpty().flatMap { it.drop(1) }
        chosen = if (chosen.size == copies.size) emptyMap() else copies.associateBy { it.path }
    }

    fun clean(what: Leftover) {
        val items = chosen.values.toList()
        if (what == Leftover.Trash) {
            ask =
                Ask.Sure("Delete for good?", "${countText(items.size, "item")} can't be brought back after this.", "Delete") {
                    val gone = thrown.filter { it.item.path in chosen }
                    chosen = emptyMap()
                    scope.launch {
                        withContext(Dispatchers.IO) { trash.remove(gone) }
                        say("Deleted")
                        found = found - Leftover.Trash
                        lookForLeftovers()
                        refresh()
                    }
                }
            return
        }
        // Of every group one has to stay, whatever was ticked.
        if (what == Leftover.Duplicates && found[what]?.groups.orEmpty().any { g -> g.all { it.path in chosen } }) return say("Keep at least one of each")
        found[what]?.let { old ->
            val left = old.groups.map { g -> g.filter { it.path !in chosen } }.filter { if (what == Leftover.Duplicates) it.size > 1 else it.isNotEmpty() }
            found = found + (what to Found(left, if (what == Leftover.Duplicates) left.sumOf { g -> g[0].size * (g.size - 1) } else left.sumOf { g -> g.sumOf { it.size } }))
        }
        throwAway(items)
    }

    fun restore() {
        val back = thrown.filter { it.item.path in chosen }
        chosen = emptyMap()
        scope.launch {
            val paths = withContext(Dispatchers.IO) { trash.restore(back) }
            say(if (paths.size == back.size) "${countText(paths.size, "item")} back in place" else "Some couldn't be brought back")
            changed(paths)
            lookForLeftovers()
        }
    }

    // ---- telling

    fun say(text: String) = say(Said(text))

    fun quiet() {
        message = null
    }

    fun say(said: Said) {
        message = said
        val mine = ++messages
        scope.launch {
            delay(if (said.button == null) 3200 else 5500)
            if (messages == mine) message = null
        }
    }

    private fun busy(on: Boolean) {
        if (on) runCatching { ContextCompat.startForegroundService(context, Intent(context, WorkService::class.java)) }
        if (!on && top.page == Page.Copying) back()
    }
}

private val COMICS = setOf("cbz", "cbr", "cb7", "cbt")
