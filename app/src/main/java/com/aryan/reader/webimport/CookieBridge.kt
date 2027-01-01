/*
 * Vellum - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.webimport

import android.webkit.CookieManager

/** The cookies of the in-app browser, called from Rust. Failures never stop a download. */
internal object CookieBridge {
    fun get(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)
    } catch (e: Exception) {
        null // no WebView on this device: continue without a session
    }

    fun set(url: String, cookie: String) {
        try {
            CookieManager.getInstance().setCookie(url, cookie)
        } catch (e: Exception) {
            // Cookies are a convenience for the session.
        }
    }
}
