/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.ranobe

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import com.aryan.reader.BookReviewStore
import com.aryan.reader.R
import com.aryan.reader.SafeWorkManager
import com.aryan.reader.bookStars
import com.aryan.reader.data.AppDatabase
import com.aryan.reader.data.RecentFileItem
import com.aryan.reader.data.SYSTEM_TAG_FINISHED
import com.aryan.reader.data.toRecentFileItem
import com.aryan.reader.seriesStarValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Outbox for everything that goes to RanobeDB: volumes and their series entry. Every change is
 * written to disk first and sent by a worker as soon as there is a network, also after the app was
 * closed. Rating, note and reading state are read when sending, so the newest version goes out.
 */
internal object RanobeAutoSync {
    private const val WORK = "ranobedb_outbox"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun settings(context: Context) = context.getSharedPreferences("ranobedb", Context.MODE_PRIVATE)

    /** Linked series, a token and automatic sending: only then changes go out on their own. */
    fun isAutomatic(context: Context, series: String): Boolean {
        val prefs = settings(context)
        return series.isNotEmpty() && prefs.getInt("series:$series", 0) != 0 &&
            !prefs.getString("token", "").isNullOrBlank() && prefs.getBoolean("auto:$series", false)
    }

    fun volumeFinished(context: Context, book: RecentFileItem) {
        val app = context.applicationContext
        val series = book.seriesName?.trim().orEmpty()
        // Remembered, so opening the book again later does not turn "Finished" back into "Reading".
        settings(app).edit().putBoolean("done:${book.bookId}", true).apply()
        if (!isAutomatic(app, series)) return
        enqueue(app, book.bookId, series, book.title ?: book.displayName)
        flush(app)
    }

    /** A rating or note changed. [key] is a book id, or "series:<name>" for a series rating. */
    fun reviewChanged(context: Context, key: String) {
        val app = context.applicationContext
        scope.launch {
            if (key.startsWith(SERIES_KEY_PREFIX)) {
                val series = key.removePrefix(SERIES_KEY_PREFIX)
                if (!isAutomatic(app, series)) return@launch
                enqueue(app, key, series, series)
            } else {
                val book = AppDatabase.getDatabase(app).recentFileDao().getFileByBookId(key)?.toRecentFileItem() ?: return@launch
                val series = book.seriesName?.trim().orEmpty()
                if (!isAutomatic(app, series)) return@launch
                enqueue(app, key, series, book.title ?: book.displayName)
            }
            flush(app)
        }
    }

    /** The "Synchronise" button: every volume with something to say, then the series. */
    fun syncSeries(context: Context, series: String, volumes: List<RecentFileItem>) {
        val app = context.applicationContext
        volumes.filter { it.isRead() || bookStars(it.bookId) != null || reviewNote(it.bookId) != null }
            .forEach { enqueue(app, it.bookId, series, it.title ?: it.displayName, manual = true) }
        enqueue(app, SERIES_KEY_PREFIX + series, series, series, manual = true)
        flush(app, delaySeconds = 0)
    }

    /** "Send again": one entry, or all failed ones when [key] is null. */
    fun retry(context: Context, key: String? = null) {
        val app = context.applicationContext
        RanobeOutbox.all(app)
            .filter { if (key == null) it.state == SendState.FAILED else it.key == key }
            .forEach { RanobeOutbox.put(app, it.copy(state = SendState.WAITING, error = null, manual = true, at = System.currentTimeMillis())) }
        flush(app, delaySeconds = 0)
    }

    private fun enqueue(context: Context, key: String, series: String, title: String, manual: Boolean = false) {
        val old = RanobeOutbox.get(context, key)
        val entry = (old ?: OutboxEntry(key, series, title)).copy(
            series = series,
            title = title,
            state = SendState.WAITING,
            error = null,
            manual = manual || (old?.state == SendState.WAITING && old.manual),
            at = System.currentTimeMillis(),
        )
        RanobeOutbox.put(context, entry)
    }

