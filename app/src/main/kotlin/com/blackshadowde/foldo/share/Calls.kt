/*
 * Copyright 2026 blackshadowde
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.bluehouse.bada.discovery.ble.ShortWords
import dev.bluehouse.bada.discovery.diagnostics.DiagnosticLog
import java.security.MessageDigest

/** Says who is meant, to those who know the name. */
internal fun markOf(name: String): ByteArray = MessageDigest.getInstance("SHA-256").digest("closeby knock $name".toByteArray()).copyOf(6)

internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

/** What Closebys say to each other in a few bytes. Devices are named by their [markOf], as hex. */
internal sealed interface Call {
    fun write(): ByteArray

    /** It was knocked just now. [gives]: it has chosen something itself. */
    data class Knocked(
        val who: String,
        val gives: Boolean,
    ) : Call {
        override fun write() = if (gives) unhex(who) + GIVES else unhex(who)
    }

    /** It has chosen something, so it can't be seen as a receiver, but it is there. */
    data class Chooses(
        val who: String,
    ) : Call {
        override fun write() = unhex(who) + CHOOSES
    }

    /** Asks [whom], who has chosen something, to receive first. [by] is the beginning of a mark. */
    data class Please(
        val whom: String,
        val by: String,
    ) : Call {
        override fun write() = unhex(whom) + PLEASE + unhex(by).copyOf(3)
    }

    companion object {
        private const val GIVES: Byte = 1
        private const val CHOOSES: Byte = 2
        private const val PLEASE: Byte = 3

        fun read(word: ByteArray): Call? {
            if (word.size < 6) return null
            val who = hex(word.copyOf(6))
            return when {
                word.size == 6 -> Knocked(who, gives = false)
                word.size == 7 && word[6] == GIVES -> Knocked(who, gives = true)
                word.size == 7 && word[6] == CHOOSES -> Chooses(who)
                word.size == 10 && word[6] == PLEASE -> Please(who, hex(word.copyOfRange(7, 10)))
                else -> null
            }
        }

        private fun unhex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** Says and hears [Call]s over Bluetooth. They are heard while the search for devices runs. */
@SuppressLint("MissingPermission")
internal class Calls(
    private val context: Context,
    private val onCall: (Call, rssi: Int) -> Unit,
) {
    private val hand = Handler(Looper.getMainLooper())

    init {
        ShortWords.ear = { word, rssi -> Call.read(word)?.let { call -> hand.post { onCall(call, rssi) } } }
    }

    private inner class Voice(
        private val mode: Int,
    ) : AdvertiseCallback() {
        private var said: Call? = null
        private val end = Runnable { stop() }

        fun say(
            call: Call,
            millis: Long?,
        ): Boolean {
            hand.removeCallbacks(end)
            if (said != call) {
                stop()
                val speaker = context.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser ?: return false
                val settings =
                    AdvertiseSettings
                        .Builder()
                        .setAdvertiseMode(mode)
                        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                        .setConnectable(false)
                        .build()
                val data = AdvertiseData.Builder().addServiceData(ShortWords.SERVICE, call.write()).build()
                if (runCatching { speaker.startAdvertising(settings, data, this) }.isFailure) return false
                said = call
            }
            if (millis != null) hand.postDelayed(end, millis)
            return true
        }

        fun stop() {
            hand.removeCallbacks(end)
            if (said == null) return
            said = null
            runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(this) }
        }

        override fun onStartFailure(errorCode: Int) {
            DiagnosticLog.w("FoldoCalls", "can't say it: $errorCode")
            hand.post { said = null }
        }
    }

    private val short = Voice(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
    private val long = Voice(AdvertiseSettings.ADVERTISE_MODE_BALANCED)

    /** Something that is only true for a moment. */
    fun say(
        call: Call,
        millis: Long,
    ): Boolean = short.say(call, millis)

    fun hush() = short.stop()

    /** Something that stays true until this is called again. */
    fun keepSaying(call: Call?) {
        if (call == null) long.stop() else long.say(call, null)
    }
}
