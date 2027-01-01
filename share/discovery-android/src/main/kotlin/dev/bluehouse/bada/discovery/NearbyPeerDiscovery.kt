/*
 * Copyright 2026 Bada contributors.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
@file:Suppress("ReturnCount")

package dev.bluehouse.bada.discovery

import android.content.Context
import dev.bluehouse.bada.discovery.ble.BleFastAdvertisementScanner
import dev.bluehouse.bada.discovery.classic.BluetoothClassicPeerScanner
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import dev.bluehouse.bada.protocol.endpoint.DeviceType
import dev.bluehouse.bada.protocol.endpoint.EndpointInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.net.InetAddress

private const val DISCOVERY_TAG: String = "BadaDiscovery"

/**
 * Aggregates sender-side peer discovery across multiple media.
 *
 * The existing LAN mDNS path remains intact, but its output is merged with BLE
 * fast advertisements so the sender UI is no longer hard-wired to
 * [DiscoveredService]. Bluetooth Classic aggregation remains available to
 * tests and future feature re-enable work, but production user-facing flows do
 * not start the Classic scanner.
 */
public class NearbyPeerDiscovery internal constructor(
    private val lanEvents: Flow<DiscoveryEvent>,
    private val bleEvents: Flow<BleFastAdvertisementScanner.Observation>,
    private val bluetoothEvents: Flow<BluetoothClassicPeerScanner.Observation>,
) {
    public constructor(context: Context) : this(
        lanEvents = Discovery(context.applicationContext).browse(),
        bleEvents = BleFastAdvertisementScanner(context.applicationContext).scan(),
        bluetoothEvents =
            if (UserFacingMediumFeatures.BLUETOOTH_CLASSIC_USER_FACING_ENABLED) {
                BluetoothClassicPeerScanner(context.applicationContext).scan()
            } else {
                emptyFlow()
            },
    )

    public fun browse(): Flow<NearbyPeerEvent> =
        callbackFlow {
            val aggregator = PeerAggregator()

            val lanJob =
                launch {
                    lanEvents.collect { event ->
                        when (event) {
                            is DiscoveryEvent.Resolved ->
                                aggregator
                                    .onLanResolved(event.service)
                                    .forEach { trySend(it).isSuccess }
                            is DiscoveryEvent.Lost ->
                                aggregator
                                    .onLanLost(event.instanceName)
                                    .forEach { trySend(it).isSuccess }
                        }
                    }
                }

            val bleJob =
                launch {
                    bleEvents.collect { observation ->
                        aggregator
                            .onBleObserved(observation)
                            .forEach { trySend(it).isSuccess }
                    }
                }

            val bluetoothJob =
                launch {
                    bluetoothEvents.collect { observation ->
                        aggregator
                            .onBluetoothObserved(observation)
                            .forEach { trySend(it).isSuccess }
                    }
                }

            awaitClose {
                lanJob.cancel()
                bleJob.cancel()
                bluetoothJob.cancel()
            }
        }

    public companion object {
        /**
         * A search that can stay on for as long as the app is open. Bluetooth runs the whole time, so
         * that changing between "ready to receive" and "about to send" doesn't restart the scan
         * (Android stops apps that do so too often). The network part only runs while [network] is
         * true, because some devices can't search for and announce the same service at once.
         *
         * A device that was found on the network before and doesn't answer again within
         * [STALE_AFTER_MILLIS] is reported as lost.
         */
        @JvmStatic
        public fun switchable(
            context: Context,
            network: Flow<Boolean>,
        ): NearbyPeerDiscovery {
            val app = context.applicationContext
            return NearbyPeerDiscovery(
                lanEvents = switched(network) { Discovery(app).browse() },
                bleEvents = BleFastAdvertisementScanner(app).scan(),
                bluetoothEvents = emptyFlow(),
            )
        }

        internal const val STALE_AFTER_MILLIS: Long = 8_000L

        internal fun switched(
            network: Flow<Boolean>,
            staleAfterMillis: Long = STALE_AFTER_MILLIS,
            browse: () -> Flow<DiscoveryEvent>,
        ): Flow<DiscoveryEvent> =
            channelFlow {
                val known = LinkedHashSet<String>()
                network.distinctUntilChanged().collectLatest { on ->
                    if (!on) return@collectLatest
                    coroutineScope {
                        val unseen = LinkedHashSet(known)
                        launch {
                            delay(staleAfterMillis)
                            val gone = synchronized(known) { unseen.toList().also { known.removeAll(it.toSet()) } }
                            gone.forEach { send(DiscoveryEvent.Lost(it)) }
                        }
                        browse().collect { event ->
                            synchronized(known) {
                                when (event) {
                                    is DiscoveryEvent.Resolved -> {
                                        known += event.service.instanceName
                                        unseen -= event.service.instanceName
                                    }
                                    is DiscoveryEvent.Lost -> {
                                        known -= event.instanceName
                                        unseen -= event.instanceName
                                    }
                                }
                            }
                            send(event)
                        }
                    }
                }
            }

        @JvmStatic
        internal fun forTesting(
            lanEvents: Flow<DiscoveryEvent>,
            bleEvents: Flow<BleFastAdvertisementScanner.Observation>,
            bluetoothEvents: Flow<BluetoothClassicPeerScanner.Observation>,
        ): NearbyPeerDiscovery =
            NearbyPeerDiscovery(
                lanEvents = lanEvents,
                bleEvents = bleEvents,
                bluetoothEvents = bluetoothEvents,
            )
    }
}

