// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.app.Application
import com.blackshadowde.foldo.data.item
import dev.bluehouse.bada.protocol.connection.InboundConnection
import dev.bluehouse.bada.protocol.connection.InboundConnectionState
import dev.bluehouse.bada.protocol.connection.InboundResult
import dev.bluehouse.bada.protocol.connection.OutboundConnection
import dev.bluehouse.bada.protocol.connection.OutboundResult
import dev.bluehouse.bada.protocol.endpoint.DeviceType
import dev.bluehouse.bada.protocol.endpoint.EndpointInfo
import dev.bluehouse.bada.protocol.medium.Medium
import dev.bluehouse.bada.protocol.transport.asConnectedTransport
import dev.bluehouse.bada.service.downloads.DownloadsWriterFactory
import dev.bluehouse.bada.service.downloads.SaveFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.random.Random

/** Real transfers from one end to the other, with files on a disk. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ShareTest {
    @get:Rule
    val room = TemporaryFolder()

    private fun send(
        what: List<File>,
        into: File,
        accept: Boolean = true,
    ): Pair<OutboundResult, InboundResult> =
        runBlocking(Dispatchers.IO) {
            withTimeout(60_000) {
                SaveFolder.where = { into }
                val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
                val client = Socket(server.inetAddress, server.localPort)
                val accepted = server.accept()
                server.close()
                val inbound = InboundConnection(accepted.asConnectedTransport(Medium.WIFI_LAN))
                val info = EndpointInfo(version = 1, hidden = false, deviceType = DeviceType.TABLET, reserved = false, metadata = ByteArray(EndpointInfo.METADATA_LEN), deviceName = "MatePad")
                val outbound = OutboundConnection(transport = client.asConnectedTransport(Medium.WIFI_LAN), endpointInfo = info.serialize())
                coroutineScope {
                    val sending = async { outbound.run(sourcesOf(what.map { it.item() }, "MatePad", "secret")) }
                    val answer =
                        launch {
                            inbound.state.first { it is InboundConnectionState.WaitingForUserConsent }
                            assertEquals(DeviceType.TABLET, inbound.senderType)
                            inbound.submitUserConsent(accept)
                        }
                    val got = inbound.run(DownloadsWriterFactory.create(RuntimeEnvironment.getApplication()))
                    answer.cancel()
                    sending.await() to got
                }
            }
        }

    @Test
    fun foldersKeepTheirShapeAndNothingIsReplaced() {
        val trip = room.newFolder("Trip")
        val film = Random(1).nextBytes(7_000_000)
        File(trip, "film.mp4").writeBytes(film)
        File(trip, "day one/notes").mkdirs()
        File(trip, "day one/notes/a.txt").writeText("first")
        val lone = room.newFile("plan.pdf").apply { writeText("new plan") }
        val into = room.newFolder("Received")
        File(into, "plan.pdf").writeText("old plan")

        val (sent, got) = send(listOf(trip, lone), into)
        assertEquals(OutboundResult.Completed, sent)
        assertTrue("$got", got is InboundResult.Completed)
        assertArrayEquals(film, File(into, "Trip/film.mp4").readBytes())
        assertEquals("first", File(into, "Trip/day one/notes/a.txt").readText())
        assertEquals("old plan", File(into, "plan.pdf").readText())
        assertEquals("new plan", File(into, "plan (2).pdf").readText())
        assertEquals(emptyList<String>(), into.walk().filter { it.name.endsWith(".part") }.map { it.name }.toList())
    }

    @Test
    fun nothingIsSavedAfterANo() {
        val into = room.newFolder("Received")
        val (sent, _) = send(listOf(room.newFile("a.txt").apply { writeText("x") }), into, accept = false)
        assertTrue("$sent", sent is OutboundResult.Rejected)
        assertEquals(0, into.list()!!.size)
    }
}
