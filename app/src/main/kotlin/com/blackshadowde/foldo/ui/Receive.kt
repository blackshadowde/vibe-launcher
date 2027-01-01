// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.sizeText
import com.blackshadowde.foldo.share.Shape
import kotlinx.coroutines.delay

/** What another device sends. */
data class ReceiveView(
    val from: String,
    val shape: Shape = Shape.Phone,
    /** Both devices show the same. */
    val code: String = "",
    /** Only names and sizes at first, and the real files once they are saved. */
    val items: List<Item> = emptyList(),
    val texts: Int = 0,
    val total: Long = 0,
    /** The name of the folder they go to. */
    val into: String = "",
    val step: Step = Step.Ask,
    val done: Long = 0,
    val secondsLeft: Long? = null,
    /** A text or a link that has arrived. */
    val text: String? = null,
    /** What has arrived stays when it breaks off. */
    val kept: Boolean = false,
    /** This device can be accepted without a question from now on. */
    val canTrust: Boolean = false,
    val always: Boolean = false,
) {
    enum class Step { Ask, Move, Done, Stopped, Failed }

    val what: String
        get() =
            when {
                items.isEmpty() -> countText(texts, "text")
                texts > 0 -> countText(items.size + texts, "item")
                items.all { it.kind == Kind.Photo } -> countText(items.size, "photo")
                items.all { it.kind == Kind.Video } -> countText(items.size, "video")
                else -> countText(items.size, "file")
            }
}

@Stable
interface ReceiveActions {
    fun accept() {}

    /** From now on, files from this device are accepted without a question. */
    fun always(on: Boolean) {}

    fun decline() {}

    fun stop() {}

    fun folder() {}

    fun open(item: Item) {}

    fun openFolder() {}

    fun share() {}

    fun copy() {}

    fun openLink() {}

    fun close() {}
}

