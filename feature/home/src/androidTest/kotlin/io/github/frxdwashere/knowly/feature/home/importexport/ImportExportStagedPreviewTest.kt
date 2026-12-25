package io.github.frxdwashere.knowly.feature.home.importexport

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import io.github.frxdwashere.knowly.core.contracts.RepairSummary
import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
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
import io.github.frxdwashere.knowly.data.library.importing.DeckImportDisposition
import io.github.frxdwashere.knowly.data.library.importing.ImportImpact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Preview/confirm/replace/leave dialog coverage through the
 * staged-preview seam (docs/QA-WAVE3-CLICK-EVERY-BUTTON.md): the
 * internal overload stages a repository preview into the screen's
 * ViewModel exactly as the system file picker would, so no picker
 * is launched and no JSON text is typed or shown in an editor.
 * Idle/demo-gate/prepare-backup stay in HomeQaTest.
 */
class ImportExportStagedPreviewTest {

    @get:Rule
    val rule = createComposeRule()

    // -- helpers -------------------------------------------------------

    private fun exists(matcher: SemanticsMatcher): Boolean =
        rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** Scroll the page list until [matcher] composes, if it has not. */
    private fun scrollListTo(matcher: SemanticsMatcher) {
        if (exists(matcher)) return
        runCatching {
            rule.onNodeWithTag("import-export-list")
                .performScrollToNode(matcher)
        }
        rule.waitForIdle()
        if (exists(matcher)) return
        // Target may sit above the viewport (headers de-compose when
        // scrolled past): reset to the top and search once more,
        // mirroring HomeQaTest's scrollToText fallback.
        scrollListToTop()
        if (exists(matcher)) return
        runCatching {
            rule.onNodeWithTag("import-export-list")
                .performScrollToNode(matcher)
        }
        rule.waitForIdle()
    }

