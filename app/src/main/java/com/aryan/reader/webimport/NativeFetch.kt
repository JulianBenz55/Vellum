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
 * One HTTP GET hop done in Rust (rust/vellumfetch): pooled HTTP/2 connections, gzip/brotli.
 * Redirects are NOT followed, so [NovelUrlGuard] still checks every hop in Kotlin.
 */
internal object NativeFetch {
    /** False when the build has no Rust library (or in JVM tests): the Kotlin path is used. */
    val available: Boolean = try {
        System.loadLibrary("vellumfetch")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    class Response(val status: Int, val contentType: String?, val location: String?, val cookies: List<String>, val body: ByteArray)

    private external fun nativeGet(url: String, headers: Array<String>, maxBytes: Long, timeoutMs: Int): ByteArray

    fun get(url: String, headers: Map<String, String>, maxBytes: Long, timeoutMs: Int): Response {
        val flat = headers.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
        val raw = nativeGet(url, flat, maxBytes, timeoutMs)
        val headLength = ByteBuffer.wrap(raw, 0, 4).int
        val lines = String(raw, 4, headLength, Charsets.UTF_8).split('\n')
        val status = lines.first().toInt()
        if (status == -1) throw SocketTimeoutException("timeout")
        if (status < 0) throw IOException(lines.getOrElse(1) { "native fetch failed" })
        fun values(name: String) = lines.filter { it.startsWith("$name\t") }.map { it.substringAfter('\t') }
        return Response(
            status,
            values("content-type").firstOrNull(),
            values("location").firstOrNull(),
            values("set-cookie"),
            raw.copyOfRange(4 + headLength, raw.size),
        )
    }
}
