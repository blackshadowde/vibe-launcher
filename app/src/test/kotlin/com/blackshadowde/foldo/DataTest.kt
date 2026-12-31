// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import com.blackshadowde.foldo.data.Gif
import com.blackshadowde.foldo.data.GroupBy
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Mark
import com.blackshadowde.foldo.data.Marks
import com.blackshadowde.foldo.data.Order
import com.blackshadowde.foldo.data.Tint
import com.blackshadowde.foldo.data.Trash
import com.blackshadowde.foldo.data.davItems
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.grouped
import com.blackshadowde.foldo.data.kindOf
import com.blackshadowde.foldo.data.matches
import com.blackshadowde.foldo.data.nameProblem
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.data.sortedAs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DataTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun item(
        name: String,
        folder: Boolean = false,
        size: Long = 1,
        at: Long = 1,
    ) = Item("/x/$name", name, folder, size, at)

    @Test
    fun sortsLikePeople() {
        val all = listOf(item("file 10.txt"), item("File 2.txt"), item("b", folder = true), item("file 1.txt"), item("a", folder = true))
        assertEquals(listOf("a", "b", "file 1.txt", "File 2.txt", "file 10.txt"), all.sortedAs(Order.Name).map { it.name })
        val sizes = listOf(item("s", size = 5), item("l", size = 50), item("d", folder = true))
        assertEquals(listOf("d", "l", "s"), sizes.sortedAs(Order.Largest).map { it.name })
    }

    @Test
    fun knowsKinds() {
        assertEquals(Kind.Photo, kindOf("A.JPG"))
        assertEquals(Kind.Archive, kindOf("a.tar.gz"))
        assertEquals(Kind.Other, kindOf("Makefile"))
    }

    @Test
    fun writesSizes() {
        assertEquals("999 bytes", sizeText(999))
        assertEquals("1.0 KB", sizeText(1000))
        assertEquals("1.0 MB", sizeText(999_999))
        assertEquals("128 GB", sizeText(128_000_000_000))
    }

    @Test
    fun namesStayFree() {
        val file = dir.newFile("a.txt")
        assertEquals("a (2).txt", freeName(file).name)
        assertNotNull(nameProblem("a.txt", dir.root))
        assertNotNull(nameProblem("a/b", dir.root))
        assertNull(nameProblem("A.txt", dir.root, "a.txt"))
        assertNull(nameProblem("new", dir.root))
    }

    @Test
    fun trashGivesBack() {
        val root = dir.root.path
        val trash = Trash { listOf(root) }
        val file = dir.newFile("letter.txt").apply { writeText("words") }
        val folder = dir.newFolder("deep").also { File(it, "in.txt").writeText("more") }
        assertTrue(trash.throwAway(listOf(file.path, folder.path)).isEmpty())
        assertFalse(file.exists() || folder.exists())
        assertEquals(2, trash.list().size)
        // Something new took the old name.
        file.writeText("other")
        val back = trash.restore(trash.list())
        assertEquals("words", File(root, "letter (2).txt").readText())
        assertEquals("more", File(folder, "in.txt").readText())
        assertEquals(2, back.size)
        assertTrue(trash.list().isEmpty())
    }

    @Test
    fun trashForgetsAfterAMonth() {
        val trash = Trash { listOf(dir.root.path) }
        trash.throwAway(listOf(dir.newFile("old").path), now = 1_000)
        val day = 24L * 60 * 60 * 1000
        trash.tidy(now = 29 * day)
        assertEquals(1, trash.list().size)
        trash.tidy(now = 31 * day)
        assertTrue(trash.list().isEmpty())
    }

    @Test
    fun groupsAndPatterns() {
        val now = System.currentTimeMillis()
        val all = listOf(Item("/a/x.jpg", "x.jpg", false, 5, now / 1000), Item("/a/b.pdf", "b.pdf", false, 2_000_000, now / 1000 - 86_400), Item("/a/y.jpg", "y.jpg", false, 5, now / 1000 - 400L * 86_400))
        assertEquals(listOf("Photos", "Documents"), all.grouped(GroupBy.Type).map { it.first })
        assertEquals(listOf("Today", "Yesterday"), all.grouped(GroupBy.Date).map { it.first }.take(2))
        assertEquals(2, all.grouped(GroupBy.Size).size)
        assertEquals(true, matches("*.jpg", "Photo.JPG"))
        assertEquals(false, matches("*.jpg", "Photo.jpg.txt"))
        assertEquals(true, matches("hot", "Photo.jpg"))
    }

    @Test
    fun marksMoveAlong() {
        val file = java.io.File.createTempFile("marks", ".json").apply { delete() }
        Marks(file).run {
            set("/a/b/c.txt", Mark(setOf(Tint.Blue), 3, "good"))
            moved("/a/b", "/a/d")
        }
        assertEquals(Mark(setOf(Tint.Blue), 3, "good"), Marks(file).of("/a/d/c.txt"))
        assertEquals(true, Marks(file).of("/a/b/c.txt").nothing)
    }

    @Test
    fun gifCanBeRead() {
        val w = 90
        val h = 60
        val out = java.io.ByteArrayOutputStream()
        val gif = Gif(out, w, h)
        repeat(2) { n -> gif.add(IntArray(w * h) { i -> 0xFF000000.toInt() or ((i % w) * 2 shl 16) or ((i / w) * 4 shl 8) or (n * 200) }, 10) }
        gif.end()
        val read = javax.imageio.ImageIO.getImageReadersByFormatName("gif").next().apply { input = javax.imageio.ImageIO.createImageInputStream(out.toByteArray().inputStream()) }
        assertEquals(2, read.getNumImages(true))
        val picture = read.read(0)
        assertEquals(w, picture.width)
        val pixel = picture.getRGB(80, 50)
        assertEquals(true, kotlin.math.abs((pixel shr 16 and 255) - 160) < 20 && kotlin.math.abs((pixel shr 8 and 255) - 200) < 20)
    }

    @Test
    fun readsWebDav() {
        val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"><d:response><d:href>/dav/My%20files/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
            <d:response><d:href>/dav/My%20files/a%20b.txt</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12</d:getcontentlength><d:getlastmodified>Fri, 01 Jan 2027 10:00:00 GMT</d:getlastmodified></d:prop></d:propstat></d:response></d:multistatus>"""
        val base = "http://box.local/".toHttpUrl()
        val all = davItems(xml.toByteArray(), base, "/dav/My files")
        assertEquals(listOf(Item("/dav/My files/a b.txt", "a b.txt", false, 12, 1798797600)), all)
    }

    @Test
    fun squaresFillTheRoom() {
        val all = com.blackshadowde.foldo.ui.squares(listOf(50, 30, 10, 6, 4), 300f, 200f)
        assertEquals(60000f, all.sumOf { (it.width * it.height).toDouble() }.toFloat(), 30f)
        assertEquals(true, all.all { it.left >= -0.1f && it.right <= 300.1f && it.top >= -0.1f && it.bottom <= 200.1f })
    }
}
