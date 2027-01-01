/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.discovery.ble

/** Asking devices for their names takes time on the air, which a connection that is being made needs for itself. */
public object Asking {
    @Volatile
    public var paused: Boolean = false
}

/**
 * A visible device sends two signals: a long one with its name, and a short one that only says that
 * there is a long one. Some devices never receive the long one of some others (a vivo X300 that of a
 * Huawei tablet), and then nothing at all showed that there is somebody. So after a while the device
 * behind a short signal is asked for its details over a short connection.
 *
 * Devices are told apart by the hash in the short signal. Their address changes all the time.
 */
internal class ShortSignals<T : Any>(
    private val now: () -> Long,
) {
    sealed interface Step<out T> {
        /** Nothing to do, or not yet. */
        data object Wait : Step<Nothing>

        /** Has to be followed by [answered]. */
        data object Ask : Step<Nothing>

        data class Known<T>(
            val what: T,
        ) : Step<T>
    }

    private class Device<T>(
        val since: Long,
    ) {
        var tries = 0
        var lastTry = 0L
        var endpointId: String? = null
        var what: T? = null
    }

    private val devices = LinkedHashMap<String, Device<T>>()
    private val long = HashMap<String, Long>()
    private val longByKey = HashMap<String, Long>()
    private var asking = false

    /** The long signal of this device does arrive, and it says more. */
    @Synchronized
    fun heardLong(
        endpointId: String,
        key: String? = null,
    ) {
        long[endpointId] = now()
        if (key == null) return
        if (longByKey.size > MOST) longByKey.clear()
        longByKey[key] = now()
    }

    /** What is known already about the device with this signal. */
    @Synchronized
    fun known(key: String): T? = devices[key]?.what

    @Synchronized
    fun learn(
        key: String,
        endpointId: String?,
        what: T,
    ) {
        val device = devices.getOrPut(key) { Device(now()) }
        device.endpointId = endpointId
        device.what = what
    }

    @Synchronized
    fun heard(
        key: String,
        rssi: Int?,
    ): Step<T> {
        val time = now()
        val device = devices.getOrPut(key) { Device(time) }
        while (devices.size > MOST) devices.remove(devices.keys.first())
        val what = device.what
        if (what != null) {
            val better = long[device.endpointId]?.let { time - it < LONG_COUNTS_MILLIS } == true
            return if (better) Step.Wait else Step.Known(what)
        }
        if (longByKey[key]?.let { time - it < LONG_COUNTS_MILLIS } == true) return Step.Wait
        val far = rssi != null && rssi < WEAK
        val early = time - device.since < PATIENCE_MILLIS || (device.tries > 0 && time - device.lastTry < AGAIN_MILLIS)
        if (Asking.paused || far || early || asking || (device.tries >= TRIES && time - device.lastTry < REST_MILLIS)) return Step.Wait
        device.tries++
        device.lastTry = time
        asking = true
        return Step.Ask
    }

    @Synchronized
    fun answered(
        key: String,
        endpointId: String?,
        what: T?,
    ) {
        asking = false
        val device = devices[key] ?: return
        device.lastTry = now()
        device.endpointId = endpointId
        device.what = what
    }

    private companion object {
        const val PATIENCE_MILLIS = 500L
        const val AGAIN_MILLIS = 8_000L
        const val LONG_COUNTS_MILLIS = 10_000L
        const val TRIES = 4

        /** Somebody may have opened Quick Share there meanwhile. */
        const val REST_MILLIS = 120_000L
        const val WEAK = -90
        const val MOST = 100
    }
}
