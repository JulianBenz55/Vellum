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
import com.aryan.reader.data.RecentFileItem
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Outbox for finished volumes. Every change is written to disk first and sent by a worker as soon
 * as there is a network, also after the app was closed. Rating and note are read when sending, so
 * the newest version goes out.
 */
internal object RanobeAutoSync {
    private const val OUTBOX = "ranobedb_outbox"
    private const val WORK = "ranobedb_outbox"

    private fun outbox(context: Context) = context.getSharedPreferences(OUTBOX, Context.MODE_PRIVATE)
    private fun settings(context: Context) = context.getSharedPreferences("ranobedb", Context.MODE_PRIVATE)

    fun volumeFinished(context: Context, book: RecentFileItem) {
        val app = context.applicationContext
        val name = book.seriesName?.trim().orEmpty()
        val prefs = settings(app)
        if (name.isEmpty() || prefs.getInt("series:$name", 0) == 0 ||
            prefs.getString("token", "").isNullOrBlank() || !prefs.getBoolean("auto:$name", false)
        ) return
        val special = isSpecialBook(name, book)
        val number = (if (special) volumeNumber.find(book.title ?: book.displayName)?.groupValues?.get(1)?.toIntOrNull() else null)
            ?: book.seriesIndex?.toInt()
        if (number == null) {
            prefs.edit().putString("last:$name", app.getString(R.string.ranobe_error, app.getString(R.string.ranobe_volume_no_number))).apply()
            return
        }
        val item = JSONObject().put("name", name).put("number", number).put("special", special).put("at", System.currentTimeMillis())
        outbox(app).edit().putString(book.bookId, item.toString()).apply()
        prefs.edit().putString("last:$name", app.getString(R.string.ranobe_queued, number)).apply()
        flush(app)
    }

    /** Schedules sending; does nothing while the outbox is empty. */
    fun flush(context: Context) {
        if (outbox(context).all.isEmpty()) return
        val request = OneTimeWorkRequestBuilder<RanobeOutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            // Several taps on the stars become one request.
            .setInitialDelay(3, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // REPLACE is safe: an entry leaves the outbox only after the site accepted it.
        SafeWorkManager.enqueueUniqueWork(context, WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /** @return false when it should be tried again later (no connection, rate limit, server error). */
    suspend fun sendAll(context: Context): Boolean {
        val queue = outbox(context)
        val prefs = settings(context)
        val token = prefs.getString("token", "").orEmpty()
        if (token.isBlank()) return true
        BookReviewStore.load(context)
        for ((bookId, raw) in queue.all.toMap()) {
            val item = JSONObject(raw as? String ?: continue)
            val name = item.getString("name")
            val number = item.getInt("number")
            val seriesId = prefs.getInt("series:$name", 0)
            fun done(message: String?) {
                // Changed again while sending: keep it for the next run.
                if (queue.getString(bookId, null) == raw) queue.edit().remove(bookId).apply()
                if (message != null) prefs.edit().putString("last:$name", message).apply()
            }
            if (seriesId == 0) {
                done(null) // the series was disconnected meanwhile
                continue
            }
            try {
                val books = parseVolumes(call(token, "/series/$seriesId").getJSONObject("series").getJSONArray("books"))
                val remote = matchVolume(books, name, number, prefs.getInt("offset:$name", 0), item.getBoolean("special"))
                if (remote == null) {
                    done(context.getString(R.string.ranobe_error, context.getString(R.string.ranobe_volume_not_found, number)))
                    continue
                }
                call(token, "/user/book/${remote.id}", entry("Finished", bookStars(bookId), reviewNote(bookId)))
                done(context.getString(R.string.ranobe_sent_volume, number))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return false
            } catch (e: RanobeHttpException) {
                if (e.code == 429 || e.code >= 500) return false
                val message = context.getString(R.string.ranobe_error, e.message ?: "")
                // A rejected token is fixable: keep the entry until the next start or finished book.
                if (e.code == 401 || e.code == 403) {
                    prefs.edit().putString("last:$name", message).apply()
                    return true
                }
                done(message)
            } catch (e: Exception) {
                done(context.getString(R.string.ranobe_error, e.message ?: ""))
            }
        }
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
