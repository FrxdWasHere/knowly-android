package io.github.frxdwashere.knowly.feature.create

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.junit.Rule
import org.junit.Test

/**
 * Compose smoke coverage for the Create hub: every destination is
 * reachable and composes (editor, Forge, productivity), with a fake
 * repository and in-memory stores.
 */
class CreateRouteTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setRoute() {
        rule.setContent {
            KnowlyTheme {
                CreateRoute(
                    repository = FakeRepository(),
                    profile = AppProfile.LOCAL,
                    isDemo = false,
                    draftStore = InMemoryDraftStore(),
                    productivityStore = InMemoryProductivityStore(),
                    onBack = {},
                )
            }
        }
    }

    @Test
    fun hubShowsAllDestinations() {
        setRoute()
        rule.onNodeWithText("New deck").assertIsDisplayed()
        rule.onNodeWithText("New module").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Prompt Forge").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Goals & journal").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deckEditorOpensWithValidation() {
        setRoute()
        rule.onNodeWithText("New deck").performClick()
        rule.onNodeWithText("Questions · 1").performScrollTo().assertIsDisplayed()
        // Blank deck: save is gated by validation issues.
        rule.onNodeWithText("Fix before saving", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun forgeBuildsPrompt() {
        setRoute()
        rule.onNodeWithText("Prompt Forge").performScrollTo().performClick()
        rule.onNodeWithText("Build prompt").performScrollTo().performClick()
        rule.onNodeWithText("Copy prompt").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun productivityOpens() {
        setRoute()
        rule.onNodeWithText("Goals & journal").performScrollTo().performClick()
        rule.onNodeWithText("Daily goal").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Journal").performScrollTo().assertIsDisplayed()
    }
}

private class FakeRepository : KnowlyRepository {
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
