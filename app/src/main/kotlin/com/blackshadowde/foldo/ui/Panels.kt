// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.Ask
import com.blackshadowde.foldo.Held
import com.blackshadowde.foldo.Page
import com.blackshadowde.foldo.Said
import com.blackshadowde.foldo.Task
import com.blackshadowde.foldo.data.countText
import com.blackshadowde.foldo.data.sizeText

// ---- the bar at the bottom

private val Mains = listOf(Triple(Sign.Home, "Home", Page.Home), Triple(Sign.Search, "Search", Page.Search), Triple(Sign.Clean, "Clean up", Page.Clean))

/** What the bar holds: the pages, what is chosen, or what waits for a place. */
data class BarView(
    val page: Page,
    val task: Task? = null,
    val waiting: Int = 0,
    val chosen: Int = 0,
    val chosenBytes: Long = 0,
    val held: Held? = null,
    val canPut: Boolean = false,
    val trash: Boolean = false,
    val canChange: Boolean = true,
    val single: Boolean = false,
    /** Two folders are beside each other: things can go straight to the other one. */
    val across: Boolean = false,
    /** Names of the tabs, when there is more than one. */
    val tabs: List<String> = emptyList(),
    val tab: Int = 0,
)

interface BarActions {
    fun switchTo(page: Page)

    fun showTask()

    fun pause(
        task: Task,
        on: Boolean,
    )

    fun copy()

    fun move()

    fun share()

    fun trash()

    fun more()

    fun clear()

    fun all()

    fun put()

    fun drop()

    fun restore()

    fun across(move: Boolean) {}

    fun toTab(which: Int) {}

    fun closeTab(which: Int) {}
}

