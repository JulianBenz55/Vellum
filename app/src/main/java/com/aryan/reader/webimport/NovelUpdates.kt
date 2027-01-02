/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.webimport

import android.content.Context
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

/** Zwischenstand "neue Kapitel" je gespeicherter Serie, damit nicht bei jedem Öffnen abgerufen wird. */
internal object NovelUpdates {
    private const val MAX_AGE_MS = 6 * 60 * 60 * 1000L
    private const val RETRY_MS = 30 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences("novel_updates", Context.MODE_PRIVATE)

    private fun load(context: Context, url: String) =
        runCatching { JSONObject(prefs(context).getString(url, "{}")!!) }.getOrDefault(JSONObject())

    /** Null, solange nichts bekannt ist (noch nie geprüft oder noch nichts geladen). */
    fun status(context: Context, url: String): NovelProgress.Status? {
        val record = load(context, url)
        if (!record.has("open")) return null
        return NovelProgress.Status(record.getInt("open"), record.optInt("new"))
    }

    fun save(context: Context, url: String, status: NovelProgress.Status?) {
        val record = JSONObject().put("checked", System.currentTimeMillis())
        if (status != null) record.put("open", status.open).put("new", status.added)
        prefs(context).edit().putString(url, record.toString()).apply()
    }

    /** Ruft die Kapitelliste ab, wenn der Stand zu alt ist. Gibt true zurück, wenn abgerufen wurde. */
    suspend fun check(context: Context, url: String, renderer: PageRenderer): Boolean {
        val record = load(context, url)
        if (System.currentTimeMillis() - record.optLong("checked") < MAX_AGE_MS) return false
        try {
            val toc = NovelImporter.fetchNovelToc(url, renderer = renderer, backfill = false)
            save(context, url, NovelProgress.status(context, url, toc.chapters))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Alten Stand behalten und bald erneut versuchen.
            record.put("checked", System.currentTimeMillis() - MAX_AGE_MS + RETRY_MS)
            prefs(context).edit().putString(url, record.toString()).apply()
        }
        return true
    }
}
