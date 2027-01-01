// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Environment
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.data.mimeOf
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.engine.Engine
import com.blackshadowde.foldo.engine.Job
import com.blackshadowde.foldo.engine.json
import com.blackshadowde.foldo.engine.objects
import com.blackshadowde.foldo.engine.strings
import com.blackshadowde.foldo.engine.words
import com.blackshadowde.foldo.share.Knock
import com.blackshadowde.foldo.share.Obstacle
import com.blackshadowde.foldo.share.Peer
import com.blackshadowde.foldo.share.Rights
import com.blackshadowde.foldo.share.Sender
import com.blackshadowde.foldo.share.Sending
import com.blackshadowde.foldo.share.Shape
import com.blackshadowde.foldo.share.Trusts
import com.blackshadowde.foldo.share.hex
import com.blackshadowde.foldo.share.markOf
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import dev.bluehouse.bada.discovery.medium.WifiDirectMediumProvider
import dev.bluehouse.bada.protocol.connection.FileSource
import dev.bluehouse.bada.protocol.connection.InboundConnection
import dev.bluehouse.bada.protocol.connection.InboundResult
import dev.bluehouse.bada.protocol.connection.TextSource
import dev.bluehouse.bada.protocol.connection.TransferItem
import dev.bluehouse.bada.protocol.connection.Trusted
import dev.bluehouse.bada.service.downloads.SaveFolder
import dev.bluehouse.bada.service.downloads.SavedFiles
import dev.bluehouse.bada.service.receiver.AdvertisedDeviceNames
import dev.bluehouse.bada.service.receiver.IncomingTransferListener
import dev.bluehouse.bada.service.receiver.MdnsVisibilityOverrideHolder
import dev.bluehouse.bada.service.receiver.ReceiverForegroundService
import dev.bluehouse.bada.service.receiver.ReceiverMasterSwitch
import dev.bluehouse.bada.service.receiver.consent.ConsentRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.WeakHashMap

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

/** Something that went to another device or came from one. */
data class Passed(
    val sent: Boolean,
    val device: String,
    val what: String,
    val bytes: Long,
    /** Seconds since 1970. */
    val at: Long,
    /** Null when everything went well. */
    val problem: String?,
    val paths: List<String>,
)

/** [at] makes every knock a new one. */
data class Knocked(
    val to: Peer,
    val at: Long,
)

/**
 * Sending and receiving nearby. Devices are found over Bluetooth and Wi-Fi by the engine that Closeby
 * uses as well, and in the same Wi-Fi also those that speak LocalSend. Nothing listens unless the page
 * is open, or the person wants it all the time.
 */
