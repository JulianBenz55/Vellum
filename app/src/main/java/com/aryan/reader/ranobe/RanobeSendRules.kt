/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.ranobe

// Pure rules of what goes to RanobeDB; no Android, so they can be tested on their own.

internal enum class SendState { WAITING, SENT, FAILED }

/** The site rejects longer notes with HTTP 400, which would lose the whole entry. */
internal const val RANOBE_NOTE_LIMIT = 2000

internal fun clampNote(note: String?): String? = note?.trim()?.takeIf { it.isNotEmpty() }?.take(RANOBE_NOTE_LIMIT)

/** A volume is only touched on the site if there is something to say, or we have said something before. */
internal fun shouldSendVolume(read: Boolean, hasScore: Boolean, hasNote: Boolean, sentBefore: Boolean): Boolean =
    read || hasScore || hasNote || sentBefore

internal class VolumeFlags(val read: Boolean, val special: Boolean)

internal class SeriesReading(val complete: Boolean, val volumesRead: Int)

/** SP volumes do not count for the reading state of the main series. */
internal fun seriesReading(own: List<VolumeFlags>, remoteVolumes: Int): SeriesReading {
    val main = own.filter { !it.special }
    val read = main.count { it.read }
    return SeriesReading(main.isNotEmpty() && read == main.size && main.size >= remoteVolumes, read)
}

/** Keys of old sent entries that can be forgotten; waiting and failed ones always stay. */
internal fun sentKeysToDrop(entries: List<Triple<String, SendState, Long>>, keep: Int = 40): List<String> =
    entries.filter { it.second == SendState.SENT }.sortedByDescending { it.third }.drop(keep).map { it.first }
