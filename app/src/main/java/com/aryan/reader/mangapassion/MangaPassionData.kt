/*
 * Vellum - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.mangapassion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aryan.reader.data.RecentFileItem
import com.aryan.reader.ranobe.localVolumes
import com.aryan.reader.webimport.NativeFetch
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// Manga Passion: requests, saved data and the background refresh. Only digital editions.

internal const val MP_PREFS = "mangapassion"
internal const val MP_MAX_AGE = 12 * 60 * 60 * 1000L

internal data class Edition(val id: Int, val title: String, val cover: String, val publisher: String)

internal data class Volume(
    val id: Int,
    val number: Int,
    val lastNumber: Int,
    val label: String,
    /** yyyyMMdd, 0 = no date announced yet. */
    val date: Int,
    val cents: Int,
    val cover: String,
)

internal enum class Status { ONGOING, COMPLETED, UNKNOWN }

internal class Series(
    val name: String,
    val edition: Edition,
    val volumes: List<Volume>,
    val status: Status,
    val description: String,
    val genres: List<String>,
    /** Story and art are not told apart yet: the role numbers of the site are not verified. */
    val people: List<String>,
    val updated: Long,
    /** Volume number -> own book. */
    val own: Map<Int, RecentFileItem>,
) {
    fun book(v: Volume): RecentFileItem? = (v.number..v.lastNumber).firstNotNullOfOrNull { own[it] }
    val owned get() = volumes.count { book(it) != null }
    val next get() = volumes.filter { it.date > today() }.minOfOrNull { it.date }
    val localCovers get() = volumes.mapNotNull { book(it)?.coverImagePath?.takeIf(String::isNotEmpty) }
}

internal fun today() = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE).toInt()

internal fun mpPrefs(context: Context): SharedPreferences = context.getSharedPreferences(MP_PREFS, Context.MODE_PRIVATE)

// ---------------------------------------------------------------- requests

/** One GET, done by the Rust library (rust/vellumfetch); Kotlin only if it is missing or redirected. */
private suspend fun get(path: String): String = withContext(Dispatchers.IO) {
    val url = "https://api.manga-passion.de$path"
    val headers = mapOf("Accept" to "application/json", "User-Agent" to "Vellum")
    if (NativeFetch.available) {
        val r = NativeFetch.get(url, headers, 8L * 1024 * 1024, 20000)
        if (r.status == 200) return@withContext String(r.body, Charsets.UTF_8)
        if (r.status !in 300..399) error("Manga Passion: Fehler ${r.status}")
    }
    val c = URL(url).openConnection() as HttpsURLConnection
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    c.connectTimeout = 20000
    c.readTimeout = 20000
    try {
        if (c.responseCode != 200) error("Manga Passion: Fehler ${c.responseCode}")
        c.inputStream.bufferedReader().readText()
    } finally {
        c.disconnect()
    }
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)
private fun JSONObject.cover() = optJSONObject("coverImage")?.text("url").orEmpty()

internal suspend fun searchEbooks(query: String): List<Edition> =
    JSONArray(get("/editions?itemsPerPage=50&search=${URLEncoder.encode(query, "UTF-8")}")).objects()
        .filter { it.optBoolean("digital") }
        .map {
            Edition(it.getInt("id"), it.getString("title"), it.cover(), it.optJSONArray("publishers")?.optJSONObject(0)?.text("name").orEmpty())
        }

private suspend fun fetchVolumes(edition: Edition): List<Volume> {
    val all = mutableListOf<Volume>()
    val title = URLEncoder.encode(edition.title, "UTF-8")
    for (page in 1..10) {
        val rows = JSONArray(get("/volumes?itemsPerPage=100&page=$page&edition.title=$title")).objects()
        all += rows.filter { it.optJSONObject("edition")?.optInt("id") == edition.id }.map {
            val number = it.optInt("number")
            val date = it.text("date").take(10).replace("-", "").toIntOrNull() ?: 0
            Volume(
                it.getInt("id"), number, maxOf(number, it.optInt("lastNumber", number)), it.text("numberDisplay").ifBlank { number.toString() },
                if (date >= 29990000) 0 else date, it.optInt("price"), it.cover(),
            )
        }
        if (rows.size < 100) break
    }
    return all.distinctBy { it.id }.sortedBy { it.number }
}