    private fun scrollListToTop() {
        runCatching {
            rule.onNodeWithTag("import-export-list").performScrollToIndex(0)
        }
        rule.waitForIdle()
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        val matcher = hasText(text, substring = substring)
        scrollListTo(matcher)
        if (!exists(matcher)) {
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) { exists(matcher) }
            }
        }
        assertTrue(
            "not shown: $text",
            rule.onAllNodesWithText(text, substring = substring)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    private fun assertTagShown(tag: String) {
        scrollListTo(hasTestTag(tag))
        rule.onNodeWithTag(tag).assertExists()
    }

    /**
     * Touch-click when the node is fully inside the root, semantics
     * OnClick otherwise (LazyColumn edge clipping silently eats
     * centre touches; see HomeQaTest's clickNode history).
     */
    private fun clickNode(node: SemanticsNodeInteraction) {
        val composed = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!composed) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val root = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val fullyVisible = bounds != null && root != null &&
            bounds.left >= root.left - 1f &&
            bounds.right <= root.right + 1f &&
            bounds.top >= root.top - 1f &&
            bounds.bottom <= root.bottom + 1f
        if (fullyVisible) {
            node.performClick()
        } else {
            node.performSemanticsAction(SemanticsActions.OnClick)
        }
        rule.waitForIdle()
    }

    private fun clickTag(tag: String) {
        scrollListTo(hasTestTag(tag))
        clickNode(rule.onNodeWithTag(tag))
    }

    private fun clickText(text: String) {
        scrollListTo(hasText(text))
        val clickable = rule.onAllNodes(hasText(text) and hasClickAction())
        if (clickable.fetchSemanticsNodes().isNotEmpty()) {
            clickNode(clickable.onFirst())
        } else {
            clickNode(rule.onNodeWithText(text))
        }
    }

    private fun setScreen(
        repo: RecordingRepository,
        staged: StagedImportPreview?,
        profile: AppProfile = AppProfile.LOCAL,
        isDemo: Boolean = false,
        existingDeckTitles: Map<String, String> = emptyMap(),
        onBack: () -> Unit = {},
        onImported: () -> Unit = {},
    ) {
        rule.setContent {
            KnowlyTheme {
                ImportExportScreen(
                    repository = repo,
                    profile = profile,
                    isDemo = isDemo,
                    onBack = onBack,
                    onImported = onImported,
                    existingDeckTitles = existingDeckTitles,
                    stagedPreview = staged,
                )
            }
        }
        rule.waitForIdle()
    }

    // -- fixtures ------------------------------------------------------

    private fun deckPreview(
        id: String = "deck-preview",
        warnings: Int = 0,
        errors: Int = 0,
        repairs: RepairSummary? = null,
        duplicateDeckIds: List<String> = emptyList(),
        impact: ImportImpact? = null,
    ) = StagedImportPreview(
        preview = ImportPreview(
            id = id,
            kind = ImportSourceKind.DECK_JSON,
            title = "Biology 10",
            deckCount = 1,
            questionCount = 12,
            duplicateDeckIds = duplicateDeckIds,
            report = ValidationReport(
                errors = List(errors) {
                    ValidationError(
                        code = "missing_answer",
                        path = "$.questions[$it].answer",
                        message = "Answer is required",
                    )
                },
                warnings = List(warnings) {
                    ValidationError(
                        code = "long_question",
                        path = "$.questions[$it].question",
                        message = "Question is very long",
                    )
                },
            ),
            repairs = repairs,
            impact = impact,
        ),
        fileName = "biology.json",
        fileSizeBytes = 2_048,
    )

    private fun backupPreview() = StagedImportPreview(
        preview = ImportPreview(
            id = "backup-preview",
            kind = ImportSourceKind.BACKUP_V2,
            title = "Full backup",
            deckCount = 3,
            questionCount = 48,
            report = ValidationReport(
                warnings = listOf(
                    ValidationError(
                        code = "old_backup",
                        path = "$.version",
                        message = "Backup was made by an older Knowly",
                    ),
                ),
            ),
            repairs = RepairSummary(droppedQuestions = 2),
            replacesLibrary = true,
            impact = ImportImpact(
                disposition = DeckImportDisposition.REPLACE_LIBRARY,
            ),
        ),
        fileName = "knowly-backup.json",
        fileSizeBytes = 51_200,
    )

    // -- tests ---------------------------------------------------------

    @Test
    fun deckPreview_ackGateThenConfirm_showsOutcome() {
        val repo = RecordingRepository()
        var imported = 0
        setScreen(
            repo = repo,
            staged = deckPreview(
                warnings = 1,
                repairs = RepairSummary(droppedQuestions = 2),
                duplicateDeckIds = listOf("deck-1"),
            ),
            existingDeckTitles = mapOf("deck-1" to "Biology 10 (old)"),
            onImported = { imported++ },
        )

        // Preview summary, not a JSON editor: file, kind, counts,
        // named duplicate, and the warning itself.
        assertTagShown("import-preview")
        assertShown("Import preview")
        assertShown("File: biology.json")
        assertShown("Type: Deck file")
        assertShown("Biology 10 (old) (deck ID: deck-1)")
        assertShown("long_question", substring = true)
        assertShown("Warnings (1)")

        // Confirm stays gated until every acknowledgement is selected.
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsNotEnabled()
        assertShown(
            "Select every acknowledgement above before confirming.",
        )
        clickTag("import-ack-warnings")
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsNotEnabled()
        clickTag("import-ack-repairs")
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsEnabled()

        clickTag("import-confirm")
        rule.waitUntil(timeoutMillis = 5_000) {
            repo.confirmedIds.isNotEmpty()
        }
        assertEquals(listOf("deck-preview"), repo.confirmedIds)
        assertTrue(repo.cancelledIds.isEmpty())
        assertShown("Import complete")
        scrollListToTop()
        assertTrue(!exists(hasTestTag("import-preview")))

        // Outcome first; going to the library is the user's tap.
        assertEquals(0, imported)
        clickText("Go to my library")
        assertEquals(1, imported)
    }

    @Test
    fun replacePreview_dialogDismissKeepsPreview_thenConfirmReplaces() {
        val repo = RecordingRepository()
        setScreen(repo = repo, staged = backupPreview())

        assertTagShown("import-preview")
        assertShown("Type: Full backup")
        assertShown("Warning: this replaces your whole library")
        assertShown("Back up first?")

        // All three acknowledgements gate the replacement review.
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsNotEnabled()
        clickTag("import-ack-warnings")
        clickTag("import-ack-repairs")
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsNotEnabled()
        clickTag("import-ack-replace")
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsEnabled()
        assertShown("Review library replacement")

        // The replace dialog is a second, explicit confirmation.
        clickTag("import-confirm")
        rule.onNodeWithTag("import-replace-dialog").assertExists()
        assertShown("Replace your whole library?")
        assertShown("will replace everything in", substring = true)

        // Keeping the library dismisses it and keeps the preview.
        clickText("Keep my library")
        assertTrue(!exists(hasTestTag("import-replace-dialog")))
        assertTrue(repo.confirmedIds.isEmpty())
        assertTagShown("import-preview")

        clickTag("import-confirm")
        rule.onNodeWithTag("import-replace-dialog").assertExists()
        clickTag("import-replace-confirm")
        rule.waitUntil(timeoutMillis = 5_000) {
            repo.confirmedIds.isNotEmpty()
        }
        assertEquals(listOf("backup-preview"), repo.confirmedIds)
        assertTrue(!exists(hasTestTag("import-replace-dialog")))
        assertShown("Import complete")
    }

    @Test
    fun blockedPreview_confirmDisabled_cancelClears() {
        val repo = RecordingRepository()
        setScreen(repo = repo, staged = deckPreview(errors = 1))

        assertTagShown("import-preview")
        assertShown("Errors (1)")
        assertShown("missing_answer", substring = true)
        assertShown(
            "Fix the errors above before importing.",
            substring = true,
        )
        scrollListTo(hasTestTag("import-confirm"))
        rule.onNodeWithTag("import-confirm").assertIsNotEnabled()
        assertTrue(repo.confirmedIds.isEmpty())

        clickTag("import-cancel")
        rule.waitUntil(timeoutMillis = 5_000) {
            repo.cancelledIds.isNotEmpty()
        }
        assertEquals(listOf("deck-preview"), repo.cancelledIds)
        assertShown("Import cancelled. Nothing was changed.")
        assertShown("No file chosen yet")
        scrollListToTop()
        assertTrue(!exists(hasTestTag("import-preview")))
        assertTrue(!exists(hasTestTag("import-confirm")))
    }

    @Test
    fun leaveDialog_stayKeepsPreview_discardLeaves() {
        val repo = RecordingRepository()
        var backs = 0
        setScreen(
            repo = repo,
            staged = deckPreview(),
            onBack = { backs++ },
        )
        assertTagShown("import-preview")

        scrollListToTop()
        clickText("Back")
        rule.onNodeWithTag("import-leave-dialog").assertExists()
        assertShown("Leave without importing?")
        clickText("Stay and review")
        assertTrue(!exists(hasTestTag("import-leave-dialog")))
        assertEquals(0, backs)
        assertTagShown("import-preview")
        assertTrue(repo.cancelledIds.isEmpty())

        scrollListToTop()
        clickText("Back")
        rule.onNodeWithTag("import-leave-dialog").assertExists()
        clickTag("import-leave-confirm")
        rule.waitUntil(timeoutMillis = 5_000) { backs == 1 }
        assertEquals(1, backs)
        // Leaving discards the staged preview in the repository too.
        assertEquals(listOf("deck-preview"), repo.cancelledIds)
        assertTrue(repo.confirmedIds.isEmpty())
    }

    @Test
    fun sameTitlePreview_replaceChoiceConfirmsReplacing() {
        val repo = RecordingRepository()
        setScreen(
            repo = repo,
            staged = deckPreview(
                impact = ImportImpact(
                    disposition = DeckImportDisposition.KEEP_BOTH_SAME_TITLE,
                    sameTitleDeckIds = listOf("deck-9"),
                ),
            ),
        )
        assertTagShown("import-preview")
        assertShown(
            "A deck with the same title already exists.",
            substring = true,
        )
        clickText(
            "Replace the existing deck with the same title " +
                "instead of keeping both",
        )
        clickTag("import-confirm")
        rule.waitUntil(timeoutMillis = 5_000) {
            repo.replacingIds.isNotEmpty()
        }
        assertEquals(
            listOf("deck-preview" to "deck-9"),
            repo.replacingIds,
        )
        assertTrue(repo.confirmedIds.isEmpty())
        assertShown("Import complete")
    }

    @Test
    fun demoStagedPreview_isNeverShownOrConfirmable() {
        val repo = RecordingRepository()
        setScreen(
            repo = repo,
            staged = backupPreview(),
            profile = AppProfile.DEMO,
            isDemo = true,
        )
        assertShown(
            "Import and export are turned off in the demo",
            substring = true,
        )
        assertTrue(!exists(hasTestTag("import-preview")))
        assertTrue(!exists(hasTestTag("import-confirm")))
        assertTrue(!exists(hasTestTag("import-replace-dialog")))
        assertTrue(
            rule.onAllNodesWithText("Replace your whole library?")
                .fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(repo.confirmedIds.isEmpty())
        assertTrue(repo.cancelledIds.isEmpty())
    }

    private class RecordingRepository : KnowlyRepository {
        val confirmedIds = mutableListOf<String>()
        val replacingIds = mutableListOf<Pair<String, String>>()
        val cancelledIds = mutableListOf<String>()

        override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
            flowOf(
                LibraryState(
                    profile = profile,
                    isDemo = profile == AppProfile.DEMO,
                ),
            )

        override suspend fun ensureProfile(
            profile: AppProfile,
            demoSeedJson: String?,
        ) = Unit

        override suspend fun deck(
            profile: AppProfile,
            deckId: String,
        ): Deck? = null

        override fun observeDeck(
            profile: AppProfile,
            deckId: String,
        ): Flow<Deck?> = flowOf(null)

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
            id = "picker-preview",
            kind = ImportSourceKind.UNKNOWN,
            title = fileName,
            report = ValidationReport(),
        )

        override suspend fun confirmImport(
            previewId: String,
        ): ImportOutcome {
            confirmedIds += previewId
            return ImportOutcome(
                success = true,
                addedDecks = 1,
                addedQuestions = 12,
            )
        }

        override suspend fun confirmImportReplacing(
            previewId: String,
            replaceDeckId: String,
        ): ImportOutcome {
            replacingIds += previewId to replaceDeckId
            return ImportOutcome(
                success = true,
                replacedDecks = 1,
                addedQuestions = 12,
            )
        }

        override suspend fun cancelImport(previewId: String) {
            cancelledIds += previewId
        }

        override suspend fun exportBackup(
            profile: AppProfile,
        ): ExportPayload? = ExportPayload(
            fileName = "knowly-backup.json",
            jsonText = "{}",
            deckCount = 1,
            questionCount = 12,
        )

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
        ): Progress = Progress(streak = 1)

        override suspend fun finishSession(
            profile: AppProfile,
            sessionId: String,
            mode: SessionMode,
            deckId: String?,
            summary: SessionSummary,
            startedAtMs: Long,
            endedAtMs: Long,
        ) = Unit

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
}
