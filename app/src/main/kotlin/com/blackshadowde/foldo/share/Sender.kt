/*
 * Copyright 2026 Bada contributors, 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

import android.annotation.SuppressLint
import android.app.Application
import android.os.PowerManager
import android.os.SystemClock
import com.blackshadowde.foldo.data.Item
import dev.bluehouse.bada.discovery.NearbyPeer
import dev.bluehouse.bada.discovery.NearbyPeerDiscovery
import dev.bluehouse.bada.discovery.NearbyPeerEvent
import dev.bluehouse.bada.discovery.NearbyPeerRoute
import dev.bluehouse.bada.discovery.ble.Asking
import dev.bluehouse.bada.discovery.ble.BleAdvertiseHandle
import dev.bluehouse.bada.discovery.ble.BleAdvertiser
import dev.bluehouse.bada.discovery.bootstrap.BleGattInitialControlClient
import dev.bluehouse.bada.discovery.bootstrap.BleGattInitialControlServer
import dev.bluehouse.bada.discovery.bootstrap.BleL2capInitialControlClient
import dev.bluehouse.bada.discovery.bootstrap.BluetoothClassicBootstrapClient
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import dev.bluehouse.bada.discovery.medium.MediumRegistries
import dev.bluehouse.bada.discovery.wifi.AndroidWifiCapabilities
import dev.bluehouse.bada.protocol.connection.CancelCause
import dev.bluehouse.bada.protocol.connection.FileSource
import dev.bluehouse.bada.protocol.connection.OutboundConnection
import dev.bluehouse.bada.protocol.connection.OutboundConnectionState
import dev.bluehouse.bada.protocol.connection.OutboundResult
import dev.bluehouse.bada.protocol.connection.TextSource
import dev.bluehouse.bada.protocol.endpoint.DeviceType
import dev.bluehouse.bada.protocol.endpoint.EndpointInfo
import dev.bluehouse.bada.protocol.medium.Medium
import dev.bluehouse.bada.protocol.transport.ConnectedTransport
import dev.bluehouse.bada.service.receiver.AdvertisedDeviceNames
import dev.bluehouse.bada.service.receiver.OutboundSessionActiveHolder
import dev.bluehouse.bada.service.receiver.ReceiverAdvertisementStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.NetworkInterface
import java.security.SecureRandom

enum class Shape { Phone, Tablet, Laptop }

/** A device that can be sent to. */
data class Peer(
    val id: String,
    val name: String,
    val shape: Shape,
    /** It has chosen something itself, and has to be asked to receive first. */
    val chooses: Boolean = false,
)

sealed interface Sending {
    data object Idle : Sending

    sealed interface Busy : Sending {
        val to: Peer
    }

    data class Connecting(
        override val to: Peer,
    ) : Busy

    /** The other side is asked. Both show the same [code]. */
    data class Asking(
        override val to: Peer,
        val code: String,
    ) : Busy

    data class Moving(
        override val to: Peer,
        val done: Long,
        val total: Long,
        val secondsLeft: Long?,
        /** The connection broke, and it goes on by itself as soon as the other device is back. */
        val waiting: Boolean = false,
        /** The direct Wi-Fi didn't come up. */
        val overBluetooth: Boolean = false,
    ) : Busy

    sealed interface Over : Sending {
        val to: Peer
    }

    data class Sent(
        override val to: Peer,
        val total: Long,
        val seconds: Long,
    ) : Over

    data class Declined(
        override val to: Peer,
        /** The other device said no by itself, before anybody could have answered. */
        val byItself: Boolean,
    ) : Over

    data class Stopped(
        override val to: Peer,
        val here: Boolean,
        /** Next time it goes on from where it was. */
        val kept: Boolean = false,
    ) : Over

    data class Failed(
        override val to: Peer,
        val connected: Boolean,
        /** Next time it goes on from where it was. */
        val kept: Boolean = false,
        val why: Why = Why.Unknown,
    ) : Over

    enum class Why {
        Unknown,

