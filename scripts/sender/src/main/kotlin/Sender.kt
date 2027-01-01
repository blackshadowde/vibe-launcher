// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

import dev.bluehouse.bada.protocol.connection.FileSource
import dev.bluehouse.bada.protocol.connection.OutboundConnection
import dev.bluehouse.bada.protocol.connection.OutboundConnectionState
import dev.bluehouse.bada.protocol.endpoint.DeviceType
import dev.bluehouse.bada.protocol.endpoint.EndpointInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import kotlin.random.Random

/** Sends files to a port of this computer, behind which the virtual phone listens. */
fun main(args: Array<String>) =
    runBlocking(Dispatchers.IO) {
        val info = EndpointInfo(version = 1, hidden = false, deviceType = DeviceType.TABLET, reserved = false, metadata = Random.nextBytes(EndpointInfo.METADATA_LEN), deviceName = "Test tablet")
        val files = args.drop(1).map(::File).map { FileSource(it.name, it.length(), if (it.extension == "jpg") "image/jpeg" else "application/octet-stream", it.lastModified(), Random.nextLong(1, Long.MAX_VALUE), open = { FileInputStream(it).channel }) }
        val connection = OutboundConnection(targetAddress = InetAddress.getLoopbackAddress(), port = args[0].toInt(), endpointInfo = info.serialize(), logger = { System.err.println(it) })
        val watch = launch { connection.state.collect { if (it is OutboundConnectionState.AwaitingRemoteAcceptance) println("CODE ${it.pin}") } }
        val result = withTimeout(120_000) { connection.run(files) }
        watch.cancel()
        println("RESULT $result")
    }
