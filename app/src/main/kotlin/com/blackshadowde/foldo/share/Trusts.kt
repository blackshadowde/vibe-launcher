/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A device whose files are accepted without a question. */
data class Friend(
    val name: String,
    val shape: Shape,
    /** As text, so that two of them can be compared. */
    internal val key: String,
)

/**
 * Who is accepted here without a question, and which devices accept this one. The two are separate:
 * the tablet trusting the phone says nothing about the other way round. A name proves nothing, only
 * the key does, see `Trust` in the engine.
 */
class Trusts internal constructor(
    context: Context,
) {
    private val store: SharedPreferences = context.getSharedPreferences("trusts", Context.MODE_PRIVATE)
    private val trusted = MutableStateFlow(load(ACCEPTED))
    private val trusting = MutableStateFlow(load(ACCEPTING))

    /** Accepted here. */
    val flow: StateFlow<List<Friend>> = trusted

    /** Asked from the threads of the connections. */
    fun senders(): List<ByteArray> = trusted.value.map { bytes(it.key) }

    /** To be shown to receivers. */
    fun receivers(): List<ByteArray> = trusting.value.map { bytes(it.key) }

    /** Whether the device with this name most likely accepts this one. It decides for itself. */
    fun isAcceptedBy(name: String): Boolean = trusting.value.any { it.name == name }

    fun accept(
        name: String,
        shape: Shape,
        key: ByteArray,
    ) = put(trusted, ACCEPTED, Friend(name, shape, text(key)))

    fun acceptedBy(
        name: String,
        shape: Shape,
        key: ByteArray,
    ) = put(trusting, ACCEPTING, Friend(name, shape, text(key)))

    fun forget(friend: Friend) {
        trusted.value = trusted.value.filter { it.key != friend.key }
        save(ACCEPTED, trusted.value)
    }

    private fun put(
        list: MutableStateFlow<List<Friend>>,
        place: String,
        friend: Friend,
    ) {
        // The same device after it was set up again.
        list.value = (list.value.filter { it.name != friend.name } + friend).takeLast(MOST)
        save(place, list.value)
    }

    private fun load(place: String): List<Friend> =
        runCatching {
            val list = JSONArray(store.getString(place, "[]"))
            (0 until list.length()).map { i ->
                val o = list.getJSONObject(i)
                Friend(o.getString("name"), Shape.entries.getOrElse(o.getInt("shape")) { Shape.Phone }, o.getString("key"))
            }
        }.getOrDefault(emptyList())

    private fun save(
        place: String,
        friends: List<Friend>,
    ) {
        val list = JSONArray()
        friends.forEach { list.put(JSONObject().put("name", it.name).put("shape", it.shape.ordinal).put("key", it.key)) }
        store.edit().putString(place, list.toString()).apply()
    }

    private companion object {
        const val ACCEPTED = "accepted"
        const val ACCEPTING = "accepting"
        const val MOST = 16

        fun text(key: ByteArray): String = Base64.encodeToString(key, Base64.NO_WRAP)

        fun bytes(key: String): ByteArray = Base64.decode(key, Base64.NO_WRAP)
    }
}
