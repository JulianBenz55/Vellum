/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.ranobe

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One gate for every RanobeDB API request of the app (screens, sync, outbox). The site asks for at
 * most 60 requests per minute; 1.1 s between two starts gives at most 55.
 */
internal object RanobeRateLimit {
    private const val SPACING_MS = 1100L
    private val gate = Mutex()

    @Volatile private var nextAt = 0L

    private fun now() = System.nanoTime() / 1_000_000

    suspend fun awaitSlot() = gate.withLock {
        while (true) {
            val wait = nextAt - now()
            if (wait <= 0) break
            delay(wait)
        }
        nextAt = now() + SPACING_MS
    }

    /** The site answered 429: nobody asks again before [seconds] have passed. */
    fun pause(seconds: Long) {
        nextAt = maxOf(nextAt, now() + seconds.coerceIn(1, 300) * 1000)
    }
}
