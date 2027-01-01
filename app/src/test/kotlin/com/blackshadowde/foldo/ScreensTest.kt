// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.blackshadowde.foldo.data.Drive
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Shares
import com.blackshadowde.foldo.data.Thumbs
import com.blackshadowde.foldo.data.View
import com.blackshadowde.foldo.data.grouped
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.share.Obstacle
import com.blackshadowde.foldo.share.Peer
import com.blackshadowde.foldo.share.Sending
import com.blackshadowde.foldo.share.Shape
import com.blackshadowde.foldo.ui.AskSheet
import com.blackshadowde.foldo.ui.BarActions
import com.blackshadowde.foldo.ui.BarView
import com.blackshadowde.foldo.ui.Blocks
import com.blackshadowde.foldo.ui.BrowserPage
import com.blackshadowde.foldo.ui.Choice
import com.blackshadowde.foldo.ui.CleanScreen
import com.blackshadowde.foldo.ui.CopyingScreen
import com.blackshadowde.foldo.ui.Evening
import com.blackshadowde.foldo.ui.Flight
import com.blackshadowde.foldo.ui.FloatingBar
import com.blackshadowde.foldo.ui.FolderActions
import com.blackshadowde.foldo.ui.FolderScreen
import com.blackshadowde.foldo.ui.FolderView
import com.blackshadowde.foldo.ui.HomeActions
import com.blackshadowde.foldo.ui.HomeScreen
import com.blackshadowde.foldo.ui.HomeView
import com.blackshadowde.foldo.ui.LocalBehind
import com.blackshadowde.foldo.ui.LocalThumbs
import com.blackshadowde.foldo.ui.LookScreen
import com.blackshadowde.foldo.ui.Menu
import com.blackshadowde.foldo.ui.MenuSheet
import com.blackshadowde.foldo.ui.NearActions
import com.blackshadowde.foldo.ui.NearScreen
import com.blackshadowde.foldo.ui.NearView
import com.blackshadowde.foldo.ui.Rail
import com.blackshadowde.foldo.ui.ReceiveActions
import com.blackshadowde.foldo.ui.ReceiveScreen
import com.blackshadowde.foldo.ui.ReceiveView
import com.blackshadowde.foldo.ui.ReviewScreen
import com.blackshadowde.foldo.ui.SearchScreen
import com.blackshadowde.foldo.ui.Sign
import com.blackshadowde.foldo.ui.Tones
import com.blackshadowde.foldo.ui.Wall
import com.blackshadowde.foldo.ui.WelcomeScreen
import com.blackshadowde.foldo.ui.rememberBehind
import com.blackshadowde.foldo.ui.seenBy
import com.blackshadowde.foldo.ui.tones
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val PHONE = "w390dp-h844dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-mdpi"

