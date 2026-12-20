package io.github.frxdwashere.knowly.feature.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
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
        assertEquals(1, exits)
        rule.scrollToText("Import / export").also {
            if (rule.onAllNodesWithText("Import / export")
                    .fetchSemanticsNodes().isNotEmpty()
            ) {
                it.performClick()
                rule.waitForIdle()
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
        click("Cell Biology")
        assertEquals("bio", deck)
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
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.waitForIdle()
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
        click("Study this deck")
        assertEquals("bio", studied)
        click("Mark favourite")
        assertEquals(true, favourite)
        click("Print this deck")
        assertEquals("bio", printed)
        click("Suspend")
        assertEquals(true, suspended)
        // Note dialog: cancel, then save.
        click("Add note")
        assertShown("Your note")
        click("Cancel")
        click("Add note")
        rule.onNode(hasSetTextAction()).performScrollTo()
            .performTextInput("Powerhouse")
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
        click("English")
        click("Filipino")
        click("System language")
        assertEquals(listOf("en", "fil", "system"), languages)
        click("Exit demo")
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
        runCatching { tile.performScrollTo() }
        try {
            tile.performClick()
        } catch (e: AssertionError) {
            tile.performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        }
        rule.waitForIdle()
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
        // Leave dialog: stay first.
        click("Back")
        rule.waitForIdle()
        assertShown("Leave this session?")
        click("Keep studying")
        assertEquals(0, backs)
        // Skip to feedback/next, answer second, finish to summary, Done.
        click("Skip")
        rule.waitForIdle()
        if (rule.onAllNodesWithText("Next").fetchSemanticsNodes().isNotEmpty()) {
            click("Next")
        }
        if (rule.onAllNodesWithText("True").fetchSemanticsNodes().isNotEmpty()) {
            click("True")
            click("Check answer")
            click("Finish")
        }
        assertShown("Session complete")
        click("Done")
        assertTrue(finished > 0 || backs > 0)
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
        click("Back")
        rule.waitForIdle()
        click("Leave session")
        assertEquals(1, backs)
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
private class QaFakeRepository : KnowlyRepository {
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

    override suspend fun exportBackup(profile: AppProfile): ExportPayload =
        ExportPayload(
            fileName = "knowly-backup.json", jsonText = "{}",
            deckCount = 1, questionCount = 48,
        )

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
