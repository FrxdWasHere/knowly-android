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
import io.github.frxdwashere.knowly.core.designsystem.LabelPickerDialog
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.TimetableSlot
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.PaperSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Bookmarks & Notes hub + Timetable + Binder Labels surfaces
 * (web `/bookmarks`, `/timetable`, `/labels`): tabs filter
 * starred vs noted, answer expands, week renders grouped by
 * day, the add-class editor rejects an overlapping slot, the
 * label editor rejects a blank name then saves, the picker
 * toggles, the library label filter narrows the deck list, and
 * the past-paper shelf filters by label and sticks labels
 * through its picker.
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

    @Test fun labelsManagerCreateAndBlankNameGuard() {
        var saved: List<BinderLabel>? = null
        val existing = BinderLabel("l1", "Term 1", "blue", "📌")
        rule.setContent {
            KnowlyTheme {
                LabelsScreen(
                    labels = listOf(existing),
                    counts = mapOf("l1" to 2),
                    readOnly = false,
                    onBack = {},
                    onSaveLabels = { saved = it },
                    onDeleteLabel = {},
                )
            }
        }
        rule.onNodeWithText("Binder Labels").assertIsDisplayed()
        rule.onNodeWithText("Term 1").assertIsDisplayed()
        rule.onNodeWithText("stuck on 2 items").assertIsDisplayed()
        clickText("New label")
        // Blank name must surface the error, never persist.
        clickText("Create a label")
        rule.onNodeWithTag("labels-error").assertIsDisplayed()
        assertEquals(null, saved)
        rule.onNodeWithTag("labels-name-field")
            .performTextReplacement("Needs practice")
        rule.onNodeWithTag("labels-colour-rose")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        clickText("Create a label")
        assertEquals(2, saved?.size)
        assertEquals("Needs practice", saved?.get(1)?.name)
        assertEquals("rose", saved?.get(1)?.color)
        assertTrue(saved?.get(1)?.id?.isNotEmpty() == true)
    }

    @Test fun labelPickerToggles() {
        var picked: List<String>? = null
        val labels = listOf(
            BinderLabel("l1", "Term 1", "blue"),
            BinderLabel("l2", "Hard", "rose"),
        )
        rule.setContent {
            KnowlyTheme {
                LabelPickerDialog(
                    labels = labels,
                    labelIds = listOf("l1"),
                    description = "Stick labels on this deck.",
                    onChange = { picked = it },
                    onManage = {},
                    onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("Binder labels").assertIsDisplayed()
        rule.onNodeWithTag("labels-pick-l2")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(listOf("l1", "l2"), picked)
    }

    @Test fun libraryLabelFilterNarrowsDecks() {
        val labels = listOf(BinderLabel("l1", "Term 1", "blue"))
        rule.setContent {
            KnowlyTheme {
                LibraryScreen(
                    state = LibraryState(
                        profile = AppProfile.LOCAL,
                        isDemo = false,
                        decks = listOf(
                            DeckSummary(
                                id = DeckId("bio"),
                                title = "Cell Biology",
                                cardCount = 10, dueCount = 2,
                                subject = "Science",
                                labelIds = listOf("l1"),
                            ),
                            DeckSummary(
                                id = DeckId("chem"),
                                title = "Chemistry",
                                cardCount = 8, dueCount = 1,
                                subject = "Science",
                            ),
                        ),
                    ),
                    query = "",
                    onQueryChange = {},
                    searchResults = emptyList(),
                    searching = false,
                    onOpenDeck = {},
                    onImportExport = {},
                    binderLabels = labels,
                )
            }
        }
        rule.onNodeWithText("Cell Biology").assertIsDisplayed()
        rule.onNodeWithText("Chemistry").assertIsDisplayed()
        rule.onNodeWithTag("labels-filter-l1")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("Cell Biology").assertIsDisplayed()
        rule.onNodeWithText("Chemistry").assertDoesNotExist()
        rule.onNodeWithTag("labels-filter-all")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("Chemistry").assertIsDisplayed()
    }

    @Test fun papersShelfFilterAndPicker() {
        var picked: Pair<String, List<String>>? = null
        val labels = listOf(
            BinderLabel("l1", "Term 1", "blue"),
            BinderLabel("l2", "Hard", "rose"),
        )
        rule.setContent {
            KnowlyTheme {
                PapersScreen(
                    papers = listOf(
                        PaperSummary(
                            id = "p1", title = "Bio Mock",
                            createdAtMs = 1_700_000_000_000L,
                            questionCount = 20, sittingCount = 2,
                            bestPercentage = 80.5,
                            labelIds = listOf("l1"),
                        ),
                        PaperSummary(
                            id = "p2", title = "Chem Mock",
                            createdAtMs = 1_700_100_000_000L,
                            questionCount = 15, sittingCount = 0,
                        ),
                    ),
                    binderLabels = labels,
                    readOnly = false,
                    onBack = {},
                    onSetPaperLabelIds = { id, ids ->
                        picked = id to ids
                    },
                    onManageLabels = {},
                )
            }
        }
        rule.onNodeWithText("Past Papers").assertIsDisplayed()
        rule.onNodeWithText("Bio Mock").assertIsDisplayed()
        rule.onNodeWithText("Chem Mock").assertIsDisplayed()
        rule.onNodeWithTag("papers-labels-filter-l1")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("Bio Mock").assertIsDisplayed()
        rule.onNodeWithText("Chem Mock").assertDoesNotExist()
        rule.onNodeWithTag("papers-labels-filter-all")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("paper-labels-picker-p2")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("labels-pick-l2")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals("p2" to listOf("l2"), picked)
    }
}
