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
package com.aryan.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aryan.reader.data.RecentFileItem
import com.aryan.reader.shared.SortOrder

private const val RootKey = "shelf-root"

/** Weg durch die Regale, um vorwärts und zurück zu unterscheiden. */
private class ShelfTrail(start: String) {
    private val path = mutableListOf(start)
    var back = false
        private set

    fun isCurrent(key: String) = path.last() == key

    fun visit(key: String) {
        if (path.last() == key) return
        val index = path.indexOf(key)
        back = index >= 0 || key == RootKey
        if (index >= 0) {
            while (path.lastIndex > index) path.removeAt(path.lastIndex)
        } else {
            if (key == RootKey) path.clear()
            path.add(key)
        }
    }
}

/**
 * Regalbereich mit feststehender Navigationsleiste und "Shared Axis X"-Übergang.
 * Jede Seite behält ihr eigenes Regal (kein Umspringen während der Animation) und ihre Scrollposition.
 */
@Composable
internal fun UnifiedShelvesSection(
    modifier: Modifier,
    shelves: List<Shelf>,
    selectedShelfId: String?,
    selectedBookIds: Set<String>,
    downloadingBookIds: Set<String>,
    usePdfFileNameAsDisplayName: Boolean,
    widthSizeClass: WindowWidthSizeClass,
    onShelfSelected: (Shelf) -> Unit,
    onBreadcrumbNavigate: (String?) -> Unit,
    onRenameShelf: (String) -> Unit,
    onDeleteShelf: (String) -> Unit,
    onAddBooks: (String) -> Unit,
    onBookClick: (RecentFileItem) -> Unit,
    onBookLongClick: (RecentFileItem) -> Unit,
    onBookTitleClick: (RecentFileItem) -> Unit = onBookClick,
    sortOrder: SortOrder = SortOrder.RECENT,
    onReorderShelf: (shelfId: String, orderedBookIds: List<String>) -> Unit = { _, _ -> },
    smartListRoots: List<Shelf> = emptyList(),
    onManageSeries: ((String) -> Unit)? = null,
    onOpenNotebook: (() -> Unit)? = null,
    notebookCounts: Pair<Int, Int> = 0 to 0,
) {
    val key = selectedShelfId ?: RootKey
    val trail = remember { ShelfTrail(key) }
    val touch = remember { arrayOf(TransformOrigin.Center) }
    // Jede neue Seite liegt über der alten, sonst schluckt die ausblendende Seite Taps.
    val step = remember { floatArrayOf(0f) }
    val hasNavigated = remember { booleanArrayOf(false) }
    val origins = remember { HashMap<String, TransformOrigin>() }
    if (!trail.isCurrent(key)) {
        trail.visit(key)
        hasNavigated[0] = true
        step[0] += 1f
        if (!trail.back) origins[key] = touch[0]
    }
    val saved = rememberSaveableStateHolder()
    val actions = remember { mutableStateMapOf<String, @Composable () -> Unit>() }

    // Die Leiste bleibt beim Seitenwechsel bestehen: nur neue Einträge animieren herein.
    val entries = remember(shelves, selectedShelfId) {
        com.aryan.reader.shared.ui.genericShelfBreadcrumbPath(
            currentShelfId = selectedShelfId,
            lookup = { id -> shelves.find { it.id == id } },
            idOf = { it.id },
            nameOf = { it.name },
            parentIdOf = { it.parentShelfId },
        )
    }
    // Eine einzelne Reihe hat ihren eigenen Kopf und keine Leiste.
    val showBar = selectedShelfId != null && !isVirtualSeriesShelfId(selectedShelfId)

    Column(modifier) {
        AnimatedVisibility(
            visible = showBar,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
            exit = ExitTransition.None,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    com.aryan.reader.shared.ui.SharedMobileShelfBreadcrumb(
                        entries = entries,
                        onNavigate = { onBreadcrumbNavigate(it.id) },
                        homeContentDescription = stringResource(R.string.tab_shelves),
                        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                actions[key]?.invoke()
            }
        }
        AnimatedContent(
            targetState = key,
            modifier = Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                // Merkt sich, wo getippt wurde: von dort öffnet sich die nächste Seite.
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.changedToDownIgnoreConsumed() }
                            ?.let {
                                touch[0] = TransformOrigin(it.position.x / size.width, it.position.y / size.height)
                            }
                    }
                }
            },
            transitionSpec = {
                val back = trail.back
                val origin = origins[if (back) initialState else targetState] ?: TransformOrigin.Center
                // Nur Skalierung und Deckkraft: läuft auf der GPU, ohne neu zu messen.
                val move = spring<Float>(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = 0.001f)
                val fade = spring<Float>(stiffness = Spring.StiffnessMediumLow)
                val enter = if (back) {
                    scaleIn(move, initialScale = 1.06f) + fadeIn(fade)
                } else {
                    scaleIn(move, initialScale = 0.8f, transformOrigin = origin) + fadeIn(fade)
                }
                val exit = if (back) {
                    scaleOut(move, targetScale = 0.8f, transformOrigin = origin) + fadeOut(fade)
                } else {
                    scaleOut(move, targetScale = 1.06f) + fadeOut(fade)
                }
                ContentTransform(enter, exit, targetContentZIndex = step[0], sizeTransform = null)
            },
            label = "shelfNavigation",
        ) { shown ->
            val corner = transition.animateDp(
                transitionSpec = { spring(dampingRatio = 1f, stiffness = 380f) },
                label = "corner",
            ) { if (it == EnterExitState.Visible) 0.dp else 32.dp }
            val moving = transition.currentState != transition.targetState
            val surface = MaterialTheme.colorScheme.background
            val navigated = remember { hasNavigated[0] }
            saved.SaveableStateProvider(shown) {
                CompositionLocalProvider(com.aryan.reader.shared.ui.LocalSkipCardEntrance provides navigated) {
                    UnifiedShelfPage(
                        onActions = { actions[shown] = it },
                        modifier = Modifier.fillMaxSize().then(
                            if (moving) {
                                // Der Wert wird erst beim Zeichnen gelesen: kein Neuaufbau je Bild.
                                Modifier.graphicsLayer {
                                    shape = RoundedCornerShape(corner.value.coerceAtLeast(0.dp))
                                    clip = true
                                }.background(surface)
                            } else {
                                Modifier
                            },
                        ),
                        shelves = shelves,
                        selectedShelfId = shown.takeIf { it != RootKey },
                        selectedBookIds = selectedBookIds,
                        downloadingBookIds = downloadingBookIds,
                        usePdfFileNameAsDisplayName = usePdfFileNameAsDisplayName,
                        widthSizeClass = widthSizeClass,
                        onShelfSelected = onShelfSelected,
                        onBreadcrumbNavigate = onBreadcrumbNavigate,
                        onRenameShelf = onRenameShelf,
                        onDeleteShelf = onDeleteShelf,
                        onAddBooks = onAddBooks,
                        onBookClick = onBookClick,
                        onBookLongClick = onBookLongClick,
                        onBookTitleClick = onBookTitleClick,
                        sortOrder = sortOrder,
                        onReorderShelf = onReorderShelf,
                        smartListRoots = smartListRoots,
                        onManageSeries = onManageSeries,
                        onOpenNotebook = onOpenNotebook,
                        notebookCounts = notebookCounts,
                    )
                }
            }
        }
    }
}
