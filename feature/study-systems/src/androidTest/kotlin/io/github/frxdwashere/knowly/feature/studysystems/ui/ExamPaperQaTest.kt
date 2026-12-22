package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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
        rule.onAllNodesWithText("Flag").onFirst().performClick()
        rule.onAllNodesWithText("Flagged").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Mitochondrion").performScrollTo().performClick()
        // Submit is below the fold: lazy items are not composed
        // until scrolled to, so scroll the list to the node.
        rule.onNode(hasScrollAction())
            .performScrollToNode(hasText("Submit exam"))
        rule.onNodeWithText("Submit exam").performClick()
        // Retake sits in the results item at the top; the list is
        // scrolled to Submit at the bottom, so that lazy item is not
        // composed yet. Scroll the list to it (same as Submit above)
        // instead of performScrollTo on a non-existent node.
        rule.onNode(hasScrollAction())
            .performScrollToNode(hasText("Retake"))
        rule.onNodeWithText("Retake").assertExists()
        // Only q1 answered correctly: 1 mark, plus ranking untouched = 0.
        assertEquals(1.0, submittedScore!!, 0.0)
        rule.onNodeWithText("Retake").performClick()
        rule.onNode(hasScrollAction())
            .performScrollToNode(hasText("Submit exam"))
        rule.onNodeWithText("Submit exam").assertExists()
        assertTrue(true)
    }
}
