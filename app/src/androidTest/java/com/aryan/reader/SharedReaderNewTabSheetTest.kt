package com.aryan.reader

import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aryan.reader.shared.ui.SharedReaderNewTabCandidate
import com.aryan.reader.shared.ui.SharedReaderNewTabSheetContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SharedReaderNewTabSheetTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun candidatesShowTheirTitleAndOptionalSubtitle() {
        composeRule.setContent {
            SharedReaderNewTabSheetContent(
                title = "Add book to tab",
                emptyMessage = "No other books found",
                candidates = listOf(
                    SharedReaderNewTabCandidate("one", "Sonnets", "William Shakespeare"),
                    SharedReaderNewTabCandidate("two", "Barlasch of the Guard"),
                ),
                onPick = {},
            )
        }

        composeRule.onNodeWithText("Add book to tab").assertIsDisplayed()
        composeRule.onNodeWithText("Sonnets").assertIsDisplayed()
        composeRule.onNodeWithText("William Shakespeare").assertIsDisplayed()
        composeRule.onNodeWithText("Barlasch of the Guard").assertIsDisplayed()
        composeRule.onNodeWithText("No other books found").assertDoesNotExist()
    }

    @Test
    fun selectingCandidateReturnsItsBookId() {
        val picked = mutableListOf<String>()
        composeRule.setContent {
            SharedReaderNewTabSheetContent(
                title = "Add book to tab",
                emptyMessage = "No other books found",
                candidates = listOf(
                    SharedReaderNewTabCandidate("one", "Sonnets"),
                    SharedReaderNewTabCandidate("two", "Barlasch of the Guard"),
                ),
                onPick = { picked += it },
            )
        }

        composeRule.onNodeWithText("Barlasch of the Guard").performClick()
        composeRule.runOnIdle { assertEquals(listOf("two"), picked) }
    }

    @Test
    fun emptyStateShowsMessageAndDoesNotPickABook() {
        var picked = false
        composeRule.setContent {
            SharedReaderNewTabSheetContent(
                title = "Add book to tab",
                emptyMessage = "No other books found",
                candidates = emptyList(),
                onPick = { picked = true },
            )
        }

        composeRule.onNodeWithText("Add book to tab").assertIsDisplayed()
        composeRule.onNodeWithText("No other books found").assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(!picked) }
    }
}