/**
 * Reads a status only where the answer names it in words. Number codes are not documented,
 * so they are not guessed.
 */
private fun statusFrom(edition: JSONObject): Status {
    val sources = edition.optJSONArray("sources")?.objects().orEmpty()
    val words = (listOf(edition) + sources).joinToString(" ") { it.text("status") }.lowercase()
    return when {
        listOf("abgeschlossen", "complete", "finished").any { it in words } -> Status.COMPLETED
        listOf("laufend", "ongoing", "running").any { it in words } -> Status.ONGOING
        else -> Status.UNKNOWN
    }
}

/** Genres (tag type 1) and people of all sources (original works) of an edition. */
private fun sourcesOf(edition: JSONObject): Pair<List<String>, List<String>> {
    val sources = edition.optJSONArray("sources")?.objects().orEmpty()
    val genres = sources.flatMap { it.optJSONArray("tags")?.objects().orEmpty() }
        .filter { it.optInt("type", -1) == 1 }.map { it.text("name") }
    val people = sources.flatMap { it.optJSONArray("contributors")?.objects().orEmpty() }
        .map { it.optJSONObject("contributor")?.text("name").orEmpty() }
    return genres.filter(String::isNotBlank).distinct() to people.filter(String::isNotBlank).distinct()
}

private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

// ---------------------------------------------------------------- saved data

private fun cacheFile(context: Context, editionId: Int) = File(File(context.filesDir, "mangapassion").apply { mkdirs() }, "$editionId.json")

private fun cached(context: Context, editionId: Int): JSONObject? = runCatching { JSONObject(cacheFile(context, editionId).readText()) }.getOrNull()

