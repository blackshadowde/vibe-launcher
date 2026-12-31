// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import com.blackshadowde.foldo.AppState
import com.blackshadowde.foldo.Leftover
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.data.GroupBy
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Order
import com.blackshadowde.foldo.data.Tint
import com.blackshadowde.foldo.data.View
import com.blackshadowde.foldo.data.sizeText
import java.io.File

// Everything that can be done, as menus. Rare things are one step further down, so that the first list stays short.

/** The menu of a page with files in it. */
fun pageMenu(
    app: AppState,
    page: Page,
    wide: Boolean,
    show: (Menu) -> Unit,
): Menu {
    val path = (page as? Page.Folder)?.path
    val items = app.shown(app.top)
    val common =
        listOfNotNull(
            Choice(Sign.Check, "Select", more = true) { app.sheet { SelectSheet(app, it) } },
            Choice(Sign.Tag, "Tagged files", more = true) { show(tagMenu(app)) },
        )
    if (page is Page.Packed) return archiveMenu(app, page, show)
    if (path == null) return Menu("Files", common + Choice(Sign.Paper, "Save a list") { app.main?.let { main -> app.sheet { ListingSheet(app, File(main.path, "Documents").path, items, it) } } })
    val pinned = path in app.prefs.pinned
    val folder = File(path)
    return Menu(
        folder.name,
        listOfNotNull(
            Choice(Sign.Plus, "New folder") { app.newFolder(path) },
            Choice(Sign.Text, "New text file") { app.newFile(path) },
            if (app.shelf.isNotEmpty()) Choice(Sign.Shelf, "Put the shelf here", more = true) { show(shelfMenu(app, path)) } else null,
            Choice(Sign.Check, "Select", more = true) { app.sheet { SelectSheet(app, it) } },
            Choice(Sign.Map, "What takes the room") { app.go(Page.Map(path)) },
            Choice(Sign.Tree, "Everything below") { app.go(Page.Below(path)) },
            Choice(Sign.Tabs, "Open in a new tab") { app.newTab(page) },
            if (wide) Choice(Sign.Side, if (app.pair == null) "Two folders side by side" else "Only one folder") { app.split(app.pair == null) } else null,
            app.across?.let { other -> Choice(Sign.Compare, "Compare with ${File(other).name}") { app.go(Page.Compare(path, other)) } },
            Choice(Sign.More, "More", more = true) {
                show(
                    Menu(
                        folder.name,
                        listOfNotNull(
                            Choice(Sign.Pin, if (pinned) "Take off the first page" else "Pin to the first page") { app.pin(Item(path, folder.name, true, 0, 0)) },
                            if (app.across == null) Choice(Sign.Compare, "Compare with another folder") { app.sheet { close -> PlaceSheet(app, "Compare with", "Compare", path, close) { if (it != path) app.go(Page.Compare(path, it)) } } } else null,
                            Choice(Sign.Folder, "Sort into folders") { app.sheet { SortSheet(app, items, path, it) } },
                            Choice(Sign.Paper, "Save a list") { app.sheet { ListingSheet(app, path, items, it) } },
                            Choice(Sign.Tag, "Tagged files", more = true) { show(tagMenu(app)) },
                            Choice(Sign.Link, "Copy the path") { app.copyText(path) },
                            Choice(Sign.Info, "Details") { app.sheet { DetailsSheet(app, listOf(Item(path, folder.name, true, 0, folder.lastModified() / 1000)), it) } },
                        ),
                    ),
                )
            },
        ),
    )
}