@Composable
fun FloatingBar(
    view: BarView,
    actions: BarActions,
    modifier: Modifier = Modifier,
    /** On tablets the pages are at the side instead. */
    pages: Boolean = true,
) {
    if (!pages && view.chosen == 0 && view.held == null) return
    Column(modifier.widthIn(max = 520.dp).fillMaxWidth().frosted(RoundedCornerShape(32.dp)).padding(8.dp)) {
        when {
            view.chosen > 0 -> {
                Row(Modifier.padding(start = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words("${view.chosen} selected", 16.sp, FontWeight.SemiBold)
                    if (view.chosenBytes > 0) Words(sizeText(view.chosenBytes), 14.sp, color = Soft, modifier = Modifier.padding(start = 8.dp))
                    Box(Modifier.weight(1f))
                    Words("All", 15.sp, FontWeight.SemiBold, LocalTones.current.accent, modifier = Modifier.press { actions.all() }.padding(12.dp))
                    Box(Modifier.pressIcon("Clear the selection") { actions.clear() }.padding(11.dp)) { SignIcon(Sign.Close, 20.dp) }
                }
                Row {
                    val each = Modifier.weight(1f)
                    if (view.trash) {
                        Act(Sign.Back, "Put back", each) { actions.restore() }
                        Act(Sign.Trash, "Delete", each) { actions.trash() }
                    } else {
                        if (view.canChange) Act(Sign.Copy, if (view.across) "Copy over" else "Copy", each) { if (view.across) actions.across(false) else actions.copy() }
                        if (view.canChange) Act(Sign.Move, if (view.across) "Move over" else "Move", each) { if (view.across) actions.across(true) else actions.move() }
                        Act(Sign.Share, "Share", each) { actions.share() }
                        Act(Sign.Trash, "Trash", each) { actions.trash() }
                        if (view.canChange) Act(Sign.More, "More", each) { actions.more() }
                    }
                }
            }
            view.held != null -> {
                Row(Modifier.padding(start = 12.dp, top = 2.dp, bottom = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Words("${if (view.held.move) "Move" else "Copy"} ${if (view.held.items.size == 1) view.held.items[0].name else countText(view.held.items.size, "item")}", 15.sp, FontWeight.SemiBold, lines = 1)
                        Words(if (view.canPut) "Into this folder" else "Open the folder it should go to", 13.sp, color = Soft, lines = 1)
                    }
                    Box(Modifier.pressIcon("Cancel") { actions.drop() }.padding(11.dp)) { SignIcon(Sign.Close, 20.dp) }
                    if (view.canPut) WideButton("Put here") { actions.put() }
                }
            }
            else -> {
                if (view.task != null) Mini(view.task, view.waiting, actions)
                if (view.tabs.size > 1) TabRow(view, actions)
                Row { for ((sign, name, page) in Mains) Act(sign, name, Modifier.weight(1f), view.page == page) { actions.switchTo(page) } }
            }
        }
    }
}

/** The tabs. Only there when there is more than one. */
@Composable
fun TabRow(
    view: BarView,
    actions: BarActions,
    modifier: Modifier = Modifier,
) = Row(modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) {
    view.tabs.forEachIndexed { i, name ->
        val on = i == view.tab
        Row(Modifier.press { actions.toTab(i) }.height(38.dp).then(if (on) Modifier.pane(RoundedCornerShape(19.dp), 0.22f) else Modifier).padding(start = 14.dp, end = if (on) 4.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(name, 14.sp, if (on) FontWeight.SemiBold else FontWeight.Medium, if (on) White else Soft, lines = 1, modifier = Modifier.widthIn(max = 130.dp))
            if (on) Box(Modifier.pressIcon("Close this tab") { actions.closeTab(i) }.padding(9.dp)) { SignIcon(Sign.Close, 14.dp) }
        }
    }
}

/** What runs, made small: a ring around its picture. */
@Composable
private fun Mini(
    task: Task,
    waiting: Int,
    actions: BarActions,
) = Row(Modifier.press("Show it large", 0.98f) { actions.showTask() }.padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    ThinRing(task.part, 46.dp) { Picture(task.sources[0], Modifier.size(36.dp), 18.dp) }
    Column(Modifier.weight(1f)) {
        Words("${task.doing.now} ${task.what}", 15.sp, FontWeight.SemiBold, lines = 1)
        Words(progressText(task) + if (waiting > 0) ", $waiting waiting" else "", 13.sp, color = Soft, lines = 1)
    }
    if (task.canPause) Box(Modifier.pressIcon(if (task.paused) "Go on" else "Pause") { actions.pause(task, !task.paused) }.padding(11.dp)) { SignIcon(if (task.paused) Sign.Play else Sign.Pause, 22.dp) }
}

fun progressText(task: Task): String {
    val part = task.part?.let { "${(it * 100).toInt()}%" }
    val left = task.secondsLeft?.let { leftText(it) }
    return if (task.paused) "Paused" else listOfNotNull(part, left).joinToString(", ").ifEmpty { "Getting ready" }
}

private fun leftText(seconds: Long): String =
    when {
        seconds < 60 -> "${countText(seconds.toInt(), "second")} left"
        seconds < 3600 -> "${countText(((seconds + 30) / 60).toInt(), "minute")} left"
        else -> "${countText((seconds / 3600).toInt(), "hour")} left"
    }

/** The pages at the side, on tablets. */
@Composable
fun Rail(
    view: BarView,
    actions: BarActions,
    modifier: Modifier = Modifier,
) = Column(modifier.width(92.dp).fillMaxHeight().frosted(RoundedCornerShape(34.dp)).padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    for ((sign, name, page) in Mains) Act(sign, name, Modifier.fillMaxWidth().heightIn(min = 62.dp), view.page == page, 24.dp) { actions.switchTo(page) }
    Box(Modifier.weight(1f))
    if (view.task != null) {
        ThinRing(view.task.part, 58.dp, Modifier.padding(bottom = 8.dp).press("Show what runs") { actions.showTask() }) { Picture(view.task.sources[0], Modifier.size(46.dp), 23.dp) }
    }
}

// ---- what runs, large

@Composable
fun CopyingScreen(
    task: Task?,
    waiting: List<Task>,
    edges: PaddingValues,
    onBack: () -> Unit,
    onPause: (Task, Boolean) -> Unit,
    onStop: (Task) -> Unit,
) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(edges).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Sign.Down, "Make it small", onClick = onBack)
        Words(if (task == null) "Nothing runs" else "${task.doing.now}${if (task.place.isNotEmpty()) " to ${task.place}" else ""}", 17.sp, FontWeight.SemiBold, lines = 1, align = TextAlign.Center, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Box(Modifier.size(44.dp))
    }
    if (task == null) return@Column
    Box(Modifier.padding(vertical = 22.dp).size(250.dp).clip(Blob.Cookie12)) {
        val image = rememberThumb(task.sources[0], 700)
        if (image != null) {
            androidx.compose.foundation.Image(image, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().background(LocalTones.current.accent), contentAlignment = Alignment.Center) { SignIcon(signOf(task.sources[0].kind), 84.dp, LocalTones.current.onAccent) }
        }
    }
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 8.dp)) {
        Words(task.name.ifEmpty { task.what }, 25.sp, FontWeight.ExtraBold, lines = 1)
        Words(if (task.files.second > 1) "File ${task.files.first + 1} of ${task.files.second}" else task.what, 15.sp, color = Soft, lines = 1, modifier = Modifier.padding(bottom = 18.dp))
        ThinBar(task.part)
        Row(Modifier.padding(top = 9.dp, bottom = 20.dp)) {
            Words(if (task.bytes.second > 0) "${sizeText(task.bytes.first)} of ${sizeText(task.bytes.second)}" else "Getting ready", 13.sp, color = Soft, modifier = Modifier.weight(1f))
            Words(progressText(task), 13.sp, color = Soft)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Stop", Modifier.weight(1f), strong = false, sign = Sign.Close) { onStop(task) }
            if (task.canPause) WideButton(if (task.paused) "Go on" else "Pause", Modifier.weight(1.5f), sign = if (task.paused) Sign.Play else Sign.Pause) { onPause(task, !task.paused) }
        }
        if (waiting.isNotEmpty()) {
            Column(Modifier.padding(top = 22.dp).fillMaxWidth().pane(RoundedCornerShape(30.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Title("Up next")
                for (next in waiting.take(5)) {
                    ItemRow(next.sources[0].copy(name = next.what), "${next.doing.now}${if (next.place.isNotEmpty()) " to ${next.place}" else ""}") {
                        Box(Modifier.pressIcon("Take it out") { onStop(next) }.padding(11.dp)) { SignIcon(Sign.Close, 18.dp) }
                    }
                }
            }
        }
    }
}

// ---- menus and questions

class Choice(
    val sign: Sign,
    val text: String,
    val on: Boolean = false,
    /** Leads to another menu. */
    val more: Boolean = false,
    val action: () -> Unit,
)

class Menu(
    val title: String,
    val choices: List<Choice>,
)

@Composable
private fun Sheet(
    onClose: () -> Unit,
    edges: PaddingValues,
    content: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize().background(Color(0x73000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose).imePadding().padding(edges)) {
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(14.dp)
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .frosted(RoundedCornerShape(32.dp))
            // A tap on the sheet itself doesn't close it.
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(18.dp),
    ) { content() }
}

@Composable
fun MenuSheet(
    menu: Menu?,
    edges: PaddingValues,
    onClose: () -> Unit,
) {
    // Still there while it slides away.
    var last by remember { mutableStateOf(menu) }
    if (menu != null) last = menu
    BackHandler(menu != null, onClose)
    AnimatedVisibility(menu != null, enter = fadeIn() + slideInVertically(spring(0.8f, 500f)) { it / 6 }, exit = fadeOut() + slideOutVertically { it / 8 }) {
        val shown = last ?: return@AnimatedVisibility
        Sheet(onClose, edges) {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Words(shown.title, 18.sp, FontWeight.ExtraBold, lines = 1, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
                for (choice in shown.choices) {
                    Row(
                        Modifier
                            .press(depth = 0.98f) {
                                onClose()
                                choice.action()
                            }.fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 6.dp),
                        Arrangement.spacedBy(16.dp),
                        Alignment.CenterVertically,
                    ) {
                        SignIcon(choice.sign, 22.dp)
                        Words(choice.text, 16.sp, lines = 1, modifier = Modifier.weight(1f))
                        if (choice.more) SignIcon(Sign.Next, 16.dp, Soft)
                        if (choice.on) SignIcon(Sign.Check, 20.dp, LocalTones.current.accent)
                    }
                }
            }
        }
    }
}

