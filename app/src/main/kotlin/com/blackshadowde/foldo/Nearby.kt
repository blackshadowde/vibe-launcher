// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Another device that speaks LocalSend. */
data class Device(
    val id: String,
    val name: String,
    val model: String,
    val kind: String,
)

/** Someone who has the page open. [part]: how much of the current file is there. */
data class Visit(
    val device: String,
    val file: String?,
    val part: Float?,
    val incoming: Boolean,
)

/** Sending and receiving in the same network. Nothing listens unless it is switched on, and all of it ends with the page. */
class Nearby(
    private val app: AppState,
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var link by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var devices by mutableStateOf<List<Device>>(emptyList())
        private set
    var visits by mutableStateOf<List<Visit>>(emptyList())
        private set
    var receiving by mutableStateOf(false)
        private set
    private var watch: Job? = null
    private var lock: WifiManager.MulticastLock? = null

    /** Where received files go. */
    private val into: File get() = File(app.main?.path ?: context.filesDir.path, "Download/Foldo").apply { mkdirs() }

    fun open() {
        if (watch != null) return
        problem = null
        // Without this the phone doesn't hear the calls of others.
        lock = context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock("foldo")?.apply { setReferenceCounted(false); runCatching { acquire() } }
        watch =
            scope.launch {
                try {
                    Engine.run("stationStart", "name" to app.prefs.name, "identity" to File(context.filesDir, "identity.json").path, "into" to into.path, "looking" to true, "receiving" to true)
                    receiving = true
                } catch (e: Exception) {
                    problem = e.words()
                }
                while (true) {
                    delay(500)
                    listen()
                }
            }
    }

    fun close() {
        watch?.cancel()
        watch = null
        runCatching { lock?.release() }
        lock = null
        devices = emptyList()
        visits = emptyList()
        link = null
        receiving = false
        scope.launch {
            runCatching { Engine.run("stationStop") }
            runCatching { Engine.run("pageStop") }
        }
    }

    private suspend fun listen() {
        val got = runCatching { Engine.run("nearNews") }.getOrNull() ?: return
        devices = got.optJSONArray("devices").objects().map { Device(it.getString("id"), it.getString("name"), it.getString("model"), it.getString("kind")) }
        visits =
            got.optJSONArray("visits").objects().map { v ->
                val total = if (v.isNull("total")) 0 else v.getLong("total")
                Visit(v.getString("device"), v.words("file"), if (total > 0 && v.getInt("running") > 0) (v.getLong("sent").toFloat() / total).coerceIn(0f, 1f) else null, v.getBoolean("incoming"))
            }
        for (one in got.optJSONArray("news").objects()) {
            one.words("arrived")?.let {
                app.changed(listOf(it))
                app.say("${File(it).name} is in Download, Foldo")
            }
            if (one.has("offer")) {
                val id = one.getLong("offer")
                val files = one.getInt("files")
                app.ask =
                    Ask.Sure("${one.getString("from")} wants to send you something", "${if (files == 1) one.words("name") ?: "1 file" else countText(files, "file")}, ${sizeText(one.getLong("bytes"))}. It goes to Download, Foldo.", "Accept", onNo = { scope.launch { runCatching { Engine.run("answer", "offer" to id, "yes" to false) } } }) {
                        app.work.add(Task(Doing.Receive, listOf(Item(into.path, one.words("name") ?: "Files", false, one.getLong("bytes"), 0)), into.path, json("offer" to id, "yes" to true)) { app.changed(it) })
                    }
            }
        }
    }

    /** A page for the browsers of others, with [items] on it. */
    fun showPage(
        items: List<Item>,
        take: Boolean,
    ) {
        scope.launch {
            try {
                problem = null
                link = Engine.run("pageStart", "files" to items.map { it.path }, "into" to if (take) into.path else null).getString("link")
            } catch (e: Exception) {
                link = null
                problem = e.words()
            }
        }
    }

    fun hidePage() {
        link = null
        scope.launch { runCatching { Engine.run("pageStop") } }
    }

    fun takeFiles(on: Boolean) {
        scope.launch { runCatching { Engine.run("pageInto", "into" to if (on) into.path else null) } }
    }

    fun send(
        items: List<Item>,
        to: Device,
    ) = app.work.add(Task(Doing.Send, items, to.name, json("sources" to items.map { it.path }, "to" to to.id)) {})
}
