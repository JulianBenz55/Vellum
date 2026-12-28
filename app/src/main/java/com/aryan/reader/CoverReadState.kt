/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader

import com.aryan.reader.data.RecentFileItem

/** Percent for the cover marks: 100 = check, 1..99 = bar, null = nothing. */
internal fun RecentFileItem.coverPercent(): Int? = when (volumeState()) {
    VolumeState.FINISHED -> 100
    VolumeState.READING -> percentRead().toInt().coerceIn(1, 99)
    VolumeState.UNREAD -> null
}

/** Same for a whole series: the check needs every volume in the library to be finished. */
internal fun seriesCoverPercent(volumes: List<RecentFileItem>): Int? {
    if (volumes.isEmpty()) return null
    if (volumes.all { it.volumeState() == VolumeState.FINISHED }) return 100
    if (volumes.all { it.volumeState() == VolumeState.UNREAD }) return null
    val average = volumes.sumOf { it.percentRead().toDouble() } / volumes.size
    return average.toInt().coerceIn(1, 99)
}