/** The sheet with the question. It lies over whatever is open. */
@Composable
fun ReceiveScreen(
    view: ReceiveView,
    open: Boolean,
    edges: PaddingValues,
    actions: ReceiveActions,
    onGone: () -> Unit,
) {
    val moves = animationsOn()
    val up = remember { Animatable(if (moves) 0f else 1f) }
    LaunchedEffect(open) {
        up.animateTo(if (open) 1f else 0f, if (open) spring(0.78f, 320f) else tween(if (moves) 220 else 0))
        if (!open) onGone()
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = up.value.coerceIn(0f, 1f) }
            .background(Color(0x66060A12))
            // Beside the question nothing happens, so that no answer is given by mistake.
            .clickable(remember { MutableInteractionSource() }, null) { if (view.step != ReceiveView.Step.Ask) actions.close() },
    )
    Box(Modifier.fillMaxSize().padding(edges).padding(14.dp), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = (1 - up.value) * (size.height + 60.dp.toPx()) }
                .frosted(RoundedCornerShape(36.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(20.dp),
        ) {
            AnimatedContent(
                when (view.step) {
                    ReceiveView.Step.Ask -> 0
                    ReceiveView.Step.Move -> 1
                    else -> 2
                },
                transitionSpec = {
                    (slideInVertically { it / 6 } + fadeIn(tween(200, 60))).togetherWith(slideOutVertically { -it / 8 } + fadeOut(tween(120))).using(SizeTransform(clip = false) { _, _ -> spring(0.86f, 420f) })
                },
                label = "step",
            ) { step ->
                Column(Modifier.fillMaxWidth()) {
                    when (step) {
                        0 -> Asked(view, actions)
                        1 -> Coming(view, actions)
                        else -> Arrived(view, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun From(
    view: ReceiveView,
    title: String,
    line: String,
    big: Boolean,
    onClose: (() -> Unit)? = null,
) = Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(if (big) 18.dp else 14.dp), Alignment.CenterVertically) {
    val phone = view.shape == Shape.Phone
    DeviceArt(view.shape, if (big) if (phone) 46.dp else 118.dp else if (phone) 30.dp else 72.dp, wallOf(view.from))
    Column(Modifier.weight(1f)) {
        Words(title, if (big) 25.sp else 19.sp, FontWeight.ExtraBold, lines = 2)
        Words(line, if (big) 15.sp else 14.sp, color = Soft)
    }
    if (onClose != null) RoundButton(Sign.Close, "Close", onClick = onClose)
}

@Composable
private fun Asked(
    view: ReceiveView,
    actions: ReceiveActions,
) {
    From(view, view.from, "Wants to send ${view.what}" + if (view.total > 0) ", ${sizeText(view.total).replace(' ', '\u00A0')}" else "", big = true)
    // Photos tell nothing by their names, and a long list hides the answer.
    val names = view.items.filter { it.kind != Kind.Photo && it.kind != Kind.Video }
    if (names.isNotEmpty()) {
        Column(Modifier.padding(top = 18.dp).fillMaxWidth().heightIn(max = 196.dp).pane(RoundedCornerShape(24.dp), 0.08f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp)) {
            for (item in names.take(20)) ItemRow(item, sizeText(item.size))
            if (names.size > 20) Words("and ${names.size - 20} more", 14.sp, color = Soft, modifier = Modifier.padding(start = 61.dp, bottom = 12.dp))
        }
    }
    Row(Modifier.padding(top = if (names.isEmpty()) 20.dp else 8.dp).fillMaxWidth().pane(RoundedCornerShape(24.dp), 0.1f).padding(horizontal = 18.dp, vertical = 13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (view.code.isEmpty()) {
            Words("Only accept this when you know who is sending.", 14.sp)
        } else {
            Words(if (view.always) "Check that the other screen shows this number" else "The other screen shows the same number", 14.sp, modifier = Modifier.weight(1f))
            Words(view.code, 29.sp, FontWeight.ExtraBold)
        }
    }
    Column(Modifier.padding(top = 8.dp).fillMaxWidth().pane(RoundedCornerShape(24.dp), 0.1f).padding(horizontal = 18.dp, vertical = 3.dp)) {
        if (view.items.isNotEmpty()) {
            Row(Modifier.press("Choose another folder", 0.98f) { actions.folder() }.fillMaxWidth().heightIn(min = 54.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                SignIcon(Sign.Folder, 22.dp)
                Words("Save to", 15.sp)
                Words(view.into, 15.sp, FontWeight.SemiBold, lines = 1, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
                SignIcon(Sign.Next, 16.dp)
            }
        }
        if (view.canTrust) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SignIcon(Sign.Pair, 22.dp)
                Toggle("Always accept this device", view.always) { actions.always(it) }
            }
        }
    }
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(8.dp)) {
        WideButton("Decline", Modifier.weight(1f), strong = false) { actions.decline() }
        WideButton("Accept", Modifier.weight(1.6f)) { actions.accept() }
    }
}

@Composable
private fun Coming(
    view: ReceiveView,
    actions: ReceiveActions,
) {
    From(view, view.from, "Sending ${view.what}", big = false, onClose = actions::close)
    Row(Modifier.padding(top = 18.dp).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.1f).padding(14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        val part = if (view.done > 0 && view.total > 0) view.done.toFloat() / view.total else null
        if (part == null) Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { Melting(42.dp) } else ThinRing(part, 56.dp) { Words("${(part * 100).toInt()}", 15.sp, FontWeight.ExtraBold) }
        Column(Modifier.weight(1f)) {
            Words(if (view.done > 0) "${sizeText(view.done)} of ${sizeText(view.total)}" else "Starting", 17.sp, FontWeight.SemiBold, lines = 1)
            val left = view.secondsLeft?.takeIf { it > 1 }
            Words(if (left != null) "${if (left < 90) countText(left.toInt(), "second") else countText(((left + 30) / 60).toInt(), "minute")} left" else if (view.done > 0) "Almost there" else "Keep both close", 14.sp, color = Soft)
        }
        WideButton("Stop", strong = false) { actions.stop() }
    }
}

@Composable
private fun Arrived(
    view: ReceiveView,
    actions: ReceiveActions,
) {
    if (view.step != ReceiveView.Step.Done) {
        From(view, if (view.step == ReceiveView.Step.Stopped) "It was stopped" else "The connection broke off", "${view.what} from ${view.from}", big = false)
        Words(if (view.kept) "What has arrived is kept. When it is sent again, it goes on from there." else "What had arrived completely is saved. The rest has to be sent again.", 15.sp, modifier = Modifier.padding(top = 16.dp, bottom = 18.dp))
        WideButton("Close", Modifier.fillMaxWidth(), strong = false) { actions.close() }
        return
    }
    val text = view.text
    if (text != null) {
        val link = text.startsWith("http://", true) || text.startsWith("https://", true)
        From(view, view.from, if (link) "Sent a link" else "Sent a text", big = false, onClose = actions::close)
        Column(Modifier.padding(vertical = 18.dp).fillMaxWidth().heightIn(max = 260.dp).pane(RoundedCornerShape(24.dp), 0.1f).verticalScroll(rememberScrollState()).padding(18.dp)) {
            Words(text, 16.sp, color = if (link) LocalTones.current.accent else White)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Copy", Modifier.weight(1f), strong = !link) { actions.copy() }
            if (link) WideButton("Open", Modifier.weight(1.6f)) { actions.openLink() }
        }
        return
    }
    From(view, "${view.what} arrived", "Saved in ${view.into}", big = false, onClose = actions::close)
    Gap(18.dp)
    val pictures = view.items.filter { it.path.isNotEmpty() && (it.kind == Kind.Photo || it.kind == Kind.Video) }
    if (pictures.isNotEmpty()) {
        Mosaic(pictures, actions)
    } else {
        Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(24.dp), 0.08f).padding(horizontal = 14.dp, vertical = 4.dp)) {
            for (item in view.items.take(4)) ItemRow(item, sizeText(item.size), if (item.path.isEmpty()) Modifier else Modifier.press("Open", 0.98f) { actions.open(item) })
            if (view.items.size > 4) Words("and ${view.items.size - 4} more", 14.sp, color = Soft, modifier = Modifier.padding(start = 61.dp, bottom = 12.dp))
        }
    }
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(8.dp)) {
        WideButton("Share", Modifier.weight(1f), strong = false) { actions.share() }
        WideButton("Open folder", Modifier.weight(1.6f)) { actions.openFolder() }
    }
}

/** The pictures come in over the upper edge, long and narrow, and land one after the other. */
@Composable
private fun Mosaic(
    pictures: List<Item>,
    actions: ReceiveActions,
) {
    val shown = pictures.take(4)
    val more = pictures.size - shown.size
    Row(Modifier.fillMaxWidth().height(236.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (shown.size < 3) {
            shown.forEachIndexed { i, one -> Landing(one, i, Modifier.weight(1f).fillMaxSize(), 0, actions) }
        } else {
            Landing(shown[0], 0, Modifier.weight(1.62f).fillMaxSize(), 0, actions)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.drop(1).forEachIndexed { i, one -> Landing(one, i + 1, Modifier.weight(1f).fillMaxWidth(), if (i == shown.size - 2) more else 0, actions) }
            }
        }
    }
}

@Composable
private fun Landing(
    item: Item,
    index: Int,
    modifier: Modifier,
    more: Int,
    actions: ReceiveActions,
) {
    val moves = animationsOn()
    val place = remember { Animatable(if (moves) 0f else 1f) }
    var landed by remember { mutableStateOf(!moves) }
    LaunchedEffect(Unit) {
        delay(120L + index * 90L)
        place.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 210f))
        landed = true
    }
    Box(
        modifier
            .graphicsLayer {
                val p = place.value
                translationY = (p - 1) * 646.dp.toPx()
                scaleX = 0.2f + 0.8f * p
                scaleY = 1.5f - 0.5f * p
                alpha = (p * 4).coerceIn(0f, 1f)
            }.press("Open", 0.97f) { if (landed) actions.open(item) }
            .clip(RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Picture(item, Modifier.fillMaxSize(), 18.dp, big = true)
        if (more > 0) Box(Modifier.fillMaxSize().background(Color(0x8C08090B)), contentAlignment = Alignment.Center) { Words("+$more", 22.sp, FontWeight.ExtraBold) }
    }
}
