// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.blackshadowde.foldo.data.Drive
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Order
import com.blackshadowde.foldo.data.Places
import com.blackshadowde.foldo.data.Prefs
import com.blackshadowde.foldo.data.Shares
import com.blackshadowde.foldo.data.Thumbs
import com.blackshadowde.foldo.data.Trash
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.mimeOf
import com.blackshadowde.foldo.data.nameProblem
import com.blackshadowde.foldo.data.sortedAs
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.Job
import com.blackshadowde.foldo.engine.Locked
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.engine.objects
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
}

/** A page that is open, and where it grew from. */
class Open(
    val id: Int,
    val page: Page,
    val from: Rect?,
) {
    var items by mutableStateOf<List<Item>?>(null)
    var problem by mutableStateOf<String?>(null)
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
        val onDone: () -> Unit,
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
    val work: Work = Work(scope, ::say, ::unlockFor, ::busy)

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
    val stack = mutableStateListOf(Open(0, Page.Home, null))
    val top: Open get() = stack.last()

    var chosen by mutableStateOf<Map<String, Item>>(emptyMap())
    var held by mutableStateOf<Held?>(null)
    var ask by mutableStateOf<Ask?>(null)
    var message by mutableStateOf<String?>(null)
        private set
    private var messages = 0

    var order by mutableStateOf(prefs.order)
        private set
    var rows by mutableStateOf(prefs.rows)
        private set
    var hidden by mutableStateOf(prefs.hidden)
        private set

    val main: Drive? get() = drives.firstOrNull { it.own } ?: drives.firstOrNull()

    // ---- what is there

    /** Called whenever the app comes to the front: files change while it is away. */
    fun wake() {
        allowed = Environment.isExternalStorageManager()
        if (allowed) refresh()
    }

    fun refresh() {
        scope.launch {
            val found = withContext(Dispatchers.IO) { places.drives() }
            drives = found
            load(top)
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
                            else -> open.items.orEmpty()
                        }
                    }
                open.problem = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Locked) {
                val page = open.page as Page.Packed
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
            item.kind == Kind.Archive -> go(Page.Packed(item, ""), from)
            else -> openOutside(item)
        }
    }

    private fun openMember(
        archive: Item,
        item: Item,
    ) {
        val to = File(context.cacheDir, "opened/${System.nanoTime()}").apply { mkdirs() }
        work.extract(archive, to.path, listOf(item.path.removePrefix(archive.path + "/"))) { made -> made.firstOrNull()?.let { openItem(File(it).item()) } }
    }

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

    fun share(items: List<Item>) {
        val files = items.filter { !it.dir }
        if (files.isEmpty()) return say("Folders can't be shared. Pack them into a zip first.")
        val uris = ArrayList(files.map { share(it) })
        val types = files.map { mimeOf(it.name) }.distinct()
        val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        chosen = emptyMap()
    }

    // ---- choosing

    fun choose(item: Item) {
        chosen = if (item.path in chosen) chosen - item.path else chosen + (item.path to item)
    }

    fun chooseAll() {
        val all = top.items.orEmpty()
        chosen = if (chosen.size == all.size) emptyMap() else all.associateBy { it.path }
    }

    fun hold(move: Boolean) {
        held = Held(chosen.values.toList(), move)
        chosen = emptyMap()
    }

    fun put(folder: String) {
        val what = held ?: return
        held = null
        work.copy(what.items, folder, what.move) { changed(it + if (what.move) what.items.map { i -> i.path } else emptyList()) }
    }

    // ---- changing

    fun newFolder(folder: String) {
        val dir = File(folder)
        ask =
            Ask.Name("New folder", "", "Create", { nameProblem(it.trim(), dir) }) { name ->
                val made = File(dir, name.trim())
                if (made.mkdir()) changed(listOf(made.path)) else say("The folder couldn't be created here")
            }
    }

    fun rename(item: Item) {
        val dir = item.file.parentFile ?: return
        ask =
            Ask.Name("Rename", item.name, "Rename", { nameProblem(it.trim(), dir, item.name) }) { name ->
                val to = File(dir, name.trim())
                chosen = emptyMap()
                if (to.path == item.path) return@Name
                if (item.file.renameTo(to)) changed(listOf(item.path, to.path)) else say("It couldn't be renamed")
            }
    }

    fun pack(
        items: List<Item>,
        folder: String,
    ) {
        val dir = File(folder)
        val name = freeName(File(dir, (if (items.size == 1) items[0].name.substringBeforeLast('.') else dir.name) + ".zip")).name
        ask =
            Ask.Name("Pack ${if (items.size == 1) items[0].name else countText(items.size, "item")}", name, "Pack", { nameProblem(it.trim(), dir) }) { given ->
                chosen = emptyMap()
                val end = given.trim().let { if (it.endsWith(".zip", true) || it.endsWith(".7z", true)) it else "$it.zip" }
                work.pack(items, File(dir, end).path, null) { changed(it) }
            }
    }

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
            if (gone > 0) say("${countText(gone, "item")} in the trash for 30 days") else say("It couldn't be moved to the trash")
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

    fun showRows(value: Boolean) {
        rows = value
        prefs.rows = value
    }

    fun showHidden(value: Boolean) {
        hidden = value
        prefs.hidden = value
        load(top)
    }

    /** Lets the gallery and other apps know, and shows it here. */
    private fun changed(paths: List<String>) {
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

    fun say(text: String) {
        message = text
        val mine = ++messages
        scope.launch {
            delay(3200)
            if (messages == mine) message = null
        }
    }

    private fun busy(on: Boolean) {
        if (on) runCatching { ContextCompat.startForegroundService(context, Intent(context, WorkService::class.java)) }
        if (!on && top.page == Page.Copying) back()
    }
}