private class PeerAggregator {
    private val peersById: MutableMap<String, MutablePeer> = LinkedHashMap()
    private val endpointIdIndex: MutableMap<String, String> = HashMap()
    private val lanRouteIndex: MutableMap<Pair<String, Int>, String> = HashMap()
    private val lanInstanceIndex: MutableMap<String, String> = HashMap()
    private val bluetoothIndex: MutableMap<String, String> = HashMap()
    private val bleIndex: MutableMap<String, String> = HashMap()

    fun onLanResolved(service: DiscoveredService): List<NearbyPeerEvent> {
        val endpointId = service.endpointId?.toAsciiLabel()
        val routeKey = service.lanRouteKey()
        val peerId =
            resolvePeerId(
                endpointId = endpointId,
                lanRouteKey = routeKey,
                bluetoothMac = null,
                bleAddress = null,
            )
        val state = peersById.getOrPut(peerId) { MutablePeer(stableId = peerId) }
        val before = state.toPeerOrNull()

        state.endpointId = state.endpointId ?: endpointId
        endpointId?.let { endpointIdIndex[it] = state.stableId }
        state.endpointInfo = chooseEndpointInfo(state.endpointInfo, service.endpointInfo)

        if (state.lanRouteKey != null && state.lanRouteKey != routeKey) {
            lanRouteIndex.remove(state.lanRouteKey)
        }
        state.lanRouteKey = routeKey
        if (routeKey != null) {
            lanRouteIndex[routeKey] = state.stableId
        }
        state.lanInstanceNames += service.instanceName
        lanInstanceIndex[service.instanceName] = state.stableId
        state.lanAddresses = service.addresses
        state.lanPort = service.port
        // mDNS TXT 'b' is the authoritative MAC source: it is the device's
        // own published record over a reliable channel. Let it win over a
        // BLE-advertised MAC regardless of which collector observed first.
        service.bluetoothMacAddress?.let {
            state.publishedBluetoothMac = it
            state.publishedBluetoothMacFromLan = true
        }

        return changeEvents(before, state.toPeerOrNull())
    }

    fun onLanLost(instanceName: String): List<NearbyPeerEvent> {
        val peerId = lanInstanceIndex.remove(instanceName) ?: return emptyList()
        val state = peersById[peerId] ?: return emptyList()
        val before = state.toPeerOrNull()

        state.lanInstanceNames.remove(instanceName)
        if (state.lanInstanceNames.isEmpty()) {
            state.lanRouteKey?.let(lanRouteIndex::remove)
            state.lanRouteKey = null
            state.lanAddresses = emptyList()
            state.lanPort = null
        }

        return finalizeChange(state, before)
    }

