// Copyright 2026 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.item
import com.blackshadowde.foldo.share.Shape
import com.blackshadowde.foldo.ui.AskSheet
import com.blackshadowde.foldo.ui.Evening
import com.blackshadowde.foldo.ui.LocalApp
import com.blackshadowde.foldo.ui.LocalThumbs
import com.blackshadowde.foldo.ui.LocalTones
import com.blackshadowde.foldo.ui.PlaceSheet
import com.blackshadowde.foldo.ui.ReceiveActions
import com.blackshadowde.foldo.ui.ReceiveScreen
import com.blackshadowde.foldo.ui.ReceiveView
import dev.bluehouse.bada.protocol.connection.InboundConnectionState
import dev.bluehouse.bada.protocol.connection.ReceivedItem
import dev.bluehouse.bada.protocol.connection.TransferItem
import dev.bluehouse.bada.protocol.endpoint.DeviceType
import dev.bluehouse.bada.service.downloads.SavedFiles
import dev.bluehouse.bada.service.receiver.consent.ConsentIntents
import dev.bluehouse.bada.service.receiver.consent.ConsentModalRegistry
import dev.bluehouse.bada.service.receiver.consent.ConsentRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/** Asks "Accept?", shows how the files come in, and what has arrived. It lies over any other app. */
class ReceiveActivity : ComponentActivity() {
    private val app get() = (application as FoldoApp).state
    private val near get() = app.nearby
    private var id = NONE
    private var entry: ConsentRegistry.Entry? = null
    private var view by mutableStateOf<ReceiveView?>(null)
    private var open by mutableStateOf(false)
    private var choosing by mutableStateOf(false)
    private var answered = false
    private var watching: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        super.onCreate(savedInstanceState)
        current = java.lang.ref.WeakReference(this)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        // What lies below is out of focus, where the phone can do that.
        if (Build.VERSION.SDK_INT >= 31) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = (22 * resources.displayMetrics.density).toInt() }
        }
        bind(intent)
        setContent {
            CompositionLocalProvider(LocalThumbs provides app.thumbs, LocalApp provides app, LocalTones provides Evening) {
                val edges = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
                view?.let { ReceiveScreen(it, open, edges, actions) { finish() } }
                if (choosing) {
                    val ask =
                        remember {
                            Ask.Sheet { close ->
                                PlaceSheet(app, "Save to", "Save here", near.into.path.takeIf { File(it).isDirectory } ?: app.main?.path ?: "/", close) {
                                    near.saveTo(it)
                                    view = view?.copy(into = near.intoName)
                                }
                            }
                        }
                    AskSheet(ask, edges) { choosing = false }
                }
            }
            BackHandler(!choosing) { if (view?.step == ReceiveView.Step.Ask) actions.decline() else actions.close() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bind(intent)
    }

    override fun onResume() {
        super.onResume()
        showing = id
    }

    override fun onPause() {
        super.onPause()
        showing = NONE
    }

    override fun onDestroy() {
        ConsentModalRegistry.instance.unregister(id)
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        // The sheet has already slid away by itself.
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun bind(intent: Intent?) {
        val next = intent?.getLongExtra(ConsentIntents.EXTRA_CONNECTION_ID, NONE) ?: NONE
        if (next == id && entry != null) return
        val coming = arriving?.takeIf { it.first == next }
        if (coming != null) {
            arriving = null
            return show(next, coming.second, goesOn = true)
        }
        val asked = ConsentRegistry.instance.lookup(next)
        if (asked == null) {
            if (entry == null) {
                Toast.makeText(this, "This request is over", Toast.LENGTH_SHORT).show()
                finish()
            }
            return
        }
        show(next, asked, goesOn = false)
    }

    private fun show(
        next: Long,
        asked: ConsentRegistry.Entry,
        goesOn: Boolean,
    ) {
        ConsentModalRegistry.instance.unregister(id)
        id = next
        entry = asked
        answered = goesOn
        choosing = false
        showing = next
        // The list of folders is empty when only the receiver was started.
        if (app.drives.isEmpty()) app.wake()
        val from = asked.sourceDeviceName?.takeIf { it.isNotBlank() } ?: "A device nearby"
        view =
            ReceiveView(
                from = from,
                shape =
                    when (asked.connection.senderType) {
                        DeviceType.TABLET, DeviceType.FOLDABLE -> Shape.Tablet
                        DeviceType.LAPTOP -> Shape.Laptop
                        DeviceType.PHONE -> Shape.Phone
                        else -> near.shapeOf(from)
                    },
                code = asked.pin,
                items = asked.items.filterIsInstance<TransferItem.File>().map { Item("", it.name, false, it.size, 0) },
                texts = asked.items.count { it is TransferItem.Text },
                total = asked.totalSize,
                into = near.intoName,
                step = if (goesOn) ReceiveView.Step.Move else ReceiveView.Step.Ask,
                kept = asked.connection.keepsParts,
                canTrust = asked.connection.canTrust,
            )
        open = true
        // Called when the other side gives up, or when the question was answered somewhere else.
        ConsentModalRegistry.instance.register(next) { runOnUiThread { if (!answered) open = false } }
        watch(asked)
    }

    private fun watch(asked: ConsentRegistry.Entry) {
        watching?.cancel()
        watching =
            lifecycleScope.launch {
                asked.connection.state.collect { state ->
                    val now = view ?: return@collect
                    when (state) {
                        is InboundConnectionState.Receiving -> {
                            awake(true)
                            view = now.copy(step = ReceiveView.Step.Move, done = state.bytesReceived, total = state.totalSize.takeIf { it > 0 } ?: now.total, secondsLeft = state.progress.etaSeconds)
                        }
                        is InboundConnectionState.Completed -> {
                            awake(false)
                            val saved =
                                asked.items.filterIsInstance<TransferItem.File>().mapIndexed { i, file ->
                                    SavedFiles.of(file.payloadId)?.takeIf { it.scheme == "file" }?.path?.let { File(it).item() } ?: now.items[i]
                                }
                            val text = state.items.filterIsInstance<ReceivedItem.Text>().singleOrNull()?.data?.decodeToString()
                            view = now.copy(step = ReceiveView.Step.Done, items = saved, text = text.takeIf { saved.isEmpty() }, into = saved.firstOrNull { it.path.isNotEmpty() }?.file?.parentFile?.name ?: now.into)
                        }
                        is InboundConnectionState.Cancelled -> end(now, ReceiveView.Step.Stopped)
                        is InboundConnectionState.Failed -> end(now, ReceiveView.Step.Failed)
                        InboundConnectionState.Rejected -> {
                            awake(false)
                            open = false
                        }
                        else -> Unit
                    }
                }
            }
    }

    private fun end(
        now: ReceiveView,
        step: ReceiveView.Step,
    ) {
        awake(false)
        // Nobody has said yes yet, so there is nothing to report.
        if (answered) view = now.copy(step = step) else open = false
    }

    private fun awake(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun answer(yes: Boolean) {
        if (answered) return
        answered = true
        ConsentModalRegistry.instance.unregister(id)
        sendBroadcast(Intent(if (yes) ConsentIntents.ACTION_ACCEPT else ConsentIntents.ACTION_REJECT).setPackage(packageName).putExtra(ConsentIntents.EXTRA_CONNECTION_ID, id))
    }

    /** On a locked phone the sheet only takes an answer. Whoever wants to see more has to unlock it. */
    private fun unlocked(then: () -> Unit) {
        val guard = getSystemService(KeyguardManager::class.java)
        if (guard?.isKeyguardLocked != true) return then()
        guard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = then()
            },
        )
    }

    /** Opens the app behind this sheet. On a locked phone it asks for the key first. */
    private fun toFolder(folder: String?) {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.FOLDER, folder).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        open = false
    }

    private val actions =
        object : ReceiveActions {
            override fun always(on: Boolean) {
                view = view?.copy(always = on)
            }

            override fun accept() {
                val now = view ?: return
                if (now.always && !answered) entry?.connection?.trust()?.let { key -> near.trusts.accept(now.from, now.shape, key) }
                answer(yes = true)
                view = now.copy(step = ReceiveView.Step.Move)
            }

            override fun decline() {
                answer(yes = false)
                open = false
            }

            override fun stop() {
                entry?.connection?.cancel()
            }

            override fun folder() = unlocked { choosing = true }

            override fun open(item: Item) {
                app.openItem(item, near = view?.items.orEmpty().filter { it.path.isNotEmpty() })
                toFolder(null)
            }

            override fun openFolder() = toFolder(view?.items?.firstOrNull { it.path.isNotEmpty() }?.file?.parent)

            override fun share() =
                unlocked {
                    app.share(view?.items.orEmpty().filter { it.path.isNotEmpty() })
                    close()
                }

            override fun copy() {
                view?.text?.let { app.copyText(it) }
                close()
            }

            override fun openLink() {
                view?.text?.trim()?.let { app.openLink(it) }
                close()
            }

            override fun close() {
                this@ReceiveActivity.open = false
            }
        }

    companion object {
        private const val NONE = ConsentIntents.MISSING_CONNECTION_ID

        /** The transfer that somebody is looking at right now. */
        @Volatile
        var showing: Long = NONE
            private set

        private var current = java.lang.ref.WeakReference<ReceiveActivity>(null)

        @Volatile
        private var arriving: Pair<Long, ConsentRegistry.Entry>? = null

        /** Files from a trusted device are coming in already, without a question. */
        fun showArriving(
            context: Context,
            id: Long,
            entry: ConsentRegistry.Entry,
        ) {
            arriving = id to entry
            runCatching { context.startActivity(Intent(context, ReceiveActivity::class.java).putExtra(ConsentIntents.EXTRA_CONNECTION_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }

        /** A transfer that broke off goes on. Whoever still looks at it sees it move again. */
        fun goOn(
            id: Long,
            entry: ConsentRegistry.Entry,
        ) {
            val activity = current.get() ?: return
            activity.runOnUiThread {
                val before = activity.entry
                val same = before != null && before.sourceDeviceName == entry.sourceDeviceName && before.totalSize == entry.totalSize
                if (same && activity.open && !activity.isDestroyed) activity.show(id, entry, goesOn = true)
            }
        }
    }
}
