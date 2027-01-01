/*
 * Copyright 2026 Bada contributors.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.blackshadowde.foldo.share

internal fun String?.toQuotedLogValue(nullToken: String = "<none>"): String =
    this
        ?.toSanitizedLogValue()
        ?.let { "\"$it\"" }
        ?: nullToken

internal fun String.toSanitizedLogValue(): String =
    buildString(length) {
        this@toSanitizedLogValue.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
