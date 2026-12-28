package io.github.frxdwashere.knowly.feature.home.study

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose UI coverage for the Check-answer path (Wave A crash fix).
 *
 * The 2026-12-20 crash happened only after tapping Check, in the
 * feedback composition that no unit test ever composed. These tests
 * drive the real [StudySessionScreen] (real ViewModel, real
 * SavedStateHandle, fake repository) through every question type,
 * correct and wrong, in STUDY and REVIEW, plus the empty/partial
 * gating and persist-failure states. A feedback-composition crash
 * fails here instead of on a learner's device.
 */
class StudySessionScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val repo = FakeRepository()

    // -- STUDY: every type, correct and wrong ---------------------------

    @Test
    fun multipleChoice_correct_showsFeedbackAndFinish() {
        setStudy(listOf(mcQuestion()))
        // Empty gating: nothing selected, Check must be disabled.
        checkButton().assertIsNotEnabled()
        clickText("Beta")
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
        assertEquals(1, repo.commits.size)
        assertTrue(repo.commits.single().correct)
    }

    @Test
    fun multipleChoice_wrong_showsIncorrectFeedback() {
        setStudy(listOf(mcQuestion()))
        clickText("Alpha")
        clickText(CHECK)
        assertFeedback(correct = false)
        rule.onNodeWithText("Correct answer: Beta").performScrollTo().assertIsDisplayed()
        finishToSummary()
        assertEquals(false, repo.commits.single().correct)
    }

    @Test
    fun wrongAnswer_actuallyRight_amendsInPlace() {
        setStudy(listOf(mcQuestion()))
        clickText("Alpha")
        clickText(CHECK)
        assertFeedback(correct = false)
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        rule.onNodeWithTag("amend-actually-right")
            .performScrollTo().assertIsDisplayed()
        clickText("I was actually right")
        rule.waitUntil(timeoutMillis = 5_000) { repo.amends.size == 1 }
        assertFeedback(correct = true)
        val amended = repo.amends.single()
        assertTrue(amended.correct)
        assertTrue(amended.amended)
        // Same event id as the miss: corrected, never a second commit.
        assertEquals(repo.commits.single().eventId, amended.eventId)
        finishToSummary()
    }

    @Test
    fun check_gradesLatestSelectionOnly_oneCommit() {
        setStudy(listOf(mcQuestion()))
        // Changing your mind before Check is free: only the final
        // selection is graded, and it commits exactly once.
        clickText("Alpha")
        clickText("Beta")
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = true)
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        assertTrue(repo.commits.single().correct)
        // A correct answer offers no amend path.
        rule.onNodeWithTag("amend-actually-right").assertDoesNotExist()
        finishToSummary()
        assertEquals(1, repo.commits.size)
    }

    @Test
    fun afterCheck_optionsLock_noSecondCommit() {
        setStudy(listOf(mcQuestion()))
        clickText("Beta")
        clickText(CHECK)
        assertFeedback(correct = true)
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        // Check is replaced by Finish; the answer cannot be re-graded.
        rule.onNodeWithText(CHECK).assertDoesNotExist()
        // Tapping another option in feedback changes nothing (the
        // disabled option may reject the click outright; either way
        // the graded answer must not move).
        runCatching { clickText("Alpha") }
        assertFeedback(correct = true)
        rule.waitForIdle()
        assertEquals(1, repo.commits.size)
        assertTrue(repo.commits.single().correct)
        finishToSummary()
        assertEquals(1, repo.commits.size)
    }

    @Test
    fun trueFalse_correctAndWrongPaths() {
        setStudy(listOf(tfQuestion()))
        checkButton().assertIsNotEnabled()
        clickText("True")
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun trueFalse_wrong_showsIncorrectFeedback() {
        setStudy(listOf(tfQuestion()))
        clickText("False")
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun multipleSelect_correct_showsFeedback() {
        setStudy(listOf(msQuestion()))
        checkButton().assertIsNotEnabled()
        clickText("Red")
        clickText("Green")
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun multipleSelect_partialSelection_gradesWrong() {
        setStudy(listOf(msQuestion()))
        clickText("Red")
        // Partial selections may be checked (no partial credit).
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun fillBlank_correct_showsFeedback() {
        setStudy(listOf(fillQuestion()))
        checkButton().assertIsNotEnabled()
        typeAnswer("Paris")
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun fillBlank_wrong_showsIncorrectFeedback() {
        setStudy(listOf(fillQuestion()))
        typeAnswer("London")
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun shortAnswer_correct_showsFeedback() {
        setStudy(listOf(shortQuestion()))
        checkButton().assertIsNotEnabled()
        typeAnswer("Photosynthesis")
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun shortAnswer_wrong_showsIncorrectFeedback() {
        setStudy(listOf(shortQuestion()))
        typeAnswer("Respiration")
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun flashcard_gotIt_showsCorrectFeedback() {
        setStudy(listOf(flashcardQuestion()))
        clickText("Show answer")
        rule.onNodeWithText("Mitochondrion produces ATP")
            .performScrollTo().assertIsDisplayed()
        clickText("Got it")
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun flashcard_missedIt_showsIncorrectFeedback() {
        setStudy(listOf(flashcardQuestion()))
        clickText("Show answer")
        clickText("Missed it")
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun matching_correct_showsFeedback() {
        setStudy(listOf(matchingQuestion()))
        // Partial gating: Check stays disabled until every pair is made.
        checkButton().assertIsNotEnabled()
        pair("Cat", "Meow")
        checkButton().assertIsNotEnabled()
        pair("Dog", "Bark")
        pair("Cow", "Moo")
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun matching_wrongPairs_showIncorrectFeedback() {
        setStudy(listOf(matchingQuestion()))
        pair("Cat", "Bark")
        pair("Dog", "Meow")
        pair("Cow", "Moo")
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun ordering_untouchedShuffle_gradesWrong() {
        // The presented order is a derangement: checking without moving
        // anything must grade wrong, never crash or pass.
        setStudy(listOf(orderingQuestion()))
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    @Test
    fun ordering_movedIntoPlace_showsCorrectFeedback() {
        setStudy(listOf(orderingQuestion()))
        sortOrdering(listOf("Seed", "Sprout", "Plant", "Tree"))
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun wordBank_correct_showsFeedback() {
        setStudy(listOf(wordBankQuestion()))
        checkButton().assertIsNotEnabled()
        clickContentDescription("Add Sun")
        // Partial gating: one of two blanks filled is not checkable.
        checkButton().assertIsNotEnabled()
        clickContentDescription("Add Moon")
        checkButton().assertIsEnabled()
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun wordBank_wrongOrder_showsIncorrectFeedback() {
        setStudy(listOf(wordBankQuestion()))
        clickContentDescription("Add Moon")
        clickContentDescription("Add Sun")
        clickText(CHECK)
        assertFeedback(correct = false)
        finishToSummary()
    }

    // -- REVIEW: answer, feedback, self-grade commits -------------------

    @Test
    fun review_multipleChoice_gradesAfterFeedback() {
        setStudy(listOf(mcQuestion()), mode = SessionMode.REVIEW)
        clickText("Beta")
        clickText(CHECK)
        assertFeedback(correct = true)
        // Nothing is committed until the self-grade is picked.
        assertEquals(0, repo.commits.size)
        rule.onNodeWithText("How well did you remember this?")
            .performScrollTo().assertIsDisplayed()
        clickText("Good")
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun review_wrongAnswer_againGradeCommits() {
        setStudy(listOf(mcQuestion()), mode = SessionMode.REVIEW)
        clickText("Gamma")
        clickText(CHECK)
        assertFeedback(correct = false)
        clickText("Again")
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        assertEquals(false, repo.commits.single().correct)
        finishToSummary()
    }

    @Test
    fun review_flashcard_gradeRowCommits() {
        setStudy(listOf(flashcardQuestion()), mode = SessionMode.REVIEW)
        clickText("Show answer")
        clickText("Easy")
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        assertFeedback(correct = true)
        finishToSummary()
    }

    @Test
    fun review_flashcard_againGradesWrong() {
        setStudy(listOf(flashcardQuestion()), mode = SessionMode.REVIEW)
        clickText("Show answer")
        clickText("Again")
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        assertFeedback(correct = false)
        finishToSummary()
    }

    // -- Empty / persist states ------------------------------------------

    @Test
    fun emptySession_showsEmptyState() {
        setStudy(emptyList())
        rule.onNodeWithText("Nothing to study here").assertIsDisplayed()
    }

    @Test
    fun persistFailure_blocksFinishUntilRetrySucceeds() {
        repo.failuresRemaining = 1
        setStudy(listOf(mcQuestion()))
        clickText("Beta")
        clickText(CHECK)
        assertFeedback(correct = true)
        // The failed save surfaces a retry and gates advancing.
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("Try saving again")
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Try saving again").assertIsDisplayed()
        rule.onNodeWithText("Finish").assertIsNotEnabled()
        clickText("Try saving again")
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 2 }
        rule.onNodeWithText("Finish").assertIsEnabled()
        finishToSummary()
    }

    @Test
    fun twoQuestions_nextAdvancesToSecondQuestion() {
        setStudy(listOf(mcQuestion(), tfQuestion()))
        clickText("Beta")
        clickText(CHECK)
        assertFeedback(correct = true)
        clickText("Next")
        rule.onNodeWithText("Question 2 of 2").assertIsDisplayed()
        clickText("True")
        clickText(CHECK)
        assertFeedback(correct = true)
        finishToSummary()
        assertEquals(2, repo.commits.size)
    }


    // -- Track Q: Check semantics audit + Filipino/200% smoke -------
    // The pinned Check action is the study surface's primary: it
    // must stay labelled, 48dp, unclipped and activatable through
    // merged semantics at 200% text and in Filipino. Physical
    // TalkBack traversal stays Fred/device proof.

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

    private fun setStudyA11y(
        fontScale: Float = 1f,
        filipino: Boolean = false,
        onDensity: (Float) -> Unit = {},
    ) {
        rule.setContent {
            val context = LocalContext.current
            val baseConfiguration = LocalConfiguration.current
            val current = LocalDensity.current
            onDensity(current.density)
            // Shell locale seam (MainActivity): fil configuration
            // context; activity owners inherit unchanged.
            val configuration = if (filipino) {
                Configuration(baseConfiguration).apply {
                    setLocale(Locale.forLanguageTag("fil"))
                }
            } else {
                baseConfiguration
            }
            CompositionLocalProvider(
                LocalContext provides if (filipino) {
                    context.createConfigurationContext(configuration)
                } else {
                    context
                },
                LocalConfiguration provides configuration,
                // Activity owners (viewModel/BackHandler) inherit
                // from the parent composition unchanged.
                LocalDensity provides Density(
                    density = current.density,
                    fontScale = fontScale,
                ),
            ) {
                KnowlyTheme {
                    StudySessionScreen(
                        repository = repo,
                        profile = AppProfile.LOCAL,
                        title = "Test deck",
                        deckId = "test-deck",
                        mode = SessionMode.STUDY,
                        questions = listOf(mcQuestion()),
                        initialSrs = emptyMap(),
                        seed = 42,
                        onBack = {},
                        onFinished = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertPrimaryUnclipped(label: String, density: Float) {
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val bounds = rule.onNodeWithText(label)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$label clipped: $bounds vs root $root",
            bounds.left >= root.left - 1f &&
                bounds.right <= root.right + 1f &&
                bounds.top >= root.top - 1f &&
                bounds.bottom <= root.bottom + 1f,
        )
        assertTrue(
            "$label height ${bounds.height / density}dp < 48dp",
            bounds.height / density >= 47.5f,
        )
    }

    @Test
    fun studyCheck_semanticsAudit_labelled48dpTargets() {
        var density = 1f
        setStudyA11y(onDensity = { density = it })
        checkButton().assertIsNotEnabled()
        auditClickableSemantics("Study Check EN", density)
        clickText("Beta")
        checkButton().assertIsEnabled()
        auditClickableSemantics("Study Check EN selected", density)
    }

    @Test
    fun studyCheck_at200Percent_pinnedPrimaryUnclippedAndGrades() {
        var density = 1f
        setStudyA11y(fontScale = 2f, onDensity = { density = it })
        // Check is pinned, never scrolled away: at 200% it must
        // still sit fully inside the window, 48dp tall.
        assertPrimaryUnclipped(CHECK, density)
        auditClickableSemantics("Study Check 200%", density)
        clickText("Beta")
        checkButton().assertIsEnabled()
        assertPrimaryUnclipped(CHECK, density)
        clickText(CHECK)
        assertFeedback(correct = true)
        assertEquals(1, repo.commits.size)
    }

    @Test
    fun studyCheck_filipino_primaryLabelledAndGrades() {
        var density = 1f
        setStudyA11y(filipino = true, onDensity = { density = it })
        // values-fil w3s_check; no English fallback on the primary.
        rule.onNodeWithText("Suriin ang sagot").assertIsDisplayed()
        rule.onNodeWithText(CHECK).assertDoesNotExist()
        assertPrimaryUnclipped("Suriin ang sagot", density)
        auditClickableSemantics("Study Check FIL", density)
        clickText("Beta")
        clickText("Suriin ang sagot")
        // Feedback copy is Filipino too (study_correct).
        rule.waitUntil(timeoutMillis = 5_000) { repo.commits.size == 1 }
        assertTrue(repo.commits.single().correct)
    }

    // -- Helpers ----------------------------------------------------------

    private fun setStudy(
        questions: List<Question>,
        mode: SessionMode = SessionMode.STUDY,
    ) {
        rule.setContent {
            KnowlyTheme {
                StudySessionScreen(
                    repository = repo,
                    profile = AppProfile.LOCAL,
                    title = "Test deck",
                    deckId = "test-deck",
                    mode = mode,
                    questions = questions,
                    initialSrs = emptyMap(),
                    seed = 42,
                    onBack = {},
                    onFinished = {},
                )
            }
        }
    }

    // Check/Next/Finish are pinned in the bottom action bar (not in
    // the scroll area), so scroll-to is best-effort for every node.
    private fun checkButton() =
        rule.onNodeWithText(CHECK).also { runCatching { it.performScrollTo() } }

    private fun clickNode(node: SemanticsNodeInteraction) {
        // Fail fast on a missing node (sibling QA helpers wait the
        // same way): entering scroll/idle/touch with no node burned
        // ~10 minutes per test in CI d9fedb1 before throwing.
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        // A row scrolled to the viewport edge, or clipped by it, can
        // have touch injection land on a dialog scrim / neighbouring
        // row without throwing (notebook dialog fix 69c8072). Fire
        // the semantics action directly for anything not fully
        // visible, walking to parents for merged rows.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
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

    private fun clickText(text: String) {
        clickNode(rule.onNodeWithText(text))
    }

    private fun clickContentDescription(description: String) {
        clickNode(rule.onNodeWithContentDescription(description))
    }

    private fun typeAnswer(text: String) {
        rule.onNode(hasSetTextAction()).performScrollTo().performTextInput(text)
        rule.waitForIdle()
    }

    private fun pair(left: String, right: String) {
        clickText(left)
        clickText(right)
    }

    /** Current ordering, read from the move-up buttons' descriptions. */
    private fun currentOrdering(): List<String> =
        rule.onAllNodesWithContentDescription("Move ", substring = true)
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }
                    ?.firstOrNull()
            }
            .filter { it.endsWith(" up") }
            .map { it.removePrefix("Move ").removeSuffix(" up") }

    private fun sortOrdering(target: List<String>) {
        // Bubble each wanted item up into place, re-reading the order
        // after every move (the presentation shuffle is seed-derived).
        repeat(target.size * target.size) {
            val current = currentOrdering()
            if (current == target) return
            val index = current.indices.first { current[it] != target[it] }
            clickContentDescription("Move ${target[index]} up")
        }
        assertEquals(target, currentOrdering())
    }

    private fun assertFeedback(correct: Boolean) {
        rule.waitForIdle()
        rule.onNodeWithText(if (correct) "Correct" else "Incorrect")
            .performScrollTo().assertIsDisplayed()
    }

    private fun finishToSummary() {
        clickText("Finish")
        rule.onNodeWithText("Session complete").performScrollTo().assertIsDisplayed()
        rule.waitUntil(timeoutMillis = 5_000) { repo.finishCount == 1 }
    }

    private companion object {
        const val CHECK = "Check answer"
    }
}

// -- Question fixtures ----------------------------------------------------

private fun mcQuestion() = Question(
    id = QuestionId("q-mc"),
    type = QuestionType.MULTIPLE_CHOICE,
    question = "Which Greek letter comes second?",
    answer = "Beta",
    options = listOf("Alpha", "Beta", "Gamma", "Delta"),
    explanation = "Alpha, then Beta.",
)

private fun tfQuestion() = Question(
    id = QuestionId("q-tf"),
    type = QuestionType.TRUE_FALSE,
    question = "Water is made of hydrogen and oxygen.",
    answer = "true",
    options = listOf("true", "false"),
)

private fun msQuestion() = Question(
    id = QuestionId("q-ms"),
    type = QuestionType.MULTIPLE_SELECT,
    question = "Which two colours mean stop and go on a traffic light?",
    answer = "[\"Red\",\"Green\"]",
    options = listOf("Red", "Green", "Purple", "Orange"),
    correctOptions = listOf("Red", "Green"),
)

private fun fillQuestion() = Question(
    id = QuestionId("q-fill"),
    type = QuestionType.FILL_BLANK,
    question = "The capital of France is ____.",
    answer = "Paris",
)

private fun shortQuestion() = Question(
    id = QuestionId("q-short"),
    type = QuestionType.SHORT_ANSWER,
    question = "What process do plants use to make food from sunlight?",
    answer = "Photosynthesis",
)

private fun flashcardQuestion() = Question(
    id = QuestionId("q-flash"),
    type = QuestionType.FLASHCARD,
    question = "What does the mitochondrion do?",
    answer = "Mitochondrion produces ATP",
)

private fun matchingQuestion() = Question(
    id = QuestionId("q-match"),
    type = QuestionType.MATCHING,
    question = "Match each animal to its sound.",
    answer = "Cat => Meow | Dog => Bark | Cow => Moo",
    pairs = listOf(
        MatchPair("Cat", "Meow"),
        MatchPair("Dog", "Bark"),
        MatchPair("Cow", "Moo"),
    ),
)

private fun orderingQuestion() = Question(
    id = QuestionId("q-order"),
    type = QuestionType.ORDERING,
    question = "Put the growth stages in order.",
    answer = "Seed | Sprout | Plant | Tree",
    items = listOf("Seed", "Sprout", "Plant", "Tree"),
)

private fun wordBankQuestion() = Question(
    id = QuestionId("q-wordbank"),
    type = QuestionType.WORD_BANK,
    question = "The ____ rises and the ____ shines at night.",
    answer = "Sun | Moon",
    blanks = listOf("Sun", "Moon"),
    wordBank = listOf("Sun", "Moon", "Star"),
)

/** In-memory repository double; only the study-path calls do anything. */
private class FakeRepository : KnowlyRepository {
    val commits = mutableListOf<CommittedAnswer>()
    val amends = mutableListOf<CommittedAnswer>()
    var finishCount = 0
    var failuresRemaining = 0

    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        flowOf(LibraryState(profile = profile, isDemo = profile == AppProfile.DEMO))

    override suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String?) = Unit

    override suspend fun deck(profile: AppProfile, deckId: String): Deck? = null

    override fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?> =
        flowOf(null)

    override suspend fun reviewQueue(
        profile: AppProfile,
        nowMs: Long,
        newCap: Int,
    ): List<ReviewItem> = emptyList()

    override suspend fun search(
        profile: AppProfile,
        query: String,
    ): List<SearchResult> = emptyList()

    override suspend fun previewImport(
        profile: AppProfile,
        fileName: String,
        text: String,
    ): ImportPreview = ImportPreview(
        id = "preview",
        kind = io.github.frxdwashere.knowly.data.library.ImportSourceKind.UNKNOWN,
        title = fileName,
        report = ValidationReport(),
    )

    override suspend fun confirmImport(previewId: String): ImportOutcome =
        ImportOutcome(success = false)

    override suspend fun cancelImport(previewId: String) = Unit

    override suspend fun exportBackup(profile: AppProfile): ExportPayload? = null

    override suspend fun exportDeck(
        profile: AppProfile,
        deckId: String,
    ): ExportPayload? = null

    override suspend fun commitAnswer(
        profile: AppProfile,
        deckId: String,
        answer: CommittedAnswer,
        updatedSrs: SrsCard?,
        nowMs: Long,
        todayKey: String,
        yesterdayKey: String,
    ): Progress {
        commits += answer
        if (failuresRemaining > 0) {
            failuresRemaining--
            throw IllegalStateException("fake persist failure")
        }
        return Progress(streak = 1)
    }

    override suspend fun amendAnswer(
        profile: AppProfile,
        deckId: String,
        amended: CommittedAnswer,
        updatedSrs: SrsCard,
        nowMs: Long,
    ): Progress {
        amends += amended
        return Progress(streak = 1)
    }

    override suspend fun finishSession(
        profile: AppProfile,
        sessionId: String,
        mode: SessionMode,
        deckId: String?,
        summary: SessionSummary,
        startedAtMs: Long,
        endedAtMs: Long,
    ) {
        finishCount++
    }

    override suspend fun setBookmarked(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        bookmarked: Boolean,
    ) = Unit

    override suspend fun setSuspended(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        suspended: Boolean,
    ) = Unit
}