    fun onBleObserved(observation: BleFastAdvertisementScanner.Observation): List<NearbyPeerEvent> {
        val peerId =
            resolvePeerId(
                endpointId = observation.endpointId,
                lanRouteKey = null,
                bluetoothMac = null,
                bleAddress = observation.advertiserAddress,
            )
        val state = peersById.getOrPut(peerId) { MutablePeer(stableId = peerId) }
        val before = state.toPeerOrNull()

        state.endpointId = state.endpointId ?: observation.endpointId
        observation.endpointId?.let { endpointIdIndex[it] = state.stableId }
        state.endpointInfo = chooseEndpointInfo(state.endpointInfo, observation.endpointInfo)
        // Closeby: Quick Share sends several signals at once, each from an address of its own. The device
        // got lost with every signal from another one, and an address isn't checked a second time.
        val address = observation.advertiserAddress
        if (observation.gattConnectable && address != null) {
            if (state.verified.size >= MOST_ADDRESSES) state.verified.clear()
            state.verified += address
        }
        val reachable = observation.gattConnectable || address in state.verified
        val now = System.nanoTime() / 1_000_000
        val otherIsBetter =
            address != state.bleAddress && !reachable && observation.l2capPsm == null &&
                (state.bleGattConnectable || state.bleL2capPsm != null) && now - state.bleReachableAt < ADDRESS_LASTS_MILLIS
        state.bleRssi = observation.rssi
        if (!otherIsBetter) {
            state.bleAddress = address
            state.bleL2capPsm = observation.l2capPsm
            state.bleGattConnectable = reachable
            if (reachable || observation.l2capPsm != null) state.bleReachableAt = now
        }
        // Only adopt a BLE-advertised MAC when mDNS has not already supplied
        // the authoritative one (see onLanResolved); avoids a last-writer-wins
        // race between the parallel LAN and BLE collectors.
        observation.bluetoothMacAddress?.let {
            if (!state.publishedBluetoothMacFromLan) state.publishedBluetoothMac = it
        }
        observation.displayName?.toDisplayNameOrNull()?.let { displayName ->
            state.bleDisplayName = displayName
            state.bleDisplayNameSource = observation.displayNameSource?.logLabel
        }
        observation.advertiserAddress?.let { bleIndex[it] = state.stableId }

        return changeEvents(before, state.toPeerOrNull())
    }

    fun onBluetoothObserved(observation: BluetoothClassicPeerScanner.Observation): List<NearbyPeerEvent> {
        val peerId =
            resolvePeerId(
                endpointId = observation.endpointId,
                lanRouteKey = null,
                bluetoothMac = observation.macAddress,
                bleAddress = null,
            )
        val state = peersById.getOrPut(peerId) { MutablePeer(stableId = peerId) }
        val before = state.toPeerOrNull()

        state.endpointId = state.endpointId ?: observation.endpointId
        endpointIdIndex[observation.endpointId] = state.stableId
        state.endpointInfo = chooseEndpointInfo(state.endpointInfo, observation.endpointInfo)
        state.bluetoothMac = observation.macAddress
        state.bluetoothAdvertisedName = observation.advertisedName
        bluetoothIndex[observation.macAddress] = state.stableId

        return changeEvents(before, state.toPeerOrNull())
    }

    private fun finalizeChange(
        state: MutablePeer,
        before: NearbyPeer?,
    ): List<NearbyPeerEvent> {
        val after = state.toPeerOrNull()
        if (after != null) {
            return changeEvents(before, after)
        }
        peersById.remove(state.stableId)
        state.endpointId?.let(endpointIdIndex::remove)
        state.bluetoothMac?.let(bluetoothIndex::remove)
        state.bleAddress?.let(bleIndex::remove)
        state.lanRouteKey?.let(lanRouteIndex::remove)
        return if (before == null) emptyList() else listOf(NearbyPeerEvent.Lost(state.stableId))
    }

