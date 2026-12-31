// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Something that was done and can be turned around: by the engine with [steps], or by bringing [thrown] back. */
class Change(
    val label: String,
    val steps: String? = null,
    val thrown: List<String> = emptyList(),
    val at: Long = System.currentTimeMillis(),
)

/** What was done, the latest last. */
class Past {
    val done = mutableStateListOf<Change>()
    val undone = mutableStateListOf<Change>()
    var busy by mutableStateOf(false)
        internal set

    fun add(change: Change) {
        done += change
        undone.clear()
        if (done.size > MOST) done.removeAt(0)
    }

    private companion object {
        const val MOST = 60
    }
}
