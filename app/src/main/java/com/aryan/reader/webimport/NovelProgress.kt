/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.aryan.reader.webimport

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Merkt sich je Novel die geladenen Kapitel und wie viele es beim letzten Mal waren. */
internal object NovelProgress {
    /** [lastIndex] ist die Position des spätesten geladenen Kapitels in der aktuellen Liste. */
    class Next(val lastIndex: Int, val selection: Set<Int>)

    private fun prefs(context: Context) = context.getSharedPreferences("novel_progress", Context.MODE_PRIVATE)

    // Gleiche Novel trotz /de/, m. oder anderer Schreibweise der Adresse.
    private fun novelKey(url: String) = Regex("/book/(?:[^/?#]*_)?(\\d+)").find(url)?.groupValues?.get(1) ?: url.trimEnd('/')

    private fun chapterKey(url: String) = url.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/')

    private fun load(context: Context, url: String) =
        runCatching { JSONObject(prefs(context).getString(novelKey(url), "{}")!!) }.getOrDefault(JSONObject())

    private fun done(record: JSONObject): Set<String> =
        record.optJSONArray("done")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()

    fun record(context: Context, url: String, chapterUrls: List<String>) {
        if (chapterUrls.isEmpty()) return
        val all = done(load(context, url)) + chapterUrls.map(::chapterKey)
        val record = JSONObject().put("done", JSONArray(all.toList())).put("size", chapterUrls.size)
        prefs(context).edit().putString(novelKey(url), record.toString()).apply()
    }

    /** Null, wenn von dieser Novel noch nichts geladen wurde. */
    fun next(context: Context, url: String, chapterUrls: List<String>): Next? {
        val record = load(context, url)
        val done = done(record)
        val last = chapterUrls.indexOfLast { chapterKey(it) in done }
        if (last < 0) return null
        val end = (last + 1 + record.optInt("size", 50)).coerceAtMost(chapterUrls.size)
        return Next(last, (last + 1 until end).toSet())
    }
}
