package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import io.github.frxdwashere.knowly.feature.studysystems.SittingConfig
import io.github.frxdwashere.knowly.feature.studysystems.SittingMode
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import io.github.frxdwashere.knowly.feature.studysystems.buildSampleExam
import io.github.frxdwashere.knowly.feature.studysystems.startSitting
import io.github.frxdwashere.knowly.feature.studysystems.toStudyCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * The 1s countdown tick is a deferred read ([nowMsProvider]): only
 * the countdown/expiry leaf composables subscribe to it. These
 * tests pin that a tick updates the clock (and still auto-submits
 * an expired paper exactly once) without recomposing the parent
 * that hosts the screen — the regression was the tick state being
 * read in the host, recomposing the whole screen every second.
 */
class CountdownTickRecompositionTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun examPaperTickUpdatesCountdownAndExpiryWithoutParentRecomposition() {
        val tick = mutableLongStateOf(0L)
        var parentCompositions = 0
        var submits = 0
        rule.setContent {
            KnowlyTheme {
                SideEffect { parentCompositions++ }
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
                    nowMsProvider = { tick.longValue },
                    onAnswer = { id, given -> state = state.answer(id, given) },
                    onFlag = { id -> state = state.toggleFlag(id) },
                    onSubmit = {
                        submits++
                        state = state.submit(
                            nowMs = tick.longValue,
                            attemptId = "exa-tick",
                        )
                    },
                    onSelfMark = { id, fraction ->
                        state = state.selfMark(id, fraction)
                    },
                    onRetake = {
                        state = state.retake(nowMs = tick.longValue, newSeed = 7)
                    },
                    onDone = {},
                )
            }
        }
        rule.waitForIdle()
        // Sample paper: 6 questions, 20-minute limit from t=0.
        // Answered count and countdown are separate nodes: the
        // count is a polite live region, the per-second countdown
        // must not be, or TalkBack announces it continuously.
        val answered = rule.onNodeWithText("0 of 6 answered")
            .assertIsDisplayed().fetchSemanticsNode()
        assertEquals(
            LiveRegionMode.Polite,
            answered.config.getOrNull(SemanticsProperties.LiveRegion),
        )
        val countdown = rule.onNodeWithText("20:00 left")
            .assertIsDisplayed().fetchSemanticsNode()
        assertNull(
            "countdown must not be a live region",
            countdown.config.getOrNull(SemanticsProperties.LiveRegion),
        )
        val baseline = parentCompositions

        tick.longValue = 60_000L
        rule.waitForIdle()
        rule.onNodeWithText("0 of 6 answered").assertIsDisplayed()
        rule.onNodeWithText("19:00 left").assertIsDisplayed()
        assertEquals(
            "tick must not recompose the hosting parent",
            baseline,
            parentCompositions,
        )
        assertEquals(0, submits)

        // Reaching the deadline still auto-submits, exactly once.
        tick.longValue = 20 * 60_000L
        rule.waitForIdle()
        assertEquals(1, submits)
        tick.longValue = 21 * 60_000L
        rule.waitForIdle()
        assertEquals(1, submits)
    }

    @Test
    fun sittingTickUpdatesCountdownWithoutParentRecomposition() {
        val tick = mutableLongStateOf(0L)
        var parentCompositions = 0
        val cards = Deck(
            id = DeckId("bio"),
            title = "Cell Biology",
            questions = listOf(
                Question(
                    id = QuestionId("mc"),
                    type = QuestionType.MULTIPLE_CHOICE,
                    question = "Pick Beta",
                    answer = "Beta",
                    options = listOf("Alpha", "Beta", "Gamma"),
                ),
            ),
        ).toStudyCards()
        val state = startSitting(
            "tick-session",
            SittingConfig(
                mode = SittingMode.EXAM,
                seed = 7,
                timeLimitMs = 600_000L,
            ),
            cards,
            nowMs = 0L,
        )
        rule.setContent {
            KnowlyTheme {
                SideEffect { parentCompositions++ }
                SittingScreen(
                    state = state,
                    strings = StudyStrings.EN,
                    nowMsProvider = { tick.longValue },
                    onDraft = {},
                    onAnswer = {},
                    onSkip = {},
                    onNext = {},
                    onFlag = {},
                    onGoTo = {},
                    onSubmitExam = {},
                    onFinishEarly = {},
                    onDone = {},
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Time left 10:00").assertIsDisplayed()
        val baseline = parentCompositions

        tick.longValue = 60_000L
        rule.waitForIdle()
        rule.onNodeWithText("Time left 9:00").assertIsDisplayed()
        assertEquals(
            "tick must not recompose the hosting parent",
            baseline,
            parentCompositions,
        )
    }
}
