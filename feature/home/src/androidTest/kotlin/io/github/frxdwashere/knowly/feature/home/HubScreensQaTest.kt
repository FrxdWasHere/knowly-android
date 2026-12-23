package io.github.frxdwashere.knowly.feature.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsActions
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Bookmarks & Notes hub + Timetable surfaces (web `/bookmarks`,
 * `/timetable`): tabs filter starred vs noted, answer expands,
 * week renders grouped by day, and the add-class editor rejects
 * an overlapping slot instead of saving it.
 */
class HubScreensQaTest {
    @get:Rule val rule = createComposeRule()

    private fun clickText(text: String) {
        rule.onNode(hasText(text) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun deck() = Deck(
        id = DeckId("d1"),
        title = "Biology",
        questions = listOf(
            Question(
                id = QuestionId("q1"),
                type = QuestionType.FLASHCARD,
                question = "What is ATP?",
                answer = "Energy currency",
            ),
            Question(
                id = QuestionId("q2"),
                type = QuestionType.FLASHCARD,
                question = "What is DNA?",
                answer = "Genetic material",
            ),
        ),
        bookmarks = setOf(QuestionId("q1")),
        notes = mapOf(QuestionId("q2") to "double helix"),
    )

    @Test fun bookmarksHubTabsAndExpand() {
        rule.setContent {
            KnowlyTheme {
                BookmarksNotesScreen(
                    decks = listOf(deck()),
                    readOnly = false,
                    onBack = {},
                    onOpenDeck = {},
                    onStudyDeck = {},
                    onSetBookmarked = { _, _, _ -> },
                    onSetNote = { _, _, _ -> },
                )
            }
        }
        rule.onNodeWithText("Bookmarks & Notes").assertIsDisplayed()
        rule.onNodeWithText("What is ATP?").assertIsDisplayed()
        clickText("Show answer")
        rule.onNodeWithText("Energy currency").assertIsDisplayed()
        rule.onNodeWithTag("hub-tab-notes")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("What is DNA?").assertIsDisplayed()
        rule.onNodeWithText("double helix").assertIsDisplayed()
    }

    @Test fun timetableWeekAndOverlapGuard() {
        var saved: List<TimetableSlot>? = null
        val slots = listOf(
            TimetableSlot(
                id = "s1", day = 0, start = "09:00", end = "10:00",
                title = "Math", room = "204",
            ),
        )
        rule.setContent {
            KnowlyTheme {
                TimetableScreen(
                    slots = slots,
                    deckOptions = listOf("d1" to "Biology"),
                    readOnly = false,
                    onBack = {},
                    onSaveSlots = { saved = it },
                    onOpenDeck = {},
                )
            }
        }
        rule.onNodeWithText("Timetable").assertIsDisplayed()
        rule.onNodeWithText("Math").assertIsDisplayed()
        rule.onNodeWithTag("hub-add-class").assertIsDisplayed()
        // The tag sits on KnowlyButton's shadow wrapper box; the
        // clickable merged node is the labelled inner row (its
        // OnClick is not merged up into the wrapper), so click by
        // text + click action like Save below.
        clickText("Add a class")
        // Default draft is today 09:00-10:00 with no title: saving
        // must surface the title error, never persist. The error
        // lives outside the editor's bounded scroll column, beside
        // Save — as the scroll column's last item it composed
        // below the fold and assertIsDisplayed failed on CI
        // 51361037546 even though the guard had fired.
        clickText("Save")
        rule.onNodeWithTag("hub-slot-error").assertIsDisplayed()
        assertEquals(null, saved)
        // Now the overlap guard proper: named, moved to Monday,
        // still 09:00-10:00 — clashes with Math, must not persist.
        rule.onNodeWithTag("hub-slot-title")
            .performTextReplacement("Science")
        clickText("Mon")
        clickText("Save")
        rule.onNodeWithTag("hub-slot-error").assertIsDisplayed()
        rule.onNodeWithText("overlaps with", substring = true)
            .assertIsDisplayed()
        assertEquals(null, saved)
        assertTrue(slots.size == 1)
    }

    @Test fun timetableEmptyState() {
        rule.setContent {
            KnowlyTheme {
                TimetableScreen(
                    slots = emptyList(),
                    deckOptions = emptyList(),
                    readOnly = true,
                    onBack = {},
                    onSaveSlots = {},
                    onOpenDeck = {},
                )
            }
        }
        rule.onNodeWithTag("hub-timetable-empty").assertIsDisplayed()
    }
}
