package com.aryan.reader

import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.aryan.reader.shared.ui.SharedDrawerTabRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SharedDrawerTabRowTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun rowSelectionAndCloseAreIndependentActions() {
        var selected: String? = null
        var closed: String? = null
        composeRule.setContent {
            androidx.compose.foundation.layout.Column {
                SharedDrawerTabRow(
                    title = "Selected",
                    isSelected = true,
                    onSelect = { selected = "selected" },
                    onClose = { closed = "selected" },
                    closeContentDescription = "Close tab",
                    testTag = "Tab_selected",
                    closeTestTag = "Tab_selected_close",
                )
                SharedDrawerTabRow(
                    title = "Other",
                    isSelected = false,
                    onSelect = { selected = "other" },
                    onClose = { closed = "other" },
                    closeContentDescription = "Close tab",
                    testTag = "Tab_other",
                    closeTestTag = "Tab_other_close",
                )
            }
        }

        composeRule.onNodeWithTag("Tab_selected").assertIsSelected()
        composeRule.onNodeWithTag("Tab_other").assertIsNotSelected()
        composeRule.onNodeWithTag("Tab_other").performClick()
        composeRule.runOnIdle {
            assertEquals("other", selected)
            assertEquals(null, closed)
        }

        composeRule.onNodeWithTag("Tab_other_close").performClick()
        composeRule.runOnIdle {
            assertEquals("other", selected)
            assertEquals("other", closed)
        }
    }

    @Test
    fun closeButtonCanBeFoundByItsAccessibleDescription() {
        var closed = false
        composeRule.setContent {
            SharedDrawerTabRow(
                title = "Book",
                isSelected = false,
                onSelect = {},
                onClose = { closed = true },
                closeContentDescription = "Close tab",
            )
        }

        composeRule.onNodeWithContentDescription("Close tab").performClick()
        composeRule.runOnIdle { assertEquals(true, closed) }
    }
}