/** Draws every screen once, so that each one can be looked at without a device (app/build/screens). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = PHONE)
class ScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val now = System.currentTimeMillis() / 1000
    private val dir by lazy { File(RuntimeEnvironment.getApplication().cacheDir, "photos").apply { mkdirs() } }
    private val thumbs by lazy { Thumbs(RuntimeEnvironment.getApplication()) }

    private fun photo(
        name: String,
        shown: String = name.replaceFirstChar { it.uppercase() } + ".jpg",
        ago: Long = 3600,
    ): Item {
        val file = File(dir, "$name.jpg")
        if (!file.exists()) file.writeBytes(javaClass.getResourceAsStream("/photos/$name.jpg")!!.readBytes())
        return Item(file.path, shown, false, 5_700_000, now - ago)
    }

    private fun thing(
        name: String,
        folder: Boolean = false,
        size: Long = 96_000,
        ago: Long = 90_000,
    ) = Item("/s/Documents/$name", name, folder, size, now - ago)

    private val photos by lazy { listOf("dusk", "alpine", "ember", "forest", "aurora", "pines", "dune", "snow", "dawn", "meadow").map { photo(it) } }

    private val mixed by lazy {
        listOf(thing("Invoices", true), thing("Manuals", true), thing("Lease 2027.pdf", size = 1_800_000), thing("Budget.xlsx"), photos[1], thing("Backup.zip", size = 412_000_000), thing("Voice memo.mp3", size = 3_100_000), thing("Foldo-0.1.0.apk", size = 18_000_000))
    }
    private val home by lazy {
        HomeView(
            listOf(Drive("Phone", "/s", 70_000_000_000, 256_000_000_000, true)),
            listOf("Mountain trip" to photos[0], "Design" to photos[9], "Documents" to null, "Music" to photos[6], "Wallpapers" to photos[3], "Movies" to photos[4], "Download" to null).mapIndexed { i, (n, c) -> Card(thing(n, true), 248 - i * 31, c, i == 0) },
            listOf(thing("Lease 2027.pdf", ago = 600), photo("snow", "Ridge.jpg", 86_000), thing("Budget.xlsx"), photo("ember", "Summit.jpg", 200_000), photos[5]),
        )
    }

    private fun tonesFor(name: String): Tones = tones(BitmapFactory.decodeStream(javaClass.getResourceAsStream("/photos/$name.jpg")).asImageBitmap())

    private val edges = PaddingValues(top = 30.dp, bottom = 110.dp)

    private val task by lazy {
        Task(Doing.Copy, listOf(photos[6]) + photos, "/s/SD card/Mountain trip", json()) {}.apply {
            part = 0.62f
            bytes = 2_100_000_000L to 3_400_000_000L
            speed = 34_000_000
            name = "Drive up.mp4"
            files = 83 to 128
        }
    }

    private fun shoot(
        name: String,
        tones: Tones = tonesFor("dusk"),
        bar: BarView? = null,
        rail: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        // The melting shapes never rest.
        rule.mainClock.autoAdvance = false
        for (p in photos + home.recent.orEmpty().filter { File(it.path).exists() }) {
            val image = BitmapFactory.decodeFile(p.path).asImageBitmap()
            for (side in listOf(Thumbs.SMALL, 700)) thumbs.keep(p, side, image)
        }
        rule.setContent {
            val behind = rememberBehind()
            CompositionLocalProvider(LocalThumbs provides thumbs, LocalBehind provides behind) {
                Wall(tones) {
                    Box(Modifier.fillMaxSize().seenBy(behind)) { Wall(tones) { CompositionLocalProvider(LocalBehind provides null) { Box(Modifier.fillMaxSize().padding(start = if (rail) 124.dp else 0.dp)) { content() } } } }
                    if (rail && bar != null) Rail(bar, NoBar, Modifier.padding(18.dp))
                    if (bar != null) Box(Modifier.fillMaxSize()) { FloatingBar(bar, NoBar, Modifier.align(Alignment.BottomCenter).padding(14.dp), pages = !rail) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1500)
        picture(name)
    }

    @Test fun welcome() = shoot("welcome", Evening) { WelcomeScreen(PaddingValues(30.dp)) {} }

    @Test fun home() = shoot("home", bar = BarView(Page.Home, task)) { HomeScreen(home, NoHome, PaddingValues(top = 30.dp, bottom = 170.dp)) }

    @Test fun folder() = shoot("folder", bar = BarView(Page.Folder("/s"))) { FolderScreen(FolderView("Mountain trip", photos, hero = photoOf("dusk"), order = "Newest"), NoFolder, edges) }

    @Test fun folderMixed() = shoot("folder-mixed", tonesFor("alpine"), BarView(Page.Folder("/s"), chosen = 2, chosenBytes = 7_500_000)) { FolderScreen(FolderView("Documents", mixed, chosen = setOf(mixed[2].path, mixed[4].path), order = "Newest"), NoFolder, PaddingValues(top = 30.dp, bottom = 170.dp)) }

    @Test fun folderRows() = shoot("folder-rows", tonesFor("forest"), BarView(Page.Folder("/s"), held = Held(photos.take(3), false), canPut = true)) { FolderScreen(FolderView("Documents", mixed, look = View.Rows, order = "Name"), NoFolder, edges) }

    @Test fun archive() = shoot("archive", tonesFor("dune"), BarView(Page.Home)) { FolderScreen(FolderView("Backup.zip", mixed.map { it.copy(inside = true) }, look = View.Rows, archive = true, canChange = false), NoFolder, edges) }

    @Test fun search() = shoot("search", tonesFor("meadow"), BarView(Page.Search)) { SearchScreen("invoice", true, true, listOf(thing("Studio agreement.docx").copy(line = "Send each invoice within 14 days"), thing("Invoices", true)), edges, { _, _ -> }, {}) { _, _ -> } }

    @Test fun searching() = shoot("searching", tonesFor("meadow"), BarView(Page.Search)) { SearchScreen("invoice", true, true, emptyList(), edges, { _, _ -> }, {}) { _, _ -> } }

    @Test fun clean() =
        shoot("clean", tonesFor("alpine"), BarView(Page.Clean)) {
            CleanScreen(Shares(88_000_000_000, 41_000_000_000, 9_000_000_000, 47_000_000_000), photoOf("alpine"), mapOf(Leftover.Duplicates to Found(listOf(photos.take(3)), 4_200_000_000), Leftover.Trash to Found(emptyList(), 0)), true, edges, { _, _ -> }) {}
        }

    @Test fun review() = shoot("review", tonesFor("aurora"), BarView(Page.Review(Leftover.Duplicates), chosen = 1, chosenBytes = 5_700_000, canChange = false)) { ReviewScreen(Leftover.Duplicates, Found(listOf(photos.take(2), photos.subList(3, 6)), 9), setOf(photos[1].path), PaddingValues(top = 30.dp, bottom = 170.dp), {}, {}, {}) {} }

    @Test fun copying() = shoot("copying", tonesFor("dune")) { CopyingScreen(task, listOf(Task(Doing.Pack, listOf(photos[1]), "/s/Download", json()) {}), PaddingValues(top = 30.dp), {}, { _, _ -> }) {} }

    @Test fun look() = shoot("look", tonesFor("aurora")) { LookScreen(photos, 4, PaddingValues(top = 30.dp), {}, {}, {}, {}) {} }

    @Test fun name() =
        shoot("ask") {
            HomeScreen(home, NoHome, edges)
            AskSheet(Ask.Name("Rename", "Lease 2027.pdf", "Rename", { "There is already something with this name" }) {}, PaddingValues()) {}
        }

    @Test fun menu() =
        shoot("menu") {
            HomeScreen(home, NoHome, edges)
            MenuSheet(Menu("Mountain trip", listOf(Choice(Sign.Pin, "Keep at the top", true) {}, Choice(Sign.Edit, "Rename") {}, Choice(Sign.Zip, "Pack into a zip") {}, Choice(Sign.Trash, "Move to the trash") {})), PaddingValues()) {}
        }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletHome() = shoot("tablet-home", bar = BarView(Page.Home, task), rail = true) { HomeScreen(home.copy(wide = 7), NoHome, PaddingValues(vertical = 18.dp)) }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletFolder() = shoot("tablet-folder", tonesFor("alpine"), BarView(Page.Folder("/s"), chosen = 3, chosenBytes = 17_100_000), true) { FolderScreen(FolderView("Mountain trip", mixed.take(2) + photos, chosen = photos.take(3).map { it.path }.toSet(), hero = photoOf("alpine"), order = "Newest", wide = 8), NoFolder, PaddingValues(top = 18.dp, bottom = 170.dp)) }

    @Test fun menuLong() = shoot("menu-long", tonesFor("ember")) { MenuSheet(Menu("Summit.jpg", listOf(Sign.Edit to "Rename", Sign.Tag to "Tag and rate", Sign.Zip to "Pack", Sign.Turn to "Convert and resize", Sign.Phone to "Send nearby", Sign.Shelf to "Put on the shelf", Sign.Info to "Details", Sign.More to "More").map { (s, t) -> Choice(s, t, more = t == "More") {} }), PaddingValues()) {} }

    @Test fun signs() =
        shoot("signs") {
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(6), contentPadding = edges) {
                items(Sign.entries.size) { i -> androidx.compose.foundation.layout.Column(Modifier.padding(6.dp)) { com.blackshadowde.foldo.ui.SignIcon(Sign.entries[i], 34.dp); com.blackshadowde.foldo.ui.Words(Sign.entries[i].name) } }
            }
        }

    @Test fun pack() = shoot("pack", tonesFor("dawn")) { AskSheet(Ask.Sheet { com.blackshadowde.foldo.ui.PackSheet(photos.take(4), File("/s/Mountain trip"), {}) { _, _ -> } }, PaddingValues()) {} }

    @Test fun conflict() = shoot("conflict", tonesFor("dune")) { AskSheet(Ask.Sheet { com.blackshadowde.foldo.ui.ConflictSheet(photos.take(4), "Wallpapers", {}) {} }, PaddingValues()) {} }

    @Test fun names() =
        shoot("names", tonesFor("pines")) {
            com.blackshadowde.foldo.ui.NamesScreen(photos, com.blackshadowde.foldo.ui.NameRule("Trip {nn}"), photos.mapIndexed { i, p -> com.blackshadowde.foldo.ui.NewName(p.path, "Trip 0${i + 1}.jpg", if (i == 2) "This name is already in use" else null, true) }, null, PaddingValues(top = 30.dp), {}, {}) {}
        }

    @Test fun history() = shoot("history", tonesFor("snow")) { com.blackshadowde.foldo.ui.HistoryScreen(listOf(Change("Rename 10 items", "x"), Change("Copy 3 items", "x")), listOf(Change("2 items in the trash for 30 days")), PaddingValues(top = 30.dp), {}, {}) {} }

    @Test fun shelf() = shoot("shelf", tonesFor("ember")) { com.blackshadowde.foldo.ui.ShelfScreen(photos.take(3) + mixed.take(3), PaddingValues(top = 30.dp), {}, {}, {}, {}, {}) {} }

    @Test fun map() = shoot("map", tonesFor("alpine")) { com.blackshadowde.foldo.ui.MapScreen("Phone", 128_000_000_000, listOf("DCIM" to 52L, "Movies" to 31L, "Android" to 18L, "Download" to 12L, "Music" to 9L, "Documents" to 4L, "Podcasts" to 2L).map { (n, g) -> com.blackshadowde.foldo.ui.Room(n, g * 1_000_000_000, 100, true, false, emptyList()) } + com.blackshadowde.foldo.ui.Room("Smaller files", 700_000_000, 80, false, true, emptyList()), null, PaddingValues(top = 30.dp), {}) {} }

    @Test fun compare() =
        shoot("compare", tonesFor("forest")) {
            com.blackshadowde.foldo.ui.CompareScreen("Trip", "Backup", listOf(com.blackshadowde.foldo.ui.Apart("Ridge.jpg", "left", "copy", true, true, 5_000_000, false), com.blackshadowde.foldo.ui.Apart("notes/Plan.md", "rightNewer", "replace", false, true, 4000, false), com.blackshadowde.foldo.ui.Apart("Old", "right", "remove", true, false, 900, true)), 214, null, "both", false, setOf("Ridge.jpg", "notes/Plan.md"), PaddingValues(top = 30.dp), {}, {}, {}, {}) {}
        }

    @Test fun diff() =
        shoot("diff", tonesFor("aurora")) {
            val line = { k: String, a: Int?, b: Int?, x: String?, y: String?, p: Pair<Int, Int>?, q: Pair<Int, Int>?, n: Int -> com.blackshadowde.foldo.ui.DiffLine(k, a, b, x, y, p, q, n) }
            com.blackshadowde.foldo.ui.DiffScreen("Plan.md", "Plan old.md", listOf(line("gap", null, null, null, null, null, null, 12), line("same", 13, 13, "## Day two", null, null, null, 0), line("changed", 14, 14, "Start at 6:30 from the hut", "Start at 7:15 from the hut", 9 to 13, 9 to 13, 0), line("gone", 15, null, "Bring the long rope", null, null, null, 0), line("new", null, 15, null, "Bring crampons and an axe", null, null, 0), line("same", 16, 16, "", null, null, null, 0)), 3, null, PaddingValues(top = 30.dp), {})
        }

    @Test fun table() =
        shoot("table", tonesFor("meadow")) {
            val rows = listOf(listOf("Month", "Rent", "Food", "Total"), listOf("January", "1,240", "386", "1,626"), listOf("February", "1,240", "402", "1,642"), listOf("March", "1,260", "371", "1,631"))
            com.blackshadowde.foldo.ui.TableScreen(com.blackshadowde.foldo.ui.Table("Year", 40, 9, emptyList(), List(9) { 104f }, 1), PaddingValues(), { r -> rows.getOrNull(r)?.mapIndexed { c, t -> c to com.blackshadowde.foldo.ui.Cell(t, if (r == 0) 1 else 0, if (c > 0) 2 else 0, fill = if (r == 0) 0xDDEBF7 else -1) }?.toMap() ?: emptyMap() })
        }

    @Test fun paper() =
        shoot("paper", tonesFor("dawn")) {
            val sheet = com.blackshadowde.foldo.ui.sheetOf(false, 1f)
            val p = { text: String, h: Int, size: Int, marker: String? -> """{"t":"p","x":"$text","s":[[0,${text.length},${if (h > 0) 1 else 0},$size,-1,-1,null]],"h":$h,"m":${marker?.let { "\"$it\"" }},"l":${if (marker != null) 18 else 0},"a":0,"c":null,"f":null,"b":${if (h > 0) 12 else 0},"e":6,"r":false}""" }
            val cell = { c: Int, t: String -> """{"c":$c,"w":1,"f":null,"b":[${p(t, 0, 10, null)}]}""" }
            val all = "[" + listOf(p("Plan for the ridge", 1, 22, null), p("Two days, one hut and a lot of up. Leave the car at the lower station and take the first lift.", 0, 11, null), p("What to bring", 2, 15, null), p("Rope and harness", 0, 11, "\u2022"), p("Stove and gas for two evenings", 0, 11, "\u2022"), """{"t":"table","columns":3,"widths":[120,80,80],"rows":[{"head":true,"cells":[${cell(0, "Part")},${cell(1, "Hours")},${cell(2, "Climb")}]},{"head":false,"cells":[${cell(0, "To the hut")},${cell(1, "3")},${cell(2, "820 m")}]}]}""", """{"t":"chart","kind":"Columns","title":"Metres a day","names":["Sat","Sun"],"stacked":false,"shares":false,"series":[{"name":"Up","values":[820,1140],"across":[],"colour":4886754,"each":[],"kind":"Columns"},{"name":"Down","values":[60,1900],"across":[],"colour":15105570,"each":[],"kind":"Columns"}]}""").joinToString(",") + "]"
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(top = 40.dp, start = 10.dp, end = 10.dp).then(Modifier).background(sheet.ground, androidx.compose.foundation.shape.RoundedCornerShape(28.dp)).padding(20.dp)) { with(this) { Blocks(org.json.JSONArray(all), 0, sheet, 1.38f) } }
        }

    private object Still : com.blackshadowde.foldo.ui.PlayActions {
        override fun back() = Unit
        override fun toggle() = Unit
        override fun seek(ms: Long) = Unit
        override fun step(by: Int) = Unit
        override fun speed() = Unit
        override fun again() = Unit
        override fun more() = Unit
        override fun mark(end: Boolean) = Unit
        override fun unmark() = Unit
        override fun save() = Unit
    }

    @Test fun song() = shoot("song", tonesFor("ember")) { val song = thing("Long way up.mp3", size = 8_100_000); com.blackshadowde.foldo.ui.SongScreen(com.blackshadowde.foldo.ui.PlayView(song, true, 83_000, 214_000, title = "Long way up", artist = "Mira Holt, Ridges", many = true), Still, PaddingValues(top = 30.dp), photoOf("ember"), listOf(song, thing("Snowline.mp3", size = 6_000_000), thing("Hut.flac", size = 31_000_000))) {} }

    @Test fun film() = shoot("film", tonesFor("alpine")) { com.blackshadowde.foldo.ui.FilmScreen(com.blackshadowde.foldo.ui.PlayView(thing("Drive up.mp4"), true, 41_000, 95_000, from = 20_000, until = 52_000), Still, PaddingValues(top = 30.dp), "We should turn back here") { androidx.compose.foundation.Image(photoOf("alpine"), null) } }

    private val tablet = Peer("1", "MatePad", Shape.Tablet)
    private val around = listOf(tablet, Peer("2", "Redmi Note 14", Shape.Phone), Peer("local:3", "Work laptop", Shape.Laptop))

    private fun nearby(
        chosen: List<Item> = photos.take(3),
        sending: Sending = Sending.Idle,
    ) = NearView("vivo X300", around, "Mountain trip", photos, chosen, sending, knock = true)

    private val top = PaddingValues(top = 30.dp, bottom = 12.dp)

    private val quiet = object : NearActions {}

    @Test fun near() = shoot("near", tonesFor("dusk")) { NearScreen(nearby(), quiet, top, false) }

    @Test fun nearNobody() = shoot("near-nobody", tonesFor("alpine")) { NearScreen(nearby(emptyList()).copy(devices = emptyList(), place = "Recent", files = mixed, obstacle = Obstacle.Permission), quiet, top, false) }

    @Test fun nearAsking() = shoot("near-asking", tonesFor("dusk")) { NearScreen(nearby(sending = Sending.Asking(tablet, "4827")), quiet, top, false) }

    @Test fun nearMoving() = shoot("near-moving", tonesFor("dusk")) { NearScreen(nearby(sending = Sending.Moving(tablet, 9_000_000, 17_100_000, 2)), quiet, top, false) }

    @Test fun nearFailed() = shoot("near-failed", tonesFor("ember")) { NearScreen(nearby(sending = Sending.Failed(tablet, connected = true, why = Sending.Why.NoDirect)), quiet, top, false) }

    /** The pictures in the air: gathered while the other side is asked, and drawn into the device once it said yes. */
    @Test
    fun nearFlight() {
        rule.mainClock.autoAdvance = false
        for (p in photos) thumbs.keep(p, Thumbs.SMALL, BitmapFactory.decodeFile(p.path).asImageBitmap())
        var sending by mutableStateOf<Sending>(Sending.Idle)
        val flight = Flight()
        val actions =
            object : NearActions {
                override fun send(to: Peer) {
                    sending = Sending.Asking(to, "4827")
                }
            }
        rule.setContent { CompositionLocalProvider(LocalThumbs provides thumbs) { Wall(tonesFor("dusk")) { NearScreen(nearby(sending = sending), actions, top, false, flight) } } }
        rule.mainClock.advanceTimeBy(800)
        rule.onNodeWithContentDescription("Send to MatePad, Tablet").performClick()
        rule.mainClock.advanceTimeBy(900)
        org.junit.Assert.assertTrue("Nothing was lifted", flight.moving && flight.pieces.size == 3)
        org.junit.Assert.assertFalse("It left before anybody said yes", flight.arrived)
        picture("near-gathered")
        rule.runOnUiThread { sending = Sending.Moving(tablet, 1_000_000, 17_100_000, null) }
        rule.mainClock.advanceTimeBy(430)
        picture("near-flying")
        rule.mainClock.advanceTimeBy(1500)
        org.junit.Assert.assertTrue("It never arrived", flight.arrived)
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletNear() = shoot("tablet-near", tonesFor("alpine"), BarView(Page.Near(emptyList())), true) { NearScreen(nearby(sending = Sending.Moving(around[1], 11_000_000, 17_100_000, 2)).copy(came = Passed(false, "vivo X300", "12 photos", 60_000_000, now, null, emptyList()), arrived = photos.takeLast(3)), quiet, PaddingValues(), true) }

    private val offer by lazy { ReceiveView("MatePad", Shape.Tablet, "4827", photos.take(3).map { it.copy(path = "") }, total = 17_100_000, into = "Mountain trip", canTrust = true) }

    private fun receive(
        name: String,
        view: ReceiveView,
    ) = shoot(name, tonesFor("snow")) { ReceiveScreen(view, true, PaddingValues(), object : ReceiveActions {}) {} }

    @Test fun receiveAsk() = receive("receive-ask", offer)

    @Test fun receiveFiles() = receive("receive-files", offer.copy(shape = Shape.Phone, from = "Redmi Note 14", items = mixed.takeLast(3).map { it.copy(path = "") }, canTrust = false))

    @Test fun receiveMove() = receive("receive-move", offer.copy(step = ReceiveView.Step.Move, done = 9_000_000, secondsLeft = 4))

    @Test fun receiveDone() = receive("receive-done", offer.copy(step = ReceiveView.Step.Done, items = photos.subList(1, 7)))

    @Test fun browserPage() = shoot("near-browser", tonesFor("dusk")) { Box(Modifier.padding(30.dp)) { BrowserPage("http://192.168.1.23:8490/k3jd8s/", listOf(Visit("iPhone", "Ridge.jpg", 0.4f, false)), null, {}, {}) {} } }

    private fun picture(name: String) {
        val image =
            rule.runOnUiThread {
                val window = rule.activity.window
                val copy = Bitmap.createBitmap(window.decorView.width, window.decorView.height, Bitmap.Config.ARGB_8888)
                PixelCopy.request(window, copy, { }, Handler(Looper.getMainLooper()))
                copy
            }
        File("build/screens").mkdirs()
        File("build/screens/$name.jpg").outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }


    @Test fun far() = shoot("far", tonesFor("pines")) { com.blackshadowde.foldo.ui.FarScreen("Home server", com.blackshadowde.foldo.data.Server("1", "Home server", com.blackshadowde.foldo.data.Protocol.Smb, "192.168.1.20", 445, "", "", "/"), mixed, null, PaddingValues(top = 30.dp), {}, {}, {}, {}) {} }

    @Test fun retouch() = shoot("retouch", tonesFor("snow")) { com.blackshadowde.foldo.ui.RetouchScreen(BitmapFactory.decodeStream(javaClass.getResourceAsStream("/photos/snow.jpg")), null, com.blackshadowde.foldo.data.Retouch(left = 0.1f, top = 0.12f, right = 0.86f, bottom = 0.9f, angle = 4f, contrast = 0.2f, lines = listOf(com.blackshadowde.foldo.data.Line(0xFFFF5C4D.toInt(), 0.012f, listOf(0.3f to 0.4f, 0.4f to 0.3f, 0.5f to 0.42f)))), false, PaddingValues(top = 30.dp, bottom = 12.dp), {}, {}) {} }

    @Test fun compact() = shoot("folder-compact", tonesFor("meadow"), BarView(Page.Folder("/s"), tabs = listOf("Documents", "Phone", "Mountain trip"))) { val all = mixed + (photos - photos[1]); FolderScreen(FolderView("Documents", all, look = View.Compact, groups = all.grouped(com.blackshadowde.foldo.data.GroupBy.Type), order = "Name", filter = ""), NoFolder, PaddingValues(top = 30.dp, bottom = 170.dp)) }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletColumns() = shoot("tablet-columns", tonesFor("forest"), BarView(Page.Home), true) { FolderScreen(FolderView("Documents", mixed, look = View.Columns, above = listOf(thing("Phone", true), thing("Documents", true)), wide = 8), NoFolder, PaddingValues(vertical = 18.dp)) }

    /** The bar floats over the page: its buttons have to have a place, for fingers and for screen readers. */
    @Test
    fun barCanBeTouched() {
        var copied = 0
        val actions = object : BarActions by NoBar {
            override fun copy() {
                copied++
            }
        }
        rule.setContent {
            val behind = rememberBehind()
            CompositionLocalProvider(LocalBehind provides behind) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().seenBy(behind)) { Wall(Evening) {} }
                    FloatingBar(BarView(Page.Folder("/s"), chosen = 1), actions, Modifier.align(Alignment.BottomCenter).padding(14.dp))
                }
            }
        }
        val node = rule.onNodeWithText("Copy")
        // What a screen reader is told.
        val compose = rule.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).let { (it as android.view.ViewGroup).getChildAt(0) }
        val said = rule.runOnUiThread { compose.accessibilityNodeProvider.createAccessibilityNodeInfo(node.fetchSemanticsNode().id) }
        val place = android.graphics.Rect().also { said!!.getBoundsInScreen(it) }
        org.junit.Assert.assertTrue("A screen reader hears $place", place.height() > 60 && place.width() > 60)
        node.performClick()
        org.junit.Assert.assertEquals(1, copied)
    }

    @Test
    fun gifCanBeRead() {
        val w = 90
        val h = 60
        val out = java.io.ByteArrayOutputStream()
        val gif = com.blackshadowde.foldo.data.Gif(out, w, h)
        repeat(2) { n -> gif.add(IntArray(w * h) { i -> 0xFF000000.toInt() or ((i % w) * 2 shl 16) or ((i / w) * 4 shl 8) or (n * 200) }, 10) }
        gif.end()
        val all = out.toByteArray()
        File("build/screens").mkdirs()
        File("build/screens/moving.gif").writeBytes(all)
        val picture = BitmapFactory.decodeByteArray(all, 0, all.size)
        org.junit.Assert.assertEquals(w, picture.width)
        val pixel = picture.getPixel(80, 50)
        org.junit.Assert.assertTrue(Integer.toHexString(pixel), kotlin.math.abs((pixel shr 16 and 255) - 160) < 20 && kotlin.math.abs((pixel shr 8 and 255) - 200) < 20)
    }

    private fun photoOf(name: String) = BitmapFactory.decodeStream(javaClass.getResourceAsStream("/photos/$name.jpg")).asImageBitmap()
}

private object NoHome : HomeActions {
    override fun go(
        page: Page,
        from: Rect?,
    ) = Unit

    override fun open(
        item: Item,
        from: Rect?,
    ) = Unit

    override fun menu(card: Card) = Unit
}

private object NoFolder : FolderActions {
    override fun back() = Unit

    override fun open(
        item: Item,
        from: Rect?,
    ) = Unit

    override fun choose(item: Item) = Unit

    override fun more() = Unit

    override fun sort() = Unit

    override fun look() = Unit

    override fun extract() = Unit
}

private object NoBar : BarActions {
    override fun switchTo(page: Page) = Unit

    override fun showTask() = Unit

    override fun pause(
        task: Task,
        on: Boolean,
    ) = Unit

    override fun copy() = Unit

    override fun move() = Unit

    override fun share() = Unit

    override fun trash() = Unit

    override fun more() = Unit

    override fun clear() = Unit

    override fun all() = Unit

    override fun put() = Unit

    override fun drop() = Unit

    override fun restore() = Unit
}