/** Loads one edition from the site and saves it. Atomic, so an interrupted refresh keeps the old data. */
private suspend fun refresh(context: Context, edition: Edition) {
    val volumes = fetchVolumes(edition)
    // An empty answer never replaces saved volumes.
    if (volumes.isEmpty() && (cached(context, edition.id)?.optJSONArray("volumes")?.length() ?: 0) > 0) return
    val details = try {
        JSONObject(get("/editions/${edition.id}"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    val old = cached(context, edition.id)
    val array = JSONArray()
    volumes.forEach {
        array.put(
            JSONObject().put("id", it.id).put("number", it.number).put("last", it.lastNumber).put("label", it.label)
                .put("date", it.date).put("cents", it.cents).put("cover", it.cover),
        )
    }
    val record = JSONObject().put("volumes", array).put("at", System.currentTimeMillis())
        .put("status", details?.let { statusFrom(it).name } ?: old?.text("status").orEmpty())
        .put("description", details?.text("description") ?: old?.text("description").orEmpty())
    val found = details?.let(::sourcesOf)
    record.put("genres", JSONArray(found?.first ?: old?.strings("genres").orEmpty()))
        .put("people", JSONArray(found?.second ?: old?.strings("people").orEmpty()))
    val target = cacheFile(context, edition.id)
    val temp = File(target.parentFile, target.name + ".tmp")
    withContext(Dispatchers.IO) {
        temp.writeText(record.toString())
        if (!temp.renameTo(target)) { target.delete(); temp.renameTo(target) }
    }
}

// ---------------------------------------------------------------- links

internal fun linked(context: Context, series: String): Edition? = mpPrefs(context).getString("series:$series", null)?.let {
    runCatching {
        val o = JSONObject(it)
        Edition(o.getInt("id"), o.getString("title"), o.optString("cover"), o.optString("publisher"))
    }.getOrNull()
}

internal fun link(context: Context, series: String, e: Edition?) {
    val edit = mpPrefs(context).edit()
    if (e == null) edit.remove("series:$series").remove("status:$series")
    else edit.putString("series:$series", JSONObject().put("id", e.id).put("title", e.title).put("cover", e.cover).put("publisher", e.publisher).toString())
    edit.apply()
}

internal fun linkedNames(prefs: SharedPreferences) = prefs.all.keys.filter { it.startsWith("series:") }.map { it.removePrefix("series:") }

/** Your own choice wins over the site; a volume still to come means the series is running. */
internal fun manualStatus(context: Context, name: String): Status? =
    mpPrefs(context).getString("status:$name", null)?.let { value -> Status.entries.firstOrNull { it.name == value } }

/** Builds the screen data of all linked series from saved data only, so it is instant and works offline. */
internal fun buildSeries(context: Context, library: List<RecentFileItem>): List<Series> = linkedNames(mpPrefs(context)).mapNotNull { name ->
    val edition = linked(context, name) ?: return@mapNotNull null
    val record = cached(context, edition.id)
    val volumes = record?.optJSONArray("volumes")?.objects().orEmpty().map {
        Volume(it.getInt("id"), it.optInt("number"), it.optInt("last"), it.text("label"), it.optInt("date"), it.optInt("cents"), it.text("cover"))
    }
    val fromSite = Status.entries.firstOrNull { it.name == record?.text("status") } ?: Status.UNKNOWN
    val status = manualStatus(context, name)
        ?: fromSite.takeIf { it != Status.UNKNOWN }
        ?: if (volumes.any { it.date == 0 || it.date > today() }) Status.ONGOING else Status.UNKNOWN
    val own = localVolumes(name, library.filter { it.seriesName?.trim() == name.trim() })
        .filterNot { it.special }.associate { it.number to it.book }
    Series(name, edition, volumes, status, record?.text("description").orEmpty(),
        record?.strings("genres").orEmpty(), record?.strings("people").orEmpty(), record?.optLong("at") ?: 0L, own)
}.sortedBy { it.edition.title.lowercase() }

/** Refreshes every linked edition older than [maxAge]. Returns the number of failures. */
internal suspend fun syncAll(context: Context, maxAge: Long): Int {
    var failed = 0
    linkedNames(mpPrefs(context)).mapNotNull { linked(context, it) }.distinctBy { it.id }.forEach {
        if (System.currentTimeMillis() - (cached(context, it.id)?.optLong("at") ?: 0L) < maxAge) return@forEach
        try {
            refresh(context, it)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed++
        }
    }
    return failed
}

// ---------------------------------------------------------------- background

class MangaPassionRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val before = buildSeries(applicationContext, emptyList())
        val failed = syncAll(applicationContext, MP_MAX_AGE)
        notifyNews(applicationContext, before, buildSeries(applicationContext, emptyList()))
        if (failed > 0) Result.retry() else Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }
}

internal fun scheduleMangaPassion(context: Context) {
    val request = PeriodicWorkRequestBuilder<MangaPassionRefreshWorker>(12, TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork("mangapassion_refresh", ExistingPeriodicWorkPolicy.KEEP, request)
}

private fun notifyNews(context: Context, before: List<Series>, after: List<Series>) {
    if (!mpPrefs(context).getBoolean("notify", false)) return
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(NotificationChannel("mangapassion_news", "Manga Passion", NotificationManager.IMPORTANCE_DEFAULT))
    }
    after.forEach { series ->
        // A series without saved volumes has nothing to compare with.
        val old = before.firstOrNull { it.name == series.name && it.volumes.isNotEmpty() } ?: return@forEach
        val known = old.volumes.map { it.id }.toSet()
        val text = when {
            series.volumes.any { it.id !in known } -> "Neuer Band angekündigt"
            old.status != series.status -> "Der Status der Reihe hat sich geändert"
            else -> return@forEach
        }
        val notification = NotificationCompat.Builder(context, "mangapassion_news")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(series.edition.title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        manager.notify(("mp:" + series.name).hashCode(), notification)
    }
}
