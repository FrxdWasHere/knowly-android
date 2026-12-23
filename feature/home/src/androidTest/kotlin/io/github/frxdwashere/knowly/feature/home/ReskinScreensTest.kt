package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDesignSystemGallery
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.LibraryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Bound Edition reskin coverage: every existing screen renders in the
 * new anatomy (page header, KPI, chips, dashed empty, search field,
 * segmented theme, Potato switch, about sheet), favourite/note display
 * on deck detail, and light/dark/Potato/200%-text variants compose
 * without clipping crashes. The gallery test is the screenshot hook:
 * it captures the design-system sheet (audit row 17) so a screenshot
 * harness (Roborazzi, once its dependency lands) can diff it; today it
 * asserts the capture is a real, non-empty image.
 */
/** LazyColumn items below the fold are not composed, so
 *  onNodeWithText().performScrollTo() cannot find them; scroll the
 *  container to the node instead. Falls back to the plain node when
 *  there is no scrollable container (already-visible content). */
private fun ComposeContentTestRule.scrollToText(
    text: String,
    substring: Boolean = false,
): androidx.compose.ui.test.SemanticsNodeInteraction {
    val scrollables = onAllNodes(hasScrollAction())
    for (index in scrollables.fetchSemanticsNodes().indices) {
        runCatching {
            scrollables[index].performScrollToNode(hasText(text, substring = substring))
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

private fun ComposeContentTestRule.scrollToContentDescription(
    description: String,
): androidx.compose.ui.test.SemanticsNodeInteraction {
    val scrollables = onAllNodes(hasScrollAction())
    for (index in scrollables.fetchSemanticsNodes().indices) {
        runCatching {
            scrollables[index].performScrollToNode(
                hasContentDescription(description),
            )
        }
        if (onAllNodes(hasContentDescription(description))
                .fetchSemanticsNodes().isNotEmpty()
        ) break
    }
    return onNodeWithContentDescription(description)
}

class ReskinScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private fun populatedState() = LibraryState(
        profile = AppProfile.LOCAL,
        isDemo = false,
        decks = listOf(
            DeckSummary(
                id = DeckId("bio"),
                title = "Cell Biology",
                cardCount = 48,
                dueCount = 12,
                subject = "Science",
                description = "Cells and organelles",
                favorite = true,
                newCount = 5,
            ),
        ),
        progress = Progress(xp = 1_240, streak = 7),
        dueCount = 12,
        newCount = 5,
        totalQuestions = 48,
    )

    @Test
    fun home_populated_showsHeaderKpiAndDeck() {
        rule.setContent {
            KnowlyTheme {
                HomeScreen(
                    state = populatedState(),
                    onStartReview = {},
                    onOpenDeck = {},
                    onImportExport = {},
                    onExitDemo = {},
                    onReenterDemo = {},
                )
            }
        }
        rule.onNodeWithText("Ready to study?").assertIsDisplayed()
        rule.onNodeWithText("Your study desk").assertIsDisplayed()
        rule.scrollToText("Cell Biology").assertIsDisplayed()
    }

    // Density regression (9be7307 screenshots): in a phone-sized
    // viewport the primary action must be on screen at rest — no
    // scrolling past demo/Explore/stat tiles to reach it.
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun density_demoHomeReviewLibrary_primaryActionVisibleAtRest() {
        val demo = populatedState().copy(
            profile = AppProfile.DEMO,
            isDemo = true,
        )
        rule.setContent {
            KnowlyTheme {
                Box(Modifier.size(width = 360.dp, height = 720.dp)) {
                    HomeScreen(
                        state = demo,
                        onStartReview = {},
                        onOpenDeck = {},
                        onImportExport = {},
                        onExitDemo = {},
                        onReenterDemo = {},
                    )
                }
            }
        }
        rule.onNodeWithText("Start Daily Review").assertIsDisplayed()
        rule.onNodeWithContentDescription("Due: 12").assertIsDisplayed()
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    @Test
    fun density_demoReview_startAndCountsVisibleAtRest() {
        val demo = populatedState().copy(
            profile = AppProfile.DEMO,
            isDemo = true,
        )
        rule.setContent {
            KnowlyTheme {
                Box(Modifier.size(width = 360.dp, height = 720.dp)) {
                    ReviewScreen(
                        state = demo,
                        onStartReview = {},
                        onStartDeck = {},
                    )
                }
            }
        }
        rule.onNodeWithText("Start Daily Review").assertIsDisplayed()
        rule.onNodeWithContentDescription("Due: 12").assertIsDisplayed()
        rule.onNodeWithContentDescription("New: 5").assertIsDisplayed()
    }

    @Test
    fun density_demoLibrary_searchAndDeckVisibleAtRest() {
        val demo = populatedState().copy(
            profile = AppProfile.DEMO,
            isDemo = true,
        )
        rule.setContent {
            KnowlyTheme {
                Box(Modifier.size(width = 360.dp, height = 720.dp)) {
                    LibraryScreen(
                        state = demo,
                        query = "",
                        onQueryChange = {},
                        searchResults = emptyList(),
                        searching = false,
                        onOpenDeck = {},
                        onImportExport = {},
                    )
                }
            }
        }
        rule.onNodeWithText("Search decks and cards").assertIsDisplayed()
        rule.onNodeWithText("Cell Biology").assertIsDisplayed()
    }

    @Test
    fun home_empty_showsDashedEmptyStateWithImportAction() {
        var imported = false
        rule.setContent {
            KnowlyTheme {
                HomeScreen(
                    state = LibraryState(profile = AppProfile.LOCAL, isDemo = false),
                    onStartReview = {},
                    onOpenDeck = {},
                    onImportExport = { imported = true },
                    onExitDemo = {},
                    onReenterDemo = {},
                )
            }
        }
        rule.scrollToText("No decks yet").assertIsDisplayed()
        rule.scrollToText("Import a deck or backup").performClick()
        assertTrue(imported)
    }

    @Test
    fun review_caughtUp_showsEmptyState() {
        rule.setContent {
            KnowlyTheme {
                ReviewScreen(
                    state = populatedState().copy(dueCount = 0, newCount = 0),
                    onStartReview = {},
                    onStartDeck = {},
                )
            }
        }
        rule.scrollToText("Nothing to review").assertIsDisplayed()
    }

    @Test
    fun review_noDecks_showsNoDecksStateWithCreateAction() {
        var opened: String? = null
        rule.setContent {
            KnowlyTheme {
                ReviewScreen(
                    state = LibraryState(profile = AppProfile.LOCAL, isDemo = false),
                    onStartReview = {},
                    onStartDeck = {},
                    onOpenFeature = { opened = it },
                )
            }
        }
        rule.scrollToText("No decks yet").assertIsDisplayed()
        rule.scrollToText("Open Create & Forge").performClick()
        assertEquals(FeatureRoute.CREATE, opened)
    }

    @Test
    fun library_noDecks_hidesSearchField() {
        rule.setContent {
            KnowlyTheme {
                LibraryScreen(
                    state = LibraryState(profile = AppProfile.LOCAL, isDemo = false),
                    query = "",
                    onQueryChange = {},
                    searchResults = emptyList(),
                    searching = false,
                    onOpenDeck = {},
                    onImportExport = {},
                )
            }
        }
        rule.scrollToText("Your library is empty").assertIsDisplayed()
        rule.onNodeWithText("Search decks and cards").assertDoesNotExist()
    }

    @Test
    fun library_searchField_clearsQuery() {
        rule.setContent {
            KnowlyTheme {
                var query by remember { mutableStateOf("") }
                LibraryScreen(
                    state = populatedState(),
                    query = query,
                    onQueryChange = { query = it },
                    searchResults = emptyList(),
                    searching = false,
                    onOpenDeck = {},
                    onImportExport = {},
                )
            }
        }
        rule.scrollToText("Search decks and cards")
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("cell")
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.scrollToText("Cell Biology").assertIsDisplayed()
    }

    @Test
    fun deckDetail_favouriteNoteAndBookmarkChip() {
        val questionId = QuestionId("q1")
        var bookmarked: Boolean? = null
        val deck = Deck(
            id = DeckId("bio"),
            title = "Cell Biology",
            subject = "Science",
            description = "Cells and organelles",
            favorite = true,
            questions = listOf(
                Question(
                    id = questionId,
                    type = QuestionType.FLASHCARD,
                    question = "What does the mitochondrion do?",
                    answer = "Produces ATP",
                    concept = "Organelles",
                ),
            ),
            notes = mapOf(questionId to "Remember: powerhouse of the cell"),
        )
        rule.setContent {
            KnowlyTheme {
                DeckDetailScreen(
                    deck = deck,
                    loading = false,
                    onBack = {},
                    onStudy = {},
                    onToggleBookmark = { _, value -> bookmarked = value },
                    onToggleSuspended = { _, _ -> },
                    onExportDeck = {},
                )
            }
        }
        rule.scrollToText("Favourite").assertIsDisplayed()
        rule.scrollToText("Remember: powerhouse of the cell").assertIsDisplayed()
        rule.scrollToText("Bookmark").performClick()
        assertEquals(true, bookmarked)
    }

    @Test
    fun more_segmentedThemePotatoSwitchAndAboutSheet() {
        var theme: ThemeChoice? = null
        var potato: Boolean? = null
        rule.setContent {
            KnowlyTheme {
                MoreScreen(
                    settings = DeviceSettings(
                        theme = "system",
                        languageTag = "en",
                        potatoMode = false,
                    ),
                    isDemo = false,
                    onThemeChange = { theme = it },
                    onLanguageChange = {},
                    onPotatoChange = { potato = it },
                    onExitDemo = {},
                    onReenterDemo = {},
                    onImportExport = {},
                )
            }
        }
        rule.scrollToText("Dark").performClick()
        assertEquals(ThemeChoice.DARK, theme)
        rule.scrollToText("Potato mode")
        rule.onNodeWithContentDescription("Potato mode").performClick()
        assertEquals(true, potato)
        rule.scrollToText("About Knowly").performClick()
        rule.onAllNodes(androidx.compose.ui.test.hasText("Knowly 0.1")).onFirst().assertIsDisplayed()
        rule.onNodeWithText("Close").performClick()
    }

    @Test
    fun home_darkPotato200PercentText_composes() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    HomeScreen(
                        state = populatedState(),
                        onStartReview = {},
                        onOpenDeck = {},
                        onImportExport = {},
                        onExitDemo = {},
                        onReenterDemo = {},
                    )
                }
            }
        }
        rule.onNodeWithText("Ready to study?").assertIsDisplayed()
        rule.scrollToText("Cell Biology").assertIsDisplayed()
    }

    @Test
    fun more_darkPotato200PercentText_composes() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    MoreScreen(
                        settings = DeviceSettings(potatoMode = true),
                        isDemo = false,
                        onThemeChange = {},
                        onLanguageChange = {},
                        onPotatoChange = {},
                        onExitDemo = {},
                        onReenterDemo = {},
                        onImportExport = {},
                    )
                }
            }
        }
        // Quick Access tiles at 200% dark/Potato: one wide tile per
        // row, full title + subtitle in the merged description and
        // actually displayed (no line-cap truncation, dab15c9).
        rule.scrollToContentDescription(
            "Print studio. Preview, print, PDF, DOCX",
        ).assertIsDisplayed()
        rule.scrollToContentDescription(
            "Import / export. Decks and backups as files",
        ).assertIsDisplayed()
        // Large text swaps the segmented theme picker for option rows.
        rule.scrollToText("Dark").assertIsDisplayed()
    }

    /** Screenshot gallery hooks (audit row 17), light + dark + Potato. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun designSystemGallery_capturesLight() = captureGallery(dark = false, potato = false)

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun designSystemGallery_capturesDark() = captureGallery(dark = true, potato = false)

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun designSystemGallery_capturesPotato() = captureGallery(dark = false, potato = true)

    @OptIn(ExperimentalTestApi::class)
    private fun captureGallery(dark: Boolean, potato: Boolean) {
        rule.setContent {
            KnowlyTheme(darkTheme = dark, potato = potato) {
                KnowlyDesignSystemGallery()
            }
        }
        rule.onNodeWithText("Bound Edition").assertIsDisplayed()
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }
}
