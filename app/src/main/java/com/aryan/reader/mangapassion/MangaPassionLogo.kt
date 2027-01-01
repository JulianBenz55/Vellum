/*
 * Vellum - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.mangapassion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The Manga Passion logo (logo.svg) as a vector; use it with tint = Color.Unspecified to keep its colours. */
internal val MangaPassionLogo: ImageVector by lazy {
    ImageVector.Builder("MangaPassionLogo", 24.dp, 24.dp, 1400f, 1400f).apply {
        // The drawing sits inside a 1500 x 1500 canvas; centre it so it fills the icon.
        addGroup(translationX = -53f, translationY = -53f)
        fun shape(color: Long, data: String) = addPath(PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color(color)))
        shape(0xFFFFFFFF, "M520 156L627 230L800 600L1081 1433V1437L986 1400L930 1350L521 1030Z")
        shape(0xFF010303, "M425 254L522 331V1030C702.1 1122.4 831.0 1238.5 950 1359C787.4 1255.5 602.3 1179.5 426 1139Z")
        shape(0xFF2A4472, "M627 69C867.3 216.3 1047.5 408.3 1081 690L1081 1433C967.9 1205.1 836.5 1091.4 627 947Z")
        clearGroup()
    }.build()
}