/** How the folder looks. */
fun viewMenu(
    app: AppState,
    wide: Boolean,
    show: (Menu) -> Unit,
): Menu =
    Menu(
        "View",
        View.entries.filter { wide || it != View.Columns }.map { Choice(signOf(it), it.label, it == app.view) { app.look(it) } } +
            listOf(
                Choice(Sign.Plus, "Larger") { app.resize(1) },
                Choice(Sign.Small, "Smaller") { app.resize(-1) },
                Choice(Sign.Shelf, "Group: ${app.groupBy.label.lowercase()}", more = true) { show(Menu("Group by", GroupBy.entries.map { Choice(Sign.Shelf, it.label, it == app.groupBy) { app.groupBy(it) } })) },
                Choice(Sign.Eye, "Hidden files", app.hidden) { app.showHidden(!app.hidden) },
            ),
    )

fun sortMenu(app: AppState) = Menu("Sort by", Order.entries.map { Choice(Sign.Sort, it.label, it == app.order) { app.sortBy(it) } })

private fun tagMenu(app: AppState): Menu {
    val all = app.marks.every()
    return Menu(
        "Tagged files",
        listOf(Choice(Sign.Star, "With stars") { app.go(Page.Tagged(null)) }) +
            Tint.entries.map { tint ->
                val n = all.values.count { tint in it.tints }
                Choice(Sign.Tag, if (n > 0) "${tint.label}, $n" else tint.label) { app.go(Page.Tagged(tint)) }
            },
    )
}

fun shelfMenu(
    app: AppState,
    folder: String,
) = Menu(
    "From the shelf",
    listOf(
        Choice(Sign.Copy, "Copy it all here") {
            app.held = com.blackshadowde.foldo.Held(app.shelf, false)
            app.put(folder)
        },
        Choice(Sign.Move, "Move it all here") {
            app.held = com.blackshadowde.foldo.Held(app.shelf, true)
            app.shelf = emptyList()
            app.put(folder)
        },
        Choice(Sign.Shelf, "Look at the shelf") { app.go(Page.Shelf) },
    ),
)

private fun archiveMenu(
    app: AppState,
    page: Page.Packed,
    show: (Menu) -> Unit,
): Menu {
    val archive = page.archive
    val here = archive.file.parent.orEmpty()
    return Menu(
        archive.name,
        listOf(
            Choice(Sign.Folder, "Extract all") { app.extract(archive) },
            Choice(Sign.Move, "Extract to") { app.sheet { close -> PlaceSheet(app, "Extract to", "Extract", here, close) { app.extractTo(archive, it) } } },
            Choice(Sign.Plus, "Add the files that you hold") {
                val held = app.held
                if (held == null) {
                    app.say("Choose files first and tap Copy, then come back here")
                } else {
                    app.held = null
                    app.changeArchive(archive, "how" to "add", "sources" to held.items.map { it.path }, "into" to page.inner)
                }
            },
            Choice(Sign.Folder, "New folder in it") { app.ask = com.blackshadowde.foldo.Ask.Name("New folder", "", "Create", { if (it.isBlank() || '/' in it) "Type a name" else null }) { app.changeArchive(archive, "how" to "newFolder", "to" to listOf(page.inner, it.trim()).filter { p -> p.isNotEmpty() }.joinToString("/")) } },
            Choice(Sign.Zip, "Make another kind of it", more = true) { show(Menu("Convert to", listOf("zip", "7z", "tar.gz", "tar.xz", "tar.zst").filter { !archive.name.endsWith(it, true) }.map { Choice(Sign.Zip, ".$it") { app.repack(archive, it) } })) },
            Choice(Sign.Check, "Test whether it is damaged") { app.test(archive) },
            Choice(Sign.Info, "Details") { app.sheet { DetailsSheet(app, listOf(archive), it) } },
        ),
    )
}

