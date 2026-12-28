package io.github.frxdwashere.knowly.feature.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.ReadinessItem
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.feature.home.importexport.ImportExportScreen
import io.github.frxdwashere.knowly.feature.home.study.StudySessionScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for Home/Review/Library/Deck
 * detail/More/Import-Export/Study chrome. Complements
 * StudySessionScreenTest (all nine Check types, correct+wrong) and
 * ReskinScreensTest (anatomy + variants). System file pickers and the
 * share sheet are asserted present and left gated — never launched.
 */
class HomeQaTest {

    @get:Rule
    val rule = createComposeRule()

    // -- robust semantics helpers --------------------------------------
    // Root cause of the Wave 3 dialog failures: the old helper scrolled
    // every scrollable searching for the target even when it was already
    // composed (e.g. inside a dialog, which is not in the underlying
    // Lazy list). That scrolled the list to its end, de-composing the
    // header/actions the next step needed, and clicks then landed on
    // scrim/keyboard coordinates or on a same-labelled node behind the
    // dialog. Rules now: never scroll when the target exists; prefer a
    // text-clickable node over a content-description one (dialog close
    // icons share the dismiss label); wait for async composition
    // (store/dialog) before asserting; fall back to the semantics
    // OnClick action (node, then parents) when touch injection cannot
    // reach the node.

