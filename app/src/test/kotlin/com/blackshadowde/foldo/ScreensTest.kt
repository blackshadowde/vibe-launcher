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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.blackshadowde.foldo.data.Drive
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Shares
import com.blackshadowde.foldo.data.Thumbs
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.ui.AskSheet
import com.blackshadowde.foldo.ui.BarActions
import com.blackshadowde.foldo.ui.BarView
import com.blackshadowde.foldo.ui.Choice
import com.blackshadowde.foldo.ui.CleanScreen
import com.blackshadowde.foldo.ui.CopyingScreen
import com.blackshadowde.foldo.ui.Evening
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
import com.blackshadowde.foldo.ui.Rail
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

    @Test fun welcome() = shoot("welcome", Evening) { WelcomeScreen(PaddingValues(30.dp)) {} }

    @Test fun home() = shoot("home", bar = BarView(Page.Home, task)) { HomeScreen(home, NoHome, PaddingValues(top = 30.dp, bottom = 170.dp)) }

    @Test fun folder() = shoot("folder", bar = BarView(Page.Folder("/s"))) { FolderScreen(FolderView("Mountain trip", photos, hero = photoOf("dusk"), order = "Newest"), NoFolder, edges) }

    @Test fun folderMixed() = shoot("folder-mixed", tonesFor("alpine"), BarView(Page.Folder("/s"), chosen = 2, chosenBytes = 7_500_000)) { FolderScreen(FolderView("Documents", mixed, chosen = setOf(mixed[2].path, mixed[4].path), order = "Newest"), NoFolder, PaddingValues(top = 30.dp, bottom = 170.dp)) }

    @Test fun folderRows() = shoot("folder-rows", tonesFor("forest"), BarView(Page.Folder("/s"), held = Held(photos.take(3), false), canPut = true)) { FolderScreen(FolderView("Documents", mixed, rows = true, order = "Name"), NoFolder, edges) }

    @Test fun archive() = shoot("archive", tonesFor("dune"), BarView(Page.Home)) { FolderScreen(FolderView("Backup.zip", mixed.map { it.copy(inside = true) }, rows = true, archive = true, canChange = false), NoFolder, edges) }

    @Test fun search() = shoot("search", tonesFor("meadow"), BarView(Page.Search)) { SearchScreen("invoice", true, true, listOf(thing("Studio agreement.docx").copy(line = "Send each invoice within 14 days"), thing("Invoices", true)), edges, { _, _ -> }, {}) { _, _ -> } }

    @Test fun searching() = shoot("searching", tonesFor("meadow"), BarView(Page.Search)) { SearchScreen("invoice", true, true, emptyList(), edges, { _, _ -> }, {}) { _, _ -> } }

    @Test fun clean() =
        shoot("clean", tonesFor("alpine"), BarView(Page.Clean)) {
            CleanScreen(Shares(88_000_000_000, 41_000_000_000, 9_000_000_000, 47_000_000_000), photoOf("alpine"), mapOf(Leftover.Duplicates to Found(listOf(photos.take(3)), 4_200_000_000), Leftover.Trash to Found(emptyList(), 0)), true, edges, { _, _ -> }) {}
        }

    @Test fun review() = shoot("review", tonesFor("aurora"), BarView(Page.Review(Leftover.Duplicates), chosen = 1, chosenBytes = 5_700_000, canChange = false)) { ReviewScreen(Leftover.Duplicates, Found(listOf(photos.take(2), photos.subList(3, 6)), 9), setOf(photos[1].path), PaddingValues(top = 30.dp, bottom = 170.dp), {}, {}, {}) {} }

    @Test fun copying() = shoot("copying", tonesFor("dune")) { CopyingScreen(task, listOf(Task(Doing.Pack, listOf(photos[1]), "/s/Download", json()) {}), PaddingValues(top = 30.dp), {}, { _, _ -> }) {} }

    @Test fun look() = shoot("look", tonesFor("aurora")) { LookScreen(photos, 4, PaddingValues(top = 30.dp), {}, {}, {}) {} }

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
        println("BOUNDS " + node.fetchSemanticsNode().boundsInRoot + " " + node.fetchSemanticsNode().touchBoundsInRoot)
        node.performClick()
        org.junit.Assert.assertEquals(1, copied)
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

    override fun look(rows: Boolean) = Unit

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