        /** The Wi-Fi here is off, and there is no common network either. */
        WifiOff,

        /** Both found each other over Bluetooth, but the direct Wi-Fi between them didn't come up. */
        NoDirect,
    }
}

/**
 * Finds devices and sends to them. It belongs to the application and not to a screen, so that a
 * transfer goes on when the app is left.
 *
 * This device can't be announced and search the network at the same time: some phones mix the two up,
 * and some receivers then refuse the connection. So it is visible while nothing is chosen, and
 * searches as soon as something is.
 */
@SuppressLint("MissingPermission")
class Sender(
    private val app: Application,
    private val scope: CoroutineScope,
    private val load: suspend (List<Item>, Peer) -> Pair<List<FileSource>, List<TextSource>>,
    private val onOver: (Sending.Over, List<Item>) -> Unit,
    /** Keys to show to receivers that trust this device. */
    private val trustKeys: () -> List<ByteArray> = { emptyList() },
    /** A receiver trusts this device from now on. */
    private val onTrusted: (Peer, ByteArray) -> Unit = { _, _ -> },
    /** Whether the device with this name accepts files from here without a question. */
    private val isTrusted: (String) -> Boolean = { false },
    /** Another device sends first, by its name if that is known. */
    private val onGiveWay: (String?) -> Unit = {},
) {
    private val calls = Calls(app, ::called)

    /** What is said over Bluetooth, for [Knock] as well. */
    internal fun voice(): Calls = calls

    /** Set by the app: somebody was knocked. */
    internal var onKnocked: (Call.Knocked, Int) -> Unit = { _, _ -> }
    private val found = LinkedHashMap<String, Known>()
    private val shown = MutableStateFlow<List<Peer>>(emptyList())
    private val current = MutableStateFlow<Sending>(Sending.Idle)
    private val network = MutableStateFlow(false)

    /** Devices around, in the order in which they turned up. */
    val devices: StateFlow<List<Peer>> = shown
    val state: StateFlow<Sending> = current

    private class Known(
        var peer: NearbyPeer,
        var heardAt: Long,
    ) {
        val rssi: Int? get() = peer.bleAdvertisement?.rssi
    }

    /** Devices that have chosen something themselves, by their mark, and when they last said so. */
    private val choosers = HashMap<String, Long>()
    private val names = Names(app)

    private var searching: Job? = null
    private var preparing: Job? = null
    private var transfer: Job? = null
    private var ready = false
    private var ownId = OutboundConnection.generateEndpointId()
    private var ownInfo: EndpointInfo? = null
    private var pulse: BleAdvertiseHandle? = null
    private var server: BleGattInitialControlServer? = null
    private var active: OutboundConnection? = null
    private var stopConnecting: (() -> Unit)? = null
    private var stoppedHere = false

    /** For the problem report. */
    private var noted = ""

    /** The other side has said that it keeps what arrives, and something has arrived. */
    private var canGoOn = false

    /** The last thing that was seen of the transfer, to show it while the connection is gone. */
    private var lastMoving: Sending.Moving? = null
    private var goingOn = false

    /** Something is chosen, whether it can be sent right now or not. */
    private var wants = false

    /** A screen that shows devices is open. */
    private var watching = false
    private var closing: Job? = null

    /** Something is chosen here, but another device sends first. */
    private var yielding: Job? = null

    /** The mark of the device that was asked to receive first. */
    private var asking: String? = null

    /** Something is coming in. */
    var receiving = false

    /** Something is chosen, and it could be sent now. */
    val isReady: Boolean get() = wants && yielding?.isActive != true

    /**
     * Searches for as long as a screen that shows devices is open, and a little longer: choosing a
     * file in another app and coming back must not start it anew, because Android only allows a few starts.
     */
    fun search(
        on: Boolean,
        atOnce: Boolean = false,
    ) {
        watching = on
        closing?.cancel()
        if (!on) {
            if (current.value !is Sending.Busy) setReady(false)
            if (atOnce) return endSearch()
            closing =
                scope.launch {
                    delay(LINGER_MILLIS)
                    endSearch()
                }
            return
        }
        tell()
        if (searching?.isActive == true) return
        searching =
            scope.launch {
                launch {
                    while (isActive) {
                        delay(FORGET_CHECK_MILLIS)
                        forgetSilent()
                    }
                }
                NearbyPeerDiscovery.switchable(app, network).browse().collect { event ->
                    when (event) {
                        is NearbyPeerEvent.Resolved -> hear(event.peer)
                        is NearbyPeerEvent.Lost -> found.remove(event.stableId)
                    }
                    show()
                }
            }
    }

    private fun endSearch() {
        searching?.cancel()
        searching = null
    }

    /** Something is chosen, or nothing is any more. */
    fun setReady(on: Boolean) {
        wants = on
        if (!on || yielding?.isActive != true) turn(on)
        tell()
    }

    /** Others learn that this device is there, although it can't be seen while something is chosen. */
    private fun tell() = calls.keepSaying(if (isReady && watching && current.value !is Sending.Busy) Call.Chooses(own()) else null)

    private fun own(): String = hex(markOf(AdvertisedDeviceNames.resolve(app)))

    private fun turn(
        on: Boolean,
        atOnce: Boolean = false,
    ) {
        if (ready == on) return
        ready = on
        val before = preparing
        preparing =
            scope.launch {
                before?.cancelAndJoin()
                if (on) {
                    OutboundSessionActiveHolder.setOutboundSessionActive(true)
                    ReceiverAdvertisementStateHolder.awaitNotAdvertising()
                    network.value = true
                    announceSender()
                } else {
                    // Choosing and clearing quickly must not switch everything back and forth.
                    if (!atOnce) delay(SETTLE_MILLIS)
                    network.value = false
                    silence()
                    OutboundSessionActiveHolder.setOutboundSessionActive(false)
                }
            }
    }

    /**
     * Lets another device send first, although something is chosen here. It stays chosen, and this
     * device is back to sending as soon as that is over, or when nothing comes.
     */
    fun giveWay(to: String?): Boolean {
        if (!isReady || current.value is Sending.Busy) return false
        log("gives way")
        yielding =
            scope.launch {
                turn(on = false, atOnce = true)
                val end = SystemClock.elapsedRealtime() + GIVE_WAY_MILLIS
                var came = false
                while (receiving || (!came && SystemClock.elapsedRealtime() < end)) {
                    came = came || receiving
                    delay(200)
                }
                yielding = null
                if (wants) turn(on = true)
                tell()
            }
        tell()
        onGiveWay(to?.let(names::of)?.name)
        return true
    }

    private fun called(
        call: Call,
        rssi: Int,
    ) {
        when (call) {
            is Call.Knocked -> onKnocked(call, rssi)
            is Call.Chooses -> {
                val new = choosers.put(call.who, SystemClock.elapsedRealtime()) == null
                if (new) show()
            }
            is Call.Please -> if (call.whom == own()) asked(call.by)
        }
    }

    /** Another device wants to send to this one, although something is chosen here. */
    private fun asked(by: String) {
        val mine = asking
        if (mine != null && mine.startsWith(by)) {
            // Both have tapped each other. Both know both marks, so both come to the same answer.
            if (own() > mine) return
            val to = (current.value as? Sending.Busy)?.to ?: return
            asking = null
            calls.hush()
            transfer?.cancel()
            current.value = Sending.Stopped(to, here = true)
        }
        giveWay(names.starting(by))
    }

    private fun isChoosing(name: String): Boolean {
        val said = choosers[hex(markOf(name))] ?: return false
        if (SystemClock.elapsedRealtime() - said > CHOOSES_MILLIS) return false
        return found.values.none { it.peer.displayName() == name && it.heardAt > said }
    }

    /** Asks a device that has chosen something itself to receive first, and waits until it can be seen. */
    private suspend fun askFor(to: Peer): NearbyPeer? {
        val began = SystemClock.elapsedRealtime()
        val mark = hex(markOf(to.name))
        asking = mark
        log("asks the other one to receive first")
        calls.say(Call.Please(mark, own()), ASK_MILLIS)
        return try {
            withTimeoutOrNull(ASK_MILLIS) {
                var there: NearbyPeer? = null
                while (there == null) {
                    delay(150)
                    there = found.values.firstOrNull { it.peer.displayName() == to.name && it.heardAt > began }?.peer
                }
                there
            }
        } finally {
            asking = null
            calls.hush()
        }
    }

    /** The trusted device that touches this one, judged by how loud it is. */
    fun touching(): Peer? {
        val fresh = SystemClock.elapsedRealtime() - LOUD_MILLIS
        return found.values
            .filter { it.heardAt > fresh && (it.rssi ?: -127) >= TOUCHING && isTrusted(it.peer.displayName()) }
            .map { it.peer.nearby() }
            .distinctBy { it.name }
            .singleOrNull()
    }

    fun shapeOf(name: String): Shape? = names.of(hex(markOf(name)))?.shape

    fun send(
        to: Peer,
        picks: List<Item>,
    ) {
        if (current.value is Sending.Busy || picks.isEmpty()) return
        val busy = to.chooses || isChoosing(to.name)
        val known = found[to.id]?.peer ?: found.values.firstOrNull { it.peer.displayName() == to.name }?.peer
        if (known == null && !busy) return
        yielding?.cancel()
        yielding = null
        wants = true
        turn(on = true)
        stoppedHere = false
        canGoOn = false
        lastMoving = null
        goingOn = false
        current.value = Sending.Connecting(to)
        tell()
        val lock =
            runCatching {
                app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "foldo:send").apply {
                    setReferenceCounted(false)
                    acquire(AWAKE_MILLIS)
                }
            }.getOrNull()
        transfer =
            scope.launch {
                val began = SystemClock.elapsedRealtime()
                val over =
                    try {
                        val (files, texts) = load(picks, to)
                        if (files.isEmpty() && texts.isEmpty()) {
                            Sending.Failed(to, connected = false)
                        } else {
                            preparing?.join()
                            val peer = if (busy) askFor(to) else known
                            network.value = false
                            if (peer == null) Sending.Failed(to, connected = false) else goOn(to, peer, files, texts, began, run(to, peer, files, texts, began))
                        }
                    } catch (e: CancellationException) {
                        if (!stoppedHere) {
                            runCatching { lock?.release() }
                            throw e
                        }
                        Sending.Stopped(to, here = true, kept = canGoOn)
                    } catch (e: Exception) {
                        DiagnosticLog.w(TAG, "send: ${e::class.simpleName}: ${e.message}", e)
                        Sending.Failed(to, connected = false)
                    }
                active = null
                stopConnecting = null
                Asking.paused = false
                runCatching { lock?.release() }
                withContext(kotlinx.coroutines.NonCancellable) {
                    current.value = over
                    onOver(over, picks)
                    tell()
                    if (!watching) {
                        setReady(false)
                    } else {
                        network.value = ready
                        // The signal went silent when the other side was asked. Without it many devices don't show themselves again.
                        if (ready && pulse == null) announceSender()
                    }
                }
            }
    }

    fun stop() {
        if (current.value !is Sending.Busy) return
        stoppedHere = true
        val connection = active
        if (connection != null) {
            connection.cancel()
        } else {
            stopConnecting?.invoke()
            transfer?.cancel()
        }
    }

    /** The result was seen. */
    fun clear() {
        if (current.value is Sending.Over) current.value = Sending.Idle
    }

    // ---- who is around

    private fun hear(peer: NearbyPeer) {
        val connectable = SendBootstrapPlan.resolve(peer).isConnectable
        val self = peer.lanEndpoint?.addresses?.any { it.hostAddress in ownAddresses() } == true
        if (!connectable || self) {
            found.remove(peer.stableId)
            return
        }
        val now = SystemClock.elapsedRealtime()
        peer.nearby().let { if (it.name != UNNAMED) names.keep(it) }
        found[peer.stableId]?.let {
            it.peer = peer
            it.heardAt = now
        } ?: found.put(peer.stableId, Known(peer, now))
    }

    /** Bluetooth never says goodbye. A device that has been silent for a while is gone. */
    private fun forgetSilent() {
        val limit = SystemClock.elapsedRealtime() - SILENT_MILLIS
        val gone = found.filterValues { it.peer.lanEndpoint == null && it.heardAt < limit }.keys.toList()
        val quiet = SystemClock.elapsedRealtime() - CHOOSES_MILLIS
        val done = choosers.values.removeAll { it < quiet }
        if (gone.isEmpty() && !done) return
        gone.forEach(found::remove)
        show()
    }

    private fun show() {
        // The same device can turn up twice, over Bluetooth and over the network, until its ids are matched.
        val list =
            found.values
                .groupBy { it.peer.displayName() }
                .map { (_, same) -> same.firstOrNull { it.peer.lanEndpoint != null } ?: same.first() }
                .map { it.peer.nearby() }
                .map { if (isChoosing(it.name)) it.copy(chooses = true) else it }
                .toMutableList()
        // They can't be seen, but they have said that they are there.
        choosers.keys.mapNotNull(names::of).filter { c -> isChoosing(c.name) && list.none { it.name == c.name } }.forEach { list += it.copy(chooses = true) }
        // It keeps its id for as long as it is sent to, although it is found under another one now.
        (current.value as? Sending.Busy)?.to?.takeIf { it.id.startsWith(Names.ID) }?.let { to ->
            val at = list.indexOfFirst { it.name == to.name }
            if (at >= 0) list[at] = list[at].copy(id = to.id, chooses = false)
        }
        // A device keeps its place for as long as it is there.
        val order = shown.value.map { it.name }
        val now = found.values.joinToString { known -> "${known.peer.displayName()} by ${SendBootstrapPlan.viableRoutes(known.peer).joinToString("+") { it::class.simpleName.orEmpty() }}" }
        if (now != noted) log("around: $now")
        noted = now
        shown.value = list.sortedBy { order.indexOf(it.name).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    private fun NearbyPeer.nearby(): Peer {
        val type = endpointInfo?.deviceType ?: DeviceType.UNKNOWN
        val named = !endpointInfo?.deviceName.isNullOrBlank() || !bleAdvertisement?.displayName.isNullOrBlank()
        return Peer(
            id = stableId,
            name = if (named) displayName() else UNNAMED,
            shape =
                when (type) {
                    DeviceType.TABLET, DeviceType.FOLDABLE -> Shape.Tablet
                    DeviceType.LAPTOP -> Shape.Laptop
                    else -> Shape.Phone
                },
        )
    }

    private fun ownAddresses(): Set<String?> =
        runCatching {
            NetworkInterface
                .getNetworkInterfaces()
                .asSequence()
                .flatMap { it.inetAddresses.asSequence() }
                .map { it.hostAddress }
                .toSet()
        }.getOrDefault(emptySet())

    // ---- being there as a sender

    private fun identity(): EndpointInfo =
        EndpointInfo(
            version = 1,
            hidden = false,
            deviceType = AdvertisedDeviceNames.deviceType(app),
            reserved = false,
            metadata = ByteArray(EndpointInfo.METADATA_LEN).also { SecureRandom().nextBytes(it) },
            deviceName = AdvertisedDeviceNames.resolve(app),
        )

    private suspend fun announceSender() {
        silence()
        ownId = OutboundConnection.generateEndpointId()
        val info = identity()
        ownInfo = info
        pulse = runCatching { BleAdvertiser(app, ownId).start() }.getOrNull()
        val gatt = BleGattInitialControlServer(context = app, endpointIdProvider = { ownId.toByteArray(Charsets.US_ASCII) })
        server = gatt
        // Waits for Bluetooth, so not on the thread of the screen.
        val started =
            withContext(Dispatchers.IO) {
                runCatching { gatt.start(info) { transport -> runCatching { transport.close() } } }.getOrDefault(false)
            }
        log("sender: id=$ownId pulse=${pulse != null} gatt=$started")
    }

    private fun silence() {
        pulse?.close()
        pulse = null
        server?.stop()
        server = null
    }

    // ---- the transfer

    private suspend fun run(
        to: Peer,
        peer: NearbyPeer,
        files: List<FileSource>,
        texts: List<TextSource>,
        began: Long,
    ): Sending.Over {
        log("wifi: ${WifiState.describe(app)}")
        var last: Attempt = Attempt(OutboundResult.Failed("no usable initial route"), null, false)
        val tried = HashSet<NearbyPeerRoute>()
        while (tried.size < MOST_ATTEMPTS) {
            // The Bluetooth address of a device changes every now and then, so always the latest one.
            val now = found[to.id]?.peer ?: peer
            val route = SendBootstrapPlan.viableRoutes(now).firstOrNull { it !in tried } ?: break
            tried += route
            log("attempt ${tried.size}: ${SendBootstrapPlan.forRoute(now, route).subtitle}")
            last = attempt(to, route, files, texts)
            val failed = last.result as? OutboundResult.Failed ?: break
            if (LanReresolvePolicy.shouldReresolveLan(route, failed.reason)) {
                // The other device may have got a new address since it was found.
                findAgain(now)?.let { fresh -> last = attempt(to, fresh, files, texts) }
            }
            val again = last.result as? OutboundResult.Failed ?: break
            log("failed: ${again.reason}")
            // As long as nobody was asked on the other side, the next way can still be tried.
            if (last.connected && !SendBootstrapRetryPolicy.isRetryableBootstrapFailure(again.reason)) break
            if (stoppedHere) break
        }
        val total = files.sumOf { it.size } + texts.sumOf { it.size }
        return when (val result = last.result) {
            OutboundResult.Completed -> {
                val start = last.movingSince ?: began
                Sending.Sent(to, total, ((SystemClock.elapsedRealtime() - start + 500) / 1000).coerceAtLeast(1))
            }
            is OutboundResult.Rejected -> Sending.Declined(to, byItself = false)
            is OutboundResult.Cancelled -> {
                val waited = result.awaitingAcceptanceMillis
                when {
                    result.cause == CancelCause.LOCAL -> Sending.Stopped(to, here = true)
                    waited == null -> Sending.Stopped(to, here = false)
                    else -> Sending.Declined(to, byItself = waited <= BY_ITSELF_MILLIS)
                }
            }
            is OutboundResult.Failed -> if (stoppedHere) Sending.Stopped(to, here = true) else Sending.Failed(to, last.connected, why = why(result.reason))
        }
    }

    private fun why(reason: String): Sending.Why =
        when {
            !DIRECT.containsMatchIn(reason) -> Sending.Why.Unknown
            WifiState.isOff(app) -> Sending.Why.WifiOff
            else -> Sending.Why.NoDirect
        }

    /** After a break: looks for the device again for a while and goes on where the files broke off. */
    private suspend fun goOn(
        to: Peer,
        peer: NearbyPeer,
        files: List<FileSource>,
        texts: List<TextSource>,
        began: Long,
        first: Sending.Over,
    ): Sending.Over {
        var over = first
        for (pause in PAUSES) {
            if (over !is Sending.Failed || !canGoOn || stoppedHere) break
            goingOn = true
            current.value = lastMoving?.copy(secondsLeft = null, waiting = true) ?: Sending.Connecting(to)
            log("goes on in $pause ms")
            // The other device only shows itself in the network when it hears that somebody is looking.
            announceSender()
            network.value = true
            delay(pause)
            network.value = false
            val again = found[to.id]?.peer ?: found.values.firstOrNull { it.peer.displayName() == to.name }?.peer ?: peer
            over = run(to, again, files, texts, began)
        }
        return when {
            over is Sending.Failed && canGoOn -> over.copy(connected = true, kept = true)
            over is Sending.Stopped -> over.copy(kept = canGoOn)
            else -> over
        }
    }

    private class Attempt(
        val result: OutboundResult,
        val movingSince: Long?,
        val connected: Boolean,
    )

    private suspend fun attempt(
        to: Peer,
        route: NearbyPeerRoute,
        files: List<FileSource>,
        texts: List<TextSource>,
    ): Attempt {
        val connection =
            open(route) ?: return Attempt(OutboundResult.Failed("Initial connect failed: bootstrap route unavailable"), null, false)
        connection.trustKeys = trustKeys()
        active = connection
        Asking.paused = true
        var movingSince: Long? = null
        var connected = false
        var quick: QuickBluetooth? = null
        val watcher =
            scope.launch {
                connection.state.collectLatest { s ->
                    when (s) {
                        is OutboundConnectionState.AwaitingRemoteAcceptance -> {
                            connected = true
                            pulse?.close()
                            pulse = null
                            // Usually the other side doesn't ask a second time, and then this isn't seen.
                            if (goingOn || isTrusted(to.name)) delay(1_500)
                            current.value = Sending.Asking(to, s.pin)
                        }
                        is OutboundConnectionState.Sending -> {
                            connected = true
                            if (movingSince == null) movingSince = SystemClock.elapsedRealtime()
                            val slow = connection.activeMedium.value in BLUETOOTH
                            if (slow && quick == null) quick = route.bleAddress()?.let { QuickBluetooth(app, it) }
                            val moving = Sending.Moving(to, s.progress.bytesTransferred, s.progress.totalSize, s.progress.etaSeconds, overBluetooth = slow)
                            // Texts and files without a name for later always start again.
                            if (moving.done >= (lastMoving?.done ?: 0)) lastMoving = moving
                            current.value = moving
                        }
                        else -> Unit
                    }
                }
            }
        val result =
            try {
                connection.run(files, texts)
            } finally {
                watcher.cancel()
                quick?.close()
                active = null
                Asking.paused = false
            }
        connection.newTrustKey?.let { onTrusted(to, it) }
        if (connection.peerKeepsParts && movingSince != null && files.any { it.partKey.isNotEmpty() }) canGoOn = true
        log("result: $result over ${connection.activeMedium.value}")
        return Attempt(result, movingSince, connected)
    }

    private fun NearbyPeerRoute.bleAddress(): String? =
        when (this) {
            is NearbyPeerRoute.BleL2cap -> macAddress
            is NearbyPeerRoute.BleGatt -> macAddress
            else -> null
        }

    private suspend fun open(route: NearbyPeerRoute): OutboundConnection? {
        val info = (ownInfo ?: identity().also { ownInfo = it }).serialize()
        val registry = MediumRegistries.defaultForContext(app)
        val wifi = AndroidWifiCapabilities.read(app)

        fun over(transport: ConnectedTransport): OutboundConnection =
            OutboundConnection(
                transport = transport,
                endpointId = ownId,
                endpointInfo = info,
                qrSigningKey = null,
                mediumRegistry = registry,
                logger = ::log,
                wifiCapabilities = wifi,
            )
        return when (route) {
            is NearbyPeerRoute.Lan ->
                OutboundConnection(
                    targetAddress = route.address,
                    port = route.port,
                    endpointId = ownId,
                    endpointInfo = info,
                    useNearbyMultiplexInitialTransport = false,
                    qrSigningKey = null,
                    mediumRegistry = registry,
                    logger = ::log,
                    wifiCapabilities = wifi,
                    newSocket = { WifiState.socketTo(app, route.address) },
                )
            is NearbyPeerRoute.BleL2cap -> {
                val client = BleL2capInitialControlClient(app)
                stopConnecting = client::cancelPendingConnect
                client.connect(route.macAddress, route.psm)?.let(::over)
            }
            is NearbyPeerRoute.BleGatt -> {
                val client = BleGattInitialControlClient(app)
                stopConnecting = client::cancelPendingConnect
                client.connect(route.macAddress)?.let(::over)
            }
            // Only to say hello. The files then take the direct Wi-Fi, if there is any.
            is NearbyPeerRoute.BluetoothClassic -> {
                val client = BluetoothClassicBootstrapClient(app)
                stopConnecting = client::cancelPendingConnect
                client.connect(route.macAddress)?.let(::over)
            }
        }
    }

    private suspend fun findAgain(peer: NearbyPeer): NearbyPeerRoute.Lan? {
        val match =
            withTimeoutOrNull(LanReresolvePolicy.DEFAULT_TIMEOUT_MILLIS) {
                NearbyPeerDiscovery(app).browse().firstOrNull { event ->
                    event is NearbyPeerEvent.Resolved && sameDevice(event.peer, peer) && lanRoute(event.peer) != null
                } as? NearbyPeerEvent.Resolved
            }
        return match?.peer?.let(::lanRoute)
    }

    private fun lanRoute(peer: NearbyPeer): NearbyPeerRoute.Lan? =
        SendBootstrapPlan.viableRoutes(peer).filterIsInstance<NearbyPeerRoute.Lan>().firstOrNull()

    private fun sameDevice(
        a: NearbyPeer,
        b: NearbyPeer,
    ): Boolean = if (a.endpointId != null && b.endpointId != null) a.endpointId == b.endpointId else a.stableId == b.stableId

    private fun log(line: String) {
        DiagnosticLog.e(TAG, line)
    }

    private companion object {
        const val TAG = "FoldoSend"
        const val SETTLE_MILLIS = 1_200L
        const val UNNAMED = "Device nearby"

        /** Long enough to look for a file in another app. */
        const val LINGER_MILLIS = 60_000L
        const val GIVE_WAY_MILLIS = 15_000L
        const val ASK_MILLIS = 12_000L
        const val CHOOSES_MILLIS = 6_000L
        const val AWAKE_MILLIS = 30 * 60_000L

        /** Louder than any device that is only near. Its signal is stronger than that of a [Call]. */
        const val TOUCHING = -50
        const val LOUD_MILLIS = 2_500L
        const val MOST_ATTEMPTS = 6
        val BLUETOOTH = setOf(Medium.BLE, Medium.BLE_L2CAP, Medium.BLUETOOTH)

        /** How the engine says that the way from Bluetooth to the direct Wi-Fi didn't work. */
        val DIRECT = Regex("Wi-Fi Direct|WIFI_DIRECT|upgrade")
        const val FORGET_CHECK_MILLIS = 5_000L
        const val SILENT_MILLIS = 45_000L

        /** How long to wait before each new try, about two minutes in all. */
        val PAUSES = longArrayOf(1_500, 3_000, 6_000, 10_000, 15_000, 20_000, 25_000, 30_000)

        /** Nobody can read the question and answer it faster than this. */
        const val BY_ITSELF_MILLIS = 2_000L
    }
}

/** Devices that were seen before, so that one that only shows its mark has a name. */
internal class Names(
    context: android.content.Context,
) {
    private val store = context.getSharedPreferences("names", android.content.Context.MODE_PRIVATE)
    private val all = LinkedHashMap<String, Peer>()

    init {
        store.all.forEach { (name, shape) -> put(name, Shape.entries.getOrElse(shape as? Int ?: 0) { Shape.Phone }) }
    }

    private fun put(
        name: String,
        shape: Shape,
    ) {
        val mark = hex(markOf(name))
        all[mark] = Peer(ID + mark, name, shape)
    }

    fun keep(device: Peer) {
        if (all[hex(markOf(device.name))]?.shape == device.shape) return
        if (all.size >= MOST) {
            all.clear()
            store.edit().clear().apply()
        }
        put(device.name, device.shape)
        store.edit().putInt(device.name, device.shape.ordinal).apply()
    }

    fun of(mark: String): Peer? = all[mark]

    fun starting(mark: String): String? = all.keys.firstOrNull { it.startsWith(mark) }

    companion object {
        const val ID = "mark:"
        private const val MOST = 60
    }
}
