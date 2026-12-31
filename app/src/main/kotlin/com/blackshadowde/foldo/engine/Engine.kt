// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** The engine, written in Rust: engine/bridge. */
internal object Native {
    init {
        System.loadLibrary("foldo")
    }

    @JvmStatic
    external fun call(
        id: Long,
        what: String,
        args: String,
    ): String

    @JvmStatic
    external fun bytes(
        what: String,
        args: String,
    ): ByteArray

    @JvmStatic
    external fun progress(id: Long): String

    @JvmStatic
    external fun steer(
        id: Long,
        what: String,
    )
}

/** The archive wants a password, or the one that was given is [wrong]. */
class Locked(
    val wrong: Boolean,
) : Exception(if (wrong) "The password is wrong" else "This archive has a password")

class EngineProblem(
    message: String,
) : Exception(message)

/** One piece of work, with a number under which the engine knows it. */
class Job internal constructor(
    private val id: Long,
) {
    suspend fun run(
        what: String,
        args: JSONObject,
    ): JSONObject =
        coroutineScope {
            val work = async(Dispatchers.IO) { Native.call(id, what, args.toString()) }
            val answer =
                try {
                    JSONObject(work.await())
                } catch (e: CancellationException) {
                    cancel()
                    throw e
                }
            answer.optJSONObject("ok") ?: throw answer.problem()
        }

    fun progress(): JSONObject = JSONObject(Native.progress(id))

    fun cancel() = Native.steer(id, "cancel")

    fun pause(on: Boolean) = Native.steer(id, if (on) "pause" else "go")

    fun forget() = Native.steer(id, "forget")

    private fun JSONObject.problem(): Exception =
        if (isNull("locked")) EngineProblem(optString("error", "That didn't work")) else Locked(optString("locked") == "wrong")
}

object Engine {
    private val ids = AtomicLong(1)

    fun start(cache: File) {
        Native.call(0, "init", json("cache" to cache.path).toString())
    }

    fun job() = Job(ids.getAndIncrement())

    /** For work nobody watches. */
    suspend fun run(
        what: String,
        vararg args: Pair<String, Any?>,
    ): JSONObject {
        val job = job()
        try {
            return job.run(what, json(*args))
        } finally {
            job.forget()
        }
    }

    /** Pictures and the like, which would be too large as text. */
    suspend fun bytes(
        what: String,
        vararg args: Pair<String, Any?>,
    ): ByteArray =
        withContext(Dispatchers.IO) {
            val all = Native.bytes(what, json(*args).toString())
            if (all.firstOrNull() != 1.toByte()) throw EngineProblem(String(all, 1, (all.size - 1).coerceAtLeast(0)))
            all.copyOfRange(1, all.size)
        }
}

fun json(vararg all: Pair<String, Any?>): JSONObject =
    JSONObject().apply {
        for ((key, value) in all) put(key, if (value is Collection<*>) JSONArray(value) else value)
    }

fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else List(length()) { getJSONObject(it) }

fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { getString(it) }

fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else List(length()) { getInt(it) }

/** A text that may be missing. */
fun JSONObject.words(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
