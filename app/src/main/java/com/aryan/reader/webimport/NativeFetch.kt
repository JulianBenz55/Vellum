/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.webimport

import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer

/**
 * The Rust library (rust/vellumfetch): downloads with redirects, cookies and URL check, and the
 * bridge to the Blood functions (blood/vfblood). Every function has a Kotlin fallback, except
 * [lastLoaded].
 */
internal object NativeFetch {
    /** False when the build has no Rust library (or in JVM tests): the Kotlin path is used. */
    val available: Boolean = try {
        System.loadLibrary("vellumfetch")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    class Response(val status: Int, val contentType: String?, val finalUrl: String, val body: ByteArray)

    /** The address is private or not http(s). */
    class BlockedUrlException : IOException("Cannot import from a private or unsupported URL")

    private external fun nativeFetch(url: String, headers: Array<String>, maxBytes: Long, timeoutMs: Int, guarded: Boolean, cookies: CookieBridge?): ByteArray
    private external fun nativeAllowed(url: String): Boolean
    private external fun nativeChapterInfo(title: String): Long
    private external fun nativeCleanText(text: ByteArray): ByteArray?

    private external fun nativeLastLoaded(urls: Array<String>, titles: Array<String>, lastUrl: String, lastTitle: String, lastPosition: Int): Int

    /** Index of the last loaded chapter, or null if it is not in the list (or without Rust). */
    fun lastLoaded(urls: List<String>, titles: List<String>, lastUrl: String, lastTitle: String, lastPosition: Int): Int? =
        if (!available) null
        else nativeLastLoaded(urls.toTypedArray(), titles.toTypedArray(), lastUrl, lastTitle, lastPosition).takeIf { it >= 0 }

    fun get(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
        timeoutMs: Int,
        guarded: Boolean = false,
        cookies: CookieBridge? = null,
    ): Response {
        val flat = headers.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
        val raw = nativeFetch(url, flat, maxBytes, timeoutMs, guarded, cookies)
        val headLength = ByteBuffer.wrap(raw, 0, 4).int
        val lines = String(raw, 4, headLength, Charsets.UTF_8).split('\n')
        val status = lines.first().toInt()
        if (status == -1) throw SocketTimeoutException("timeout")
        if (status == -3) throw BlockedUrlException()
        if (status < 0) throw IOException(lines.getOrElse(1) { "native fetch failed" })
        fun value(name: String) = lines.firstOrNull { it.startsWith("$name\t") }?.substringAfter('\t')
        return Response(status, value("content-type"), value("url") ?: url, raw.copyOfRange(4 + headLength, raw.size))
    }

    /** null without the Rust library. */
    fun allowed(url: String): Boolean? = if (available) nativeAllowed(url) else null

    /** Answer of the Blood chapter detection, or null without Blood. */
    fun chapterInfo(title: String): Long? = if (available) nativeChapterInfo(title).takeIf { it >= 0 } else null

    /** Text cleaned by Blood; unchanged without Blood. */
    fun cleanText(text: String): String =
        if (!available) text else nativeCleanText(text.toByteArray())?.toString(Charsets.UTF_8) ?: text
}