    private fun resolvePeerId(
        endpointId: String?,
        lanRouteKey: Pair<String, Int>?,
        bluetoothMac: String?,
        bleAddress: String?,
    ): String {
        endpointId?.let(endpointIdIndex::get)?.let { return it }
        lanRouteKey?.let(lanRouteIndex::get)?.let { return it }
        bluetoothMac?.let(bluetoothIndex::get)?.let { return it }
        bleAddress?.let(bleIndex::get)?.let { return it }
        return when {
            endpointId != null -> "endpoint:$endpointId"
            lanRouteKey != null -> "lan:${lanRouteKey.first}:${lanRouteKey.second}"
            bluetoothMac != null -> "bt:$bluetoothMac"
            bleAddress != null -> "ble:$bleAddress"
            else -> error("peer discovery update without any identity key")
        }
    }

    private fun changeEvents(
        before: NearbyPeer?,
        after: NearbyPeer?,
    ): List<NearbyPeerEvent> {
        if (after == null) return emptyList()

        val beforeVisible = before?.isConnectable == true
        val afterVisible = after.isConnectable

        if (!afterVisible) {
            logFilteredPeer(after)
            return if (beforeVisible) listOf(NearbyPeerEvent.Lost(after.stableId)) else emptyList()
        }
        if (before == after && beforeVisible) return emptyList()
        return listOf(NearbyPeerEvent.Resolved(after))
    }

    /** Closeby: once for each device. The same line every second pushed everything else out of the report. */
    private val logged = HashMap<String, String>()

    private fun logFilteredPeer(peer: NearbyPeer) {
        val reason = filterReason(peer).toString()
        if (logged.put(peer.stableId, reason) == reason) return
        DiagnosticLog.i(
            DISCOVERY_TAG,
            "picker filter: hiding peer=${peer.stableId} " +
                "endpointId=${peer.endpointId ?: "<none>"} reason=${filterReason(peer)} " +
                "hidden=${peer.endpointInfo?.hidden} named=${!peer.displayName().isBlank()} rssi=${peer.bleAdvertisement?.rssi}",
        )
    }

    private fun filterReason(peer: NearbyPeer): String =
        buildList {
            if (peer.endpointInfo == null) {
                add("endpoint-info-unparseable")
            }

            val lan = peer.lanEndpoint
            when {
                lan == null -> add("wifi-lan-missing")
                lan.primaryAddress() == null -> add("wifi-lan-no-primary-address")
            }

            val ble = peer.bleAdvertisement
            when {
                ble == null -> add("ble-missing")
                peer.bluetoothClassicRoute() != null -> Unit
                ble.advertiserAddress == null -> add("ble-no-address")
                ble.l2capPsm != null -> Unit
                ble.gattConnectable -> add("ble-gatt-pending-endpoint-info")
                else -> add("ble-no-verified-bootstrap")
            }

            if (
                peer.bluetoothEndpoint != null &&
                !UserFacingMediumFeatures.BLUETOOTH_CLASSIC_USER_FACING_ENABLED
            ) {
                add("bluetooth-classic-disabled")
            }
        }.distinct().joinToString(separator = ",")
}

private const val MOST_ADDRESSES = 32
private const val ADDRESS_LASTS_MILLIS = 15_000L

