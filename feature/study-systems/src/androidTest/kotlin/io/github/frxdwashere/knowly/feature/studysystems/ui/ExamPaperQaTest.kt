package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
                    nowMs = 0,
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
        rule.onNodeWithText("Mitochondrion").performScrollTo().performClick()
        rule.onNodeWithText("Submit exam").performScrollTo().performClick()
        rule.onNodeWithText("Retake").performScrollTo().assertExists()
        // Only q1 answered correctly: 1 mark, plus ranking untouched = 0.
        assertEquals(1.0, submittedScore!!, 0.0)
        rule.onNodeWithText("Retake").performClick()
        rule.onNodeWithText("Submit exam").performScrollTo().assertExists()
        assertTrue(true)
    }
}