    /** Schedules sending; does nothing while nothing is waiting. */
    fun flush(context: Context, delaySeconds: Long = 3) {
        if (RanobeOutbox.all(context).none { it.state == SendState.WAITING }) return
        val request = OneTimeWorkRequestBuilder<RanobeOutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            // Several taps on the stars become one request.
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // REPLACE is safe: an entry counts as sent only after the site accepted it.
        SafeWorkManager.enqueueUniqueWork(context, WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /** @return false when it should be tried again later (no connection, rate limit, server error). */
    suspend fun sendAll(context: Context): Boolean {
        val prefs = settings(context)
        val token = prefs.getString("token", "").orEmpty()
        if (token.isBlank()) return true
        if (RanobeOutbox.all(context).none { it.state == SendState.WAITING }) return true
        BookReviewStore.load(context)

        val database = AppDatabase.getDatabase(context)
        val library = database.recentFileDao().getAllFiles().map { it.toRecentFileItem() }
        val finishedTag = database.seriesDao().observeEffectiveBookTags().first()
            .filter { it.tagId == SYSTEM_TAG_FINISHED }.map { it.bookId }.toSet()
        fun isDone(book: RecentFileItem) =
            book.isRead() || book.bookId in finishedTag || prefs.getBoolean("done:${book.bookId}", false)
        fun volumesOf(series: String) = library.filter { it.seriesName?.trim() == series }

        val cache = mutableMapOf<Int, List<RemoteVolume>>()
        suspend fun remoteVolumes(seriesId: Int) = cache[seriesId]
            ?: parseVolumes(call(token, "/series/$seriesId").getJSONObject("series").getJSONArray("books"))
                .also { cache[seriesId] = it }

        // Volumes first: every sent volume also queues its series, which is handled afterwards.
        for (seriesPass in listOf(false, true)) {
            val waiting = RanobeOutbox.all(context)
                .filter { it.state == SendState.WAITING && it.isSeries == seriesPass }.sortedBy { it.at }
            for (queued in waiting) {
                val raw = RanobeOutbox.raw(context, queued.key) ?: continue
                val item = OutboxEntry.fromJson(queued.key, raw) ?: continue
                val series = item.series
                val seriesId = prefs.getInt("series:$series", 0)
                fun settle(result: OutboxEntry?) = RanobeOutbox.settle(context, raw, result, item.key)
                fun failed(message: String) = settle(item.copy(state = SendState.FAILED, error = message, at = System.currentTimeMillis()))
                fun later(message: String) = settle(item.copy(error = message))

                // Disconnected, or automatic sending switched off meanwhile.
                if (seriesId == 0 || (!item.manual && !prefs.getBoolean("auto:$series", false))) {
                    settle(null)
                    continue
                }
                try {
                    val own = volumesOf(series)
                    val offset = prefs.getInt("offset:$series", 0)
                    if (!item.isSeries) {
                        val book = own.firstOrNull { it.bookId == item.key }
                        if (book == null) {
                            failed(context.getString(R.string.ranobe_book_gone))
                            continue
                        }
                        val done = isDone(book)
                        val stars = bookStars(book.bookId)
                        val note = clampNote(reviewNote(book.bookId))
                        if (!shouldSendVolume(done, stars != null, note != null, prefs.getBoolean("sent:${book.bookId}", false))) {
                            settle(null)
                            continue
                        }
                        val special = isSpecialBook(series, book)
                        val number = (if (special) volumeNumber.find(book.title ?: book.displayName)?.groupValues?.get(1)?.toIntOrNull() else null)
                            ?: book.seriesIndex?.toInt()
                        if (number == null) {
                            failed(context.getString(R.string.ranobe_volume_no_number))
                            continue
                        }
                        val remote = matchVolume(remoteVolumes(seriesId), series, number, offset, special)
                        if (remote == null) {
                            failed(context.getString(R.string.ranobe_volume_not_found, number))
                            continue
                        }
                        val status = if (done) "Finished" else "Reading"
                        val payload = entry(status, stars, note)
                        call(token, "/user/book/${remote.id}", payload)
                        prefs.edit().putBoolean("sent:${book.bookId}", true).putBoolean("done:${book.bookId}", done).apply()
                        settle(
                            item.copy(
                                state = SendState.SENT, error = null, at = System.currentTimeMillis(), number = number,
                                sentStatus = status, sentScore = if (payload.has("score")) payload.getDouble("score") else null, sentNote = note,
                            ),
                        )
                        enqueue(context, SERIES_KEY_PREFIX + series, series, series, manual = item.manual)
                    } else {
                        val stars = seriesStarValue(series, own)
                        if (stars == null && own.none { isDone(it) || reviewNote(it.bookId) != null }) {
                            settle(null)
                            continue
                        }
                        val remote = remoteVolumes(seriesId)
                        val reading = seriesReading(
                            own.map { VolumeFlags(isDone(it), isSpecialBook(series, it)) },
                            remote.count { it.special == isSpecialName(series) },
                        )
                        val status = if (reading.complete) "Finished" else "Reading"
                        val note = clampNote(reviewNote(item.key))
                        val payload = entry(status, stars, note)
                            .put("volumes_read", reading.volumesRead)
                            .put("langs", JSONArray().put(prefs.getString("lang:$series", "en") ?: "en"))
                            .put("formats", JSONArray())
                        call(token, "/user/series/$seriesId", payload)
                        settle(
                            item.copy(
                                state = SendState.SENT, error = null, at = System.currentTimeMillis(),
                                sentStatus = status, sentScore = if (payload.has("score")) payload.getDouble("score") else null,
                                sentNote = note, sentVolumesRead = reading.volumesRead,
                            ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    later(context.getString(R.string.ranobe_no_connection))
                    return false
                } catch (e: RanobeHttpException) {
                    if (e.code == 429 || e.code >= 500) {
                        later(context.getString(R.string.ranobe_server_busy))
                        return false
                    }
                    if (e.code == 401 || e.code == 403) {
                        // The token is wrong for everything: show it on all waiting lines, "send again" fixes them.
                        RanobeOutbox.all(context).filter { it.state == SendState.WAITING }.forEach {
                            RanobeOutbox.put(context, it.copy(state = SendState.FAILED, error = context.getString(R.string.ranobe_token_rejected)))
                        }
                        return true
                    }
                    failed(e.message.orEmpty())
                } catch (e: Exception) {
                    failed(e.message ?: context.getString(R.string.ranobe_failed))
                }
            }
        }
        RanobeOutbox.prune(context)
        return true
    }
}

/** The newest written note of a book. */
internal fun reviewNote(bookId: String): String? =
    BookReviewStore.reviews[bookId].orEmpty().filter { it.text.isNotBlank() }.maxByOrNull { it.updatedAt }?.text

class RanobeOutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (RanobeAutoSync.sendAll(applicationContext)) Result.success() else Result.retry()
}
