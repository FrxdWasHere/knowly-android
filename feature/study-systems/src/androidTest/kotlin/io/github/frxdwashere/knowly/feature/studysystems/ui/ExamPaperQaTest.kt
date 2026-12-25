package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import io.github.frxdwashere.knowly.feature.studysystems.buildSampleExam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Proper Exam paper: answer, submit, review score/key, retake. */
class ExamPaperQaTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Guarded click: fail fast (5s) on a missing node instead of
     * burning minutes in scroll/touch, and fire the semantics
     * OnClick action (walking to parents for merged rows) when the
     * node is not fully visible, where touch injection can land on
     * a dialog scrim / neighbouring row without throwing (notebook
     * dialog fix 69c8072). Raw performClick outside this helper is
     * not used in androidTest.
     */
    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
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

    @Test
    fun samplePaperSittingFlow() {
        var submittedScore: Double? = null
        rule.setContent {
            KnowlyTheme {
                var state by remember {
                    mutableStateOf(
                        ExamSittingState(buildSampleExam(nowMs = 0), seed = 42, startedAt = 0),
                    )
                }
                ExamPaperScreen(
                    state = state,
                    nowMsProvider = { 0L },
                    onAnswer = { id, given -> state = state.answer(id, given) },
                    onFlag = { id -> state = state.toggleFlag(id) },
                    onSubmit = {
                        state = state.submit(nowMs = 60_000, attemptId = "exa-qa")
                        submittedScore = state.submitted?.score
                    },
                    onSelfMark = { id, fraction -> state = state.selfMark(id, fraction) },
                    onRetake = { state = state.retake(nowMs = 120_000, newSeed = 7) },
                    onDone = {},
                )
            }
        }
        rule.onNodeWithText("Sample Proper Exam — Science & Maths").assertExists()
        // Flag chip stays pinned inside the card (not pushed off by
        // a long type label) and toggles.
        rule.onAllNodesWithText("Flag").onFirst()
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onAllNodesWithText("Flag").onFirst())
        rule.onAllNodesWithText("Flagged").onFirst().assertIsDisplayed()
        clickNode(rule.onNodeWithText("Mitochondrion"))
        // Submit is pinned in the bottom bar, always composed.
        clickNode(rule.onNodeWithText("Submit exam").assertIsDisplayed())
        // Retake sits in the results item at the top; the list is
        // scrolled to Submit at the bottom, so that lazy item is not
        // composed yet. Scroll the list to it (same as Submit above)
        // instead of performScrollTo on a non-existent node.
        rule.onNode(hasScrollAction())
            .performScrollToNode(hasText("Retake"))
        rule.onNodeWithText("Retake").assertExists()
        // Only q1 answered correctly: 1 mark, plus ranking untouched = 0.
        assertEquals(1.0, submittedScore!!, 0.0)
        clickNode(rule.onNodeWithText("Retake"))
        rule.onNodeWithText("Submit exam").assertIsDisplayed()
        assertTrue(true)
    }

    /**
     * Separate single-variant captures for the pending baseline
     * frames exam-paper-dark / -potato / -filipino / -200pct
     * (PENDING_VARIANT_FRAMES in scripts/qa/
     * check_variant_coverage.py; the exams-* list frames are
     * crawl-only, no androidTest harness composes the app list
     * screen). Filipino is capturable here because the paper
     * takes an ExamPaperStrings catalogue.
     */
    @Test
    fun paper_separateDarkPotatoFilipino200Percent_capturesEach() {
        var variant by mutableStateOf("dark")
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
                    var state by remember {
                        mutableStateOf(
                            ExamSittingState(
                                buildSampleExam(nowMs = 0),
                                seed = 42,
                                startedAt = 0,
                            ),
                        )
                    }
                    ExamPaperScreen(
                        state = state,
                        nowMsProvider = { 0L },
                        onAnswer = { id, given ->
                            state = state.answer(id, given)
                        },
                        onFlag = { id ->
                            state = state.toggleFlag(id)
                        },
                        onSubmit = {
                            state = state.submit(
                                nowMs = 60_000,
                                attemptId = "exa-qa",
                            )
                        },
                        onSelfMark = { id, fraction ->
                            state = state.selfMark(id, fraction)
                        },
                        onRetake = {
                            state = state.retake(
                                nowMs = 120_000,
                                newSeed = 7,
                            )
                        },
                        onDone = {},
                        strings = if (variant == "filipino") {
                            ExamPaperStrings.Filipino
                        } else {
                            ExamPaperStrings.English
                        },
                    )
                }
            }
        }
        rule.onNodeWithText("Sample Proper Exam — Science & Maths")
            .assertExists()
        rule.onNodeWithText("Submit exam").assertExists()
        val darkColors = captureVariantColors()
        rule.runOnIdle { variant = "potato" }
        rule.onNodeWithText("Submit exam").assertExists()
        val potatoColors = captureVariantColors()
        assertTrue(
            "dark and Potato captures are identical",
            darkColors != potatoColors,
        )
        rule.runOnIdle { variant = "filipino" }
        rule.onNodeWithText("I-submit ang exam").assertExists()
        captureVariantColors()
        rule.runOnIdle { variant = "200pct" }
        rule.onNodeWithText("Submit exam").assertExists()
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
