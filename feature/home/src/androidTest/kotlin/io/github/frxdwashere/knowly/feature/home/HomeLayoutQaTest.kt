package io.github.frxdwashere.knowly.feature.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.LibraryState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Customize Home end to end: hide a tile, reorder, persist across a
 * fresh composition, reset back to the shipped layout. The store is
 * process-wide, so every test starts and ends reset.
 */
class HomeLayoutQaTest {

    @get:Rule
    val rule = createComposeRule()

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun resetLayout() = HomeLayoutStore.reset(context)

    @After fun clearLayout() = HomeLayoutStore.reset(context)

    private fun state() = LibraryState(
        profile = AppProfile.LOCAL,
        isDemo = false,
        decks = listOf(
            DeckSummary(
                id = DeckId("bio"), title = "Cell Biology",
                cardCount = 48, dueCount = 12, subject = "Science",
                description = "Cells and organelles", favorite = true,
                newCount = 5,
            ),
        ),
        progress = Progress(xp = 1_240, streak = 7),
        dueCount = 12, newCount = 5, totalQuestions = 48,
    )

    private fun setHome() {
        rule.setContent {
            KnowlyTheme {
                HomeScreen(
                    state = state(),
                    onStartReview = {},
                    onOpenDeck = {},
                    onImportExport = {},
                    onExitDemo = {},
                    onReenterDemo = {},
                )
            }
        }
    }

    /** Guarded click, same contract as HomeQaTest.clickNode. */
    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode()
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val fullyVisible = bounds != null && rootBounds != null &&
            bounds.left >= rootBounds.left - 1f &&
            bounds.top >= rootBounds.top - 1f &&
            bounds.right <= rootBounds.right + 1f &&
            bounds.bottom <= rootBounds.bottom + 1f
        if (fullyVisible) {
            node.performClick()
        } else {
            node.performSemanticsAction(SemanticsActions.OnClick)
        }
        rule.waitForIdle()
    }

    @Test
    fun customize_hidesReordersPersistsAndResets() {
        setHome()
        clickNode(rule.onNodeWithText("Customize"))
        rule.onNodeWithText("Home layout").assertIsDisplayed()

        // Hide Last 7 days, move Tools above it twice (past Progress).
        clickNode(rule.onNodeWithContentDescription("Show Last 7 days on Home"))
        clickNode(rule.onNodeWithContentDescription("Move Tools up"))
        clickNode(rule.onNodeWithContentDescription("Move Tools up"))
        clickNode(rule.onNodeWithText("Done"))

        val saved = decodeHomeLayout(HomeLayoutStore.encoded, dueCount = 12)
        assertEquals(setOf(HomeTile.ACTIVITY), saved.hidden)
        assertEquals(
            listOf(
                HomeTile.DUE, HomeTile.CONTINUE, HomeTile.TOOLS,
                HomeTile.PROGRESS, HomeTile.ACTIVITY, HomeTile.PROFILE,
            ),
            saved.order,
        )
        // Hidden tile is gone from Home itself.
        rule.onNodeWithText("Last 7 days").assertDoesNotExist()

        // Reset restores the shipped layout and clears the save.
        clickNode(rule.onNodeWithText("Customize"))
        clickNode(rule.onNodeWithText("Reset layout"))
        clickNode(rule.onNodeWithText("Done"))
        assertNull(HomeLayoutStore.encoded)
        rule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasText("Last 7 days"))
        rule.onNodeWithText("Last 7 days").assertIsDisplayed()
    }

    @Test
    fun customize_sectionHideMovePersistsAndResets() {
        setHome()
        clickNode(rule.onNodeWithText("Customize"))
        rule.onNodeWithText("Home layout").assertIsDisplayed()

        // Hide the whole Progress section, move Tools above Today.
        clickNode(
            rule.onNodeWithContentDescription(
                "Show Progress section on Home",
            ),
        )
        clickNode(
            rule.onNodeWithContentDescription("Move Tools section up"),
        )
        clickNode(
            rule.onNodeWithContentDescription("Move Tools section up"),
        )
        clickNode(rule.onNodeWithText("Done"))

        val saved = decodeHomeLayout(HomeLayoutStore.encoded, dueCount = 12)
        assertEquals(
            setOf(HomeTile.PROGRESS, HomeTile.ACTIVITY),
            saved.hidden,
        )
        assertEquals(
            listOf(
                HomeTile.TOOLS, HomeTile.DUE, HomeTile.CONTINUE,
                HomeTile.PROGRESS, HomeTile.ACTIVITY, HomeTile.PROFILE,
            ),
            saved.order,
        )
        // Both Progress tiles are gone from Home itself.
        rule.onNodeWithText("Last 7 days").assertDoesNotExist()

        clickNode(rule.onNodeWithText("Customize"))
        clickNode(rule.onNodeWithText("Reset layout"))
        clickNode(rule.onNodeWithText("Done"))
        assertNull(HomeLayoutStore.encoded)
    }
}
