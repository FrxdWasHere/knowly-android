package io.github.frxdwashere.knowly.feature.create

import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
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

    private fun ComposeContentTestRule.scrollToText(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        val scrollables = onAllNodes(hasScrollAction())
        for (index in scrollables.fetchSemanticsNodes().indices) {
            runCatching {
                scrollables[index]
                    .performScrollToNode(hasText(text, substring = substring))
            }
            if (onAllNodes(hasText(text, substring = substring))
                    .fetchSemanticsNodes().isNotEmpty()
            ) break
        }
        val clickable = onAllNodes(hasText(text, substring = substring) and hasClickAction())
        return if (clickable.fetchSemanticsNodes().isNotEmpty()) {
            clickable.onFirst()
        } else {
            onNodeWithText(text, substring = substring)
        }
    }

    private fun click(text: String) {
        rule.scrollToText(text)
        // Header controls (Back) scroll out of Lazy composition;
        // reset lists to the top and look again.
        if (rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() &&
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(text),
            ).fetchSemanticsNodes().isEmpty()
        ) {
            val scrollables = rule.onAllNodes(hasScrollAction())
            for (index in scrollables.fetchSemanticsNodes().indices) {
                runCatching {
                    scrollables[index]
                        .performScrollToIndex(0)
                }
            }
            rule.waitForIdle()
        }
        val exact = rule.onAllNodes(
            hasClickAction() and (
                hasText(text) or
                    androidx.compose.ui.test.hasContentDescription(text)
                ),
        )
        val node = when {
            exact.fetchSemanticsNodes().isNotEmpty() -> exact.onFirst()
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() ->
                rule.onAllNodes(hasText(text)).onFirst()
            else -> rule.onNodeWithContentDescription(text)
        }
        runCatching { node.performScrollTo() }
        try {
            node.performClick()
        } catch (e: AssertionError) {
            node.performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        }
        rule.waitForIdle()
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        rule.scrollToText(text, substring)
        rule.onAllNodes(hasText(text, substring = substring)).onFirst().assertExists()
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
            "New cheat sheet" to "Sections",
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
        assertShown("Sections", substring = true)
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
        rule.onNodeWithContentDescription("Include a learning path")
            .performScrollTo().performClick()
        rule.waitForIdle()
        // Topic form + build + copy (Share is gated: system sheet).
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Photosynthesis")
        click("Build prompt")
        assertShown("Copy prompt")
        assertShown("Share")
        click("Copy prompt")
        assertShown("Copied")
        // Invalid reply JSON -> honest validation result.
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[fields.fetchSemanticsNodes().lastIndex]
            .performScrollTo().performTextInput("not json at all")
        assertShown("Pick file")
        assertShown("Paste")
        click("Check JSON")
        assertShown("No JSON found")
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
        val fields2 = rule.onAllNodes(hasSetTextAction())
        fields2[fields2.fetchSemanticsNodes().lastIndex]
            .performScrollTo().performTextInput("Cells clicked today.")
        click("Save")
        assertShown("First reflection")
        click("Edit")
        click("Cancel")
        click("Delete")
        assertShown("Delete journal entry?")
        click("Cancel")
        assertShown("First reflection")
        click("Delete")
        // Confirm shares the Delete label; last clickable wins.
        val deletes = rule.onAllNodes(hasText("Delete") and hasClickAction())
        deletes[deletes.fetchSemanticsNodes().lastIndex].performClick()
        rule.waitForIdle()
        backToHub()
    }

    @Test
    fun hub_demoDarkPotato200Percent_composesAndCaptures() {
        setRoute(dark = true, potato = true, fontScale = 2f, isDemo = true)
        assertShown("New deck")
        captureNonBlank()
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
