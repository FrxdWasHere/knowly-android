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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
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

/**
 * Track X duel surfaces: gated/create/list/detail/play states
 * render honestly in EN and FIL. Fixture state only — no network.
 */
class DuelScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")

    private val duel = Duel(
        id = "duel-1",
        opponent = SocialProfile(friend, "Friend", "friend"),
        state = DuelState.INVITED,
        challengerId = friend,
        challengedId = me,
        deckSnapshotId = "share:tok123",
        deckTitle = "Biology",
        questionCount = 10,
        seed = "duel-s1",
        statusWire = "pending",
        expiresAtEpochMs = Long.MAX_VALUE / 2,
    )

    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode()
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun setContent(
        state: DuelsUiState,
        callbacks: DuelsCallbacks = DuelsCallbacks(),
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
                    DuelsScreen(state = state, callbacks = callbacks)
                }
            }
        }
    }

    private fun openState() = DuelsUiState(
        gateOpen = true,
        duels = listOf(duel),
        friends = listOf(
            Friend(
                SocialProfile(friend, "Friend", "friend"),
                FriendshipState.ACCEPTED,
            ),
        ),
        deckOptions = listOf(
            DuelDeckOption("deck-1", "Biology", 13, 13),
        ),
        selectedFriendId = friend,
        selectedDeckId = "deck-1",
        myAccountId = me,
    )

    @Test
    fun gatedStateIsHonest() {
        setContent(DuelsUiState(gateOpen = false))
        rule.onNodeWithTag("duel_gated_banner").assertIsDisplayed()
        rule.onNodeWithText("Sign in to duel").assertIsDisplayed()
    }

    @Test
    fun createPickerAndListRenderAndCreateFires() {
        var createdCount: Int? = null
        setContent(
            openState(),
            DuelsCallbacks(onCreateDuel = { createdCount = it }),
        )
        rule.onNodeWithTag("duel_create_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_friend_acct-friend")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_deck_deck-1")
            .performScrollTo().assertIsDisplayed()
        val button = rule.onNodeWithTag("duel_create_button")
        button.performScrollTo().assertIsEnabled()
        clickNode(button)
        assertEquals(10, createdCount)
        val card = rule.onNodeWithTag("duel_card_duel-1")
        card.performScrollTo().assertIsDisplayed()
        // Chip inside the clickable card: merged semantics, so
        // the tag only exists in the unmerged tree.
        rule.onNodeWithTag(
            "duel_your_turn_duel-1", useUnmergedTree = true,
        ).assertExists()
        // 48dp minimum touch target (density 2f => 96px).
        val bounds = card.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "card height ${bounds.height}px < 48dp",
            bounds.height >= 96,
        )
    }

    @Test
    fun createWithoutFriendOrDeckIsDisabledAndHonest() {
        setContent(
            DuelsUiState(gateOpen = true, myAccountId = me),
        )
        rule.onNodeWithTag("duel_create_no_friends")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_create_no_decks")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_create_button")
            .performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("duels_list_empty")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun detailShowsResultAndPlayDecline() {
        var played = false
        var declined = false
        setContent(
            openState().copy(
                openDuel = duel.copy(
                    challengerResult = DuelResult(8, 10, 50_000, 1),
                ),
                headToHead = HeadToHeadStats(
                    wins = 2, losses = 1, draws = 0, total = 3,
                    bestPercentage = 90, currentWinStreak = 2,
                ),
            ),
            DuelsCallbacks(
                onPlay = { played = true },
                onDecline = { declined = true },
            ),
        )
        rule.onNodeWithTag("duel_result_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_h2h_card")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_play_button"))
        assertTrue(played)
        clickNode(rule.onNodeWithTag("duel_decline_button"))
        assertTrue(declined)
    }

    @Test
    fun playQuestionHintAnswerAndFeedback() {
        var answered: String? = null
        var hints = 0
        val question = Question(
            id = QuestionId("q1"),
            type = QuestionType.MULTIPLE_CHOICE,
            question = "Powerhouse of the cell?",
            answer = "Mitochondria",
            options = listOf("Mitochondria", "Nucleus", "Ribosome"),
            hint = "It makes ATP.",
            explanation = "Mitochondria produce ATP.",
        )
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = listOf(question),
                    startedAtEpochMs = 1L,
                ),
            ),
            DuelsCallbacks(
                onAnswer = { _, given -> answered = given },
                onHintUsed = { hints++ },
            ),
        )
        rule.onNodeWithTag("duel_question_text")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_hint_button"))
        assertEquals(1, hints)
        rule.onNodeWithTag("duel_hint_text")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_option_Mitochondria"))
        assertEquals("Mitochondria", answered)
    }

    @Test
    fun playFeedbackShowsNextAndSubmitOnLast() {
        var next = false
        val question = Question(
            id = QuestionId("q1"),
            type = QuestionType.TRUE_FALSE,
            question = "Cells have DNA?",
            answer = "True",
        )
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = listOf(question),
                    correctCount = 1,
                    feedback = DuelFeedback(true, "True"),
                    startedAtEpochMs = 1L,
                ),
            ),
            DuelsCallbacks(onNextQuestion = { next = true }),
        )
        rule.onNodeWithTag("duel_feedback_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Submit result")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_next_button"))
        assertTrue(next)
    }

    @Test
    fun listBannersLoadingErrorNoticeAndCreateErrorRender() {
        var retried = false
        setContent(
            openState().copy(
                actionError = true,
                loading = true,
                loadError = true,
                notice = DuelNotice.SENT,
                createError = DuelCreateError.CREATE_FAILED,
            ),
            DuelsCallbacks(onRetry = { retried = true }),
        )
        rule.onNodeWithTag("duels_screen").assertIsDisplayed()
        rule.onNodeWithTag("duel_action_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_loading")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_error_banner")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_retry_button"))
        assertTrue(retried)
        rule.onNodeWithTag("duel_notice_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_create_count")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_create_error_banner")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun winBonusNoticeRendersOnFinishedDetail() {
        // Track AA: +25 bonus banner shows on the finished
        // duel's detail, where the award is paid (web toast).
        setContent(
            openState().copy(
                openDuel = duel.copy(
                    state = DuelState.FINISHED,
                    winnerId = me,
                ),
                notice = DuelNotice.WIN_BONUS,
            ),
        )
        rule.onNodeWithTag("duel_notice_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("You won the duel!")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(
            "+25 XP bonus added to your lifetime XP.",
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun createPickFirstHintRenders() {
        setContent(openState().copy(selectedFriendId = null))
        rule.onNodeWithTag("duel_create_pick_first")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun createNoPlayableHintRenders() {
        setContent(
            openState().copy(
                deckOptions = listOf(
                    DuelDeckOption("deck-1", "Biology", 0, 4),
                ),
            ),
        )
        rule.onNodeWithTag("duel_create_no_playable")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_create_button")
            .performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun createClampedHintRenders() {
        setContent(
            openState().copy(
                deckOptions = listOf(
                    DuelDeckOption("deck-1", "Biology", 7, 9),
                ),
            ),
        )
        rule.onNodeWithTag("duel_create_clamped")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun finishedDetailOutcomeRematchRefreshAndBack() {
        var rematched = false
        var refreshed = false
        var closed = false
        setContent(
            openState().copy(
                openDuel = duel.copy(
                    state = DuelState.FINISHED,
                    statusWire = "completed",
                    challengerResult = DuelResult(7, 10, 40_000, 0),
                    challengedResult = DuelResult(9, 10, 45_000, 1),
                    winnerId = me,
                ),
            ),
            DuelsCallbacks(
                onCloseDuel = { closed = true },
                onRetry = { refreshed = true },
                onRematch = { rematched = true },
            ),
        )
        rule.onNodeWithTag("duel_detail_title")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_outcome")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_rematch_button"))
        assertTrue(rematched)
        clickNode(rule.onNodeWithTag("duel_refresh_button"))
        assertTrue(refreshed)
        clickNode(rule.onNodeWithTag("duel_back_button"))
        assertTrue(closed)
    }

    @Test
    fun waitingOpponentAndCancelRenderForChallenger() {
        var cancelled = false
        setContent(
            openState().copy(
                openDuel = duel.copy(
                    challengerId = me,
                    challengedId = friend,
                    challengerResult = DuelResult(8, 10, 50_000, 0),
                ),
            ),
            DuelsCallbacks(onCancel = { cancelled = true }),
        )
        rule.onNodeWithTag("duel_waiting_opponent")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_cancel_button"))
        assertTrue(cancelled)
    }

    @Test
    fun expiredDetailRendersHonestly() {
        setContent(
            openState().copy(
                openDuel = duel.copy(
                    state = DuelState.EXPIRED,
                    statusWire = "expired",
                ),
            ),
        )
        rule.onNodeWithTag("duel_expired_body")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun playLoadingSubmitErrorAndQuitRender() {
        var quit = false
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = null,
                    questionsLoading = true,
                    submitError = true,
                    startedAtEpochMs = 1L,
                ),
            ),
            DuelsCallbacks(onQuitPlay = { quit = true }),
        )
        rule.onNodeWithTag("duel_play_title")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_submit_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_play_loading")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_quit_button"))
        assertTrue(quit)
    }

    @Test
    fun playQuestionsErrorRenders() {
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = null,
                    questionsError = true,
                    startedAtEpochMs = 1L,
                ),
            ),
        )
        rule.onNodeWithTag("duel_play_questions_error_banner")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun playOrderingPoolUndoClearAndSubmit() {
        val question = Question(
            id = QuestionId("q-ord"),
            type = QuestionType.ORDERING,
            question = "Order the steps",
            answer = "First",
            items = listOf("First", "Second", "Third"),
        )
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = listOf(question),
                    hintsUsed = 2,
                    startedAtEpochMs = 1L,
                ),
            ),
        )
        rule.onNodeWithTag("duel_question_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_play_progress")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_hints_used")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_submit_answer_button")
            .performScrollTo().assertIsNotEnabled()
        clickNode(rule.onNodeWithText("First"))
        rule.onNodeWithTag("duel_your_order")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_undo_button"))
        clickNode(rule.onNodeWithText("Second"))
        rule.onNodeWithTag("duel_your_order")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_clear_button"))
        rule.onNodeWithTag("duel_your_order").assertDoesNotExist()
    }

    @Test
    fun playMatchingPairsUndoClearAndSubmit() {
        val question = Question(
            id = QuestionId("q-match"),
            type = QuestionType.MATCHING,
            question = "Match them",
            answer = "Cell",
            pairs = listOf(
                MatchPair("Cell", "Powerhouse"),
                MatchPair("Leaf", "Photosynthesis"),
            ),
        )
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = listOf(question),
                    startedAtEpochMs = 1L,
                ),
            ),
        )
        clickNode(rule.onNodeWithText("Cell"))
        clickNode(rule.onNodeWithText("Powerhouse"))
        rule.onNodeWithTag("duel_your_pairs")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_undo_button")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_clear_button"))
        rule.onNodeWithTag("duel_your_pairs").assertDoesNotExist()
        rule.onNodeWithTag("duel_submit_answer_button")
            .performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun playFlashcardRevealAndSelfGrade() {
        var answered: String? = null
        val question = Question(
            id = QuestionId("q-card"),
            type = QuestionType.FLASHCARD,
            question = "Powerhouse of the cell?",
            answer = "Mitochondria",
        )
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = listOf(question),
                    startedAtEpochMs = 1L,
                ),
            ),
            DuelsCallbacks(
                onAnswer = { _, given -> answered = given },
            ),
        )
        clickNode(rule.onNodeWithTag("duel_flashcard_reveal"))
        rule.onNodeWithTag("duel_flashcard_answer")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("duel_flashcard_missed")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("duel_flashcard_got_it"))
        assertEquals("Mitochondria", answered)
    }

    @Test
    fun playTextAnswerSubmits() {
        var answered: String? = null
        val question = Question(
            id = QuestionId("q-fill"),
            type = QuestionType.FILL_BLANK,
            question = "The powerhouse is the ____.",
            answer = "mitochondria",
        )
        setContent(
            openState().copy(
                openDuel = duel,
                play = DuelPlayState(
                    duel = duel,
                    questions = listOf(question),
                    startedAtEpochMs = 1L,
                ),
            ),
            DuelsCallbacks(
                onAnswer = { _, given -> answered = given },
            ),
        )
        rule.onNodeWithTag("duel_text_answer")
            .performScrollTo()
            .performTextInput("mitochondria")
        val submit = rule.onNodeWithTag("duel_submit_answer_button")
        submit.performScrollTo().assertIsEnabled()
        clickNode(submit)
        assertEquals("mitochondria", answered)
    }

    @Test
    fun filipinoCreateAndDetailRender() {
        setContent(
            openState().copy(openDuel = duel),
            locale = Locale("fil"),
        )
        rule.onNodeWithText("Laroin ang turn mo")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Tanggihan")
            .performScrollTo().assertIsDisplayed()
    }
}