/** For a file inside of an archive. */
fun memberMenu(
    app: AppState,
    page: Page.Packed,
    item: Item,
): Menu {
    val inner = item.path.removePrefix(page.archive.path + "/")
    val here = page.archive.file.parent.orEmpty()
    return Menu(
        item.name,
        listOf(
            Choice(Sign.Folder, "Extract here") { app.extractTo(page.archive, here, listOf(inner)) },
            Choice(Sign.Move, "Extract to") { app.sheet { close -> PlaceSheet(app, "Extract to", "Extract", here, close) { app.extractTo(page.archive, it, listOf(inner)) } } },
            Choice(Sign.Edit, "Rename") { app.ask = com.blackshadowde.foldo.Ask.Name("Rename", item.name, "Rename", { if (it.isBlank() || '/' in it) "Type a name" else null }) { app.changeArchive(page.archive, "how" to "rename", "from" to inner, "to" to (inner.substringBeforeLast('/', "").let { p -> if (p.isEmpty()) "" else "$p/" } + it.trim())) } },
            Choice(Sign.Trash, "Take it out of the archive") { app.ask = com.blackshadowde.foldo.Ask.Sure("Take out ${item.name}?", "The archive is written again without it. You can undo this.", "Take out") { app.changeArchive(page.archive, "how" to "remove", "members" to listOf(inner)) } },
        ),
    )
}

/** Everything for what is chosen. */
fun choiceMenu(
    app: AppState,
    items: List<Item>,
    show: (Menu) -> Unit,
): Menu {
    val one = items.singleOrNull()
    val folder = (app.top.page as? Page.Folder)?.path ?: items[0].file.parent.orEmpty()
    val photos = items.all { it.kind == Kind.Photo }
    val songs = items.all { it.extension in setOf("mp3", "flac", "ogg", "opus", "m4a", "m4b", "oga") }
    val two = items.size == 2
    return Menu(
        one?.name ?: "${items.size} selected",
        listOfNotNull(
            if (one != null) Choice(Sign.Edit, "Rename") { app.rename(one) } else Choice(Sign.Edit, "Rename all") { app.go(Page.Names(items)) },
            Choice(Sign.Tag, "Tag and rate") { app.sheet { MarkSheet(app, items, it) } },
            Choice(Sign.Zip, "Pack") { app.pack(items, folder) },
            if (one != null && one.kind == Kind.Archive) Choice(Sign.Folder, "Extract here") { app.extract(one) } else null,
            if (two && items.all { it.dir }) Choice(Sign.Compare, "Compare the two") { app.go(Page.Compare(items[0].path, items[1].path)) } else null,
            if (two && items.none { it.dir }) Choice(Sign.Compare, "Compare the two") { app.go(Page.Two(items[0], items[1])) } else null,
            if (photos) Choice(Sign.Turn, "Convert and resize") { app.sheet { ConvertSheet(app, items, it) } } else null,
            if (songs) Choice(Sign.Music, "Music details") { app.sheet { SongSheet(app, items, it) } } else null,
            Choice(Sign.Phone, "Send nearby") { app.go(Page.Near(items)) },
            Choice(Sign.Shelf, "Put on the shelf") { app.putOnShelf(items) },
            Choice(Sign.Info, "Details") { app.sheet { DetailsSheet(app, items, it) } },
            Choice(Sign.More, "More", more = true) { show(moreMenu(app, items, folder, show)) },
        ),
    )
}

