package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Duel surfaces (Track X), state-hoisted like [LiveRoomsScreen].
 * Web parity (`duels.tsx` + `duels.$duelId.tsx` +
 * `duels.$duelId.play.tsx`): friend + deck picker with question
 * count, duel list with status/scores/your-turn, detail with the
 * result table, head-to-head, play/decline/withdraw/rematch, and
 * the solo quiz from the frozen snapshot (same seeded questions
 * as the opponent; choices shuffle per player; hints count
 * toward the tie-break). Scores are client-counted and labelled
 * casual; nothing here claims server verification.
 */

enum class DuelCreateError { NO_PLAYABLE, CREATE_FAILED }

enum class DuelNotice { SENT, LOCAL_FALLBACK, WIN_BONUS }

/** One answered question in the play flow (feedback shown). */
data class DuelFeedback(
    val correct: Boolean,
    val givenLabel: String,
)

/** In-progress solo attempt; null when not playing. */
data class DuelPlayState(
    val duel: Duel,
    /** Snapshot questions in duel order; null until loaded. */
    val questions: List<Question>? = null,
    val questionsLoading: Boolean = false,
    val questionsError: Boolean = false,
    val index: Int = 0,
    val correctCount: Int = 0,
    val hintsUsed: Int = 0,
    val startedAtEpochMs: Long = 0L,
    /** Set after answering; Next advances (or submits on last). */
    val feedback: DuelFeedback? = null,
    val submitting: Boolean = false,
    val submitError: Boolean = false,
) {
    val question: Question? get() = questions?.getOrNull(index)
    val isLast: Boolean
        get() = questions != null && index >= questions.lastIndex
}

data class DuelsUiState(
    val gateOpen: Boolean = false,
    val duels: List<Duel> = emptyList(),
    /** Accepted friends only — the create picker (web). */
    val friends: List<Friend> = emptyList(),
    val deckOptions: List<DuelDeckOption> = emptyList(),
    val selectedFriendId: AccountId? = null,
    val selectedDeckId: String? = null,
    val myAccountId: AccountId? = null,
    val creating: Boolean = false,
    val createError: DuelCreateError? = null,
    val notice: DuelNotice? = null,
    val loading: Boolean = false,
    val loadError: Boolean = false,
    val actionError: Boolean = false,
    /** Open detail duel; null shows list + create. */
    val openDuel: Duel? = null,
    val headToHead: HeadToHeadStats? = null,
    val play: DuelPlayState? = null,
) {
    val selectedDeck: DuelDeckOption?
        get() = deckOptions.firstOrNull { it.deckId == selectedDeckId }
}

data class DuelsCallbacks(
    val onSelectFriend: (AccountId) -> Unit = {},
    val onSelectDeck: (String) -> Unit = {},
    /** Question count chosen in the create form. */
    val onCreateDuel: (Int) -> Unit = {},
    val onOpenDuel: (String) -> Unit = {},
    val onCloseDuel: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onPlay: () -> Unit = {},
    val onDecline: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onRematch: () -> Unit = {},
    /** Answer the current play question (graded in the route). */
    val onAnswer: (AnswerSubmission, String) -> Unit = { _, _ -> },
    /** Advance after feedback; submits the result on the last. */
    val onNextQuestion: () -> Unit = {},
    val onHintUsed: () -> Unit = {},
    val onQuitPlay: () -> Unit = {},
)

private val DUEL_QUESTION_COUNT_OPTIONS = listOf(5, 10, 15, 20)

