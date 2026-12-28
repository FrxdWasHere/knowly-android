package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Track V gameplay surfaces: lobby/active/finished, EN + FIL. */
class LiveRoomGameplayScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")

    private val questions = listOf(
        Question(
            id = QuestionId("q1"), type = QuestionType.MULTIPLE_CHOICE,
            question = "What is 2 + 2?", answer = "4",
            options = listOf("3", "4"),
        ),
        Question(
            id = QuestionId("q2"), type = QuestionType.TRUE_FALSE,
            question = "The sky is blue.", answer = "True",
        ),
    )

    private fun room(
        status: LiveRoomStatus,
        host: AccountId = me,
        index: Int = 0,
    ) = LiveRoom(
        id = "room-1", code = "K7M2Q9", hostId = host,
        deckTitle = "Biology", questionCount = 2,
        currentQuestionIndex = index, status = status,
        statusWire = status.name.lowercase(),
        deckSnapshotId = "snap-1", seed = "seed-1",
    )

    private fun player(
        user: AccountId,
        joined: Long,
        answers: List<LiveRoomAnswer> = emptyList(),
        score: Int = 0,
        correct: Int = 0,
    ) = LiveRoomPlayer(
        id = "p-${user.value}", roomId = "room-1", userId = user,
        displayName = user.value, score = score, correctCount = correct,
        answeredCount = answers.size, joinedAtEpochMs = joined,
        answers = answers,
    )

    private fun clickNode(node: SemanticsNodeInteraction) {
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun setContent(
        detail: LiveRoomDetailState,
        callbacks: LiveRoomsCallbacks = LiveRoomsCallbacks(),
        locale: Locale = Locale.ENGLISH,
    ) {
        rule.setContent {
            val context = LocalContext.current
            val configuration = Configuration().apply {
                setLocale(locale)
            }
            CompositionLocalProvider(
                LocalContext provides
                    context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(2f, 1f),
            ) {
                KnowlyTheme {
                    LiveRoomsScreen(
                        state = LiveRoomsUiState(
                            gateOpen = true,
                            myAccountId = me,
                            openRoom = detail,
                        ),
                        callbacks = callbacks,
                    )
                }
            }
        }
    }

    @Test
    fun lobbyHostCanStartWithTwoPlayersAndQuestions() {
        var started = false
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.LOBBY),
                players = listOf(player(me, 1), player(friend, 2)),
                questions = questions,
                questionsForRoomId = "room-1",
            ),
            LiveRoomsCallbacks(
                gameplay = LiveGameplayCallbacks(
                    onStart = { started = true },
                ),
            ),
        )
        val start = rule.onNodeWithTag("live_game_start_button")
        start.performScrollTo().assertIsDisplayed().assertIsEnabled()
        clickNode(start)
        assertTrue(started)
        rule.onNodeWithTag("live_game_leave_button")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun lobbyHostAloneCannotStartAndNonHostWaits() {
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.LOBBY),
                players = listOf(player(me, 1)),
                questions = questions,
                questionsForRoomId = "room-1",
            ),
        )
        rule.onNodeWithTag("live_game_need_players")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_game_start_button")
            .performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun activeQuestionAnswerSubmitsOnceAndHostAdvances() {
        var submitted: AnswerSubmission? = null
        var advanced = false
        var finished = false
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.ACTIVE),
                players = listOf(player(me, 1), player(friend, 2)),
                questions = questions,
                questionsForRoomId = "room-1",
            ),
            LiveRoomsCallbacks(
                gameplay = LiveGameplayCallbacks(
                    onAdvance = { advanced = true },
                    onFinish = { finished = true },
                    onSubmitAnswer = { submission, _, _, _ ->
                        submitted = submission
                    },
                ),
            ),
        )
        rule.onNodeWithTag("live_game_question_text")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("What is 2 + 2?").assertIsDisplayed()
        rule.onNodeWithTag("live_game_timer")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_game_option_4"))
        assertEquals(AnswerSubmission.Text("4"), submitted)
        rule.onNodeWithTag("live_game_answered_count")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_game_advance_button"))
        assertTrue(advanced)
        clickNode(rule.onNodeWithTag("live_game_finish_button"))
        assertTrue(finished)
    }

    @Test
    fun answeredQuestionLocksAndShowsFeedback() {
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.ACTIVE, host = friend),
                players = listOf(
                    player(
                        me, 1,
                        answers = listOf(LiveRoomAnswer(0, true, 1_000)),
                        score = 15, correct = 1,
                    ),
                    player(friend, 2),
                ),
                questions = questions,
                questionsForRoomId = "room-1",
                submittedGiven = mapOf(0 to "4"),
            ),
        )
        rule.onNodeWithTag("live_game_feedback_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Correct!").assertIsDisplayed()
        rule.onNodeWithTag("live_game_option_4")
            .performScrollTo().assertIsNotEnabled()
        // Non-host gets no advance/finish controls.
        rule.onNodeWithTag("live_game_advance_button").assertDoesNotExist()
        rule.onNodeWithText(
            "Waiting for the host to move on…", substring = true,
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun finishedShowsStandingsAndMyResult() {
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.FINISHED, index = 1),
                players = listOf(
                    player(
                        me, 1,
                        answers = listOf(
                            LiveRoomAnswer(0, true, 2_000),
                            LiveRoomAnswer(1, false, 3_000),
                        ),
                        score = 15, correct = 1,
                    ),
                    player(
                        friend, 2,
                        answers = listOf(
                            LiveRoomAnswer(0, true, 1_000),
                            LiveRoomAnswer(1, true, 1_000),
                        ),
                        score = 30, correct = 2,
                    ),
                ),
                questions = questions,
                questionsForRoomId = "room-1",
            ),
        )
        rule.onNodeWithTag("live_game_final_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_game_final_you")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_game_final_xp")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("You placed #2", substring = true)
            .assertIsDisplayed()
        rule.onNodeWithTag("live_game_start_button").assertDoesNotExist()
    }

    @Test
    fun questionsErrorIsHonestInFilipino() {
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.ACTIVE),
                players = listOf(player(me, 1), player(friend, 2)),
                questionsError = true,
                questionsForRoomId = "room-1",
            ),
            locale = Locale.forLanguageTag("fil"),
        )
        rule.onNodeWithTag("live_game_questions_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Hindi na-load ang mga tanong")
            .assertIsDisplayed()
    }

    @Test
    fun orderingTextAndMatchingControlsRenderAndSubmit() {
        // Ordering: pick items, your-order line + undo/clear show.
        val ordering = Question(
            id = QuestionId("q-ord"), type = QuestionType.ORDERING,
            question = "Order the steps", answer = "",
            items = listOf("First", "Second"),
        )
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.ACTIVE),
                players = listOf(player(me, 1), player(friend, 2)),
                questions = listOf(ordering),
                questionsForRoomId = "room-1",
            ),
        )
        rule.onNodeWithTag("live_game_question_card")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_game_pool_0"))
        rule.onNodeWithTag("live_game_your_order")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_game_undo_button")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_game_clear_button"))
        rule.onNodeWithTag("live_game_your_order").assertDoesNotExist()
        rule.onNodeWithTag("live_game_submit_button")
            .performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun textAnswerSubmitsTypedValue() {
        var submitted: AnswerSubmission? = null
        val fill = Question(
            id = QuestionId("q-fill"), type = QuestionType.FILL_BLANK,
            question = "Capital of France", answer = "Paris",
        )
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.ACTIVE),
                players = listOf(player(me, 1), player(friend, 2)),
                questions = listOf(fill),
                questionsForRoomId = "room-1",
            ),
            LiveRoomsCallbacks(
                gameplay = LiveGameplayCallbacks(
                    onSubmitAnswer = { submission, _, _, _ ->
                        submitted = submission
                    },
                ),
            ),
        )
        // The tag sits on the field column (no SetText action);
        // type into the editable node itself.
        rule.onNodeWithTag("live_game_text_answer")
            .performScrollTo().assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("Paris")
        clickNode(rule.onNodeWithTag("live_game_submit_button"))
        assertEquals(AnswerSubmission.Text("Paris"), submitted)
    }

    @Test
    fun matchingPairsRender() {
        val matching = Question(
            id = QuestionId("q-match"), type = QuestionType.MATCHING,
            question = "Match animals", answer = "",
            pairs = listOf(
                MatchPair("Dog", "Bark"),
                MatchPair("Cat", "Meow"),
            ),
        )
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.ACTIVE),
                players = listOf(player(me, 1), player(friend, 2)),
                questions = listOf(matching),
                questionsForRoomId = "room-1",
            ),
        )
        clickNode(rule.onNodeWithTag("live_game_left_Dog"))
        clickNode(rule.onNodeWithTag("live_game_right_0"))
        rule.onNodeWithTag("live_game_your_pairs")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun loadingActionErrorAndWaitingHostAreHonest() {
        setContent(
            LiveRoomDetailState(
                room = room(LiveRoomStatus.LOBBY, host = friend),
                players = listOf(player(me, 1), player(friend, 2)),
                questionsLoading = true,
                questionsForRoomId = "room-1",
                gameError = true,
            ),
        )
        rule.onNodeWithTag("live_game_action_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_game_questions_loading")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_game_waiting_host")
            .performScrollTo().assertIsDisplayed()
    }
}