private fun moreMenu(
    app: AppState,
    items: List<Item>,
    folder: String,
    show: (Menu) -> Unit,
): Menu {
    val one = items.singleOrNull()
    val part = one != null && one.extension.length == 3 && one.extension.all { it.isDigit() }
    return Menu(
        one?.name ?: "${items.size} selected",
        listOfNotNull(
            Choice(Sign.Copy, "Duplicate") { app.duplicate(items) },
            if (one != null && one.dir) Choice(Sign.Tabs, "Open in a new tab") { app.newTab(Page.Folder(one.path)) } else null,
            if (one != null && one.dir) Choice(Sign.Pin, if (one.path in app.prefs.pinned) "Take off the first page" else "Pin to the first page") { app.pin(one) } else null,
            if (one != null && !one.dir) Choice(Sign.App, "Open with another app") { app.openOutside(one) } else null,
            if (one != null && !one.dir) Choice(Sign.Words, "Show as text or bytes") { app.go(Page.Show(one.copy(name = one.name), null)) } else null,
            Choice(Sign.Folder, "Sort into folders") { app.sheet { SortSheet(app, items, folder, it) } },
            Choice(Sign.Clock, "Change the date") { app.sheet { DatesSheet(app, items, it) } },
            if (one != null && !one.dir && one.size > 2_000_000) {
                Choice(Sign.Cut, "Cut into parts", more = true) { show(Menu("Parts of", listOf(10_000_000L, 25_000_000L, 100_000_000L, 1_000_000_000L).filter { it < one.size }.map { size -> Choice(Sign.Cut, sizeText(size)) { app.cut(one, size) } })) }
            } else {
                null
            },
            if (part) Choice(Sign.Link, "Join the parts") { app.join(one!!) } else null,
            Choice(Sign.Link, if (one != null) "Copy the path" else "Copy the paths") { app.copyText(items.joinToString("\n") { it.path }) },
            Choice(Sign.Text, if (one != null) "Copy the name" else "Copy the names") { app.copyText(items.joinToString("\n") { it.name }) },
        ),
    )
}

/** For one file in a list that is no folder, such as what a search found. */
fun itemMenu(
    app: AppState,
    item: Item,
    show: (Menu) -> Unit,
) = Menu(
    item.name,
    listOf(Choice(Sign.Folder, "Show in its folder") { app.go(Page.Folder(item.file.parent.orEmpty())) }) +
        listOfNotNull(if (item.dir) null else Choice(Sign.Share, "Share") { app.share(listOf(item)) }) +
        choiceMenu(app, listOf(item), show).choices.filter { it.text != "Rename all" } +
        Choice(Sign.Trash, "Move to the trash") { app.throwAway(listOf(item)) },
)

/** The menu of the first page. */
fun toolsMenu(
    app: AppState,
    wide: Boolean,
    show: (Menu) -> Unit,
) = Menu(
    "Foldo",
    listOfNotNull(
        Choice(Sign.Phone, "Send and receive nearby") { app.go(Page.Near(emptyList())) },
        Choice(Sign.Server, "Add a network folder") { app.sheet { ServerSheet(app, null, it) } },
        app.main?.let { Choice(Sign.Map, "What takes the room") { app.go(Page.Map(it.path)) } },
        Choice(Sign.Tag, "Tagged files", more = true) { show(tagMenu(app)) },
        Choice(Sign.Shelf, "Shelf") { app.go(Page.Shelf) },
        Choice(Sign.Undo, "What was done") { app.go(Page.History) },
        Choice(Sign.Trash, "Trash") {
            app.switchTo(Page.Clean)
            app.go(Page.Review(Leftover.Trash))
        },
        Choice(Sign.Tabs, "New tab") { app.newTab(Page.Home) },
        if (wide) Choice(Sign.Side, if (app.pair == null) "Two folders side by side" else "Only one folder") { app.split(app.pair == null) } else null,
    ),
)

/** Things that can be found by typing, next to the files. */
fun commands(
    app: AppState,
    wide: Boolean,
): List<Choice> =
    toolsMenu(app, wide) {}.choices.filter { !it.more } +
        app.prefs.pinned.map { path -> Choice(Sign.Folder, File(path).name) { app.go(Page.Folder(path)) } } +
        app.drives.map { drive -> Choice(Sign.Folder, drive.name) { app.go(Page.Folder(drive.path)) } } +
        listOf(
            Choice(Sign.Eye, if (app.hidden) "Hide hidden files" else "Show hidden files") { app.showHidden(!app.hidden) },
            Choice(Sign.Clean, "Clean up") { app.switchTo(Page.Clean) },
            Choice(Sign.Undo, "Undo") { app.undo() },
            Choice(Sign.Turn, "Redo") { app.redo() },
        )
