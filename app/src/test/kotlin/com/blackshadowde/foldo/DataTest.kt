// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Order
import com.blackshadowde.foldo.data.Trash
import com.blackshadowde.foldo.data.freeName
import com.blackshadowde.foldo.data.kindOf
import com.blackshadowde.foldo.data.nameProblem
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.data.sortedAs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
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
}
