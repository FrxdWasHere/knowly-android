package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.coroutines.delay

/**
 * Live-room gameplay UI (Track V): lobby host start, active
 * question from the deck snapshot with a 30s per-client timer
 * (web timer honesty: clocks are not synced; elapsed time is
 * this client's own), answer-once locking from the stored player
 * row, host advance/finish, leave, and final standings. The DB
 * room row is truth — a broadcast only nudges a REST refetch in
 * the route, never replaces the row's index here.
 */
enum class LiveGameAction { START, ADVANCE, FINISH, LEAVE, SUBMIT }

data class LiveGameplayCallbacks(
    val onStart: () -> Unit = {},
    val onAdvance: () -> Unit = {},
    val onFinish: () -> Unit = {},
    val onLeave: () -> Unit = {},
    /** [givenLabel] is display-only; grading uses [submission]. */
    val onSubmitAnswer: (
        submission: AnswerSubmission,
        givenLabel: String,
        elapsedMs: Int,
        timedOut: Boolean,
    ) -> Unit = { _, _, _, _ -> },
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LiveRoomGameplaySection(
    detail: LiveRoomDetailState,
    myAccountId: AccountId?,
    callbacks: LiveGameplayCallbacks,
) {
    val room = detail.room
    val palette = LocalKnowlyPalette.current
    val isHost = room.isHost(myAccountId)
    val activePlayers = liveActivePlayers(detail.players)
    val busy = detail.gameAction != null

    if (detail.gameError) {
        KnowlyBanner(
            title = stringResource(R.string.live_game_action_error_title),
            body = stringResource(R.string.live_game_action_error_body),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("live_game_action_error_banner"),
        )
    }

    when (room.status) {
        LiveRoomStatus.LOBBY -> {
            if (detail.questionsLoading) {
                Text(
                    text = stringResource(
                        R.string.live_game_questions_loading,
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("live_game_questions_loading"),
                )
            }
            if (detail.questionsError) {
                QuestionsErrorBanner()
            }
            if (isHost) {
                val enoughPlayers = activePlayers.size >= 2
                val questionsReady = detail.questions != null &&
                    detail.questions.size >= room.questionCount
                if (!enoughPlayers) {
                    Text(
                        text = stringResource(R.string.live_game_need_players),
                        style = KnowlyTextStyles.Description,
                        color = palette.mutedForeground,
                        modifier = Modifier.testTag("live_game_need_players"),
                    )
                }
                KnowlyButton(
                    text = stringResource(
                        if (detail.gameAction == LiveGameAction.START) {
                            R.string.live_game_starting
                        } else {
                            R.string.live_game_start
                        },
                    ),
                    onClick = callbacks.onStart,
                    enabled = enoughPlayers && questionsReady && !busy,
                    loading = detail.gameAction == LiveGameAction.START,
                    leadingIcon = KnowlyIcons.Zap,
                    modifier = Modifier.testTag("live_game_start_button"),
                )
            } else {
                Text(
                    text = stringResource(R.string.live_game_waiting_host),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("live_game_waiting_host"),
                )
            }
            LeaveButton(detail, callbacks)
        }

        LiveRoomStatus.ACTIVE -> {
            val question = detail.questions
                ?.getOrNull(room.currentQuestionIndex)
            when {
                detail.questionsLoading ||
                    (detail.questions == null &&
                        !detail.questionsError) -> Text(
                    text = stringResource(
                        R.string.live_game_questions_loading,
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("live_game_questions_loading"),
                )
                detail.questionsError || question == null ->
                    QuestionsErrorBanner()
                else -> LiveQuestionCard(
                    detail = detail,
                    question = question,
                    myAccountId = myAccountId,
                    callbacks = callbacks,
                )
            }

            val answered = activePlayers.count {
                it.hasAnswered(room.currentQuestionIndex)
            }
            Text(
                text = stringResource(
                    R.string.live_game_answered_count,
                    answered,
                    activePlayers.size,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("live_game_answered_count"),
            )
            if (isHost) {
                FlowRow(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    KnowlyButton(
                        text = stringResource(R.string.live_game_end),
                        onClick = callbacks.onFinish,
                        variant = KnowlyButtonVariant.Outline,
                        enabled = !busy,
                        modifier = Modifier.testTag("live_game_finish_button"),
                    )
                    KnowlyButton(
                        text = stringResource(
                            when {
                                detail.gameAction == LiveGameAction.ADVANCE ->
                                    R.string.live_game_advancing
                                room.currentQuestionIndex + 1 >=
                                    room.questionCount ->
                                    R.string.live_game_see_results
                                else -> R.string.live_game_next
                            },
                        ),
                        onClick = callbacks.onAdvance,
                        enabled = !busy,
                        loading = detail.gameAction == LiveGameAction.ADVANCE,
                        leadingIcon = KnowlyIcons.ArrowRight,
                        modifier = Modifier.testTag("live_game_advance_button"),
                    )
                }
            } else {
                val mine = detail.players.firstOrNull {
                    it.userId == myAccountId
                }
                Text(
                    text = stringResource(
                        if (mine?.hasAnswered(room.currentQuestionIndex) ==
                            true
                        ) {
                            R.string.live_game_waiting_advance
                        } else {
                            R.string.live_game_answer_before_timer
                        },
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
            }
            LeaveButton(detail, callbacks)
        }

        LiveRoomStatus.FINISHED -> {
            val rows = liveLeaderboard(detail.players, null)
            val myRow = rows.firstOrNull { it.player.userId == myAccountId }
            KnowlyCard(
                modifier = Modifier.testTag("live_game_final_card"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Text(
                    text = stringResource(R.string.live_game_final_title),
                    style = KnowlyTextStyles.CardTitle,
                    modifier = Modifier.semantics { heading() },
                )
                if (myRow != null) {
                    val totalMs = myRow.player.answers.sumOf { it.timeMs }
                    Text(
                        text = stringResource(
                            R.string.live_game_final_you,
                            myRow.rank,
                            myRow.player.score,
                            myRow.player.correctCount,
                            myRow.player.answers.size,
                            room.questionCount,
                            formatLiveDuration(totalMs),
                        ),
                        style = KnowlyTextStyles.Description,
                        color = palette.mutedForeground,
                        modifier = Modifier.testTag("live_game_final_you"),
                    )
                    if (myRow.player.answers.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.live_room_xp_awarded,
                                liveRoomXp(myRow.player.correctCount),
                            ),
                            style = KnowlyTextStyles.Description,
                            color = palette.mutedForeground,
                            modifier = Modifier.testTag(
                                "live_game_final_xp",
                            ),
                        )
                    }
                }
            }
        }

        LiveRoomStatus.UNKNOWN -> Unit
    }
}

/** m:ss (web formatLiveDuration). */
internal fun formatLiveDuration(totalMs: Int): String {
    val totalSeconds = maxOf(0, (totalMs + 500) / 1000)
    return "${totalSeconds / 60}:" +
        (totalSeconds % 60).toString().padStart(2, '0')
}

@Composable
private fun QuestionsErrorBanner() {
    KnowlyBanner(
        title = stringResource(R.string.live_game_questions_error_title),
        body = stringResource(R.string.live_game_questions_error_body),
        status = KnowlyStatus.Warning,
        icon = KnowlyIcons.WifiOff,
        modifier = Modifier.testTag("live_game_questions_error_banner"),
    )
}

@Composable
private fun LeaveButton(
    detail: LiveRoomDetailState,
    callbacks: LiveGameplayCallbacks,
) {
    KnowlyButton(
        text = stringResource(
            if (detail.gameAction == LiveGameAction.LEAVE) {
                R.string.live_game_leaving
            } else {
                R.string.live_game_leave
            },
        ),
        onClick = callbacks.onLeave,
        variant = KnowlyButtonVariant.Ghost,
        enabled = detail.gameAction == null,
        loading = detail.gameAction == LiveGameAction.LEAVE,
        modifier = Modifier.testTag("live_game_leave_button"),
    )
}

@Composable
private fun LiveQuestionCard(
    detail: LiveRoomDetailState,
    question: Question,
    myAccountId: AccountId?,
    callbacks: LiveGameplayCallbacks,
) {
    val room = detail.room
    val index = room.currentQuestionIndex
    val palette = LocalKnowlyPalette.current
    val mine = detail.players.firstOrNull { it.userId == myAccountId }
    val stored = mine?.answerFor(index)
    val submitting = detail.gameAction == LiveGameAction.SUBMIT
    val locked = stored != null || submitting

    // Per-client 30s window from first seeing this question (web).
    var deadlineMs by remember(room.id, index, question.id) {
        mutableLongStateOf(
            System.currentTimeMillis() + LIVE_QUESTION_TIME_LIMIT_MS,
        )
    }
    var nowMs by remember(room.id, index, question.id) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    var timedOut by remember(room.id, index, question.id) {
        mutableStateOf(false)
    }
    LaunchedEffect(room.id, index, question.id, stored == null) {
        if (stored != null) return@LaunchedEffect
        deadlineMs = System.currentTimeMillis() +
            LIVE_QUESTION_TIME_LIMIT_MS
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= deadlineMs) {
                if (!timedOut) {
                    timedOut = true
                    callbacks.onSubmitAnswer(
                        AnswerSubmission.Skipped, "",
                        LIVE_QUESTION_TIME_LIMIT_MS, true,
                    )
                }
                break
            }
            delay(250)
        }
    }
    val timeLeftMs = (deadlineMs - nowMs).coerceAtLeast(0)
    fun elapsed(): Int = (LIVE_QUESTION_TIME_LIMIT_MS - timeLeftMs)
        .toInt().coerceIn(0, LIVE_QUESTION_TIME_LIMIT_MS)

    KnowlyCard(
        modifier = Modifier.testTag("live_game_question_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = question.type.wireName.replace('-', ' ') +
                    (question.concept?.let { " · $it" } ?: ""),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            if (stored == null) {
                KnowlyChip(
                    text = stringResource(
                        R.string.live_game_time_left,
                        ((timeLeftMs + 999) / 1000).toInt(),
                    ),
                    selected = timeLeftMs <= 10_000,
                    modifier = Modifier.testTag("live_game_timer"),
                )
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = question.question,
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier
                .testTag("live_game_question_text")
                .semantics { heading() },
        )
        Spacer(Modifier.height(KnowlySpacing.Md))

        val seedBase = "${room.id}:$index:${myAccountId?.value ?: ""}"
        when (question.type) {
            QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
                val options = if (question.type == QuestionType.TRUE_FALSE) {
                    listOf("True", "False")
                } else {
                    remember(seedBase, question.id) {
                        liveDisplayShuffle(question.options, seedBase)
                    }
                }
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    for (option in options) {
                        val label = when (option) {
                            "True" -> stringResource(R.string.live_game_true)
                            "False" -> stringResource(R.string.live_game_false)
                            else -> option
                        }
                        KnowlyButton(
                            text = label,
                            onClick = {
                                callbacks.onSubmitAnswer(
                                    AnswerSubmission.Text(option),
                                    option, elapsed(), false,
                                )
                            },
                            variant = if (
                                detail.submittedGiven[index] == option
                            ) {
                                KnowlyButtonVariant.Primary
                            } else {
                                KnowlyButtonVariant.Outline
                            },
                            enabled = !locked,
                            fillWidth = true,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_game_option_$option"),
                        )
                    }
                }
            }

            QuestionType.MULTIPLE_SELECT -> {
                var selected by remember(room.id, index) {
                    mutableStateOf<Set<String>>(emptySet())
                }
                Text(
                    text = stringResource(R.string.live_game_pick_many),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                val options = remember(seedBase, question.id) {
                    liveDisplayShuffle(question.options, seedBase)
                }
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    for (option in options) {
                        KnowlyButton(
                            text = option,
                            onClick = {
                                selected = if (option in selected) {
                                    selected - option
                                } else {
                                    selected + option
                                }
                            },
                            variant = if (option in selected) {
                                KnowlyButtonVariant.Primary
                            } else {
                                KnowlyButtonVariant.Outline
                            },
                            enabled = !locked,
                            fillWidth = true,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_game_option_$option"),
                        )
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                SubmitButton(
                    enabled = !locked && selected.isNotEmpty(),
                    submitting = submitting,
                ) {
                    callbacks.onSubmitAnswer(
                        AnswerSubmission.Selection(selected.toList()),
                        selected.joinToString(", "), elapsed(), false,
                    )
                }
            }

            QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
                var value by remember(room.id, index) {
                    mutableStateOf("")
                }
                KnowlyTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = stringResource(R.string.live_game_type_answer),
                    enabled = !locked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("live_game_text_answer"),
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                SubmitButton(
                    enabled = !locked && value.isNotBlank(),
                    submitting = submitting,
                ) {
                    callbacks.onSubmitAnswer(
                        AnswerSubmission.Text(value.trim()),
                        value.trim(), elapsed(), false,
                    )
                }
            }

            QuestionType.ORDERING, QuestionType.WORD_BANK -> {
                val pool = if (question.type == QuestionType.ORDERING) {
                    question.items
                } else {
                    question.wordBank
                }
                val needed = if (question.type == QuestionType.ORDERING) {
                    question.items.size
                } else {
                    question.blanks.size
                }
                var chosen by remember(room.id, index) {
                    mutableStateOf<List<String>>(emptyList())
                }
                val display = remember(seedBase, question.id) {
                    liveDisplayShuffle(pool, seedBase)
                }
                Text(
                    text = stringResource(
                        if (question.type == QuestionType.ORDERING) {
                            R.string.live_game_pick_order
                        } else {
                            R.string.live_game_pick_words
                        },
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
                if (chosen.isNotEmpty()) {
                    Text(
                        text = stringResource(
                            R.string.live_game_your_order,
                            chosen.joinToString(" → "),
                        ),
                        style = KnowlyTextStyles.Description,
                        modifier = Modifier.testTag("live_game_your_order"),
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    for ((position, item) in display.withIndex()) {
                        // Word-bank pools may repeat a word; count
                        // uses so each pool entry is spent once.
                        val used = chosen.count { it == item }
                        val available = pool.count { it == item }
                        val occurrence = display.take(position + 1)
                            .count { it == item }
                        KnowlyButton(
                            text = item,
                            onClick = {
                                if (chosen.size < needed) {
                                    chosen = chosen + item
                                }
                            },
                            variant = KnowlyButtonVariant.Outline,
                            enabled = !locked && chosen.size < needed &&
                                occurrence > used && used < available,
                            fillWidth = true,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_game_pool_$position"),
                        )
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    KnowlyButton(
                        text = stringResource(R.string.live_game_undo),
                        onClick = { chosen = chosen.dropLast(1) },
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !locked && chosen.isNotEmpty(),
                        modifier = Modifier.testTag("live_game_undo_button"),
                    )
                    KnowlyButton(
                        text = stringResource(R.string.live_game_clear),
                        onClick = { chosen = emptyList() },
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !locked && chosen.isNotEmpty(),
                        modifier = Modifier.testTag("live_game_clear_button"),
                    )
                }
                SubmitButton(
                    enabled = !locked && chosen.size == needed,
                    submitting = submitting,
                ) {
                    callbacks.onSubmitAnswer(
                        AnswerSubmission.Sequence(chosen),
                        chosen.joinToString(" → "), elapsed(), false,
                    )
                }
            }

            QuestionType.MATCHING -> {
                var pairs by remember(room.id, index) {
                    mutableStateOf<List<MatchPair>>(emptyList())
                }
                var pendingLeft by remember(room.id, index) {
                    mutableStateOf<String?>(null)
                }
                val rights = remember(seedBase, question.id) {
                    liveDisplayShuffle(
                        question.pairs.map { it.right }, seedBase,
                    )
                }
                Text(
                    text = stringResource(R.string.live_game_pick_pairs),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
                if (pairs.isNotEmpty()) {
                    Text(
                        text = pairs.joinToString(" · ") {
                            "${it.left} → ${it.right}"
                        },
                        style = KnowlyTextStyles.Description,
                        modifier = Modifier.testTag("live_game_your_pairs"),
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    for (pair in question.pairs) {
                        KnowlyButton(
                            text = pair.left,
                            onClick = { pendingLeft = pair.left },
                            variant = if (pendingLeft == pair.left) {
                                KnowlyButtonVariant.Primary
                            } else {
                                KnowlyButtonVariant.Outline
                            },
                            enabled = !locked &&
                                pairs.none { it.left == pair.left },
                            fillWidth = true,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_game_left_${pair.left}"),
                        )
                    }
                    for ((position, right) in rights.withIndex()) {
                        KnowlyButton(
                            text = right,
                            onClick = {
                                pendingLeft?.let { left ->
                                    pairs = pairs + MatchPair(left, right)
                                    pendingLeft = null
                                }
                            },
                            variant = KnowlyButtonVariant.Outline,
                            enabled = !locked && pendingLeft != null &&
                                pairs.none { it.right == right },
                            fillWidth = true,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_game_right_$position"),
                        )
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    KnowlyButton(
                        text = stringResource(R.string.live_game_undo),
                        onClick = { pairs = pairs.dropLast(1) },
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !locked && pairs.isNotEmpty(),
                        modifier = Modifier.testTag("live_game_undo_button"),
                    )
                    KnowlyButton(
                        text = stringResource(R.string.live_game_clear),
                        onClick = {
                            pairs = emptyList(); pendingLeft = null
                        },
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !locked && pairs.isNotEmpty(),
                        modifier = Modifier.testTag("live_game_clear_button"),
                    )
                }
                SubmitButton(
                    enabled = !locked &&
                        pairs.size == question.pairs.size,
                    submitting = submitting,
                ) {
                    callbacks.onSubmitAnswer(
                        AnswerSubmission.Pairs(pairs),
                        pairs.joinToString(" · ") {
                            "${it.left} → ${it.right}"
                        },
                        elapsed(), false,
                    )
                }
            }

            QuestionType.FLASHCARD -> Unit // ineligible; never selected
        }

        if (stored != null) {
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlyBanner(
                title = stringResource(
                    when {
                        stored.correct -> R.string.live_game_correct
                        detail.timedOutIndex == index ->
                            R.string.live_game_timed_out
                        else -> R.string.live_game_wrong
                    },
                    question.canonicalAnswer(),
                ),
                body = question.explanation,
                status = if (stored.correct) {
                    KnowlyStatus.Success
                } else {
                    KnowlyStatus.Destructive
                },
                icon = if (stored.correct) {
                    KnowlyIcons.CircleCheck
                } else {
                    KnowlyIcons.CircleX
                },
                modifier = Modifier.testTag("live_game_feedback_banner"),
            )
        }
    }
}

@Composable
private fun SubmitButton(
    enabled: Boolean,
    submitting: Boolean,
    onClick: () -> Unit,
) {
    KnowlyButton(
        text = stringResource(
            if (submitting) {
                R.string.live_game_submitting
            } else {
                R.string.live_game_submit
            },
        ),
        onClick = onClick,
        enabled = enabled,
        loading = submitting,
        fillWidth = true,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("live_game_submit_button"),
    )
}
