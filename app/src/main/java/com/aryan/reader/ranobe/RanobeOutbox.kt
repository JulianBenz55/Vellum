/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.ranobe

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

internal const val SERIES_KEY_PREFIX = "series:"

/**
 * One line of the send overview. [key] is the book id, or "series:<name>" for the series entry.
 * The "sent…" fields say what the site accepted last.
 */
internal data class OutboxEntry(
    val key: String,
    val series: String,
    val title: String,
    val state: SendState = SendState.WAITING,
    val at: Long = System.currentTimeMillis(),
    /** Sent by hand: goes out even when automatic sending is off. */
    val manual: Boolean = false,
    val error: String? = null,
    val number: Int? = null,
    val sentStatus: String? = null,
    val sentScore: Double? = null,
    val sentNote: String? = null,
    val sentVolumesRead: Int? = null,
) {
    val isSeries get() = key.startsWith(SERIES_KEY_PREFIX)

    fun toJson(): String = JSONObject()
        .put("name", series).put("title", title).put("state", state.name).put("at", at).put("manual", manual)
        .putOpt("error", error).putOpt("number", number).putOpt("sentStatus", sentStatus)
        .putOpt("sentScore", sentScore).putOpt("sentNote", sentNote).putOpt("sentVolumesRead", sentVolumesRead)
        .toString()

    companion object {
        /** Also reads entries of the previous format (name, number, at), which are still waiting. */
        fun fromJson(key: String, raw: String): OutboxEntry? = runCatching {
            val o = JSONObject(raw)
            fun text(name: String) = if (o.has(name)) o.getString(name) else null
            fun int(name: String) = if (o.has(name)) o.getInt(name) else null
            OutboxEntry(
                key = key,
                series = o.getString("name"),
                title = text("title").orEmpty(),
                state = SendState.entries.firstOrNull { it.name == text("state") } ?: SendState.WAITING,
                at = o.optLong("at"),
                manual = o.optBoolean("manual"),
                error = text("error"),
                number = int("number"),
                sentStatus = text("sentStatus"),
                sentScore = if (o.has("sentScore")) o.getDouble("sentScore") else null,
                sentNote = text("sentNote"),
                sentVolumesRead = int("sentVolumesRead"),
            )
        }.getOrNull()
    }
}

internal object RanobeOutbox {
    private const val PREFS = "ranobedb_outbox"
    private val lock = Any()

    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<OutboxEntry> = prefs(context).all
        .mapNotNull { (key, raw) -> (raw as? String)?.let { OutboxEntry.fromJson(key, it) } }
        .sortedByDescending { it.at }

    fun get(context: Context, key: String): OutboxEntry? =
        prefs(context).getString(key, null)?.let { OutboxEntry.fromJson(key, it) }

    fun raw(context: Context, key: String): String? = prefs(context).getString(key, null)

    fun put(context: Context, entry: OutboxEntry) = synchronized(lock) {
        prefs(context).edit().putString(entry.key, entry.toJson()).apply()
    }

    /**
     * Writes the outcome of a send only if nobody changed the entry meanwhile; a newer change
     * stays waiting and goes out in the next run.
     */
    fun settle(context: Context, expected: String, entry: OutboxEntry?, key: String) = synchronized(lock) {
        val prefs = prefs(context)
        if (prefs.getString(key, null) != expected) return@synchronized
        val edit = prefs.edit()
        if (entry == null) edit.remove(key) else edit.putString(key, entry.toJson())
        edit.apply()
    }

    fun prune(context: Context) = synchronized(lock) {
        val drop = sentKeysToDrop(all(context).map { Triple(it.key, it.state, it.at) })
        if (drop.isNotEmpty()) prefs(context).edit().apply { drop.forEach { remove(it) } }.apply()
    }
}