@Composable
fun AskSheet(
    ask: Ask?,
    edges: PaddingValues,
    onClose: () -> Unit,
) {
    if (ask == null) return
    BackHandler(onBack = onClose)
    Sheet(onClose, edges) {
        when (ask) {
            is Ask.Sheet -> Column(Modifier.verticalScroll(rememberScrollState())) { ask.content(onClose) }
            is Ask.Name -> Field(ask.title, ask.old, ask.button, ask.problem, false, onClose, ask.onDone)
            is Ask.Password -> Field(if (ask.wrong) "That password is wrong" else "Password for ${ask.name}", "", "Open", { if (it.isEmpty()) "" else null }, true, onClose, ask.onDone)
            is Ask.Sure ->
                Column {
                    Words(ask.title, 20.sp, FontWeight.ExtraBold)
                    Words(ask.text, 15.sp, color = Soft, modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WideButton("Cancel", Modifier.weight(1f), strong = false) {
                            onClose()
                            ask.onNo()
                        }
                        WideButton(ask.button, Modifier.weight(1f)) {
                            onClose()
                            ask.onDone()
                        }
                    }
                }
        }
    }
}

@Composable
private fun Field(
    title: String,
    old: String,
    button: String,
    problem: (String) -> String?,
    secret: Boolean,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    // The name is marked without its ending, which seldom changes.
    var value by remember(title, old) { mutableStateOf(TextFieldValue(old, TextRange(0, old.lastIndexOf('.').takeIf { it > 0 } ?: old.length))) }
    var touched by remember(title) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(title) { runCatching { focus.requestFocus() } }
    val wrong = problem(value.text)
    val done = {
        touched = true
        if (wrong == null) {
            onClose()
            onDone(value.text)
        }
    }
    Column {
        Words(title, 20.sp, FontWeight.ExtraBold, lines = 2)
        Box(Modifier.padding(vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0x24FFFFFF)).padding(horizontal = 18.dp, vertical = 15.dp)) {
            BasicTextField(
                value,
                {
                    value = it
                    touched = true
                },
                Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = type(17.sp, FontWeight.SemiBold),
                singleLine = true,
                cursorBrush = SolidColor(LocalTones.current.accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { done() }),
            )
        }
        if (touched && !wrong.isNullOrEmpty()) Words(wrong, 14.sp, color = LocalTones.current.accent, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Cancel", Modifier.weight(1f), strong = false, onClick = onClose)
            WideButton(button, Modifier.weight(1f)) { done() }
        }
    }
}

