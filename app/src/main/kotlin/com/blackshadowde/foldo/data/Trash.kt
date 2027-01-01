// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What was thrown away, on the drive it was on, so that nothing has to be copied. It stays for 30 days.
 * Each thing lies in a folder of its own together with a note about where it came from.
 */
class Trash(
    private val roots: () -> List<String>,
) {
    data class Thrown(
        val item: Item,
        /** Where it was. */
        val from: String,
        /** Milliseconds since 1970. */
        val at: Long,
        val folder: String,
    )

    private fun place(root: String) = File(root, ".Foldo/Trash")

    /** Moves [paths] in here. Returns the ones that couldn't be moved. */
    fun throwAway(
        paths: List<String>,
        now: Long = System.currentTimeMillis(),
    ): List<String> {
        val failed = ArrayList<String>()
        paths.forEachIndexed { i, path ->
            val file = File(path)
            val root = roots().filter { path.startsWith("$it/") }.maxByOrNull { it.length }
            val folder = root?.let { File(place(it), "$now-$i") }
            if (folder == null || !file.exists() || !folder.mkdirs()) {
                failed += path
                return@forEachIndexed
            }
            // Keeps photos in the trash out of the gallery.
            File(root, ".Foldo/.nomedia").runCatching { createNewFile() }
            File(folder, NOTE).writeText(JSONObject().put("from", path).put("at", now).toString())
            val inside = File(folder, "in").apply { mkdir() }
            if (!file.renameTo(File(inside, file.name))) {
                folder.deleteRecursively()
                failed += path
            }
        }
        return failed
    }

    fun list(): List<Thrown> =
        roots()
            .flatMap { place(it).listFiles()?.toList().orEmpty() }
            .mapNotNull { folder ->
                val note = runCatching { JSONObject(File(folder, NOTE).readText()) }.getOrNull() ?: return@mapNotNull null
                val file = File(folder, "in").listFiles()?.firstOrNull() ?: return@mapNotNull null
                Thrown(file.item().let { if (it.dir) it.copy(size = weight(file)) else it }, note.getString("from"), note.getLong("at"), folder.path)
            }.sortedByDescending { it.at }

    /** What was at one of these places when it was thrown away last. */
    fun last(paths: List<String>): List<Thrown> = list().filter { it.from in paths }.distinctBy { it.from }

    /** Back to where they were, under a free name when the old one is taken. Returns where they are now. */
    fun restore(all: List<Thrown>): List<String> =
        all.mapNotNull { thrown ->
            val to = freeName(File(thrown.from))
            to.parentFile?.mkdirs()
            if (File(thrown.item.path).renameTo(to)) {
                File(thrown.folder).deleteRecursively()
                to.path
            } else {
                null
            }
        }

    fun remove(all: List<Thrown>) = all.forEach { File(it.folder).deleteRecursively() }

    fun tidy(now: Long = System.currentTimeMillis()) {
        remove(list().filter { now - it.at > KEPT })
        // What the engine keeps, so that its changes can be taken back.
        for (root in roots()) {
            val old = File(root, ".Foldo/Old")
            val notes = File(old, "info").listFiles().orEmpty().filter { now - it.lastModified() > KEPT / 4 }
            for (note in notes) {
                File(old, "files/${note.name.removeSuffix(".trashinfo")}").deleteRecursively()
                note.delete()
            }
        }
    }

    private companion object {
        const val NOTE = "note.json"
        const val KEPT = 30L * 24 * 60 * 60 * 1000
    }
}

fun weight(file: File): Long = file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

/** [file], or "name (2)" and so on when that is taken. */
fun freeName(file: File): File {
    if (!file.exists()) return file
    val end = file.name.substringAfterLast('.', "").let { if (it.isEmpty() || file.isDirectory || file.name.startsWith(".")) "" else ".$it" }
    val stem = file.name.removeSuffix(end)
    return generateSequence(2) { it + 1 }.map { File(file.parentFile, "$stem ($it)$end") }.first { !it.exists() }
}

/** Why a name can't be used, or null. */
fun nameProblem(
    name: String,
    dir: File,
    old: String? = null,
): String? =
    when {
        name.isBlank() -> "Type a name"
        name == "." || name == ".." || name.any { it in "/\\:*?\"<>|" } -> "These can't be in a name: / \\ : * ? \" < > |"
        name.toByteArray().size > 240 -> "The name is too long"
        name != old && !name.equals(old, ignoreCase = true) && File(dir, name).exists() -> "There is already something with this name"
        else -> null
    }

/** Small things that are remembered: what is pinned, how lists look. */
class Prefs(
    context: android.content.Context,
) {
    private val store = context.getSharedPreferences("foldo", android.content.Context.MODE_PRIVATE)

    var pinned: List<String>
        get() = runCatching { JSONArray(store.getString("pinned", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        set(value) = store.edit().putString("pinned", JSONArray(value).toString()).apply()
    var order: Order
        get() = Order.entries.getOrElse(store.getInt("order", 0)) { Order.Newest }
        set(value) = store.edit().putInt("order", value.ordinal).apply()
    var rows: Boolean
        get() = store.getBoolean("rows", false)
        set(value) = store.edit().putBoolean("rows", value).apply()
    var hidden: Boolean
        get() = store.getBoolean("hidden", false)
        set(value) = store.edit().putBoolean("hidden", value).apply()

    private fun list(key: String): List<String> = runCatching { JSONArray(store.getString(key, "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())

    /** Searches that are kept. */
    var searches: List<String>
        get() = list("searches")
        set(value) = store.edit().putString("searches", JSONArray(value).toString()).apply()
    var view: View
        get() = View.entries.getOrElse(store.getInt("view", if (rows) 1 else 0)) { View.Tiles }
        set(value) = store.edit().putInt("view", value.ordinal).apply()

    /** Cells more or fewer beside each other. */
    var size: Int
        get() = store.getInt("size", 0)
        set(value) = store.edit().putInt("size", value).apply()
    var groupBy: GroupBy
        get() = GroupBy.entries.getOrElse(store.getInt("group", 0)) { GroupBy.Nothing }
        set(value) = store.edit().putInt("group", value.ordinal).apply()

    /** The name for others, as it was kept before the engine for sending had a place for it. */
    var oldName: String?
        get() = store.getString("name", null)
        set(value) = store.edit().putString("name", value).apply()

    /** Where received files go, or null for the usual folder. */
    var saveTo: String?
        get() = store.getString("saveTo", null)
        set(value) = store.edit().putString("saveTo", value).apply()

    /** Devices nearby can send to this one while the app is closed, too. */
    var receiveAlways: Boolean
        get() = store.getBoolean("receiveAlways", false)
        set(value) = store.edit().putBoolean("receiveAlways", value).apply()

    /** Knocking two devices together sends what is chosen. */
    var knock: Boolean
        get() = store.getBoolean("knock", true)
        set(value) = store.edit().putBoolean("knock", value).apply()

    /** What was sent and received. */
    var passed: String
        get() = store.getString("passed", "[]") ?: "[]"
        set(value) = store.edit().putString("passed", value).apply()
    var darkPaper: Boolean
        get() = store.getBoolean("darkPaper", false)
        set(value) = store.edit().putBoolean("darkPaper", value).apply()

    /** Of text in documents and files, as a part of the usual size. */
    var textSize: Float
        get() = store.getFloat("textSize", 1f)
        set(value) = store.edit().putFloat("textSize", value).apply()
    var servers: String
        get() = store.getString("servers", "[]") ?: "[]"
        set(value) = store.edit().putString("servers", value).apply()
}
