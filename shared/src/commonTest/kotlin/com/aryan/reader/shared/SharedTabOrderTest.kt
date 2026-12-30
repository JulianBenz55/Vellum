package com.aryan.reader.shared

import com.aryan.reader.shared.ui.openTabDragEdgeOverflow
import com.aryan.reader.shared.ui.openTabsForSwitcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SharedTabOrderTest {
    @Test
    fun movingDownAndUpUsesTheTargetSlot() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), ids.movedItem(0, 2))
        assertEquals(listOf("b", "a", "c"), ids.movedItem(0, 1))
        assertEquals(listOf("c", "a", "b"), ids.movedItem(2, 0))
        assertEquals(listOf("a", "c", "b"), ids.movedItem(2, 1))
    }

    @Test
    fun invalidOrUnchangedMovesPreserveTheOriginalList() {
        val ids = listOf("a", "b", "c")
        assertSame(ids, ids.movedItem(1, 1))
        assertSame(ids, ids.movedItem(-1, 0))
        assertSame(ids, ids.movedItem(0, 3))
    }

    @Test
    fun staleDragOrderCannotDropTabsOpenedDuringTheDrag() {
        val open = listOf("a", "b", "c")
        assertEquals(listOf("c", "b", "a"), open.reorderedOpenTabs(listOf("c", "b", "a")))
        assertEquals(listOf("c", "a", "b"), open.reorderedOpenTabs(listOf("d", "c", "a")))
        assertEquals(listOf("c", "a", "b"), open.reorderedOpenTabs(listOf("c", "a", "c")))
    }

    @Test
    fun reducerReordersOnlyOneReaderAndPreservesActiveTabs() {
        val state = AppTabState(
            fixedLayout = AppTabGroup(listOf("p1", "p2", "p3"), activeBookId = "p2"),
            text = AppTabGroup(listOf("t1", "t2"), activeBookId = "t2"),
        )
        val moved = state.reduce(
            AppAction.BookTabsReordered(ReaderTabKind.FIXED_LAYOUT, listOf("p2", "p3", "p1")),
        )
        assertEquals(listOf("p2", "p3", "p1"), moved.fixedLayout.openBookIds)
        assertEquals("p2", moved.fixedLayout.activeBookId)
        assertEquals(listOf("t1", "t2"), moved.text.openBookIds)
        assertEquals("t2", moved.text.activeBookId)
        assertSame(state, state.reduce(
            AppAction.BookTabsReordered(ReaderTabKind.FIXED_LAYOUT, listOf("p1", "p2", "p3")),
        ))
    }

    @Test
    fun mobileSwitcherUsesTheSameOrderAsTheReaderStrip() {
        val state = SharedReaderScreenState(
            rawLibraryBooks = listOf(epub("t1"), epub("t2"), epub("t3")),
            textOpenTabs = listOf(epub("t1"), epub("t2"), epub("t3")),
            textOpenTabIds = listOf("t1", "t2", "t3"),
            activeTextTabBookId = "t1",
        )
        val moved = state.withMobileTabsReordered(ReaderTabKind.TEXT, listOf("t2", "t3", "t1"))
        assertEquals(listOf("t2", "t3", "t1"), moved.textOpenTabIds)
        assertEquals(listOf("t2", "t3", "t1"), moved.textOpenTabs.map { it.id })
        assertEquals("t1", moved.activeTextTabBookId)
        assertEquals(listOf("t2", "t3", "t1"), moved.openTabsForSwitcher().map { it.bookId })
    }

    @Test
    fun edgeOverflowScrollsOnlyByTheAmountPastTheEdge() {
        assertEquals(0f, openTabDragEdgeOverflow(200f, 0, 480, 48f))
        assertEquals(0f, openTabDragEdgeOverflow(48f, 0, 480, 48f))
        assertEquals(0f, openTabDragEdgeOverflow(432f, 0, 480, 48f))
        assertEquals(30f, openTabDragEdgeOverflow(462f, 0, 480, 48f))
        assertEquals(-20f, openTabDragEdgeOverflow(28f, 0, 480, 48f))
    }

    private fun epub(id: String) = BookItem(
        id = id,
        path = "/books/$id.epub",
        type = FileType.EPUB,
        displayName = "$id.epub",
        timestamp = 1L,
    )
}
