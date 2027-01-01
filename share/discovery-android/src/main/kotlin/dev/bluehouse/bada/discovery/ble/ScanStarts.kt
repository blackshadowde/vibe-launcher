/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.bluehouse.bada.discovery.ble

/**
 * Android lets an app start five scans in half a minute. It says nothing about the next one and just
 * never reports anything to it, or calls it failed, and that looked like there was nobody around. So
 * every start is counted here, and whoever can wait asks first.
 */
public class ScanStarts internal constructor() {
    private val starts = ArrayDeque<Long>()

    /** How long to wait until a scan may be started. */
    @Synchronized
    internal fun waitMillis(now: Long): Long {
        while (starts.isNotEmpty() && now - starts.first() >= PERIOD_MILLIS) starts.removeFirst()
        if (starts.size < MOST) return 0
        return starts[starts.size - MOST] + PERIOD_MILLIS - now
    }

    @Synchronized
    internal fun note(now: Long) {
        starts.addLast(now)
    }

    internal companion object {
        /** One less than allowed, because the system counts a little differently. */
        const val MOST = 4
        const val PERIOD_MILLIS = 31_000L

        /** The limit is for the whole app. */
        val all = ScanStarts()
    }
}
