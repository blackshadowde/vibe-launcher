// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** How a folder is laid out. */
enum class View(
    val label: String,
) {
    Tiles("Tiles"),
    Rows("List"),
    Compact("Compact list"),
    Columns("Columns"),
}

enum class GroupBy(
    val label: String,
) {
    Nothing("Not grouped"),
    Date("Date"),
    Type("Type"),
    Letter("First letter"),
    Size("Size"),
    Tag("Tag"),
}

/** Colours that files can carry. */
enum class Tint(
    val label: String,
    val rgb: Long,
) {
    Red("Red", 0xFFFF8A7A),
    Orange("Orange", 0xFFFFB45E),
    Yellow("Yellow", 0xFFFFDC6B),
    Green("Green", 0xFF8FDC9B),
    Blue("Blue", 0xFF82C4FF),
    Purple("Purple", 0xFFC9A9FF),
}

/** What a person noted about a file. [stars]: none to five. */
data class Mark(
    val tints: Set<Tint> = emptySet(),
    val stars: Int = 0,
    val comment: String = "",
) {
    val nothing: Boolean get() = tints.isEmpty() && stars == 0 && comment.isEmpty()
}

/**
 * Tags, stars and comments. Android's storage keeps no notes on the files themselves, so they are in a file of the app
 * and move along with everything that Foldo moves.
 */
class Marks(
    private val file: File,
) {
    constructor(context: Context) : this(File(context.filesDir, "marks.json"))

    private val all: MutableMap<String, Mark> by lazy { read() }

    @Synchronized
    fun of(path: String): Mark = all[path] ?: Mark()

    @Synchronized
    fun every(): Map<String, Mark> = all.toMap()

    @Synchronized
    fun set(
        path: String,
        mark: Mark,
    ) {
        if (mark.nothing) all -= path else all[path] = mark
        write()
    }

    /** Something was moved or renamed, with everything in it. */
    @Synchronized
    fun moved(
        from: String,
        to: String,
    ) {
        val hit = all.filterKeys { it == from || it.startsWith("$from/") }
        if (hit.isEmpty()) return
        for ((path, mark) in hit) {
            all -= path
            all[to + path.removePrefix(from)] = mark
        }
        write()
    }

    private fun read(): MutableMap<String, Mark> =
        runCatching {
            val from = JSONObject(file.readText())
            val out = HashMap<String, Mark>()
            for (path in from.keys()) {
                val one = from.getJSONObject(path)
                val tints = one.optJSONArray("tints")
                out[path] = Mark(if (tints == null) emptySet() else (0 until tints.length()).mapNotNull { i -> Tint.entries.firstOrNull { it.name == tints.getString(i) } }.toSet(), one.optInt("stars"), one.optString("comment"))
            }
            out
        }.getOrDefault(HashMap())

    private fun write() {
        val to = JSONObject()
        for ((path, m) in all) to.put(path, JSONObject().put("tints", JSONArray(m.tints.map { it.name })).put("stars", m.stars).put("comment", m.comment))
        val half = File(file.path + ".new")
        runCatching {
            half.writeText(to.toString())
            half.renameTo(file)
        }
    }
}

/** Cuts a sorted list into groups with a title. The order inside of a group stays. */
fun List<Item>.grouped(
    by: GroupBy,
    marks: (String) -> Mark = { Mark() },
    now: Long = System.currentTimeMillis(),
): List<Pair<String, List<Item>>> {
    if (by == GroupBy.Nothing) return listOf("" to this)
    val sorted = if (by == GroupBy.Date) sortedByDescending { it.modified } else this
    val title: (Item) -> Pair<Int, String> =
        when (by) {
            GroupBy.Date -> { item -> 0 to dayTitle(item.modified, now) }
            GroupBy.Type -> { item -> item.kind.ordinal to kindTitle(item.kind) }
            GroupBy.Letter -> { item -> item.name.firstOrNull { it != '.' }.let { c -> if (c == null || !c.isLetter()) 0 to "0 to 9" else c.uppercaseChar().code to c.uppercase() } }
            GroupBy.Size -> { item ->
                when {
                    item.dir -> 0 to "Folders"
                    item.size >= 1_000_000_000 -> 1 to "1 GB and more"
                    item.size >= 100_000_000 -> 2 to "100 MB to 1 GB"
                    item.size >= 10_000_000 -> 3 to "10 to 100 MB"
                    item.size >= 1_000_000 -> 4 to "1 to 10 MB"
                    else -> 5 to "Under 1 MB"
                }
            }
            else -> { item -> marks(item.path).tints.minByOrNull { it.ordinal }?.let { it.ordinal to it.label } ?: (99 to "No tag") }
        }
    val groups = LinkedHashMap<Pair<Int, String>, MutableList<Item>>()
    for (item in sorted) groups.getOrPut(title(item)) { ArrayList() } += item
    val out = groups.entries.map { it.key to it.value.toList() }
    return (if (by == GroupBy.Date) out else out.sortedBy { it.first.first }).map { it.first.second to it.second }
}

private fun dayTitle(
    seconds: Long,
    now: Long,
): String {
    val day = Calendar.getInstance().apply { timeInMillis = seconds * 1000 }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val apart = { days: Int -> Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -days) }.let { it.get(Calendar.YEAR) == day.get(Calendar.YEAR) && it.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR) } }
    return when {
        apart(0) -> "Today"
        apart(1) -> "Yesterday"
        now - seconds * 1000 in 0..7L * 24 * 3600 * 1000 -> "This week"
        day.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> SimpleDateFormat("LLLL", Locale.getDefault()).format(day.time)
        else -> SimpleDateFormat("LLLL yyyy", Locale.getDefault()).format(day.time)
    }
}

fun kindTitle(kind: Kind): String =
    when (kind) {
        Kind.Folder -> "Folders"
        Kind.Photo -> "Photos"
        Kind.Video -> "Videos"
        Kind.Music -> "Music"
        Kind.Paper -> "Documents"
        Kind.Table -> "Tables"
        Kind.Archive -> "Archives"
        Kind.App -> "Apps"
        Kind.Other -> "Other files"
    }

/** Day and time, written out. */
fun fullDate(seconds: Long): String = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(seconds * 1000))

/** Where files go when they are sorted into folders: the name of the folder for each one. */
fun sortedPlace(
    item: Item,
    by: GroupBy,
): String =
    when (by) {
        GroupBy.Date -> SimpleDateFormat("yyyy-MM", Locale.ROOT).format(Date(item.modified * 1000))
        GroupBy.Letter -> item.name.firstOrNull { it != '.' }?.takeIf { it.isLetter() }?.uppercase() ?: "0-9"
        else -> kindTitle(item.kind)
    }

/** "*.jpg", "IMG_*" or just a part of the name. */
fun matches(
    pattern: String,
    name: String,
): Boolean {
    val p = pattern.trim()
    if (p.isEmpty()) return false
    if ('*' !in p && '?' !in p) return name.contains(p, ignoreCase = true)
    val made = p.map { if (it == '*') ".*" else if (it == '?') "." else Regex.escape(it.toString()) }.joinToString("")
    return Regex(made, RegexOption.IGNORE_CASE).matches(name)
}
