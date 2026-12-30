package com.aryan.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aryan.reader.shared.ReaderTabKind
import com.aryan.reader.shared.ui.SharedOpenTab
import com.aryan.reader.shared.ui.SharedTabsMenuButton
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SharedTabsMenuButtonTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun menuListsBothReaderKindsAndHandlesSelectCloseAndCloseAll() {
        val tabs = listOf(
            SharedOpenTab(
                bookId = "epub",
                title = "Dune",
                kind = ReaderTabKind.TEXT,
                isActive = true,
                chapterNumber = 5,
                progressPercent = 62,
            ),
            SharedOpenTab(
                bookId = "pdf",
                title = "Manual",
                kind = ReaderTabKind.FIXED_LAYOUT,
                pageNumber = 12,
            ),
        )
        var selected: String? = null
        var closed: String? = null
        var closeAll = false

        composeRule.setContent {
            MaterialTheme {
                SharedTabsMenuButton(
                    tabs = tabs,
                    label = "Tabs",
                    openTabsDescription = "Open tabs",
                    closeTabDescription = "Close tab",
                    openCountLabel = "2 open",
                    epubLabel = "EPUB",
                    pdfLabel = "PDF",
                    closeAllLabel = "Close all tabs",
                    onCloseAllTabs = { closeAll = true },
                    onTabSelected = { selected = it.bookId },
                    onTabClosed = { closed = it.bookId },
                )
            }
        }

        composeRule.onNodeWithTag("HomeTabsPanel").assertDoesNotExist()
        composeRule.onNodeWithText("Tabs").assertIsDisplayed()
        composeRule.onNodeWithTag("HomeTabsButton").performClick()
        composeRule.onNodeWithTag("HomeTabsPanel").assertIsDisplayed()
        composeRule.onNodeWithText("2 open").assertIsDisplayed()
        composeRule.onNodeWithText("EPUB").assertIsDisplayed()
        composeRule.onNodeWithText("PDF").assertIsDisplayed()
        composeRule.onNodeWithText("Chapter 5 · 62%").assertIsDisplayed()
        composeRule.onNodeWithText("Page 12").assertIsDisplayed()

        composeRule.onNodeWithTag("HomeTab_pdf").performClick()
        composeRule.runOnIdle { assertEquals("pdf", selected) }
        composeRule.onNodeWithTag("HomeTabsPanel").assertDoesNotExist()

        composeRule.onNodeWithTag("HomeTabsButton").performClick()
        composeRule.onNodeWithTag("HomeTabClose_epub").performClick()
        composeRule.runOnIdle { assertEquals("epub", closed) }
        composeRule.onNodeWithTag("HomeTabsPanel").assertIsDisplayed()

        composeRule.onNodeWithTag("HomeTabsCloseAll").performClick()
        composeRule.runOnIdle { assertEquals(true, closeAll) }
        composeRule.onNodeWithTag("HomeTabsPanel").assertDoesNotExist()
    }

    @Test
    fun buttonIsHiddenWhenThereAreNoOpenTabs() {
        composeRule.setContent {
            MaterialTheme {
                SharedTabsMenuButton(
                    tabs = emptyList(),
                    label = "Tabs",
                    openTabsDescription = "Open tabs",
                    closeTabDescription = "Close tab",
                    onTabSelected = {},
                    onTabClosed = {},
                )
            }
        }

        composeRule.onNodeWithTag("HomeTabsButton").assertDoesNotExist()
    }
}
