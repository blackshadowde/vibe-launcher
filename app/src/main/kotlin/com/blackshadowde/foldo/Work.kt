// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.Job
import com.blackshadowde.foldo.engine.Locked
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException

enum class Doing(
    val now: String,
    val done: String,
) {
    Copy("Copying", "Copied"),
    Move("Moving", "Moved"),
    Pack("Packing", "Packed"),
    Extract("Extracting", "Extracted"),
    Delete("Deleting", "Deleted"),
}

/** Something that takes a while: copying, packing and so on. */
class Task(
    val doing: Doing,
    val sources: List<Item>,
    val to: String?,
    private val args: JSONObject,
    val onDone: (List<String>) -> Unit,
) {
    var part by mutableStateOf<Float?>(null)
        internal set
    var bytes by mutableStateOf(0L to 0L)
        internal set
    var name by mutableStateOf("")
        internal set
    var files by mutableStateOf(0 to 0)
        internal set

    /** Bytes in a second. */
    var speed by mutableStateOf(0L)
        internal set
    var paused by mutableStateOf(false)
        internal set
    internal var job: Job? = null
    internal var stopped = false

    val what: String = if (sources.size == 1) sources[0].name else countText(sources.size, "item")
    val place: String get() = to?.let { File(it).name }.orEmpty()
    val canPause: Boolean get() = doing == Doing.Copy || doing == Doing.Move
    val secondsLeft: Long? get() = if (speed > 0 && bytes.second > bytes.first && !paused) (bytes.second - bytes.first) / speed + 1 else null

    internal suspend fun run(): JSONObject {
        val mine = Engine.job()
        job = mine
        try {
            val name =
                when (doing) {
                    Doing.Copy -> "copy"
                    Doing.Move -> "move"
                    Doing.Pack -> "pack"
                    Doing.Extract -> "extract"
                    Doing.Delete -> "delete"
                }
            return mine.run(name, args)
        } finally {
            job = null
            mine.forget()
        }
    }
}

/** What runs and what waits. One after the other, because two at once are slower on a phone. */
class Work(
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
    private val onLocked: (Task, Boolean) -> Unit,
    private val onBusy: (Boolean) -> Unit,
) {
    val waiting = mutableStateListOf<Task>()
    var running by mutableStateOf<Task?>(null)
        private set

    fun copy(
        sources: List<Item>,
        to: String,
        move: Boolean,
        onDone: (List<String>) -> Unit,
    ) = add(Task(if (move) Doing.Move else Doing.Copy, sources, to, json("sources" to sources.map { it.path }, "to" to to), onDone))

    fun pack(
        sources: List<Item>,
        file: String,
        password: String?,
        onDone: (List<String>) -> Unit,
    ) = add(Task(Doing.Pack, sources, File(file).parent, json("sources" to sources.map { it.path }, "to" to file, "format" to File(file).extension, "password" to password), onDone))

    fun extract(
        archive: Item,
        to: String,
        members: List<String> = emptyList(),
        onDone: (List<String>) -> Unit,
    ) = add(Task(Doing.Extract, listOf(archive), to, json("file" to archive.path, "to" to to, "members" to members), onDone))

    fun delete(
        sources: List<Item>,
        onDone: (List<String>) -> Unit,
    ) = add(Task(Doing.Delete, sources, null, json("sources" to sources.map { it.path }), onDone))

    fun add(task: Task) {
        waiting += task
        if (running == null) next()
    }

    fun stop(task: Task) {
        task.stopped = true
        if (task == running) {
            // A paused one has to run to hear that it should stop.
            task.job?.cancel()
            task.job?.pause(false)
        } else {
            waiting -= task
        }
    }

    fun pause(
        task: Task,
        on: Boolean,
    ) {
        task.paused = on
        task.job?.pause(on)
    }

    private fun next() {
        val task = waiting.removeFirstOrNull()
        running = task
        onBusy(task != null)
        if (task == null) return
        scope.launch {
            val watch = launch { watch(task) }
            try {
                val got = task.run()
                val failed = got.optJSONArray("failed").objects()
                val made = got.optJSONArray("made").strings()
                when {
                    task.stopped || got.optBoolean("cancelled") -> say("Stopped")
                    failed.isNotEmpty() -> say("${File(failed[0].getString("path")).name}: ${failed[0].getString("why")}" + if (failed.size > 1) " And ${failed.size - 1} more." else "")
                    else -> say("${task.doing.done} ${task.what}")
                }
                task.onDone(made)
            } catch (e: Locked) {
                onLocked(task, e.wrong)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(if (task.stopped) "Stopped" else e.message ?: "That didn't work")
                task.onDone(emptyList())
            } finally {
                watch.cancel()
                next()
            }
        }
    }

    private suspend fun watch(task: Task) {
        var last = 0L
        var at = System.nanoTime()
        while (scope.isActive) {
            delay(200)
            val p = task.job?.progress() ?: continue
            val done = p.optLong("done")
            val total = p.optLong("total")
            task.bytes = done to total
            task.part = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
            task.name = p.optString("name")
            task.files = p.optInt("files") to p.optInt("filesTotal")
            val now = System.nanoTime()
            if (now - at > 900_000_000L) {
                val fresh = ((done - last) * 1e9 / (now - at)).toLong().coerceAtLeast(0)
                task.speed = if (task.speed == 0L) fresh else (task.speed * 2 + fresh) / 3
                last = done
                at = now
            }
        }
    }
}

/** Something a person should read. */
fun Throwable.words(): String =
    when (this) {
        is IOException -> message ?: "The file can't be read"
        else -> message ?: "That didn't work"
    }