@Composable
fun Message(
    said: Said?,
    modifier: Modifier = Modifier,
    onClose: () -> Unit = {},
) {
    var last by remember { mutableStateOf(said) }
    if (said != null) last = said
    AnimatedVisibility(said != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        val shown = last ?: return@AnimatedVisibility
        Row(Modifier.padding(horizontal = 24.dp).frosted(RoundedCornerShape(22.dp)).padding(start = 20.dp, end = if (shown.button == null) 20.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(shown.text, 14.sp, FontWeight.SemiBold, lines = 3, align = if (shown.button == null) TextAlign.Center else TextAlign.Unspecified, modifier = Modifier.weight(1f, fill = false).padding(vertical = 13.dp))
            if (shown.button != null) {
                Words(
                    shown.button,
                    14.sp,
                    FontWeight.ExtraBold,
                    LocalTones.current.accent,
                    modifier =
                        Modifier
                            .press {
                                onClose()
                                shown.action()
                            }.padding(horizontal = 14.dp, vertical = 13.dp),
                )
            }
        }
    }
}

// ---- the first time

@Composable
fun WelcomeScreen(
    edges: PaddingValues,
    onAllow: () -> Unit,
) = Column(Modifier.fillMaxSize().padding(edges).padding(28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Bottom) {
        FolderIcon(Violet, null, 74.dp)
        FolderIcon(Coral, null, 112.dp)
        FolderIcon(Teal, null, 74.dp)
    }
    Words("Foldo", 40.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 30.dp))
    Words("Your files, tidy and easy to find. To show and change them, Foldo needs access to all files. Nothing leaves your device unless you send it.", 16.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 28.dp).widthIn(max = 420.dp))
    WideButton("Allow access", onClick = onAllow)
}
