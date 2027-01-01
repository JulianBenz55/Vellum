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
import org.json.JSONObject

/** Merkt sich je Novel das letzte geladene Kapitel und wie viele es beim letzten Mal waren. */
internal object NovelProgress {
    /** [lastIndex] ist die Position des zuletzt geladenen Kapitels in der aktuellen Liste. */
    class Next(val lastIndex: Int, val selection: Set<Int>)

    private fun prefs(context: Context) = context.getSharedPreferences("novel_progress", Context.MODE_PRIVATE)

    // Gleiche Novel trotz /de/, m. oder anderer Schreibweise der Adresse.
    private fun novelKey(url: String) = Regex("/book/(?:[^/?#]*_)?(\\d+)").find(url)?.groupValues?.get(1) ?: url.trimEnd('/')

    private fun parse(value: Any?) = runCatching { JSONObject(value as String) }.getOrNull()

    /** [loaded] sind die Positionen der gerade geladenen Kapitel in [chapters]. */
    fun record(context: Context, url: String, chapters: List<NovelChapterLink>, loaded: Set<Int>) {
        val last = loaded.maxOrNull() ?: return
        val chapter = chapters.getOrNull(last) ?: return
        val previous = parse(prefs(context).getString(novelKey(url), null))
        val wanted = previous?.let { it.optInt("count", it.optInt("size")) } ?: 0
        // Ein kurzer Rest am Ende der Liste ändert die gewünschte Menge nicht.
        val count = if (last == chapters.lastIndex) maxOf(wanted, loaded.size) else loaded.size
        val record = JSONObject()
            .put("url", chapter.url)
            .put("title", chapter.title)
            .put("position", last)
            .put("count", count)
        prefs(context).edit().putString(novelKey(url), record.toString()).apply()
    }

    /** Null, wenn von dieser Novel noch nichts geladen wurde. */
    fun next(context: Context, url: String, chapters: List<NovelChapterLink>): Next? {
        val urls = chapters.map { it.url }
        val titles = chapters.map { it.title }
        fun find(record: JSONObject, guess: Boolean): Int? = NativeFetch.lastLoaded(
            urls,
            titles,
            record.optString("url"),
            if (guess) record.optString("title") else "",
            if (guess) record.optInt("position", -1) else -1,
        )

        var record = parse(prefs(context).getString(novelKey(url), null))
        var last = record?.let { if (it.has("url")) find(it, guess = true) else findOld(it, urls) }
        if (last == null) {
            // Dieselbe Novel wurde unter einer anderen Adresse geladen (Weiterleitung, Browser-Seite).
            for (other in prefs(context).all.values.mapNotNull(::parse)) {
                if (!other.has("url")) continue
                last = find(other, guess = false) ?: continue
                record = other
                break
            }
        }
        val found = last ?: return null
        val count = record?.let { it.optInt("count", it.optInt("size", 50)) } ?: 50
        val end = (found + 1 + count).coerceAtMost(chapters.size)
        return Next(found, (found + 1 until end).toSet())
    }

    /** Stände der früheren Version: nur die letzten Adressteile der geladenen Kapitel. */
    private fun findOld(record: JSONObject, urls: List<String>): Int? {
        val done = record.optJSONArray("done")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
        val keys = urls.map { it.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/') }
        // Mehrdeutige Teile (z. B. "read.php") zählen nicht, sonst gilt die ganze Liste als geladen.
        val unique = keys.groupingBy { it }.eachCount()
        return keys.indices.lastOrNull { keys[it] in done && unique[keys[it]] == 1 }
    }
}