class Nearby(
    private val app: AppState,
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val host get() = context.applicationContext as Application
    val trusts by lazy { Trusts(context) }

    // ---- what the page shows

    var name by mutableStateOf("")
        private set
    var obstacle by mutableStateOf<Obstacle?>(null)
        private set
    private var peers by mutableStateOf<List<Peer>>(emptyList())
    private var locals by mutableStateOf<List<Device>>(emptyList())

    /** Everything that can be sent to. The same device isn't shown twice when it is found in both ways. */
    val devices: List<Peer> get() = peers + locals.filter { l -> peers.none { it.name.equals(l.name, ignoreCase = true) } }.map { Peer(LOCAL + it.id, it.name, if (it.kind == "mobile") Shape.Phone else Shape.Laptop) }
    private var ofEngine by mutableStateOf<Sending>(Sending.Idle)
    private var ofLocal by mutableStateOf<Sending>(Sending.Idle)
    val sending: Sending get() = if (ofLocal != Sending.Idle) ofLocal else ofEngine

    /** Said by the other device itself, when LocalSend didn't work. */
    var reason by mutableStateOf<String?>(null)
        private set

    /** What goes to the device that is tapped. */
    var chosen by mutableStateOf<List<Item>>(emptyList())
        private set

    /** The device that was knocked against this one, until the page has taken note of it. */
    var knocked by mutableStateOf<Knocked?>(null)
    var always by mutableStateOf(app.prefs.receiveAlways)
        private set
    var knocks by mutableStateOf(app.prefs.knock)
        private set
    var passed by mutableStateOf(readPassed(app.prefs.passed))
        private set

    /** The last thing that came in while the page was open. */
    var came by mutableStateOf<Passed?>(null)

    var link by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var visits by mutableStateOf<List<Visit>>(emptyList())
        private set

    /** Where received files go. */
    val into: File get() = File(app.prefs.saveTo ?: File(Environment.getExternalStorageDirectory(), "Download/Foldo").path)
    var intoName by mutableStateOf(into.name)
        private set

    // ---- the engine

    private val sender: Sender by lazy {
        Sender(
            host,
            scope,
            ::load,
            ::over,
            trustKeys = trusts::receivers,
            onTrusted = { to, key -> trusts.acceptedBy(to.name, to.shape, key) },
            isTrusted = trusts::isAcceptedBy,
            onGiveWay = { other -> app.say("${other ?: "The other device"} sends first. What you chose stays chosen.") },
        ).also { s ->
            scope.launch { s.devices.collect { peers = it } }
            scope.launch {
                s.state.collect {
                    ofEngine = it
                    follow(it)
                }
            }
        }
    }
    private val knock: Knock by lazy {
        Knock(
            host,
            calls = sender::voice,
            own = { hex(markOf(name)) },
            gives = { sender.isReady && sending !is Sending.Busy },
            takes = { sending !is Sending.Busy },
            around = { sender.devices.value },
            touching = sender::touching,
            onGiveWay = { sender.giveWay(it) },
        ) {
            buzz()
            knocked = Knocked(it, SystemClock.elapsedRealtime())
        }.also { sender.onKnocked = it::hear }
    }

    fun shapeOf(name: String): Shape = sender.shapeOf(name) ?: Shape.Phone

    /** Called when the app starts, also when only the receiver was started again by the system. */
    fun prepare() {
        app.prefs.oldName?.let {
            if (AdvertisedDeviceNames.getCustomName(context) == null) AdvertisedDeviceNames.setCustomName(context, it)
            app.prefs.oldName = null
        }
        name = AdvertisedDeviceNames.resolve(context)
        ReceiverForegroundService.openAppTarget = MainActivity::class.java
        ReceiverForegroundService.consentTrampolineTarget = ReceiveActivity::class.java
        ReceiverForegroundService.transferListener = Incoming()
        SaveFolder.where = { if (Environment.isExternalStorageManager()) into.takeIf { it.isDirectory || it.mkdirs() } else null }
        Trusted.senders = { trusts.senders() }
        // Which of two devices can host the direct Wi-Fi turns out once, and then stays like that.
        val store = context.getSharedPreferences("sharing", Context.MODE_PRIVATE)
        WifiDirectMediumProvider.joiningFails = store.getBoolean("joining fails", false)
        WifiDirectMediumProvider.onJoiningChanged = { store.edit().putBoolean("joining fails", it).apply() }
        context.getExternalFilesDir(null)?.let { DiagnosticLog.configureFileSink(it) }
    }

    // ---- being there

    /** The page can be seen. */
    private var front = false

    /** Devices can send to this one. */
    private var on = false
    private var leaving: kotlinx.coroutines.Job? = null
    private var watch: kotlinx.coroutines.Job? = null
    private var lock: WifiManager.MulticastLock? = null

    fun open() {
        leaving?.cancel()
        front = true
        name = AdvertisedDeviceNames.resolve(context)
        obstacle = Rights.obstacle(context)
        intoName = into.name
        sender.search(true)
        sender.setReady(chosen.isNotEmpty())
        knock.set(knocks)
        apply()
        listen()
    }

    /** With [now] the page is closed. Otherwise only another app is in front, maybe just for a moment. */
    fun close(now: Boolean) {
        // Both ends of the page say goodbye when it is closed, and the last word mustn't be the patient one.
        if (!now && !front) return
        if (front) {
            front = false
            knock.set(false)
            sender.search(false, atOnce = now)
        }
        if (now) hidePage()
        leaving?.cancel()
        leaving =
            scope.launch {
                if (!now) delay(LINGER)
                // What is on its way isn't cut off.
                while (sender.receiving || sending is Sending.Busy || app.work.running?.doing == Doing.Receive) delay(500)
                if (now) {
                    clear()
                    came = null
                }
                watch?.cancel()
                watch = null
                runCatching { lock?.release() }
                lock = null
                locals = emptyList()
                runCatching { Engine.run("stationStop") }
                apply()
            }
    }

    /** The app came to the front: only from there the receiver may be started. */
    fun wake() {
        if (always && !on) apply()
    }

    private fun apply() {
        val wanted = (front || always) && Environment.isExternalStorageManager()
        val switch = ReceiverMasterSwitch.from(context)
        if (switch.isEnabled() != wanted) switch.setEnabled(wanted)
        // In the background this device only shows itself when another one looks around.
        MdnsVisibilityOverrideHolder.setAlwaysVisible(wanted && front)
        if (wanted == on) return
        runCatching { if (wanted) ReceiverForegroundService.start(context) else ReceiverForegroundService.stop(context) }
            .onSuccess { on = wanted }
            .onFailure { DiagnosticLog.w("Foldo", "receiver: ${it.message}", it) }
    }

    /** The receiver and the search only notice newly given permissions when they are started again. */
    fun allowed() {
        val before = obstacle
        obstacle = Rights.obstacle(context)
        if (!front || before != Obstacle.Permission || obstacle == Obstacle.Permission) return
        scope.launch {
            sender.search(false, atOnce = true)
            runCatching { ReceiverForegroundService.stop(context) }
            on = false
            delay(800)
            if (front) open()
        }
    }

    fun rename(text: String) {
        AdvertisedDeviceNames.setCustomName(context, text.trim().ifEmpty { null })
        name = AdvertisedDeviceNames.resolve(context)
        // The running receiver takes over the new name when it is started again.
        if (on) runCatching { ReceiverForegroundService.start(context) }
        watch?.cancel()
        watch = null
        if (front) listen()
    }

    fun receiveAlways(yes: Boolean) {
        always = yes
        app.prefs.receiveAlways = yes
        apply()
    }

    fun knocking(yes: Boolean) {
        knocks = yes
        app.prefs.knock = yes
        knock.set(front && yes)
    }

    fun saveTo(folder: String) {
        app.prefs.saveTo = folder
        intoName = into.name
    }

    // ---- choosing and sending

    fun choose(items: List<Item>) {
        chosen = items
        if (sending is Sending.Over) clear()
        if (front) sender.setReady(items.isNotEmpty())
    }

    fun send(to: Peer) {
        if (chosen.isEmpty() || sending is Sending.Busy) return
        clear()
        if (to.id.startsWith(LOCAL)) sendLocal(to, chosen) else sender.send(to, chosen)
    }

    fun stop() {
        val mine = localJob
        if (mine != null) {
            stopped = true
            mine.cancel()
        } else {
            sender.stop()
        }
    }

    /** The result was seen. */
    fun clear() {
        reason = null
        if (ofLocal is Sending.Over) {
            ofLocal = Sending.Idle
            follow(Sending.Idle)
        }
        sender.clear()
    }

    private suspend fun load(
        items: List<Item>,
        to: Peer,
    ): Pair<List<FileSource>, List<TextSource>> = withContext(Dispatchers.IO) { sourcesOf(items, to.name, secret) to emptyList<TextSource>() }

    private val secret: String by lazy {
        val store = context.getSharedPreferences("sharing", Context.MODE_PRIVATE)
        store.getString("secret", null) ?: sha256("${UUID.randomUUID()}${UUID.randomUUID()}").also { store.edit().putString("secret", it).apply() }
    }

    private var localJob: Job? = null
    private var stopped = false

    private fun sendLocal(
        to: Peer,
        items: List<Item>,
    ) {
        val job = Engine.job()
        localJob = job
        stopped = false

        fun show(now: Sending) {
            ofLocal = now
            follow(now)
        }
        show(Sending.Connecting(to))
        scope.launch {
            val began = SystemClock.elapsedRealtime()
            val watching =
                launch {
                    var since = 0L
                    while (true) {
                        delay(200)
                        val p = job.progress()
                        val done = p.optLong("done")
                        val total = p.optLong("total")
                        val now = SystemClock.elapsedRealtime()
                        if (done > 0) {
                            if (since == 0L) since = now
                            val speed = if (now - since > 1000) done * 1000 / (now - since) else 0L
                            show(Sending.Moving(to, done, total, if (speed > 0) (total - done) / speed else null))
                        } else if (now - began > 700) {
                            show(Sending.Asking(to, ""))
                        }
                    }
                }
            val end: Sending.Over =
                try {
                    val got = job.run("send", json("sources" to items.map { it.path }, "to" to to.id.removePrefix(LOCAL)))
                    when {
                        stopped || got.optBoolean("cancelled") -> Sending.Stopped(to, here = true)
                        got.optBoolean("pin") -> Sending.Failed(to, connected = false).also { reason = "It asks for its PIN. Switch that off there, or send from its side." }
                        else -> Sending.Sent(to, items.sumOf { it.size }, ((SystemClock.elapsedRealtime() - began) / 1000).coerceAtLeast(1))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (stopped) Sending.Stopped(to, here = true) else Sending.Failed(to, connected = false).also { reason = e.words() }
                } finally {
                    watching.cancel()
                    job.forget()
                    localJob = null
                }
            show(end)
            over(end, items)
        }
    }

    private fun over(
        end: Sending.Over,
        items: List<Item>,
    ) {
        val what = if (items.size == 1) items[0].name else countText(items.size, "item")
        val wrong =
            when (end) {
                is Sending.Sent -> null
                is Sending.Declined -> "Declined"
                is Sending.Stopped -> "Stopped"
                is Sending.Failed -> if (end.connected) "Broke off" else "Not reached"
            }
        remember(Passed(true, end.to.name, what, (end as? Sending.Sent)?.total ?: items.sumOf { it.size }, System.currentTimeMillis() / 1000, wrong, items.map { it.path }.take(20)))
        if (wrong == null) buzz()
        // Whoever looks at the page sees it there.
        if (!front) app.say(if (wrong == null) "Sent $what to ${end.to.name}" else "$what wasn't sent to ${end.to.name}")
    }

    /** Shows what is sent in the bar and in the notification as well, for when the page is left. */
    private fun follow(now: Sending) {
        val busy = now as? Sending.Busy
        if (busy == null) {
            app.work.putBeside(null)
            return
        }
        var task = app.work.beside
        if (task == null) {
            if (chosen.isEmpty()) return
            task = Task(Doing.Send, chosen, busy.to.name, json(), onDone = {})
            task.onStop = ::stop
            app.work.putBeside(task)
        }
        if (busy is Sending.Moving) task.show(busy.done, busy.total)
    }

    // ---- receiving

    private inner class Incoming : IncomingTransferListener {
        private val asked = WeakHashMap<InboundConnection, ConsentRegistry.Entry>()
        private val ids = WeakHashMap<InboundConnection, Long>()

        override fun onAsked(
            connectionId: Long,
            entry: ConsentRegistry.Entry,
        ) {
            synchronized(asked) {
                asked[entry.connection] = entry
                ids[entry.connection] = connectionId
            }
            scope.launch { sender.receiving = true }
            if (entry.connection.continues) {
                ReceiveActivity.goOn(connectionId, entry)
            } else if (entry.connection.isTrusted) {
                // Nobody is asked, but whoever has the page open sees it come in.
                scope.launch { if (front) ReceiveActivity.showArriving(context, connectionId, entry) }
            }
        }

        override fun onFinished(
            connection: InboundConnection,
            result: InboundResult,
        ) {
            // Without a question it was only a device that looked who is there.
            val entry: ConsentRegistry.Entry
            val id: Long?
            val more: Boolean
            synchronized(asked) {
                entry = asked.remove(connection) ?: return
                id = ids.remove(connection)
                more = asked.isNotEmpty()
            }
            val wrong =
                when (result) {
                    is InboundResult.Completed -> null
                    InboundResult.Rejected -> "Declined"
                    is InboundResult.Cancelled -> "Stopped"
                    is InboundResult.Failed -> "Broke off"
                }
            val files = entry.items.filterIsInstance<TransferItem.File>()
            val paths = files.mapNotNull { SavedFiles.of(it.payloadId)?.takeIf { uri -> uri.scheme == "file" }?.path }
            val what = files.singleOrNull()?.name ?: if (files.isEmpty()) "Text" else countText(files.size, "file")
            val done = Passed(false, entry.sourceDeviceName?.takeIf { it.isNotBlank() } ?: "Device nearby", what, entry.totalSize, System.currentTimeMillis() / 1000, wrong, paths)
            scope.launch {
                sender.receiving = more
                // The sender only came once more to hear that everything had arrived.
                if (connection.continues && passed.firstOrNull()?.let { !it.sent && it.problem == null && it.device == done.device && it.what == done.what && done.at - it.at < 900 } == true) return@launch
                remember(done)
                if (wrong != null) return@launch
                buzz()
                app.changed(paths)
                if (front) came = done
                // Whoever is watching sees it anyway.
                if (ReceiveActivity.showing != id) announce(done)
            }
        }
    }

    /** Says that something has arrived, for when the sheet was put away or the device was locked. */
    private fun announce(one: Passed) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(ARRIVED, "Arrived", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        val open = Intent(context, MainActivity::class.java).putExtra(MainActivity.FOLDER, one.paths.firstOrNull()?.let { File(it).parent })
        val note =
            NotificationCompat
                .Builder(context, ARRIVED)
                .setSmallIcon(R.drawable.notice)
                .setContentTitle("${one.what} from ${one.device}")
                .setContentText("Tap to open the folder")
                .setContentIntent(PendingIntent.getActivity(context, one.at.toInt(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build()
        runCatching { manager.notify(one.at.toInt(), note) }
    }

    private fun remember(one: Passed) {
        passed = (listOf(one) + passed).take(60)
        app.prefs.passed = passed.written()
    }

    fun forgetPassed() {
        passed = emptyList()
        app.prefs.passed = "[]"
    }

    private fun buzz() {
        runCatching { context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)) }
    }

    // ---- LocalSend, and the page for browsers

    private fun listen() {
        if (watch != null) return
        problem = null
        // Without this the phone doesn't hear the calls of others.
        lock = context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock("foldo")?.apply { setReferenceCounted(false); runCatching { acquire() } }
        watch =
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { into.mkdirs() }
                    Engine.run("stationStart", "name" to name, "identity" to File(context.filesDir, "identity.json").path, "into" to into.path, "looking" to true, "receiving" to true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Without a Wi-Fi there is nobody to speak LocalSend with. The other way still works.
                    DiagnosticLog.w("Foldo", "station: ${e.message}", e)
                }
                while (true) {
                    delay(500)
                    allowed()
                    news()
                }
            }
    }

    private suspend fun news() {
        val got = runCatching { Engine.run("nearNews") }.getOrNull() ?: return
        locals = got.optJSONArray("devices").objects().map { Device(it.getString("id"), it.getString("name"), it.getString("model"), it.getString("kind")) }
        visits =
            got.optJSONArray("visits").objects().map { v ->
                val total = if (v.isNull("total")) 0 else v.getLong("total")
                Visit(v.getString("device"), v.words("file"), if (total > 0 && v.getInt("running") > 0) (v.getLong("sent").toFloat() / total).coerceIn(0f, 1f) else null, v.getBoolean("incoming"))
            }
        for (one in got.optJSONArray("news").objects()) {
            one.words("arrived")?.let {
                app.changed(listOf(it))
                app.say("${File(it).name} is in ${into.name}")
            }
            if (one.has("offer")) {
                val id = one.getLong("offer")
                val files = one.getInt("files")
                app.ask =
                    Ask.Sure("${one.getString("from")} wants to send you something", "${if (files == 1) one.words("name") ?: "1 file" else countText(files, "file")}, ${sizeText(one.getLong("bytes"))}. It goes to ${into.name}.", "Accept", onNo = { scope.launch { runCatching { Engine.run("answer", "offer" to id, "yes" to false) } } }) {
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
        if (link == null) return
        link = null
        visits = emptyList()
        scope.launch { runCatching { Engine.run("pageStop") } }
    }

    fun takeFiles(on: Boolean) {
        scope.launch { runCatching { Engine.run("pageInto", "into" to if (on) into.path else null) } }
    }

    companion object {
        const val LOCAL = "local:"
        private const val ARRIVED = "arrived"

        /** Long enough to look something up in another app. */
        private const val LINGER = 60_000L
    }
}

private fun sha256(text: String) = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

/** Turns files and folders into what the engine reads from. */
internal fun sourcesOf(
    items: List<Item>,
    to: String,
    secret: String,
): List<FileSource> =
    items.flatMap { item ->
        val from = item.file
        from
            .walkTopDown()
            .filter { it.isFile && it.canRead() }
            .map { file ->
                // The folders in which it lies, from the chosen one down.
                val folder = if (item.dir) listOf(from.name, file.parentFile!!.toRelativeString(from)).filter { it.isNotEmpty() }.joinToString("/") else ""
                FileSource(
                    name = file.name,
                    size = file.length(),
                    mimeType = mimeOf(file.name).let { if (it == "*/*") "application/octet-stream" else it },
                    lastModifiedTimestampMillis = file.lastModified(),
                    payloadId = kotlin.random.Random.nextLong(1, Long.MAX_VALUE),
                    parentFolder = folder,
                    open = { FileInputStream(file).channel },
                )
                    // Tells the other device later that it is the same file. Nobody else can guess it.
                    .withPartKey(sha256(listOf(secret, to, file.path, folder, file.name, "${file.length()}", "${file.lastModified()}").joinToString("\u0000")))
            }.toList()
    }

private fun List<Passed>.written(): String =
    JSONArray(map { json("sent" to it.sent, "device" to it.device, "what" to it.what, "bytes" to it.bytes, "at" to it.at, "problem" to it.problem, "paths" to it.paths) }).toString()

private fun readPassed(text: String): List<Passed> =
    runCatching {
        JSONArray(text).objects().map { o: JSONObject -> Passed(o.getBoolean("sent"), o.getString("device"), o.getString("what"), o.getLong("bytes"), o.getLong("at"), o.words("problem"), o.optJSONArray("paths").strings()) }
    }.getOrDefault(emptyList())

/** The files of [one] that are still where they were. */
suspend fun stillThere(one: Passed): List<Item> = withContext(Dispatchers.IO) { one.paths.map(::File).filter { it.exists() }.map { it.item() } }
