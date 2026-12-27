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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PREFS = "site_preview_prefs"

/** Adresse des Vorschaubilds einer Seite, wie es auch beim Teilen erscheint; null ohne Bild. */
@Composable
internal fun rememberSitePreview(url: String): String? {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val image by produceState(initialValue = prefs.getString(url, null), url) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { runCatching { findPreview(url) }.getOrNull() }
            value?.let { prefs.edit().putString(url, it).apply() }
        }
    }
    return image
}

private fun findPreview(url: String): String? {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        if (connection.responseCode !in 200..299) return null
        // Die Angaben stehen im Kopf der Seite: mehr als der Anfang wird nicht gelesen.
        val html = connection.inputStream.bufferedReader().use { reader ->
            val buffer = CharArray(200_000)
            var length = 0
            while (length < buffer.size) {
                val read = reader.read(buffer, length, buffer.size - length)
                if (read < 0) break
                length += read
            }
            String(buffer, 0, length)
        }
        val tags = Regex("<(meta|link)\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.toList()
        fun attribute(tag: String, name: String) =
            Regex("\\s$name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
        fun find(key: String, keyName: String, valueName: String) =
            tags.firstOrNull { attribute(it, keyName).equals(key, ignoreCase = true) }?.let { attribute(it, valueName) }
        val image = find("og:image", "property", "content")
            ?: find("twitter:image", "name", "content")
            ?: find("apple-touch-icon", "rel", "href")
            ?: return null
        return URL(connection.url, image.replace("&amp;", "&")).toString()
    } finally {
        connection.disconnect()
    }
}