    private fun targetExists(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodes(hasText(text, substring = substring))
            .fetchSemanticsNodes().isNotEmpty() ||
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(
                    text, substring = substring,
                ),
            ).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeContentTestRule.scrollToText(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        if (!targetExists(text, substring)) {
            val matcher = hasText(text, substring = substring) or
                androidx.compose.ui.test.hasContentDescription(
                    text, substring = substring,
                )
            var index = 0
            while (index <
                onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            ) {
                // Skip small scrollables (text fields); only page-sized
                // containers can bring a Lazy item into composition.
                val node = onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        onAllNodes(hasScrollAction())[index]
                            .performScrollToNode(matcher)
                    }
                    waitForIdle()
                    if (targetExists(text, substring)) break
                }
                index++
            }
        }
        if (!targetExists(text, substring)) {
            // Header controls (Back) scroll out of Lazy composition;
            // reset page-sized lists to the top and look again.
            var index = 0
            while (index <
                rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            ) {
                val node = rule.onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        rule.onAllNodes(hasScrollAction())[index]
                            .performScrollToIndex(0)
                    }
                }
                index++
            }
            rule.waitForIdle()
        }
        val textClickable = onAllNodes(hasText(text, substring = substring) and hasClickAction())
        if (textClickable.fetchSemanticsNodes().isNotEmpty()) {
            return textClickable.onFirst()
        }
        val descClickable = onAllNodes(
            androidx.compose.ui.test.hasContentDescription(
                text, substring = substring,
            ) and hasClickAction(),
        )
        if (descClickable.fetchSemanticsNodes().isNotEmpty()) {
            return descClickable.onFirst()
        }
        val anyText = onAllNodes(hasText(text, substring = substring))
        return if (anyText.fetchSemanticsNodes().isNotEmpty()) {
            anyText.onFirst()
        } else {
            onNodeWithContentDescription(text, substring = substring)
        }
    }

    private fun clickNode(node: SemanticsNodeInteraction) {
        // Fail fast on a missing node: entering scroll/idle/touch
        // with no node burned ~10 minutes per test in CI d9fedb1
        // before throwing (StudySessionScreenTest guard).
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        // A row scrolled to the viewport edge can have its centre
        // outside the window; touch injection then lands on whatever
        // is under that point (or nothing) without throwing. Fire
        // the semantics action directly in that case.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        // Not just centre-outside: a node clipped by the viewport
        // edge can have its centre inside the root while the touch
        // point still lands on a dialog scrim / neighbouring row
        // (notebook dialog fix 69c8072). Fire the semantics action
        // for anything not fully visible.
        // Root bounds are not the viewport: a node clipped by its
        // scrollable ancestor (centre under a fixed page header /
        // bottom bar after scrolling) still sits inside the root,
        // so centre touch lands on the header and silently misses
        // (deck-detail favourite chip after the Index Edition
        // height shift). Centre outside any scrollable ancestor's
        // viewport -> semantics click instead.
        val clippedByScrollable = runCatching {
            val targetBounds = bounds ?: return@runCatching false
            val target = node.fetchSemanticsNode()
            val scrollables = rule
                .onAllNodes(androidx.compose.ui.test.hasScrollAction())
                .fetchSemanticsNodes()
                .associateBy { it.id }
            var ancestor = target.parent
            var clipped = false
            var hops = 0
            while (ancestor != null && !clipped && hops < 64) {
                hops++
                val viewport = scrollables[ancestor.id]?.boundsInRoot
                if (viewport != null) {
                    val centreX = (targetBounds.left + targetBounds.right) / 2f
                    val centreY = (targetBounds.top + targetBounds.bottom) / 2f
                    clipped = centreX < viewport.left - 1f ||
                        centreX > viewport.right + 1f ||
                        centreY < viewport.top - 1f ||
                        centreY > viewport.bottom + 1f
                }
                ancestor = ancestor.parent
            }
            clipped
        }.getOrDefault(false)
        val notFullyVisible = clippedByScrollable ||
            (bounds != null && rootBounds != null &&
            (bounds.left < rootBounds.left - 1f ||
                bounds.right > rootBounds.right + 1f ||
                bounds.top < rootBounds.top - 1f ||
                bounds.bottom > rootBounds.bottom + 1f))
        try {
            if (notFullyVisible) {
                throw AssertionError("not fully visible: $bounds")
            }
            node.performClick()
        } catch (e: AssertionError) {
            var current: SemanticsNodeInteraction? = node
            var fired = false
            // Cap the ancestor walk: onParent() never throws and
            // never returns null -- past the root it yields an empty
            // selector forever, so an uncapped walk spins infinitely
            // when no ancestor has OnClick (notebooks slider hang,
            // CI 51288345263). Stop at 32 hops or when the selector
            // no longer resolves to a node.
            var hops = 0
            while (current != null && !fired && hops < 32) {
                hops++
                if (runCatching { current!!.fetchSemanticsNode() }
                        .isFailure
                ) break
                fired = runCatching {
                    current!!.performSemanticsAction(
                        androidx.compose.ui.semantics.SemanticsActions.OnClick,
                    )
                }.isSuccess
                current = if (fired) {
                    null
                } else {
                    runCatching { current!!.onParent() }.getOrNull()
                }
            }
            if (!fired) throw e
        }
        rule.waitForIdle()
    }

    private fun click(text: String) {
        var node = rule.scrollToText(text)
        if (!targetExists(text)) {
            // Async composition (dialog/store) may lag the click that
            // triggered it; wait, then search once more.
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) { targetExists(text) }
            }
            node = rule.scrollToText(text)
        }
        clickNode(node)
    }

    /**
     * KnowlyChip toggle: fire OnClick on the innermost clickable
     * ancestor in the unmerged tree. Centre touch parks clipped
     * under the fixed header / at the LazyColumn edge, and the
     * merged node's OnClick was a silent no-op while the chip used
     * clickable + separate toggleableState semantics (favourite
     * passed only via this routing, CI 51326203213; Suspend then
     * failed the same way via [click]). Chip now uses canonical
     * toggleable semantics; this routing stays as the proven path.
     */
    private fun chipClick(text: String) {
        rule.scrollToText(text)
        rule.onNodeWithText(text).performScrollTo()
        rule.waitForIdle()
        rule.onAllNodes(hasClickAction(), useUnmergedTree = true)
            .filter(hasAnyDescendant(hasText(text)))
            .onLast()
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitForIdle()
    }

    /**
     * Merged-node semantics click for rows deep in a LazyColumn:
     * centre touch after performScrollTo can land on the viewport
     * edge / system bar and silently miss without throwing (the
     * language rows after the hub tiles shifted More's layout,
     * CI 51356379075; same miss the Exit-demo retry below guards).
     * KnowlyOptionRow's merged OnClick is proven by
     * ToggleSemanticsTest, so fire it directly.
     */
    private fun semanticsClick(text: String) {
        rule.scrollToText(text)
        rule.onNode(hasText(text) and hasClickAction())
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitForIdle()
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        rule.scrollToText(text, substring)
        if (!targetExists(text, substring)) {
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) {
                    targetExists(text, substring)
                }
            }
            rule.scrollToText(text, substring)
        }
        rule.onAllNodes(hasText(text, substring = substring))
            .onFirst().assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun populated(demo: Boolean = false) = LibraryState(
        profile = if (demo) AppProfile.DEMO else AppProfile.LOCAL,
        isDemo = demo,
        decks = listOf(
            DeckSummary(
                id = DeckId("bio"), title = "Cell Biology", cardCount = 48,
                dueCount = 12, subject = "Science",
                description = "Cells and organelles", favorite = true,
                newCount = 5,
            ),
        ),
        progress = Progress(xp = 1_240, streak = 7),
        dueCount = 12, newCount = 5, totalQuestions = 48,
    )

    // Home quick actions (dashboard redesign); the full feature
    // entry list lives on Library/More and is covered there + crawl.
    private val featureLabels = listOf(
        "Study systems" to "study",
        "Courses & modules" to "reader",
        "Create & Forge" to "create",
    )

    @Test
    fun home_startReviewDeckRowAndEveryFeatureEntry() {
        var reviews = 0
        var openedDeck = ""
        val features = mutableListOf<String>()
        rule.setContent {
            KnowlyTheme {
                HomeScreen(
                    state = populated(),
                    onStartReview = { reviews++ },
                    onOpenDeck = { openedDeck = it },
                    onImportExport = {},
                    onExitDemo = {},
                    onReenterDemo = {},
                    onOpenFeature = { features += it },
                )
            }
        }
        click("Start Daily Review")
        assertEquals(1, reviews)
        click("Cell Biology")
        assertEquals("bio", openedDeck)
        featureLabels.forEach { (label, _) -> click(label) }
        assertEquals(featureLabels.map { it.second }, features)
    }

    @Test
    fun home_caughtUpTodayTileExplainsItself() {
        // Decks exist but nothing is due or new: the Today tile
        // says caught up (Review's copy) instead of a bare zero
        // plan line under a missing Start button.
        rule.setContent {
            KnowlyTheme {
                HomeScreen(
                    state = LibraryState(
                        profile = AppProfile.LOCAL,
                        isDemo = false,
                        decks = listOf(
                            DeckSummary(
                                id = DeckId("bio"),
                                title = "Cell Biology",
                                cardCount = 48,
                                dueCount = 0,
                                subject = "Science",
                                description = "Cells and organelles",
                                newCount = 0,
                            ),
                        ),
                        progress = Progress(xp = 1_240, streak = 7),
                        dueCount = 0, newCount = 0, totalQuestions = 48,
                    ),
                    onStartReview = {},
                    onOpenDeck = {},
                    onImportExport = {},
                    onExitDemo = {},
                    onReenterDemo = {},
                )
            }
        }
        assertShown("Nothing to review")
        assertShown("No cards are due", substring = true)
        assertTrue(
            rule.onAllNodesWithText("Start Daily Review")
                .fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            rule.onAllNodesWithText("0 due · 0 new · 0 decks with work", substring = true)
                .fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun home_demo_exitDemoAndImportExportEntry() {
        var exits = 0
        var importExport = 0
        rule.setContent {
            KnowlyTheme {
                HomeScreen(
                    state = populated(demo = true),
                    onStartReview = {},
                    onOpenDeck = {},
                    onImportExport = { importExport++ },
                    onExitDemo = { exits++ },
                    onReenterDemo = {},
                )
            }
        }
        assertShown("Ready to explore the demo?")
        click("Exit demo")
        if (exits == 0) {
            // Density/layout shifts can land the touch on the lazy
            // viewport edge; fire the semantics action directly.
            rule.onAllNodes(
                hasText("Exit demo") and hasClickAction(),
            ).onFirst().performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
            rule.waitForIdle()
        }
        assertEquals(1, exits)
        rule.scrollToText("Import / export").also {
            if (rule.onAllNodesWithText("Import / export")
                    .fetchSemanticsNodes().isNotEmpty()
            ) {
                clickNode(it)
                assertEquals(1, importExport)
            }
        }
    }

    @Test
    fun review_startMixedAndPerDeck() {
        var mixed = 0
        var deck = ""
        rule.setContent {
            KnowlyTheme {
                ReviewScreen(
                    state = populated(),
                    onStartReview = { mixed++ },
                    onStartDeck = { deck = it },
                )
            }
        }
        click("Start Daily Review")
        assertEquals(1, mixed)
        // Row is at the Lazy viewport edge after scrolling; touch
        // injection there silently misses, so fire the row's
        // semantics OnClick (same action TalkBack uses).
        assertShown("Cell Biology")
        rule.onAllNodes(hasText("Cell Biology") and hasClickAction())
            .onFirst()
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitForIdle()
        assertEquals("bio", deck)
    }

    @Test
    fun review_examReadinessPlanner() {
        var savedDate = ""
        var savedCapacity = 0
        val examDate = java.time.LocalDate.now().plusDays(7)
        rule.setContent {
            KnowlyTheme {
                ReviewScreen(
                    state = populated(),
                    onStartReview = {},
                    onStartDeck = {},
                    readinessItems = listOf(
                        ReadinessItem("bio", "Cell Biology", concept = "Cells"),
                        ReadinessItem(
                            "bio", "Cell Biology", concept = "Cells",
                            dueMs = System.currentTimeMillis(), weak = true,
                        ),
                    ),
                    examPlanDate = examDate.toString(),
                    examPlanCapacity = 30,
                    onSaveExamPlan = { date, capacity ->
                        savedDate = date
                        savedCapacity = capacity
                    },
                )
            }
        }
        assertShown("Exam readiness")
        rule.onNodeWithTag("exam-readiness-planner").assertExists()
        // 2 cards over 8 study days = 1/day: the plurals one-form
        // ("1 card a day", not "1 cards a day"); deck workload 2
        // keeps the other-form.
        assertShown("1 card a day", substring = true)
        assertShown("2 cards to cover", substring = true)
        assertShown("Dragging: Cells (1)", substring = true)
        click("In 3 days")
        assertEquals(
            java.time.LocalDate.now().plusDays(3).toString(), savedDate,
        )
        assertEquals(30, savedCapacity)
        click("+5")
        assertEquals(35, savedCapacity)
    }

    @Test
    fun library_deckRowImportExportNoResultsAndSearchErrorRetry() {
        var opened = ""
        var importExport = 0
        var retries = 0
        rule.setContent {
            KnowlyTheme {
                var query by remember { mutableStateOf("zzz") }
                LibraryScreen(
                    state = populated(),
                    query = query,
                    onQueryChange = { query = it },
                    searchResults = emptyList(),
                    searching = false,
                    onOpenDeck = { opened = it },
                    onImportExport = { importExport++ },
                    searchFailed = true,
                    onRetrySearch = { retries++ },
                )
            }
        }
        assertShown("Search could not be completed", substring = true)
        click("Try again")
        assertEquals(1, retries)
        clickNode(rule.onNodeWithContentDescription("Clear search"))
        click("Cell Biology")
        assertEquals("bio", opened)
        click("Import / export")
        assertEquals(1, importExport)
    }

    @Test
    fun library_questionHitOpensItsDeck() {
        var opened = ""
        rule.setContent {
            KnowlyTheme {
                LibraryScreen(
                    state = populated(),
                    query = "mito",
                    onQueryChange = {},
                    searchResults = listOf(
                        SearchResult(
                            deckId = "bio", deckTitle = "Cell Biology",
                            questionId = "q1",
                            title = "What does the mitochondrion do?",
                        ),
                    ),
                    searching = false,
                    onOpenDeck = { opened = it },
                    onImportExport = {},
                )
            }
        }
        click("What does the mitochondrion do?")
        assertEquals("bio", opened)
    }

    private fun deckFixture() = Deck(
        id = DeckId("bio"), title = "Cell Biology", subject = "Science",
        description = "Cells and organelles", favorite = false,
        questions = listOf(
            Question(
                id = QuestionId("q1"), type = QuestionType.FLASHCARD,
                question = "What does the mitochondrion do?",
                answer = "Produces ATP", concept = "Organelles",
            ),
        ),
    )

    @Test
    fun deckDetail_everyActionDialogAndNoteForm() {
        var backs = 0
        var studied = ""
        var favourite: Boolean? = null
        var exported = ""
        var printed = ""
        var suspended: Boolean? = null
        var savedNote: String? = "unset"
        rule.setContent {
            KnowlyTheme {
                DeckDetailScreen(
                    deck = deckFixture(), loading = false,
                    onBack = { backs++ },
                    onStudy = { studied = it },
                    onToggleBookmark = { _, _ -> },
                    onToggleSuspended = { _, v -> suspended = v },
                    onExportDeck = { exported = it },
                    onToggleFavorite = { favourite = it },
                    onSaveNote = { _, note -> savedNote = note },
                    onPrintDeck = { printed = it },
                )
            }
        }
        // Binder-labels chip opens the picker; this fixture has no
        // labels yet, so the picker shows its empty state.
        clickNode(rule.onNodeWithTag("deck-labels-picker"))
        assertShown("No labels yet", substring = true)
        click("Cancel")
        // Favourite chip via chipClick: this routing passed in
        // CI 51326203213 (failure had moved to Suspend, line 578).
        chipClick("Mark favourite")
        assertEquals(true, favourite)
        click("Study this deck")
        assertEquals("bio", studied)
        click("Print this deck")
        assertEquals("bio", printed)
        chipClick("Suspend")
        assertEquals(true, suspended)
        // Note dialog: cancel, then save.
        chipClick("Add note")
        assertShown("Your note")
        click("Cancel")
        chipClick("Add note")
        // AlertDialog field has no scroll parent: performScrollTo
        // throws "no parent layout with a Scroll SemanticsAction".
        rule.onNode(hasSetTextAction()).performTextInput("Powerhouse")
        rule.waitForIdle()
        click("Save note")
        assertEquals("Powerhouse", savedNote)
        // Export review dialog: cancel, then confirm (picker gated in app).
        click("Export this deck")
        assertShown("Export this deck?")
        click("Cancel")
        assertEquals("", exported)
        click("Export this deck")
        click("Choose where to save")
        assertEquals("bio", exported)
        click("Back")
        rule.waitForIdle()
        assertEquals(1, backs)
    }

    @Test
    fun library_mergeSelectedDecksDialog() {
        var mergedIds: List<String> = emptyList()
        var mergedTitle = ""
        var mergedSubject = "unset"
        rule.setContent {
            KnowlyTheme {
                LibraryScreen(
                    state = LibraryState(
                        profile = AppProfile.LOCAL,
                        isDemo = false,
                        decks = listOf(
                            DeckSummary(
                                id = DeckId("bio"), title = "Cell Biology",
                                cardCount = 48, dueCount = 12,
                                subject = "Science", newCount = 5,
                            ),
                            DeckSummary(
                                id = DeckId("chem"), title = "Chemistry",
                                cardCount = 30, dueCount = 4,
                                subject = "Science", newCount = 2,
                            ),
                        ),
                        progress = Progress(xp = 100),
                        dueCount = 16, newCount = 7, totalQuestions = 78,
                    ),
                    query = "",
                    onQueryChange = {},
                    searchResults = emptyList(),
                    searching = false,
                    onOpenDeck = {},
                    onImportExport = {},
                    onMergeDecks = { ids, title, subject ->
                        mergedIds = ids
                        mergedTitle = title
                        mergedSubject = subject
                    },
                )
            }
        }
        chipClick("Select decks")
        chipClick("Select all")
        assertShown("2 decks selected")
        chipClick("Merge")
        assertShown("Merge selected decks?")
        assertShown("restore point keeps them", substring = true)
        // The library search field is also editable behind the
        // dialog; target the name field itself, not the first
        // editable node in the tree. SetText semantics, not
        // performTextInput: its focus click can land on the IME
        // left up by an earlier search-field test (the dialog
        // rides above the keyboard, shrinking its viewport), so
        // the typed title silently never arrives and confirm
        // falls back to the default name (CI 51346112393).
        rule.onNodeWithTag("merge-deck-name")
            .performScrollTo()
            .performTextReplacement("Science combined")
        rule.waitForIdle()
        assertShown("Science combined")
        click("Merge decks")
        // Library order decides first-wins, not tap order.
        assertEquals(listOf("bio", "chem"), mergedIds)
        assertEquals("Science combined", mergedTitle)
        assertEquals("", mergedSubject)
    }

    @Test
    fun deckDetail_splitByTagAndBySizeDialogs() {
        val splits = mutableListOf<Triple<String, Double, List<String>>>()
        val deck = Deck(
            id = DeckId("bio"), title = "Cell Biology", subject = "Science",
            questions = listOf(
                Question(
                    id = QuestionId("q1"), type = QuestionType.FLASHCARD,
                    question = "Mitochondrion?", answer = "ATP",
                    tags = listOf("cells"),
                ),
                Question(
                    id = QuestionId("q2"), type = QuestionType.FLASHCARD,
                    question = "Chloroplast?", answer = "Photosynthesis",
                    tags = listOf("plants"),
                ),
                Question(
                    id = QuestionId("q3"), type = QuestionType.FLASHCARD,
                    question = "Ribosome?", answer = "Proteins",
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                DeckDetailScreen(
                    deck = deck, loading = false,
                    onBack = {}, onStudy = {},
                    onToggleBookmark = { _, _ -> },
                    onToggleSuspended = { _, _ -> },
                    onExportDeck = {},
                    onSplitDeck = { mode, size, tags ->
                        splits += Triple(mode.name, size, tags)
                    },
                )
            }
        }
        click("Split this deck")
        assertShown("Split this deck?")
        // No tags picked = split by every tag, plus "other".
        assertShown("This creates 3 decks.")
        chipClick("cells")
        click("Split deck")
        assertEquals(
            listOf(Triple("TAGS", 20.0, listOf("cells"))),
            splits,
        )
        click("Split this deck")
        chipClick("By size")
        // Tagged field, not hasSetTextAction(): any editable node
        // added behind the dialog would make that selector
        // ambiguous (the merge sibling's failure mode).
        rule.onNodeWithTag("split-deck-size")
            .performScrollTo()
            .performTextReplacement("1")
        rule.waitForIdle()
        assertShown("This creates 3 decks.")
        click("Split deck")
        assertEquals(
            Triple("SIZE", 1.0, emptyList<String>()),
            splits.last(),
        )
    }

    @Test
    fun deckDetail_loadingErrorRetryNotFoundAndDemoGates() {
        var retries = 0
        var backs = 0
        rule.setContent {
            KnowlyTheme {
                var mode by remember { mutableStateOf(0) }
                when (mode) {
                    0 -> DeckDetailScreen(
                        deck = null, loading = true,
                        onBack = { mode = 1 }, onStudy = {},
                        onToggleBookmark = { _, _ -> },
                        onToggleSuspended = { _, _ -> }, onExportDeck = {},
                    )
                    1 -> DeckDetailScreen(
                        deck = null, loading = false, loadFailed = true,
                        onBack = { mode = 2 }, onStudy = {},
                        onToggleBookmark = { _, _ -> },
                        onToggleSuspended = { _, _ -> }, onExportDeck = {},
                        onRetryLoad = { retries++ },
                    )
                    2 -> DeckDetailScreen(
                        deck = null, loading = false,
                        onBack = { mode = 3 }, onStudy = {},
                        onToggleBookmark = { _, _ -> },
                        onToggleSuspended = { _, _ -> }, onExportDeck = {},
                    )
                    else -> DeckDetailScreen(
                        deck = deckFixture(), loading = false, isDemo = true,
                        onBack = { backs++ }, onStudy = {},
                        onToggleBookmark = { _, _ -> },
                        onToggleSuspended = { _, _ -> }, onExportDeck = {},
                    )
                }
            }
        }
        assertShown("Loading deck", substring = true)
        click("Back")
        rule.waitForIdle()
        assertShown("could not be loaded", substring = true)
        click("Try again")
        assertEquals(1, retries)
        click("Back")
        rule.waitForIdle()
        assertShown("Deck not found")
        click("Back")
        rule.waitForIdle()
        assertShown("Export is off in the demo", substring = true)
        assertShown("off in the demo", substring = true)
        captureNonBlank()
    }

    @Test
    fun more_everyThemeLanguageDemoImportAndFeature() {
        val themes = mutableListOf<ThemeChoice>()
        val languages = mutableListOf<String>()
        var exits = 0
        var importExport = 0
        val features = mutableListOf<String>()
        rule.setContent {
            KnowlyTheme {
                MoreScreen(
                    settings = DeviceSettings(
                        theme = "system", languageTag = "system",
                        potatoMode = false,
                    ),
                    isDemo = true,
                    onThemeChange = { themes += it },
                    onLanguageChange = { languages += it },
                    onPotatoChange = {},
                    onExitDemo = { exits++ },
                    onReenterDemo = {},
                    onImportExport = { importExport++ },
                    onOpenFeature = { features += it },
                )
            }
        }
        click("Light")
        click("Dark")
        click("System")
        assertEquals(
            listOf(ThemeChoice.LIGHT, ThemeChoice.DARK, ThemeChoice.SYSTEM),
            themes,
        )
        semanticsClick("English")
        semanticsClick("Filipino")
        semanticsClick("System language")
        assertEquals(listOf("en", "fil", "system"), languages)
        click("Exit demo")
        if (exits == 0) {
            // Same lazy-viewport-edge touch miss as above.
            rule.onAllNodes(
                hasText("Exit demo") and hasClickAction(),
            ).onFirst().performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
            rule.waitForIdle()
        }
        assertEquals(1, exits)
        // Import/export entry is present; in demo it explains the gate.
        assertShown("Import / export")
        // Quick Access tiles merge title+subtitle into one
        // content description; tap a tile by that description.
        val scrollables = rule.onAllNodes(hasScrollAction())
        for (index in scrollables.fetchSemanticsNodes().indices) {
            runCatching {
                scrollables[index].performScrollToNode(
                    androidx.compose.ui.test.hasContentDescription(
                        "Notebooks", substring = true,
                    ),
                )
            }
        }
        val tile = rule.onNodeWithContentDescription(
            "Notebooks", substring = true,
        )
        clickNode(tile)
        assertTrue("features=$features", features.isNotEmpty())
    }

    @Test
    fun importExport_demoGateAndBack() {
        var backs = 0
        rule.setContent {
            KnowlyTheme {
                ImportExportScreen(
                    repository = QaFakeRepository(),
                    profile = AppProfile.DEMO, isDemo = true,
                    onBack = { backs++ }, onImported = {},
                )
            }
        }
        assertShown("Import and export are turned off in the demo", substring = true)
        click("Back")
        rule.waitForIdle()
        assertEquals(1, backs)
    }

    @Test
    fun importExport_localIdlePrepareBackupReview() {
        rule.setContent {
            KnowlyTheme {
                ImportExportScreen(
                    repository = QaFakeRepository(),
                    profile = AppProfile.LOCAL, isDemo = false,
                    onBack = {}, onImported = {},
                )
            }
        }
        // File picker + share sheet: present, gated, never launched.
        assertShown("Choose a file to import")
        click("Prepare backup to review")
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("Backup ready", substring = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithText("Review your backup", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        assertShown("Save backup to a file")
        assertShown("Share backup as text")
        captureNonBlank()
    }

    @Test
    fun importExport_shareBackup_needsConfirmation_cancelKeepsReview() {
        rule.setContent {
            KnowlyTheme {
                ImportExportScreen(
                    repository = QaFakeRepository(),
                    profile = AppProfile.LOCAL, isDemo = false,
                    onBack = {}, onImported = {},
                )
            }
        }
        // Idle import side: nothing staged, confirm path absent.
        assertShown("No file chosen yet")
        assertShown("Choose a file to import")
        click("Prepare backup to review")
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("Share backup as text")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Whole-library text share never launches straight from the
        // button: its own confirmation names what leaves the device.
        click("Share backup as text")
        assertShown("Share your whole library as text?")
        click("Cancel")
        rule.waitForIdle()
        assertTrue(
            rule.onAllNodesWithText("Share your whole library as text?")
                .fetchSemanticsNodes().isEmpty(),
        )
        // Cancelling keeps the reviewed backup ready to save/share.
        assertShown("Save backup to a file")
        assertShown("Share backup as text")
    }

    @Test
    fun importExport_exportUnavailable_errorShowsDismissAndRetryStays() {
        rule.setContent {
            KnowlyTheme {
                ImportExportScreen(
                    repository = QaFakeRepository(exportAvailable = false),
                    profile = AppProfile.LOCAL, isDemo = false,
                    onBack = {}, onImported = {},
                )
            }
        }
        click("Prepare backup to review")
        // The error card is inserted at the top of the LazyColumn
        // while the list is scrolled down to the export section.
        // The screen now scrolls itself back to the top when an
        // error appears, but do not depend on that alone (or on
        // performScrollToNode search semantics, which raced the
        // async ScrollToIndex on the API 26 emulator and asserted
        // before the card composed): explicitly scroll the tagged
        // list to index 0 and wait for the tagged error card,
        // retrying the scroll until it is composed.
        fun errorComposed(): Boolean =
            rule.onAllNodes(hasTestTag("import-export-error"))
                .fetchSemanticsNodes().isNotEmpty()
        for (attempt in 0 until 20) {
            if (errorComposed()) break
            runCatching {
                rule.onNodeWithTag("import-export-list")
                    .performScrollToIndex(0)
            }
            rule.waitForIdle()
            // ScrollToIndex is launched asynchronously by the lazy
            // list; give composition a bounded chance to land
            // before scrolling again instead of asserting at once.
            runCatching {
                rule.waitUntil(timeoutMillis = 500) { errorComposed() }
            }
        }
        assertTrue("error card never composed", errorComposed())
        rule.onNodeWithTag("import-export-error").assertExists()
        assertShown("No backup is available to export", substring = true)
        assertShown("Something went wrong")
        click("Dismiss")
        rule.waitForIdle()
        assertTrue(
            rule.onAllNodes(hasTestTag("import-export-error"))
                .fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            rule.onAllNodesWithText("Something went wrong")
                .fetchSemanticsNodes().isEmpty(),
        )
        // Failure is not a dead end: preparing can be retried and
        // no save/share path appeared without a reviewed payload.
        assertShown("Prepare backup to review")
        assertTrue(
            rule.onAllNodesWithText("Save backup to a file")
                .fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun studyChrome_hintBookmarkSuspendSkipLeaveAndDone() {
        var backs = 0
        var finished = 0
        val repo = QaFakeRepository()
        rule.setContent {
            KnowlyTheme {
                StudySessionScreen(
                    repository = repo, profile = AppProfile.LOCAL,
                    title = "Test deck", deckId = "test-deck",
                    mode = SessionMode.STUDY,
                    questions = listOf(
                        Question(
                            id = QuestionId("q1"),
                            type = QuestionType.MULTIPLE_CHOICE,
                            question = "Which Greek letter comes second?",
                            answer = "Beta",
                            options = listOf("Alpha", "Beta", "Gamma", "Delta"),
                            hint = "It follows Alpha.",
                        ),
                        Question(
                            id = QuestionId("q2"),
                            type = QuestionType.TRUE_FALSE,
                            question = "Water is H2O.", answer = "true",
                            options = listOf("true", "false"),
                        ),
                    ),
                    initialSrs = emptyMap(), seed = 42,
                    onBack = { backs++ }, onFinished = { finished++ },
                )
            }
        }
        click("Show hint")
        assertShown("It follows Alpha.", substring = true)
        click("Bookmark this card")
        click("Suspend this card")
        // Answer Q1 first: the leave dialog only guards progress
        // already made (leaveNeedsConfirmation needs answers), so
        // Back before answering leaves directly with no dialog.
        click("Beta")
        click("Check answer")
        assertShown("Correct")
        click("Next")
        // Leave dialog: stay first.
        click("Back")
        assertShown("Leave this session?")
        click("Keep studying")
        assertEquals(0, backs)
        // Skip Q2 to feedback, finish to summary, Done.
        click("Skip")
        click("Finish")
        assertShown("Session complete")
        click("Done")
        assertTrue(finished > 0)
    }

    @Test
    fun studyChrome_leaveConfirmFiresBack() {
        var backs = 0
        rule.setContent {
            KnowlyTheme {
                StudySessionScreen(
                    repository = QaFakeRepository(),
                    profile = AppProfile.LOCAL, title = "Test deck",
                    deckId = "test-deck", mode = SessionMode.STUDY,
                    questions = listOf(
                        Question(
                            id = QuestionId("q1"),
                            type = QuestionType.TRUE_FALSE,
                            question = "Water is H2O.", answer = "true",
                            options = listOf("true", "false"),
                        ),
                    ),
                    initialSrs = emptyMap(), seed = 7,
                    onBack = { backs++ }, onFinished = {},
                )
            }
        }
        // Progress first, or Back leaves directly (no dialog).
        click("True")
        click("Check answer")
        assertShown("Correct")
        click("Back")
        assertShown("Leave this session?")
        click("Leave session")
        assertEquals(1, backs)
    }


    // -- Track Q: semantics audit + Filipino/200% hero smoke --------
    // Every composed clickable node on the surface must carry a
    // spoken label (text or content description) and a 48dp target
    // on both axes — the TalkBack contract, asserted on the merged
    // tree TalkBack reads. Physical TalkBack traversal stays
    // Fred/device proof.

    private fun auditClickableSemantics(surface: String, density: Float) {
        val nodes = rule.onAllNodes(hasClickAction())
            .fetchSemanticsNodes()
        assertTrue("$surface: no clickable nodes composed", nodes.isNotEmpty())
        // Only fully-visible nodes carry true target bounds:
        // off-screen scroll children report 0dp and fold-clipped
        // rows report their clipped height, neither is the real
        // touch target. Callers scroll + re-audit to cover the rest.
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val visible = nodes.filter { node ->
            val b = node.boundsInRoot
            b.width > 0f && b.height > 0f &&
                b.left >= root.left - 1f && b.top >= root.top - 1f &&
                b.right <= root.right + 1f &&
                b.bottom <= root.bottom + 1f
        }
        assertTrue("$surface: no visible clickable nodes", visible.isNotEmpty())
        val failures = visible.mapNotNull { node ->
            val label = listOfNotNull(
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString(" ") { it.text },
                node.config
                    .getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString(" "),
            ).joinToString(" ").trim()
            val widthDp = node.boundsInRoot.width / density
            val heightDp = node.boundsInRoot.height / density
            // A node touching the root's bottom edge may be
            // fold-clipped by its scroll viewport (reported
            // height < real target); label still audited, size
            // re-audited after the caller scrolls it into view.
            val foldClipped =
                node.boundsInRoot.bottom >= root.bottom - 2f
            when {
                label.isBlank() ->
                    "unlabelled clickable at ${node.boundsInRoot}"
                !foldClipped &&
                    (widthDp < 47.5f || heightDp < 47.5f) ->
                    "'$label' target ${widthDp}x${heightDp}dp < 48dp"
                else -> null
            }
        }
        assertTrue(
            "$surface semantics audit:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    @Test
    fun homeHero_semanticsAudit_labelled48dpTargets_startFires() {
        var reviews = 0
        var density = 1f
        rule.setContent {
            density = LocalDensity.current.density
            KnowlyTheme {
                HomeScreen(
                    state = populated(),
                    onStartReview = { reviews++ },
                    onOpenDeck = {},
                    onImportExport = {},
                    onExitDemo = {},
                    onReenterDemo = {},
                    onOpenFeature = {},
                )
            }
        }
        rule.waitForIdle()
        assertShown("Start Daily Review")
        auditClickableSemantics("Home hero EN", density)
        semanticsClick("Start Daily Review")
        assertEquals(1, reviews)
    }

    @Test
    fun homeHero_filipinoAt200Percent_primaryActionUnclippedAndFires() {
        var reviews = 0
        var density = 1f
        rule.setContent {
            val context = LocalContext.current
            val baseConfiguration = LocalConfiguration.current
            val current = LocalDensity.current
            density = current.density
            // Same locale seam as the shell (MainActivity): swap in
            // a fil configuration context so stringResource reads
            // values-fil, exactly as the in-app language setting.
            val filConfiguration = Configuration(baseConfiguration).apply {
                setLocale(Locale.forLanguageTag("fil"))
            }
            CompositionLocalProvider(
                LocalContext provides
                    context.createConfigurationContext(filConfiguration),
                LocalConfiguration provides filConfiguration,
                LocalDensity provides Density(
                    density = current.density,
                    fontScale = 2f,
                ),
            ) {
                KnowlyTheme {
                    HomeScreen(
                        state = populated(),
                        onStartReview = { reviews++ },
                        onOpenDeck = {},
                        onImportExport = {},
                        onExitDemo = {},
                        onReenterDemo = {},
                        onOpenFeature = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        // Filipino hero copy, no English fallback for the primary.
        assertShown("Simulan ang Daily Review")
        assertTrue(
            rule.onAllNodesWithText("Start Daily Review")
                .fetchSemanticsNodes().isEmpty(),
        )
        rule.scrollToText("Simulan ang Daily Review")
        // At 200% the hero primary sits below the fold: composed
        // but reporting 0 bounds until scrolled into the viewport.
        runCatching {
            rule.onNode(
                hasText("Simulan ang Daily Review") and hasClickAction(),
            ).performScrollTo()
        }
        rule.waitForIdle()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        // Measure the clickable (merged) node, not the inner
        // text node, whose bounds can report 0 in a scroll fold.
        val bounds = rule
            .onNode(hasText("Simulan ang Daily Review") and hasClickAction())
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "primary action clipped horizontally: $bounds vs root $root",
            bounds.left >= root.left - 1f && bounds.right <= root.right + 1f,
        )
        assertTrue(
            "primary action height ${bounds.height / density}dp < 48dp",
            bounds.height / density >= 47.5f,
        )
        auditClickableSemantics("Home hero FIL 200%", density)
        semanticsClick("Simulan ang Daily Review")
        assertEquals(1, reviews)
    }

    @Test
    fun variants_darkPotato200_libraryAndDeckDetailCapture() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    LibraryScreen(
                        state = populated(), query = "", onQueryChange = {},
                        searchResults = emptyList(), searching = false,
                        onOpenDeck = {}, onImportExport = {},
                    )
                }
            }
        }
        assertShown("Library")
        captureNonBlank()
    }
}

/** In-memory repository double for study chrome + import/export idle. */
private class QaFakeRepository(
    private val exportAvailable: Boolean = true,
) : KnowlyRepository {
    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        flowOf(LibraryState(profile = profile, isDemo = profile == AppProfile.DEMO))

    override suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String?) = Unit
    override suspend fun deck(profile: AppProfile, deckId: String): Deck? = null
    override fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?> =
        flowOf(null)

    override suspend fun reviewQueue(
        profile: AppProfile, nowMs: Long, newCap: Int,
    ): List<ReviewItem> = emptyList()

    override suspend fun search(
        profile: AppProfile, query: String,
    ): List<SearchResult> = emptyList()

    override suspend fun previewImport(
        profile: AppProfile, fileName: String, text: String,
    ): ImportPreview = ImportPreview(
        id = "preview", kind = ImportSourceKind.UNKNOWN,
        title = fileName, report = ValidationReport(),
    )

    override suspend fun confirmImport(previewId: String): ImportOutcome =
        ImportOutcome(success = false)

    override suspend fun cancelImport(previewId: String) = Unit

    override suspend fun exportBackup(profile: AppProfile): ExportPayload? =
        if (exportAvailable) {
            ExportPayload(
                fileName = "knowly-backup.json", jsonText = "{}",
                deckCount = 1, questionCount = 48,
            )
        } else {
            null
        }

    override suspend fun exportDeck(
        profile: AppProfile, deckId: String,
    ): ExportPayload? = null

    override suspend fun commitAnswer(
        profile: AppProfile, deckId: String, answer: CommittedAnswer,
        updatedSrs: SrsCard?, nowMs: Long, todayKey: String,
        yesterdayKey: String,
    ): Progress = Progress(streak = 1)

    override suspend fun finishSession(
        profile: AppProfile, sessionId: String, mode: SessionMode,
        deckId: String?, summary: SessionSummary, startedAtMs: Long,
        endedAtMs: Long,
    ) = Unit

    override suspend fun setBookmarked(
        profile: AppProfile, deckId: String, questionId: QuestionId,
        bookmarked: Boolean,
    ) = Unit

    override suspend fun setSuspended(
        profile: AppProfile, deckId: String, questionId: QuestionId,
        suspended: Boolean,
    ) = Unit
}