private data class MutablePeer(
    val stableId: String,
    var endpointId: String? = null,
    var endpointInfo: EndpointInfo? = null,
    val lanInstanceNames: MutableSet<String> = LinkedHashSet(),
    var lanAddresses: List<InetAddress> = emptyList(),
    var lanPort: Int? = null,
    var lanRouteKey: Pair<String, Int>? = null,
    var bluetoothMac: String? = null,
    var bluetoothAdvertisedName: String? = null,
    var bleAddress: String? = null,
    var bleRssi: Int? = null,
    var bleL2capPsm: Int? = null,
    var bleGattConnectable: Boolean = false,
    /** Addresses behind which the service was found. */
    val verified: MutableSet<String?> = HashSet(),
    var bleReachableAt: Long = 0,
    var bleDisplayName: String? = null,
    var bleDisplayNameSource: String? = null,
    var publishedBluetoothMac: String? = null,
    var publishedBluetoothMacFromLan: Boolean = false,
) {
    fun toPeerOrNull(): NearbyPeer? {
        val lan =
            lanPort?.let { port ->
                NearbyPeer.LanEndpoint(
                    instanceNames = lanInstanceNames.toSet(),
                    addresses = lanAddresses,
                    port = port,
                )
            }
        val bluetooth =
            bluetoothMac?.let { mac ->
                NearbyPeer.BluetoothEndpoint(
                    macAddress = mac,
                    advertisedName = bluetoothAdvertisedName ?: "",
                )
            }
        val ble =
            if (bleAddress != null || bleRssi != null) {
                NearbyPeer.BleAdvertisement(
                    advertiserAddress = bleAddress,
                    rssi = bleRssi,
                    l2capPsm = bleL2capPsm,
                    gattConnectable = bleGattConnectable,
                    displayName = bleDisplayName,
                    displayNameSource = bleDisplayNameSource,
                )
            } else {
                null
            }
        if (lan == null && bluetooth == null && ble == null) return null
        return NearbyPeer(
            stableId = stableId,
            endpointId = endpointId,
            endpointInfo = endpointInfo,
            lanEndpoint = lan,
            bluetoothEndpoint = bluetooth,
            bleAdvertisement = ble,
            publishedBluetoothMac = publishedBluetoothMac,
        )
    }
}

private fun chooseEndpointInfo(
    existing: EndpointInfo?,
    incoming: EndpointInfo?,
): EndpointInfo? {
    if (existing == null) return incoming
    if (incoming == null) return existing
    val existingNamed = !existing.deviceName.isNullOrBlank()
    val incomingNamed = !incoming.deviceName.isNullOrBlank()
    val chosen =
        when {
            // A named incoming observation always wins. Either it is the
            // first time we have a name, or it is a fresh resolve that
            // reflects a name change on the publishing peer (e.g. the
            // user just edited the Quick Share display name in Settings
            // and the receiver re-published its mDNS record). Keeping
            // the cached `existing` here would freeze the picker on the
            // old label until the peer entry is otherwise evicted, which
            // is exactly the "name change does not propagate" symptom
            // we want to avoid.
            incomingNamed -> incoming
            // Incoming has no name but existing does: keep the existing
            // info (e.g. a partial BLE-only observation arriving after a
            // fully resolved mDNS one). Dropping the name on a less-rich
            // observation would regress the displayed label.
            existingNamed -> existing
            // Neither has a name. Prefer the non-hidden record so the
            // picker can still surface the peer.
            !incoming.hidden && existing.hidden -> incoming
            else -> existing
        }
    // The winning record may still lose a device type the losing
    // observation carried: a named BLE/DCT observation has no
    // device-type field on the wire (so it arrives as UNKNOWN) and can
    // win over an mDNS resolve that carried a real type. Letting the
    // placeholder win would regress the picker's device-type icon back
    // to the fallback glyph (#277).
    return chosen.withDeviceTypePreservedFrom(other = if (chosen === existing) incoming else existing)
}

private fun EndpointInfo.withDeviceTypePreservedFrom(other: EndpointInfo): EndpointInfo =
    when {
        deviceType != DeviceType.UNKNOWN -> this
        other.deviceType == DeviceType.UNKNOWN -> this
        else -> copy(deviceType = other.deviceType)
    }

private fun DiscoveredService.lanRouteKey(): Pair<String, Int>? =
    primaryAddress()?.hostAddress?.let { host -> host to port }

private fun ByteArray.toAsciiLabel(): String = String(this, Charsets.US_ASCII)

private fun String?.toDisplayNameOrNull(): String? =
    this
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
