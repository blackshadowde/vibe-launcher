// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import com.blackshadowde.foldo.data.Remote
import com.blackshadowde.foldo.data.Secrets
import com.blackshadowde.foldo.data.Server
import com.blackshadowde.foldo.data.connect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** Connections to other computers. Each is used by one at a time, and made again when it broke. */
class Lines(
    private val onKnown: (Server, String) -> Unit,
) {
    private val open = ConcurrentHashMap<String, Remote>()
    private val gates = ConcurrentHashMap<String, Mutex>()

    suspend fun <T> with(
        server: Server,
        act: (Remote) -> T,
    ): T =
        gates.getOrPut(server.id) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                val old = open[server.id]
                if (old != null) {
                    try {
                        return@withContext act(old)
                    } catch (e: Exception) {
                        // Servers hang up when nobody says anything for a while. Once more with a new connection.
                        drop(server.id)
                        if (e.message == "Stopped") throw e
                    }
                }
                try {
                    val fresh = server.connect(Secrets.open(server.secret)) { onKnown(server, it) }
                    open[server.id] = fresh
                    act(fresh)
                } catch (e: Exception) {
                    drop(server.id)
                    throw said(e, server)
                }
            }
        }

    fun drop(id: String) {
        open.remove(id)?.let { runCatching { it.close() } }
    }
}

/** What went wrong with a connection, for people. */
fun said(
    e: Throwable,
    server: Server,
): Exception {
    val all = generateSequence(e) { it.cause }.take(6).toList()
    return when {
        all.any { it is UnknownHostException } -> java.io.IOException("${server.host} can't be found. Is the name right, and are you in the same network?")
        all.any { it is ConnectException || it is SocketTimeoutException } -> java.io.IOException("${server.host} doesn't answer on port ${server.port}")
        all.any { it.message?.contains("Logon failure", true) == true || it.message?.contains("password is incorrect", true) == true } -> java.io.IOException("The name or the password is wrong")
        e is Exception -> e
        else -> java.io.IOException(e.message)
    }
}
