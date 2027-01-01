/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Tells a knock from everything else that happens to a device in the hand: one sudden jolt out of
 * relative calm. Shaking and walking are jolts too, but not out of calm.
 */
class KnockSense {
    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var seen = 0
    private var usual = 0f
    private var last = Long.MIN_VALUE / 2

    /** With the acceleration in m/s², about a hundred times a second. True for the moment of a knock. */
    fun feel(
        millis: Long,
        nx: Float,
        ny: Float,
        nz: Float,
    ): Boolean {
        val jolt = sqrt((nx - x) * (nx - x) + (ny - y) * (ny - y) + (nz - z) * (nz - z))
        x = nx
        y = ny
        z = nz
        if (++seen < WARM) return false
        val knock = jolt > max(LEAST, usual * TIMES) && millis - last > PAUSE_MILLIS
        usual += (jolt - usual) * 0.04f
        if (knock) last = millis
        return knock
    }

    private companion object {
        const val WARM = 30
        const val LEAST = 3.5f
        const val TIMES = 6f
        const val PAUSE_MILLIS = 1_200L
    }
}

/** Who sends to whom after a knock, from what was felt here and heard from others. */
internal class KnockTalk {
    sealed interface Turn {
        data object Wait : Turn

        /** Send to the device with this mark. */
        data class Send(
            val to: String,
        ) : Turn

        /** Both have chosen something, and the other one goes first. */
        data class GiveWay(
            val to: String,
        ) : Turn
    }

    private class Heard(
        var at: Long,
        var gives: Boolean,
    )

    private val heard = HashMap<String, Heard>()

    fun hear(
        who: String,
        gives: Boolean,
        now: Long,
    ) {
        val before = heard[who]
        if (before == null) heard[who] = Heard(now, gives) else {
            before.at = now
            before.gives = gives
        }
    }

    fun forget() = heard.clear()

    /** Both sides come to the same answer without another word, since each knows both marks. */
    fun turn(
        own: String,
        now: Long,
    ): Turn {
        heard.values.removeAll { now - it.at > FRESH_MILLIS }
        // With two of them nobody is meant.
        val (who, how) = heard.entries.singleOrNull() ?: return Turn.Wait
        return if (how.gives && own < who) Turn.GiveWay(who) else Turn.Send(who)
    }

    private companion object {
        const val FRESH_MILLIS = 3_000L
    }
}

/**
 * Sending by knocking two devices together. Both feel it and say so. The one with the files then sends
 * to the other, which is asked as always, unless it trusts this device. When both have chosen
 * something, one of them goes first.
 *
 * A trusted device doesn't have to feel anything: it may lie there with its screen off, when no app
 * learns about movements. That it is the only one that is this close says enough.
 */
class Knock internal constructor(
    context: Context,
    private val calls: () -> Calls,
    /** The mark of this device. */
    private val own: () -> String,
    /** Something is chosen here, and nothing is on its way. */
    private val gives: () -> Boolean,
    /** Can be sent to. */
    private val takes: () -> Boolean,
    private val around: () -> List<Peer>,
    /** The trusted device that touches this one. */
    private val touching: () -> Peer?,
    private val onGiveWay: (mark: String) -> Unit,
    private val onKnock: (Peer) -> Unit,
) {
    private val hand = Handler(Looper.getMainLooper())
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var sense = KnockSense()
    private val talk = KnockTalk()
    private var on = false
    private var since = 0L
    private var until = 0L

    /** The one that the files go to, as soon as it can be reached. */
    private var chosen: String? = null

    /** When this device last said that it was knocked. */
    @Volatile
    private var saidAt = Long.MIN_VALUE / 2

    val justNow: Boolean get() = SystemClock.elapsedRealtime() - saidAt < JUST_NOW_MILLIS

    private val feeler =
        object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (sense.feel(event.timestamp / 1_000_000, event.values[0], event.values[1], event.values[2])) knocked()
            }

            override fun onAccuracyChanged(
                sensor: Sensor?,
                accuracy: Int,
            ) = Unit
        }

    /** Only while the page is open. */
    fun set(on: Boolean) {
        if (this.on == on || sensor == null) return
        this.on = on
        if (on) {
            sense = KnockSense()
            sensors?.registerListener(feeler, sensor, EVERY_MICROS)
        } else {
            sensors?.unregisterListener(feeler)
            calls().hush()
            end()
        }
    }

    private fun knocked() {
        val now = SystemClock.elapsedRealtime()
        val giving = gives()
        if (!giving && !takes()) return
        saidAt = now
        val said = calls().say(Call.Knocked(own(), giving), WINDOW_MILLIS)
        DiagnosticLog.i(TAG, "knocked, ${if (giving) "gives" else "takes"}${if (said) "" else ", but can't say so"}")
        if (!giving) return
        if (chosen != null) return
        since = now
        until = now + WINDOW_MILLIS
        hand.removeCallbacks(look)
        look.run()
    }

    internal fun hear(
        call: Call.Knocked,
        rssi: Int,
    ) {
        if (!on || rssi < NEAR) return
        // It may be heard a moment before the jolt is felt here.
        talk.hear(call.who, call.gives, SystemClock.elapsedRealtime())
    }

    private val look =
        object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                if (until == 0L) return
                if (!gives()) return end()
                if (now > until) {
                    DiagnosticLog.i(TAG, if (chosen != null) "the other one didn't turn up" else "nobody answered, around=${around().size}")
                    return end()
                }
                val to = chosen
                if (to != null) return reach(to)
                when (val turn = talk.turn(own(), now)) {
                    is KnockTalk.Turn.Send -> {
                        DiagnosticLog.i(TAG, "sends to ${turn.to}")
                        chosen = turn.to
                        until = now + REACH_MILLIS
                        return reach(turn.to)
                    }
                    is KnockTalk.Turn.GiveWay -> {
                        DiagnosticLog.i(TAG, "both have chosen, ${turn.to} goes first")
                        end()
                        onGiveWay(turn.to)
                        // The other one may not have heard anything yet.
                        calls().say(Call.Knocked(own(), gives = false), WINDOW_MILLIS)
                        return
                    }
                    KnockTalk.Turn.Wait -> Unit
                }
                val close = if (now - since > ALONE_MILLIS) touching() else null
                if (close != null) {
                    DiagnosticLog.i(TAG, "touches a trusted device")
                    end()
                    return onKnock(close)
                }
                hand.postDelayed(this, STEP_MILLIS)
            }
        }

    /** The one that was knocked may turn up a moment after its call. */
    private fun reach(mark: String) {
        val there = around().singleOrNull { hex(markOf(it.name)) == mark && !it.chooses }
        if (there == null) {
            hand.postDelayed(look, STEP_MILLIS)
            return
        }
        end()
        onKnock(there)
    }

    private fun end() {
        hand.removeCallbacks(look)
        until = 0
        chosen = null
        talk.forget()
    }

    private companion object {
        const val TAG = "FoldoKnock"
        const val EVERY_MICROS = 10_000
        const val WINDOW_MILLIS = 2_800L
        const val REACH_MILLIS = 12_000L
        const val STEP_MILLIS = 150L
        const val JUST_NOW_MILLIS = 40_000L

        /** A device that feels the knock says so sooner than this. */
        const val ALONE_MILLIS = 900L

        /** Touching devices are at about -40. A few steps away it is less than this. */
        const val NEAR = -62
    }
}