@Composable
fun DuelsScreen(
    state: DuelsUiState,
    callbacks: DuelsCallbacks = DuelsCallbacks(),
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.GutterCompact)
            .testTag("duels_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        KnowlyPageHeader(
            title = stringResource(R.string.duel_title),
            eyebrow = stringResource(R.string.duel_eyebrow),
            description = stringResource(R.string.duel_description),
        )

        if (!state.gateOpen) {
            KnowlyBanner(
                title = stringResource(R.string.duel_gated_title),
                body = stringResource(R.string.duel_gated_body),
                status = KnowlyStatus.Info,
                icon = KnowlyIcons.ShieldCheck,
                modifier = Modifier.testTag("duel_gated_banner"),
            )
            return@Column
        }

        if (state.actionError) {
            KnowlyBanner(
                title = stringResource(R.string.duel_error_title),
                body = stringResource(R.string.duel_action_failed),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("duel_action_error_banner"),
            )
        }

        // Notices render above list/detail/play alike: the win
        // bonus is paid while the finished duel's detail is open
        // (web toast), and a create notice must survive opening
        // the new duel's detail.
        state.notice?.let { notice ->
            KnowlyBanner(
                title = stringResource(
                    when (notice) {
                        DuelNotice.WIN_BONUS ->
                            R.string.duel_win_bonus_title
                        DuelNotice.SENT, DuelNotice.LOCAL_FALLBACK ->
                            R.string.duel_create_sent
                    },
                ),
                body = when (notice) {
                    DuelNotice.WIN_BONUS -> stringResource(
                        R.string.duel_win_bonus_body,
                        DUEL_WIN_BONUS_XP,
                    )
                    DuelNotice.SENT ->
                        stringResource(R.string.duel_create_body)
                    DuelNotice.LOCAL_FALLBACK -> stringResource(
                        R.string.duel_create_local_fallback,
                    )
                },
                status = if (notice == DuelNotice.LOCAL_FALLBACK) {
                    KnowlyStatus.Warning
                } else {
                    KnowlyStatus.Success
                },
                icon = KnowlyIcons.CircleCheck,
                modifier = Modifier.testTag("duel_notice_banner"),
            )
        }

        val play = state.play
        if (play != null) {
            DuelPlaySection(play, callbacks)
            return@Column
        }

        val open = state.openDuel
        if (open != null) {
            DuelDetailSection(state, open, callbacks)
            return@Column
        }

        if (state.loading) {
            Text(
                text = stringResource(R.string.duel_loading),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_loading"),
            )
        }
        if (state.loadError) {
            KnowlyBanner(
                title = stringResource(R.string.duel_error_title),
                body = stringResource(R.string.duel_error_body),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("duel_error_banner"),
            )
            KnowlyButton(
                text = stringResource(R.string.duel_retry),
                onClick = callbacks.onRetry,
                modifier = Modifier.testTag("duel_retry_button"),
            )
        }

        CreateDuelSection(state, callbacks)

        if (state.duels.isEmpty() && !state.loading && !state.loadError) {
            KnowlyEmptyState(
                title = stringResource(R.string.duel_empty_title),
                body = stringResource(R.string.duel_empty_body),
                icon = KnowlyIcons.Zap,
                modifier = Modifier.testTag("duels_list_empty"),
            )
        }
        for (duel in state.duels) {
            DuelCard(duel, state.myAccountId) {
                callbacks.onOpenDuel(duel.id)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CreateDuelSection(
    state: DuelsUiState,
    callbacks: DuelsCallbacks,
) {
    val palette = LocalKnowlyPalette.current
    var countIndex by remember { mutableIntStateOf(1) } // 10, web default
    val requestedCount = DUEL_QUESTION_COUNT_OPTIONS[countIndex]
    val selected = state.selectedDeck
    KnowlyCard(
        modifier = Modifier.testTag("duel_create_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.duel_create_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.duel_create_pick_friend),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        if (state.friends.isEmpty()) {
            Text(
                text = stringResource(R.string.duel_create_no_friends),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_create_no_friends"),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                for (friend in state.friends) {
                    val isSelected =
                        friend.profile.accountId == state.selectedFriendId
                    KnowlyCard(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(
                                "duel_friend_${friend.profile.accountId.value}",
                            ),
                        onClick = {
                            callbacks.onSelectFriend(friend.profile.accountId)
                        },
                        contentDescription = stringResource(
                            R.string.duel_select_friend,
                            friend.profile.displayName,
                        ),
                        variant = KnowlyCardVariant.Flat,
                    ) {
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = friend.profile.displayName,
                                style = KnowlyTextStyles.CardTitle,
                            )
                            if (isSelected) {
                                KnowlyChip(
                                    text = stringResource(R.string.duel_selected),
                                    selected = true,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.duel_create_pick_deck),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        if (state.deckOptions.isEmpty()) {
            Text(
                text = stringResource(R.string.duel_create_no_decks),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_create_no_decks"),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                for (option in state.deckOptions) {
                    val isSelected = option.deckId == state.selectedDeckId
                    KnowlyCard(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("duel_deck_${option.deckId}"),
                        onClick = { callbacks.onSelectDeck(option.deckId) },
                        contentDescription = stringResource(
                            R.string.duel_select_deck, option.title,
                        ),
                        variant = KnowlyCardVariant.Flat,
                    ) {
                        Text(
                            text = option.title,
                            style = KnowlyTextStyles.CardTitle,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        FlowRow(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            KnowlyChip(
                                text = pluralStringResource(
                                    R.plurals.duel_playable_count,
                                    option.playableCount,
                                    option.playableCount,
                                ),
                                selected = isSelected,
                            )
                            if (isSelected) {
                                KnowlyChip(
                                    text = stringResource(R.string.duel_selected),
                                    selected = true,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.duel_create_questions),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        KnowlySegmented(
            options = DUEL_QUESTION_COUNT_OPTIONS.map { it.toString() },
            selectedIndex = countIndex,
            onSelect = { countIndex = it },
            modifier = Modifier.testTag("duel_create_count"),
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = stringResource(R.string.duel_create_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        when {
            state.selectedFriendId == null || selected == null -> Text(
                text = stringResource(R.string.duel_create_pick_first),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_create_pick_first"),
            )
            !selected.canDuel -> Text(
                text = stringResource(
                    R.string.duel_create_no_playable, selected.title,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_create_no_playable"),
            )
            selected.playableCount < requestedCount -> Text(
                text = stringResource(
                    R.string.duel_create_clamped, selected.playableCount,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_create_clamped"),
            )
            else -> Unit
        }
        state.createError?.let { error ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyBanner(
                title = stringResource(R.string.duel_error_title),
                body = stringResource(
                    when (error) {
                        DuelCreateError.NO_PLAYABLE ->
                            R.string.duel_create_snapshot_failed
                        DuelCreateError.CREATE_FAILED ->
                            R.string.duel_create_failed
                    },
                ),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("duel_create_error_banner"),
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (state.creating) {
                    R.string.duel_creating
                } else {
                    R.string.duel_create_button
                },
            ),
            onClick = { callbacks.onCreateDuel(requestedCount) },
            enabled = !state.creating &&
                state.selectedFriendId != null &&
                selected?.canDuel == true,
            loading = state.creating,
            leadingIcon = KnowlyIcons.Zap,
            modifier = Modifier.testTag("duel_create_button"),
        )
    }
}

@Composable
private fun duelStatusLabel(duel: Duel): String = stringResource(
    when (duel.state) {
        DuelState.INVITED -> R.string.duel_status_pending
        DuelState.ACTIVE -> R.string.duel_status_active
        DuelState.FINISHED -> R.string.duel_status_completed
        DuelState.DECLINED -> R.string.duel_status_declined
        DuelState.EXPIRED -> R.string.duel_status_expired
    },
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DuelCard(
    duel: Duel,
    myAccountId: AccountId?,
    onOpen: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("duel_card_${duel.id}"),
        onClick = onOpen,
        contentDescription = stringResource(
            R.string.duel_open, duel.opponent.displayName,
        ),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = duel.deckTitle.ifBlank { duel.opponent.displayName },
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.duel_vs, duel.opponent.displayName),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyChip(text = duelStatusLabel(duel), selected = true)
            if (duel.questionCount > 0) {
                KnowlyChip(
                    text = pluralStringResource(
                        R.plurals.duel_question_count,
                        duel.questionCount,
                        duel.questionCount,
                    ),
                )
            }
            // Casual labelling is mandatory: scores are client-counted.
            KnowlyChip(text = stringResource(R.string.social_duel_casual))
            if (myAccountId != null && duel.isMyTurn(myAccountId)) {
                KnowlyChip(
                    text = stringResource(R.string.duel_your_turn),
                    selected = true,
                    modifier = Modifier.testTag("duel_your_turn_${duel.id}"),
                )
            }
        }
        val myScore = duel.myScore
        val opponentScore = duel.opponentScore
        if (myScore != null && opponentScore != null) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = stringResource(
                    R.string.duel_score_line,
                    myScore,
                    opponentScore,
                    duel.opponent.displayName,
                ),
                style = KnowlyTextStyles.MonoCount,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DuelDetailSection(
    state: DuelsUiState,
    duel: Duel,
    callbacks: DuelsCallbacks,
) {
    val palette = LocalKnowlyPalette.current
    val me = state.myAccountId
    KnowlyButton(
        text = stringResource(R.string.duel_back),
        onClick = callbacks.onCloseDuel,
        variant = KnowlyButtonVariant.Ghost,
        leadingIcon = KnowlyIcons.ArrowLeft,
        modifier = Modifier.testTag("duel_back_button"),
    )
    Text(
        text = duel.deckTitle.ifBlank { duel.opponent.displayName },
        style = KnowlyTextStyles.CardTitle,
        modifier = Modifier
            .testTag("duel_detail_title")
            .semantics { heading() },
    )
    Text(
        text = stringResource(R.string.duel_vs, duel.opponent.displayName),
        style = KnowlyTextStyles.Description,
        color = palette.mutedForeground,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        KnowlyChip(text = duelStatusLabel(duel), selected = true)
        if (duel.questionCount > 0) {
            KnowlyChip(
                text = pluralStringResource(
                    R.plurals.duel_question_count,
                    duel.questionCount,
                    duel.questionCount,
                ),
            )
        }
        KnowlyChip(text = stringResource(R.string.social_duel_casual))
    }

    KnowlyCard(
        modifier = Modifier.testTag("duel_result_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.duel_result_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        DuelResultRow(
            name = stringResource(R.string.duel_result_you),
            result = me?.let { duel.myResult(it) },
            testTag = "duel_result_me",
        )
        DuelResultRow(
            name = duel.opponent.displayName,
            result = me?.let { duel.opponentResult(it) },
            testTag = "duel_result_opponent",
        )
        if (duel.state == DuelState.FINISHED && me != null) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = when (duel.winnerId) {
                    null -> stringResource(R.string.duel_draw)
                    me -> stringResource(R.string.duel_you_won)
                    else -> stringResource(
                        R.string.duel_opponent_won,
                        duel.opponent.displayName,
                    )
                },
                style = KnowlyTextStyles.Description,
                modifier = Modifier.testTag("duel_outcome"),
            )
        }
    }

    if (me != null && duel.isMyTurn(me)) {
        KnowlyButton(
            text = stringResource(R.string.duel_play_button),
            onClick = callbacks.onPlay,
            leadingIcon = KnowlyIcons.Zap,
            modifier = Modifier.testTag("duel_play_button"),
        )
    }
    if (me != null && duel.hasPlayed(me) &&
        duel.state != DuelState.FINISHED
    ) {
        Text(
            text = stringResource(R.string.duel_waiting_opponent),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("duel_waiting_opponent"),
        )
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (duel.state == DuelState.FINISHED) {
            KnowlyButton(
                text = stringResource(R.string.duel_rematch_button),
                onClick = callbacks.onRematch,
                variant = KnowlyButtonVariant.Outline,
                modifier = Modifier.testTag("duel_rematch_button"),
            )
        }
        if (me != null && duel.challengedId == me &&
            duel.state == DuelState.INVITED
        ) {
            KnowlyButton(
                text = stringResource(R.string.duel_decline_button),
                onClick = callbacks.onDecline,
                variant = KnowlyButtonVariant.Outline,
                modifier = Modifier.testTag("duel_decline_button"),
            )
        }
        if (me != null && duel.challengerId == me &&
            duel.state == DuelState.INVITED
        ) {
            KnowlyButton(
                text = stringResource(R.string.duel_cancel_button),
                onClick = callbacks.onCancel,
                variant = KnowlyButtonVariant.Outline,
                modifier = Modifier.testTag("duel_cancel_button"),
            )
        }
        KnowlyButton(
            text = stringResource(R.string.duel_refresh),
            onClick = callbacks.onRetry,
            variant = KnowlyButtonVariant.Ghost,
            modifier = Modifier.testTag("duel_refresh_button"),
        )
    }
    if (duel.state == DuelState.EXPIRED) {
        Text(
            text = stringResource(R.string.duel_expired_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("duel_expired_body"),
        )
    }

    state.headToHead?.takeIf { it.total > 0 }?.let { h2h ->
        KnowlyCard(
            modifier = Modifier.testTag("duel_h2h_card"),
            variant = KnowlyCardVariant.Flat,
        ) {
            Text(
                text = stringResource(R.string.duel_h2h_title),
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = stringResource(
                    R.string.duel_h2h_line,
                    h2h.wins, h2h.losses, h2h.draws, h2h.total,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                h2h.bestPercentage?.let { best ->
                    KnowlyChip(
                        text = stringResource(R.string.duel_h2h_best, best),
                    )
                }
                if (h2h.currentWinStreak > 0) {
                    KnowlyChip(
                        text = stringResource(
                            R.string.duel_h2h_streak,
                            h2h.currentWinStreak,
                        ),
                    )
                }
                if (h2h.isRivalry) {
                    KnowlyChip(
                        text = stringResource(R.string.duel_h2h_rivalry),
                        selected = true,
                    )
                }
            }
        }
    }

    KnowlyCard(variant = KnowlyCardVariant.Flat) {
        Text(
            text = stringResource(R.string.duel_how_decided_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = stringResource(R.string.duel_how_decided_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
    }
}

@Composable
private fun DuelResultRow(
    name: String,
    result: DuelResult?,
    testTag: String,
) {
    val palette = LocalKnowlyPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = name, style = KnowlyTextStyles.Description)
        Text(
            text = if (result == null) {
                stringResource(R.string.duel_result_not_played)
            } else {
                stringResource(
                    R.string.duel_result_detail,
                    result.score,
                    result.total,
                    formatDuelTime(result.timeMs),
                    result.hintsUsed,
                )
            },
            style = KnowlyTextStyles.MonoCount,
            color = palette.mutedForeground,
        )
    }
}

@Composable
private fun DuelPlaySection(
    play: DuelPlayState,
    callbacks: DuelsCallbacks,
) {
    val palette = LocalKnowlyPalette.current
    val duel = play.duel
    Text(
        text = stringResource(R.string.duel_play_title, duel.deckTitle),
        style = KnowlyTextStyles.CardTitle,
        modifier = Modifier
            .testTag("duel_play_title")
            .semantics { heading() },
    )
    Text(
        text = stringResource(
            R.string.duel_play_body,
            play.questions?.size ?: duel.questionCount,
        ),
        style = KnowlyTextStyles.Description,
        color = palette.mutedForeground,
    )
    if (play.submitError) {
        KnowlyBanner(
            title = stringResource(R.string.duel_submit_failed_title),
            body = stringResource(R.string.duel_submit_failed_body),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("duel_submit_error_banner"),
        )
    }
    when {
        play.questionsLoading || play.questions == null &&
            !play.questionsError -> Text(
            text = stringResource(R.string.duel_play_loading),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("duel_play_loading"),
        )
        play.questionsError || play.question == null -> KnowlyBanner(
            title = stringResource(
                R.string.duel_play_questions_error_title,
            ),
            body = stringResource(R.string.duel_play_questions_error_body),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("duel_play_questions_error_banner"),
        )
        else -> DuelQuestionCard(play, callbacks)
    }
    KnowlyButton(
        text = stringResource(R.string.duel_quit_button),
        onClick = callbacks.onQuitPlay,
        variant = KnowlyButtonVariant.Ghost,
        enabled = !play.submitting,
        modifier = Modifier.testTag("duel_quit_button"),
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DuelQuestionCard(
    play: DuelPlayState,
    callbacks: DuelsCallbacks,
) {
    val question = play.question ?: return
    val questions = play.questions ?: return
    val palette = LocalKnowlyPalette.current
    val feedback = play.feedback
    val locked = feedback != null || play.submitting
    val seedBase = "${play.duel.id}:${play.index}"

    // Hint state (web QuizEngine): reveal the hint text once, or
    // eliminate one wrong option per press on choice questions.
    // Every press counts toward the hints tie-break.
    var hintShown by remember(play.duel.id, play.index) {
        mutableStateOf(false)
    }
    var eliminated by remember(play.duel.id, play.index) {
        mutableStateOf<Set<String>>(emptySet())
    }
    val correctValues = when (question.type) {
        QuestionType.MULTIPLE_CHOICE -> setOf(question.answer)
        QuestionType.MULTIPLE_SELECT -> question.correctOptions.toSet()
        else -> emptySet()
    }
    val eliminable = question.options.filter {
        it !in correctValues && it !in eliminated
    }
    val canHint = !locked &&
        ((!hintShown && !question.hint.isNullOrBlank()) ||
            eliminable.size > 1)

    KnowlyCard(
        modifier = Modifier.testTag("duel_question_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.duel_play_progress,
                    play.index + 1,
                    questions.size,
                ),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_play_progress"),
            )
            if (play.hintsUsed > 0) {
                KnowlyChip(
                    text = stringResource(
                        R.string.duel_hints_used, play.hintsUsed,
                    ),
                    modifier = Modifier.testTag("duel_hints_used"),
                )
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = question.question,
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier
                .testTag("duel_question_text")
                .semantics { heading() },
        )
        val hintText = question.hint
        if (hintShown && !hintText.isNullOrBlank()) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = hintText,
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("duel_hint_text"),
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Md))

        when (question.type) {
            QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
                val options = if (question.type == QuestionType.TRUE_FALSE) {
                    listOf("True", "False")
                } else {
                    remember(seedBase, question.id) {
                        liveDisplayShuffle(question.options, seedBase)
                    }.filter { it !in eliminated }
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
                                callbacks.onAnswer(
                                    AnswerSubmission.Text(option), option,
                                )
                            },
                            variant = if (feedback?.givenLabel == option) {
                                KnowlyButtonVariant.Primary
                            } else {
                                KnowlyButtonVariant.Outline
                            },
                            enabled = !locked,
                            fillWidth = true,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("duel_option_$option"),
                        )
                    }
                }
            }

            QuestionType.MULTIPLE_SELECT -> {
                var selected by remember(play.duel.id, play.index) {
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
                }.filter { it !in eliminated }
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
                                .testTag("duel_option_$option"),
                        )
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                DuelSubmitAnswerButton(
                    enabled = !locked && selected.isNotEmpty(),
                ) {
                    callbacks.onAnswer(
                        AnswerSubmission.Selection(selected.toList()),
                        selected.joinToString(", "),
                    )
                }
            }

            QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
                var value by remember(play.duel.id, play.index) {
                    mutableStateOf("")
                }
                KnowlyTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = stringResource(R.string.live_game_type_answer),
                    enabled = !locked,
                    modifier = Modifier.fillMaxWidth(),
                    fieldTestTag = "duel_text_answer",
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                DuelSubmitAnswerButton(
                    enabled = !locked && value.isNotBlank(),
                ) {
                    callbacks.onAnswer(
                        AnswerSubmission.Text(value.trim()),
                        value.trim(),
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
                var chosen by remember(play.duel.id, play.index) {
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
                        modifier = Modifier.testTag("duel_your_order"),
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    for ((position, item) in display.withIndex()) {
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
                                .testTag("duel_pool_$position"),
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
                        modifier = Modifier.testTag("duel_undo_button"),
                    )
                    KnowlyButton(
                        text = stringResource(R.string.live_game_clear),
                        onClick = { chosen = emptyList() },
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !locked && chosen.isNotEmpty(),
                        modifier = Modifier.testTag("duel_clear_button"),
                    )
                }
                DuelSubmitAnswerButton(
                    enabled = !locked && chosen.size == needed,
                ) {
                    callbacks.onAnswer(
                        AnswerSubmission.Sequence(chosen),
                        chosen.joinToString(" → "),
                    )
                }
            }

            QuestionType.MATCHING -> {
                var pairs by remember(play.duel.id, play.index) {
                    mutableStateOf<List<MatchPair>>(emptyList())
                }
                var pendingLeft by remember(play.duel.id, play.index) {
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
                        modifier = Modifier.testTag("duel_your_pairs"),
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
                                .testTag("duel_left_${pair.left}"),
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
                                .testTag("duel_right_$position"),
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
                        modifier = Modifier.testTag("duel_undo_button"),
                    )
                    KnowlyButton(
                        text = stringResource(R.string.live_game_clear),
                        onClick = {
                            pairs = emptyList(); pendingLeft = null
                        },
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !locked && pairs.isNotEmpty(),
                        modifier = Modifier.testTag("duel_clear_button"),
                    )
                }
                DuelSubmitAnswerButton(
                    enabled = !locked &&
                        pairs.size == question.pairs.size,
                ) {
                    callbacks.onAnswer(
                        AnswerSubmission.Pairs(pairs),
                        pairs.joinToString(" · ") {
                            "${it.left} → ${it.right}"
                        },
                    )
                }
            }

            QuestionType.FLASHCARD -> {
                var revealed by remember(play.duel.id, play.index) {
                    mutableStateOf(false)
                }
                if (!revealed) {
                    KnowlyButton(
                        text = stringResource(R.string.duel_flashcard_reveal),
                        onClick = { revealed = true },
                        variant = KnowlyButtonVariant.Outline,
                        enabled = !locked,
                        fillWidth = true,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("duel_flashcard_reveal"),
                    )
                } else {
                    Text(
                        text = question.answer,
                        style = KnowlyTextStyles.Description,
                        modifier = Modifier.testTag("duel_flashcard_answer"),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        KnowlyButton(
                            text = stringResource(
                                R.string.duel_flashcard_got_it,
                            ),
                            onClick = {
                                callbacks.onAnswer(
                                    AnswerSubmission.SelfGrade(true),
                                    question.answer,
                                )
                            },
                            enabled = !locked,
                            modifier = Modifier.testTag("duel_flashcard_got_it"),
                        )
                        KnowlyButton(
                            text = stringResource(
                                R.string.duel_flashcard_missed,
                            ),
                            onClick = {
                                callbacks.onAnswer(
                                    AnswerSubmission.SelfGrade(false),
                                    question.answer,
                                )
                            },
                            variant = KnowlyButtonVariant.Outline,
                            enabled = !locked,
                            modifier = Modifier
                                .testTag("duel_flashcard_missed"),
                        )
                    }
                }
            }
        }

        if (canHint) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyButton(
                text = stringResource(R.string.duel_hint_button),
                onClick = {
                    callbacks.onHintUsed()
                    if (!hintShown && !question.hint.isNullOrBlank()) {
                        hintShown = true
                    } else if (eliminable.size > 1) {
                        eliminated = eliminated + eliminable.first()
                    }
                },
                variant = KnowlyButtonVariant.Ghost,
                modifier = Modifier.testTag("duel_hint_button"),
            )
        }

        if (feedback != null) {
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlyBanner(
                title = stringResource(
                    if (feedback.correct) {
                        R.string.live_game_correct
                    } else {
                        R.string.live_game_wrong
                    },
                    question.canonicalAnswer(),
                ),
                body = question.explanation,
                status = if (feedback.correct) {
                    KnowlyStatus.Success
                } else {
                    KnowlyStatus.Destructive
                },
                icon = if (feedback.correct) {
                    KnowlyIcons.CircleCheck
                } else {
                    KnowlyIcons.CircleX
                },
                modifier = Modifier.testTag("duel_feedback_banner"),
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyButton(
                text = stringResource(
                    when {
                        play.submitting -> R.string.duel_submitting
                        play.isLast -> R.string.duel_finish_button
                        else -> R.string.duel_next_button
                    },
                ),
                onClick = callbacks.onNextQuestion,
                enabled = !play.submitting,
                loading = play.submitting,
                leadingIcon = KnowlyIcons.ArrowRight,
                fillWidth = true,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("duel_next_button"),
            )
        }
    }
}

@Composable
private fun DuelSubmitAnswerButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    KnowlyButton(
        text = stringResource(R.string.live_game_submit),
        onClick = onClick,
        enabled = enabled,
        fillWidth = true,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("duel_submit_answer_button"),
    )
}

/**
 * Stateful duel route: REST list/detail/play via [repository].
 * [decks] are the local decks for the create picker and for
 * resolving `local:<deckId>` snapshots; friends load from the
 * repository (accepted only in the picker). Repository null =
 * demo/signed-out/unconfigured: honest gated state, zero network.
 *
 * Duel XP/activity (Track AA, web parity): a successful submit
 * logs `duel_completed` (plus `duel_won` when it completes a
 * duel I won) subject to [privacy]; the +25 win bonus is paid
 * through [onRecordDuelWinBonus] whenever a completed duel I
 * won is open — covering both my completing submit and the
 * first-submitter-opens-later moment. Null recorder = no local
 * library to pay into, no award attempted.
 */
@Composable
fun DuelRoute(
    repository: SocialRepository?,
    myAccountId: AccountId?,
    decks: List<Deck> = emptyList(),
    modifier: Modifier = Modifier,
    onRecordDuelWinBonus: DuelWinBonusRecorder? = null,
    privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
) {
    val scope = rememberCoroutineScope()
    val deckOptions = remember(decks) { decks.map { it.toDuelDeckOption() } }
    var state by remember {
        mutableStateOf(
            DuelsUiState(
                gateOpen = repository != null,
                myAccountId = myAccountId,
                deckOptions = deckOptions,
                selectedDeckId = deckOptions
                    .firstOrNull { it.canDuel }?.deckId
                    ?: deckOptions.firstOrNull()?.deckId,
            ),
        )
    }
    LaunchedEffect(deckOptions) {
        val selected = state.selectedDeckId
            ?.takeIf { id -> deckOptions.any { it.deckId == id } }
            ?: deckOptions.firstOrNull { it.canDuel }?.deckId
            ?: deckOptions.firstOrNull()?.deckId
        if (state.deckOptions != deckOptions ||
            state.selectedDeckId != selected
        ) {
            state = state.copy(
                deckOptions = deckOptions,
                selectedDeckId = selected,
            )
        }
    }

    suspend fun loadList(silent: Boolean = false) {
        val repo = repository ?: run {
            state = state.copy(gateOpen = false, loading = false)
            return
        }
        state = state.copy(
            gateOpen = true,
            myAccountId = myAccountId,
            loading = !silent,
            loadError = false,
        )
        try {
            val duels = repo.duels()
            val friends = runCatching { repo.friends() }
                .getOrDefault(state.friends)
                .filter { it.state == FriendshipState.ACCEPTED }
            state = state.copy(
                duels = duels,
                friends = friends,
                selectedFriendId = state.selectedFriendId
                    ?.takeIf { id ->
                        friends.any { it.profile.accountId == id }
                    } ?: friends.firstOrNull()?.profile?.accountId,
                loading = false,
                // Keep an open detail in step with the fresh row.
                openDuel = state.openDuel?.let { open ->
                    duels.firstOrNull { it.id == open.id } ?: open
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = state.copy(loading = false, loadError = true)
        }
    }

    suspend fun loadDetail(duelId: String) {
        val repo = repository ?: return
        // Open from the list row immediately; replaced by fresh.
        state.duels.firstOrNull { it.id == duelId }?.let { duel ->
            state = state.copy(openDuel = duel, headToHead = null)
        }
        try {
            val duel = repo.duel(duelId)
            val h2h = myAccountId?.let { me ->
                headToHeadStats(state.duels, me, duel.opponent.accountId)
            }
            if (state.openDuel?.id == duelId) {
                state = state.copy(openDuel = duel, headToHead = h2h)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = state.copy(actionError = true)
        }
    }

    fun act(block: suspend (SocialRepository) -> Unit) {
        val repo = repository ?: return
        scope.launch {
            try {
                block(repo)
                state = state.copy(actionError = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(actionError = true)
                loadList(silent = true)
            }
        }
    }

    LaunchedEffect(repository) { loadList() }

    // Win bonus (Track AA): when the open duel is completed and
    // I won, pay +25 through the app recorder exactly once
    // (in-memory attempt guard here, persistent grant ledger in
    // the data layer). This one hook covers both web moments —
    // my completing submit lands on this detail, and the first
    // submitter collects when they next open the duel. A
    // recorder failure leaves the attempt unmarked so the next
    // detail refresh retries; the ledger makes retries safe.
    val bonusAttempts = remember { mutableSetOf<String>() }
    val openDuel = state.openDuel
    LaunchedEffect(openDuel, myAccountId, onRecordDuelWinBonus) {
        val recorder = onRecordDuelWinBonus ?: return@LaunchedEffect
        val duel = openDuel ?: return@LaunchedEffect
        val award = duelWinBonusAward(duel, myAccountId)
            ?: return@LaunchedEffect
        if (!bonusAttempts.add(award.grantKey)) return@LaunchedEffect
        val granted = try {
            recorder(award)
        } catch (e: CancellationException) {
            bonusAttempts.remove(award.grantKey)
            throw e
        } catch (e: Exception) {
            bonusAttempts.remove(award.grantKey)
            false
        }
        if (granted) {
            state = state.copy(notice = DuelNotice.WIN_BONUS)
        }
    }

    DuelsScreen(
        state = state,
        callbacks = DuelsCallbacks(
            onSelectFriend = { id ->
                state = state.copy(selectedFriendId = id, createError = null)
            },
            onSelectDeck = { id ->
                state = state.copy(selectedDeckId = id, createError = null)
            },
            onCreateDuel = { questionCount ->
                val repo = repository
                val friendId = state.selectedFriendId
                val deck = decks.firstOrNull {
                    it.id.value == state.selectedDeckId
                }
                when {
                    repo == null || friendId == null -> Unit
                    deck == null || duelPlayableQuestions(deck).isEmpty() ->
                        state = state.copy(
                            createError = DuelCreateError.NO_PLAYABLE,
                        )
                    else -> {
                        state = state.copy(
                            creating = true,
                            createError = null,
                            notice = null,
                            actionError = false,
                        )
                        scope.launch {
                            try {
                                val created = repo.createDuel(
                                    challengedId = friendId,
                                    deck = deck,
                                    questionCount = questionCount,
                                )
                                state = state.copy(
                                    creating = false,
                                    notice = if (created.publishedSnapshot) {
                                        DuelNotice.SENT
                                    } else {
                                        DuelNotice.LOCAL_FALLBACK
                                    },
                                    duels = listOf(created.duel) +
                                        state.duels.filter {
                                            it.id != created.duel.id
                                        },
                                )
                                loadDetail(created.duel.id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                state = state.copy(
                                    creating = false,
                                    createError = DuelCreateError.CREATE_FAILED,
                                )
                            }
                        }
                    }
                }
            },
            onOpenDuel = { duelId ->
                // Win-bonus notice belongs to the duel that paid
                // it; never carry it onto another duel/list.
                if (state.notice == DuelNotice.WIN_BONUS) {
                    state = state.copy(notice = null)
                }
                scope.launch { loadDetail(duelId) }
            },
            onCloseDuel = {
                state = state.copy(
                    openDuel = null,
                    headToHead = null,
                    notice = state.notice
                        ?.takeIf { it != DuelNotice.WIN_BONUS },
                )
                scope.launch { loadList(silent = true) }
            },
            onRetry = {
                val openId = state.openDuel?.id
                scope.launch {
                    loadList()
                    if (openId != null) loadDetail(openId)
                }
            },
            onPlay = {
                val repo = repository ?: return@DuelsCallbacks
                val duel = state.openDuel ?: return@DuelsCallbacks
                state = state.copy(
                    play = DuelPlayState(
                        duel = duel,
                        questionsLoading = true,
                        startedAtEpochMs = System.currentTimeMillis(),
                    ),
                    actionError = false,
                )
                scope.launch {
                    try {
                        val questions = repo.duelQuestions(duel, decks)
                        if (state.play?.duel?.id == duel.id) {
                            state = state.copy(
                                play = state.play?.copy(
                                    questions = questions,
                                    questionsLoading = false,
                                    questionsError =
                                        questions.size < duel.questionCount,
                                    startedAtEpochMs =
                                        System.currentTimeMillis(),
                                ),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (state.play?.duel?.id == duel.id) {
                            state = state.copy(
                                play = state.play?.copy(
                                    questionsLoading = false,
                                    questionsError = true,
                                ),
                            )
                        }
                    }
                }
            },
            onDecline = {
                val duelId = state.openDuel?.id ?: return@DuelsCallbacks
                act { repo ->
                    val updated = repo.declineDuel(duelId)
                    state = state.copy(openDuel = updated)
                    loadList(silent = true)
                }
            },
            onCancel = {
                val duelId = state.openDuel?.id ?: return@DuelsCallbacks
                act { repo ->
                    val updated = repo.cancelDuel(duelId)
                    state = state.copy(openDuel = updated)
                    loadList(silent = true)
                }
            },
            onRematch = {
                val finished = state.openDuel ?: return@DuelsCallbacks
                act { repo ->
                    val created = repo.createRematch(finished)
                    state = state.copy(
                        duels = listOf(created) + state.duels.filter {
                            it.id != created.id
                        },
                    )
                    loadDetail(created.id)
                }
            },
            onAnswer = { submission, given ->
                val play = state.play ?: return@DuelsCallbacks
                val question = play.question ?: return@DuelsCallbacks
                if (play.feedback != null || play.submitting) {
                    return@DuelsCallbacks
                }
                val correct = grade(question, submission).correct
                state = state.copy(
                    play = play.copy(
                        feedback = DuelFeedback(correct, given),
                        correctCount = play.correctCount +
                            if (correct) 1 else 0,
                    ),
                )
            },
            onNextQuestion = {
                val play = state.play ?: return@DuelsCallbacks
                val questions = play.questions ?: return@DuelsCallbacks
                if (!play.isLast) {
                    state = state.copy(
                        play = play.copy(
                            index = play.index + 1,
                            feedback = null,
                        ),
                    )
                    return@DuelsCallbacks
                }
                val repo = repository ?: return@DuelsCallbacks
                if (play.submitting) return@DuelsCallbacks
                state = state.copy(
                    play = play.copy(submitting = true, submitError = false),
                )
                scope.launch {
                    try {
                        val attempt = DuelResult(
                            score = play.correctCount,
                            total = questions.size,
                            timeMs = System.currentTimeMillis() -
                                play.startedAtEpochMs,
                            hintsUsed = play.hintsUsed,
                        )
                        val updated = repo.submitDuelResult(
                            play.duel.id,
                            attempt,
                        )
                        // Activity (Track AA, web): duel_completed
                        // on every successful submit, duel_won
                        // when it completed a duel I won. Privacy
                        // opt-out inside logActivityEvent writes
                        // nothing; feed failure never un-records
                        // the result (web parity). The +25 bonus
                        // itself pays via the open-detail effect.
                        myAccountId?.let { me ->
                            for (event in duelSubmitActivityEvents(
                                updated, me, attempt,
                            )) {
                                try {
                                    repo.logActivityEvent(event, privacy)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    // Best-effort feed, as on web.
                                }
                            }
                        }
                        state = state.copy(
                            play = null,
                            openDuel = updated,
                            duels = state.duels.map {
                                if (it.id == updated.id) updated else it
                            },
                        )
                        loadList(silent = true)
                        loadDetail(updated.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Result was not recorded; keep the attempt
                        // on screen with the honest error (web).
                        state = state.copy(
                            play = state.play?.copy(
                                submitting = false,
                                submitError = true,
                            ),
                        )
                    }
                }
            },
            onHintUsed = {
                val play = state.play ?: return@DuelsCallbacks
                if (play.feedback == null) {
                    state = state.copy(
                        play = play.copy(hintsUsed = play.hintsUsed + 1),
                    )
                }
            },
            onQuitPlay = {
                state = state.copy(play = null)
                scope.launch { loadList(silent = true) }
            },
        ),
        modifier = modifier,
    )
}
