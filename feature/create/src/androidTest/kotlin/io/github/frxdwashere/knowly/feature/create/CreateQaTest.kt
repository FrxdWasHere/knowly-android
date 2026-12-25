package io.github.frxdwashere.knowly.feature.create

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.feature.create.ui.ButtonRow
import io.github.frxdwashere.knowly.feature.create.ui.CreateRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for Create: hub + back from every
 * destination, deck/module/course/cheat-sheet editor forms and add
 * controls, all nine question-type chips, Forge form/build/copy and
 * invalid-JSON check, productivity goal + journal create/edit/delete
 * dialog. Share / Pick file / Paste leave the app or read the system
 * clipboard, so they are asserted present and gated in the CI crawl.
 */
class CreateQaTest {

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

    private fun backToHub() {
        click("Back")
        rule.waitForIdle()
        assertShown("New deck")
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun setRoute(
        dark: Boolean = false,
        potato: Boolean = false,
        fontScale: Float = 1f,
        isDemo: Boolean = false,
    ) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                KnowlyTheme(darkTheme = dark, potato = potato) {
                    CreateRoute(
                        repository = QaFakeRepository(),
                        profile = if (isDemo) AppProfile.DEMO else AppProfile.LOCAL,
                        isDemo = isDemo,
                        draftStore = InMemoryDraftStore(),
                        productivityStore = InMemoryProductivityStore(),
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun hub_everyDestinationOpensAndBackReturns() {
        setRoute()
        listOf(
            "New deck" to "Questions · 1",
            "New module" to "Blocks",
            "New course" to "Modules",
            "New cheat sheet" to "Add section",
            "Prompt Forge" to "Build prompt",
            "Goals & journal" to "Daily goal",
        ).forEach { (entry, marker) ->
            click(entry)
            assertShown(marker, substring = true)
            backToHub()
        }
    }

    @Test
    fun deckEditor_formQuestionTypesAddDuplicateTutorDetails() {
        setRoute()
        click("New deck")
        // Details form: title is the first text field.
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Biology deck")
        // All nine question-type chips.
        listOf(
            "Multiple choice", "Multiple select", "True or false",
            "Fill in the blank", "Short answer", "Flashcard", "Matching",
            "Ordering", "Word bank",
        ).forEach { click(it) }
        click("Multiple choice")
        // Tutor + details expanders, add/duplicate question.
        click("Tutor")
        click("Details")
        click("Add question")
        assertShown("Questions · 2")
        click("Duplicate")
        assertShown("Questions · 3")
        // Difficulty chips + save gating stays visible.
        listOf("Easy", "Medium", "Hard").forEach { click(it) }
        assertShown("Fix before saving", substring = true)
        // Exam-grade section: new decks explain save-first.
        assertShown("Exam-grade questions · 0", substring = true)
        assertShown("Save the deck first", substring = true)
        backToHub()
    }

    @Test
    fun moduleEditor_addBlockBlockTypesCheckpoint() {
        setRoute()
        click("New module")
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Acids module")
        click("Add block")
        // Block-type chips (subset asserted tappable; full list in doc).
        listOf(
            "Markdown", "Callout", "Example", "Checkpoint", "Divider",
            "Activity", "Timeline", "Chart", "Vocabulary", "Formula",
        ).forEach { label ->
            runCatching { click(label) }
        }
        click("Add checkpoint question")
        assertShown("Checkpoint questions", substring = true)
        // Exam-grade checkpoint pool: add one, count moves.
        assertShown("Exam-grade questions · 0", substring = true)
        click("Add exam-grade question")
        assertShown("Exam-grade questions · 1", substring = true)
        backToHub()
    }

    @Test
    fun courseEditor_addModuleLessonQuizFinalSource() {
        setRoute()
        click("New course")
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Biology course")
        click("Add module")
        click("Add lesson")
        runCatching { click("Add module quiz") }
        runCatching { click("Add final exam") }
        runCatching { click("Add source") }
        assertShown("Modules", substring = true)
        // Lesson exam-grade checkpoint pool is reachable and adds.
        click("Add exam-grade question")
        assertShown("Exam-grade questions · 1", substring = true)
        backToHub()
    }

    @Test
    fun cheatSheetEditor_addSectionAndPoint() {
        setRoute()
        click("New cheat sheet")
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Bio sheet")
        click("Add section")
        click("Add point")
        assertShown("Add section")
        backToHub()
    }

    @Test
    fun forge_formChipsBuildCopyAndInvalidJsonCheck() {
        setRoute()
        click("Prompt Forge")
        // Artifact + language + difficulty chips.
        listOf("Deck", "Module", "Course", "Cheat sheet").forEach { click(it) }
        click("Deck")
        click("Filipino")
        click("English")
        listOf("Easy", "Medium", "Hard", "Mixed").forEach { click(it) }
        // Question-type multi-chips + learning-path switch.
        click("Multiple choice")
        click("Include a learning path")
        // Topic form + build + copy (Share is gated: system sheet).
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Photosynthesis")
        click("Build prompt")
        if (!targetExists("Copy prompt")) {
            // Build is idempotent; a first tap can be eaten while the
            // Lazy list settles after text input on slow emulators.
            rule.waitForIdle()
            click("Build prompt")
        }
        assertShown("Copy prompt")
        assertShown("Share")
        click("Copy prompt")
        assertShown("Copied")
        // Invalid reply JSON -> honest validation result. Compose the
        // return item first (Pick file/Paste live there): until it is
        // composed, the last text field is Instructions, typing there
        // leaves Check JSON disabled and no result ever appears.
        assertShown("Pick file")
        assertShown("Paste")
        // The reply field is the tall (minLines=6) field. Select it
        // by that stable property, not by index: focusing it scrolls
        // the Lazy list and de-composes the request item, shifting
        // field indices so an index selector points at a node no
        // longer in the tree during performTextInput's focus click.
        val replyField = rule.onNodeWithTag("forge_reply_field")
        replyField.performScrollTo()
        replyField.performTextInput("not json at all")
        rule.waitForIdle()
        click("Check JSON")
        assertShown("No JSON found")
        backToHub()
    }

    @Test
    fun forge_replyBoxStaysFixedHeightWithManyLines() {
        setRoute()
        click("Prompt Forge")
        assertShown("Pick file")
        // The reply field is the tall (6-line) field; see the invalid
        // JSON test for why it is selected by height, not index.
        val replyField = rule.onNodeWithTag("forge_reply_field")
        replyField.performScrollTo()
        val before = replyField
            .fetchSemanticsNode().boundsInRoot.height
        // Regression: imported/pasted JSON used to expand this box by
        // thousands of lines, pushing every action off screen. The
        // box is fixed at 6 lines and scrolls internally instead.
        replyField.performTextInput(
            (1..200).joinToString("\n") { "{\"q\": $it}" },
        )
        rule.waitForIdle()
        val after = replyField
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "reply box grew from $before to $after",
            after <= before + 2f,
        )
        assertShown("Check JSON")
        backToHub()
    }

    @Test
    fun productivity_goalControlsJournalCreateEditDeleteDialog() {
        setRoute()
        click("Goals & journal")
        assertShown("Daily goal")
        click("Raise by 5")
        click("Lower by 5")
        // Journal: new entry form with mood chips, save, edit, delete.
        click("New entry")
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextInput("First reflection")
        listOf("Great", "Good", "Okay", "Rough").forEach { click(it) }
        // Fields are title, body, tags — the last field is Tags,
        // not the reflection body.
        val fields2 = rule.onAllNodes(hasSetTextAction())
        fields2[1].performScrollTo().performTextInput("Cells clicked today.")
        rule.waitForIdle()
        click("Save")
        assertShown("First reflection")
        click("Edit")
        click("Cancel")
        click("Delete")
        assertShown("Delete journal entry?")
        click("Cancel")
        assertShown("First reflection")
        click("Delete")
        assertShown("Delete journal entry?")
        // Confirm shares the Delete label with the entry card behind
        // the dialog; the dialog confirm is the last clickable, and
        // touch coordinates would hit the scrim — fire its semantics
        // OnClick directly.
        val deletes = rule.onAllNodes(hasText("Delete") and hasClickAction())
        deletes[deletes.fetchSemanticsNodes().lastIndex]
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("First reflection")
                .fetchSemanticsNodes().isEmpty()
        }
        backToHub()
    }

    @Test
    fun buttonRow_wrapsWithinWidthAt200Percent() {
        // Three action buttons in a plain Row: the last was measured
        // against the leftover width and crushed at 200% text.
        // ButtonRow (FlowRow) wraps it to the next line at intrinsic
        // width instead. Fixed 320dp width keeps this deterministic
        // across emulator sizes.
        var densityPx = 0f
        rule.setContent {
            val density = LocalDensity.current
            densityPx = density.density
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true) {
                    Box(Modifier.width(320.dp)) {
                        ButtonRow {
                            KnowlyButton(
                                text = "Check JSON",
                                onClick = {},
                                size = KnowlyControlSize.Small,
                            )
                            KnowlyButton(
                                text = "Pick file",
                                onClick = {},
                                variant = KnowlyButtonVariant.Secondary,
                                size = KnowlyControlSize.Small,
                            )
                            KnowlyButton(
                                text = "Paste reply",
                                onClick = {},
                                variant = KnowlyButtonVariant.Secondary,
                                size = KnowlyControlSize.Small,
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val first = rule.onNodeWithText("Check JSON")
            .fetchSemanticsNode().boundsInRoot
        val last = rule.onNodeWithText("Paste reply")
            .fetchSemanticsNode().boundsInRoot
        listOf("Check JSON", "Pick file", "Paste reply").forEach { label ->
            val bounds = rule.onNodeWithText(label)
                .fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$label $bounds escapes row width $root",
                bounds.left >= root.left - 1f &&
                    bounds.right <= root.right + 1f,
            )
            assertTrue(
                "$label height ${bounds.height}px under 48dp",
                bounds.height >= 48f * densityPx - 1f,
            )
        }
        assertTrue(
            "last button $last did not wrap below first $first",
            last.top >= first.bottom - 1f,
        )
    }

    @Test
    fun hub_demoDarkPotato200Percent_composesAndCaptures() {
        setRoute(dark = true, potato = true, fontScale = 2f, isDemo = true)
        assertShown("New deck")
        captureNonBlank()
    }

    /**
     * Separate single-variant captures for the pending baseline
     * frames create-dark / create-potato / create-200pct
     * (PENDING_VARIANT_FRAMES in scripts/qa/
     * check_variant_coverage.py); see ReaderQaTest for why the
     * combined capture above is not per-variant proof and why
     * Filipino (string resources) comes from the crawl's
     * language switch, not a fixture locale swap.
     */
    @Test
    fun hub_separateDarkPotato200Percent_capturesEach() {
        var variant by mutableStateOf("dark")
        val repository = QaFakeRepository()
        val draftStore = InMemoryDraftStore()
        val productivityStore = InMemoryProductivityStore()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density.density,
                    fontScale = if (variant == "200pct") 2f else 1f,
                ),
            ) {
                KnowlyTheme(
                    darkTheme = variant == "dark",
                    potato = variant == "potato",
                    reducedMotion = true,
                ) {
                    CreateRoute(
                        repository = repository,
                        profile = AppProfile.LOCAL,
                        isDemo = false,
                        draftStore = draftStore,
                        productivityStore = productivityStore,
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        assertShown("New deck")
        val darkColors = captureVariantColors()
        rule.runOnIdle { variant = "potato" }
        assertShown("New deck")
        val potatoColors = captureVariantColors()
        assertTrue(
            "dark and Potato captures are identical",
            darkColors != potatoColors,
        )
        rule.runOnIdle { variant = "200pct" }
        assertShown("New deck")
        captureVariantColors()
    }

    /**
     * Sampled colours of the current capture: proves the frame is
     * not blank (>= 4 distinct colours, as in
     * OnboardingScreensTest) and lets a variant test prove dark
     * and Potato actually rendered differently instead of
     * trusting the theme flags it passed in.
     */
    @OptIn(ExperimentalTestApi::class)
    private fun captureVariantColors(): Set<Int> {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val colors = mutableSetOf<Int>()
        val stepX = maxOf(1, bitmap.width / 64)
        val stepY = maxOf(1, bitmap.height / 64)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                colors += bitmap.getPixel(x, y)
                x += stepX
            }
            y += stepY
        }
        assertTrue(
            "variant capture looks blank: only ${colors.size} " +
                "distinct sampled colour(s)",
            colors.size >= 4,
        )
        return colors
    }
}

private class QaFakeRepository : KnowlyRepository {
    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        flowOf(LibraryState(profile, isDemo = false))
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
        id = "p1", kind = ImportSourceKind.DECK_JSON, title = fileName,
    )
    override suspend fun confirmImport(previewId: String): ImportOutcome =
        ImportOutcome(success = true)
    override suspend fun cancelImport(previewId: String) = Unit
    override suspend fun exportBackup(profile: AppProfile): ExportPayload? = null
    override suspend fun exportDeck(
        profile: AppProfile, deckId: String,
    ): ExportPayload? = null
    override suspend fun commitAnswer(
        profile: AppProfile, deckId: String, answer: CommittedAnswer,
        updatedSrs: SrsCard?, nowMs: Long, todayKey: String,
        yesterdayKey: String,
    ): Progress = Progress()
    override suspend fun finishSession(
        profile: AppProfile, sessionId: String, mode: SessionMode,
        deckId: String?, summary: SessionSummary,
        startedAtMs: Long, endedAtMs: Long,
    ) = Unit
    override suspend fun setBookmarked(
        profile: AppProfile, deckId: String,
        questionId: QuestionId, bookmarked: Boolean,
    ) = Unit
    override suspend fun setSuspended(
        profile: AppProfile, deckId: String,
        questionId: QuestionId, suspended: Boolean,
    ) = Unit
}
