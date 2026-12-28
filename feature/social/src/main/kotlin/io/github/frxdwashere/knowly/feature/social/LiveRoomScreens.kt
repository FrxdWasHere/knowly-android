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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.semantics.contentDescription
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.Deck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Live-room surfaces (Track R), state-hoisted like [SocialScreen].
 * Web parity (`live.tsx` hub + `live-lobby.tsx`): deck title, big
 * room code, status, host, player roster with presence + scores,
 * current-question progress. Deliberate divergences, both honest
 * states rather than fake affordances:
 *
 * - No join-by-code form: `join_live_room_by_code` identity-check
 *   ordering is unverified (docs/BACKEND-CONTRACT-GAPS.md §4), so
 *   Android must not call it. The banner says so plainly.
 * - Create form with a deck picker (Track U): hosting prepares
 *   the share-link deck snapshot from the picked local deck
 *   (web `live-snapshot.ts`) and creates the room with its
 *   token. No decks (or none raceable) is an honest empty state,
 *   never a room pointing at no deck.
 *
 * Presence/question broadcast display only when realtime actually
 * joins ([LiveRoomDetailState.realtimeStatus] JOINED); otherwise
 * presence is hidden, never guessed, and REST refresh is offered.
 * Bound Edition components only; every control ≥48dp via the
 * design system; status is never colour-only.
 */
data class LiveRoomDetailState(
    val room: LiveRoom,
    val players: List<LiveRoomPlayer> = emptyList(),
    /** Null = realtime not joined, presence unknown (hidden). */
    val presentUserIds: Set<String>? = null,
    val presentNames: List<String> = emptyList(),
    val realtimeStatus: RealtimeStatus? = null,
    /** Host `question` broadcast index (0-based), when received. */
    val broadcastQuestionIndex: Int? = null,
    val loading: Boolean = false,
    val loadError: Boolean = false,
    // -- Gameplay (Track V) --
    /** Snapshot questions in room order; null until loaded. */
    val questions: List<io.github.frxdwashere.knowly.core.model.Question>? =
        null,
    val questionsForRoomId: String? = null,
    val questionsLoading: Boolean = false,
    val questionsError: Boolean = false,
    /** In-flight gameplay action; controls disable while set. */
    val gameAction: LiveGameAction? = null,
    val gameError: Boolean = false,
    /** My given label per question index (display only). */
    val submittedGiven: Map<Int, String> = emptyMap(),
    val timedOutIndex: Int? = null,
)

/** Which create stage failed, so the copy can say so honestly. */
enum class LiveRoomCreateError {
    /** Picked deck has no raceable questions; nothing was sent. */
    NO_ELIGIBLE_QUESTIONS,

    /** Deck snapshot (share link) could not be saved; no room. */
    SNAPSHOT_FAILED,

    /** Snapshot saved but the room insert failed. */
    ROOM_FAILED,
}

data class LiveRoomsUiState(
    val gateOpen: Boolean = false,
    val rooms: List<LiveRoom> = emptyList(),
    val openRoom: LiveRoomDetailState? = null,
    val myAccountId: AccountId? = null,
    /** Local decks the host can pick from, with raceable counts. */
    val deckOptions: List<LiveRoomDeckOption> = emptyList(),
    val selectedDeckId: String? = null,
    val creating: Boolean = false,
    val createError: LiveRoomCreateError? = null,
    val loading: Boolean = false,
    val loadError: Boolean = false,
    val actionError: Boolean = false,
) {
    val selectedDeck: LiveRoomDeckOption?
        get() = deckOptions.firstOrNull { it.deckId == selectedDeckId }
}

data class LiveRoomsCallbacks(
    val onOpenRoom: (String) -> Unit = {},
    val onCloseRoom: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onRefreshRoom: () -> Unit = {},
    val onSelectDeck: (String) -> Unit = {},
    /** Question count chosen in the create form (web 5/10/15/20). */
    val onCreateRoom: (Int) -> Unit = {},
    val gameplay: LiveGameplayCallbacks = LiveGameplayCallbacks(),
)

private val LIVE_QUESTION_COUNT_OPTIONS = listOf(5, 10, 15, 20)

@Composable
fun LiveRoomsScreen(
    state: LiveRoomsUiState,
    callbacks: LiveRoomsCallbacks = LiveRoomsCallbacks(),
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.GutterCompact)
            .testTag("live_rooms_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        KnowlyPageHeader(
            title = stringResource(R.string.live_room_title),
            eyebrow = stringResource(R.string.live_room_eyebrow),
            description = stringResource(R.string.live_room_description),
        )

        if (!state.gateOpen) {
            KnowlyBanner(
                title = stringResource(R.string.live_room_gated_title),
                body = stringResource(R.string.live_room_gated_body),
                status = KnowlyStatus.Info,
                icon = KnowlyIcons.ShieldCheck,
                modifier = Modifier.testTag("live_room_gated_banner"),
            )
            return@Column
        }

        if (state.actionError) {
            KnowlyBanner(
                title = stringResource(R.string.live_room_error_title),
                body = stringResource(R.string.live_room_action_failed),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("live_room_action_error_banner"),
            )
        }

        val open = state.openRoom
        if (open != null) {
            LiveRoomDetail(
                detail = open,
                myAccountId = state.myAccountId,
                onBack = callbacks.onCloseRoom,
                onRefresh = callbacks.onRefreshRoom,
                gameplay = callbacks.gameplay,
            )
            return@Column
        }

        if (state.loading) {
            Text(
                text = stringResource(R.string.live_room_loading),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("live_room_loading"),
            )
        }

        if (state.loadError) {
            KnowlyBanner(
                title = stringResource(R.string.live_room_error_title),
                body = stringResource(R.string.live_room_error_body),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("live_room_error_banner"),
            )
            KnowlyButton(
                text = stringResource(R.string.live_room_retry),
                onClick = callbacks.onRetry,
                modifier = Modifier.testTag("live_room_retry_button"),
            )
        }

        // Join-by-code is NOT wired (unverified RPC ordering);
        // say so instead of rendering a form that cannot work.
        KnowlyBanner(
            title = stringResource(R.string.live_room_join_unavailable_title),
            body = stringResource(R.string.live_room_join_unavailable_body),
            status = KnowlyStatus.Info,
            icon = KnowlyIcons.Info,
            modifier = Modifier.testTag("live_room_join_unavailable_banner"),
        )

        CreateRoomSection(state, callbacks)

        if (state.rooms.isEmpty() && !state.loading && !state.loadError) {
            KnowlyEmptyState(
                title = stringResource(R.string.live_room_empty_title),
                body = stringResource(R.string.live_room_empty_body),
                icon = KnowlyIcons.Zap,
                modifier = Modifier.testTag("live_rooms_empty"),
            )
        }
        for (room in state.rooms) {
            LiveRoomCard(
                room = room,
                myAccountId = state.myAccountId,
                onOpen = { callbacks.onOpenRoom(room.id) },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CreateRoomSection(
    state: LiveRoomsUiState,
    callbacks: LiveRoomsCallbacks,
) {
    if (state.deckOptions.isEmpty()) {
        KnowlyBanner(
            title = stringResource(
                R.string.live_room_create_unavailable_title,
            ),
            body = stringResource(R.string.live_room_create_unavailable_body),
            status = KnowlyStatus.Info,
            icon = KnowlyIcons.Info,
            modifier = Modifier.testTag("live_room_create_unavailable_banner"),
        )
        return
    }
    var countIndex by remember { mutableIntStateOf(1) } // 10, web default
    val requestedCount = LIVE_QUESTION_COUNT_OPTIONS[countIndex]
    val selected = state.selectedDeck
    KnowlyCard(
        modifier = Modifier.testTag("live_room_create_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.live_room_create_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.live_room_create_pick_body),
            style = KnowlyTextStyles.Description,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.live_room_create_pick_deck),
            style = KnowlyTextStyles.Meta,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            for (option in state.deckOptions) {
                val isSelected = option.deckId == state.selectedDeckId
                KnowlyCard(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("live_room_deck_${option.deckId}"),
                    onClick = { callbacks.onSelectDeck(option.deckId) },
                    contentDescription = stringResource(
                        R.string.live_room_create_select_deck,
                        option.title,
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
                                R.plurals.live_room_raceable_count,
                                option.eligibleCount,
                                option.eligibleCount,
                            ),
                            selected = isSelected,
                        )
                        if (isSelected) {
                            KnowlyChip(
                                text = stringResource(
                                    R.string.live_room_create_selected,
                                ),
                                selected = true,
                            )
                        }
                        if (!option.canHost) {
                            KnowlyChip(
                                text = stringResource(
                                    R.string.live_room_create_cannot_race,
                                ),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.live_room_create_questions),
            style = KnowlyTextStyles.Meta,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        KnowlySegmented(
            options = LIVE_QUESTION_COUNT_OPTIONS.map { it.toString() },
            selectedIndex = countIndex,
            onSelect = { countIndex = it },
            modifier = Modifier.testTag("live_room_create_count"),
        )
        // Honest pool limits, before anything is sent: a deck
        // with no raceable questions cannot host, and a smaller
        // pool than the chosen count clamps the room (web
        // selectRoomQuestions), which the host should see first.
        when {
            selected == null -> Text(
                text = stringResource(R.string.live_room_create_pick_first),
                style = KnowlyTextStyles.Description,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag("live_room_create_pick_first"),
            )
            !selected.canHost -> Text(
                text = stringResource(
                    R.string.live_room_create_no_eligible,
                    selected.title,
                ),
                style = KnowlyTextStyles.Description,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag("live_room_create_no_eligible"),
            )
            selected.eligibleCount < requestedCount -> Text(
                text = stringResource(
                    R.string.live_room_create_clamped,
                    selected.eligibleCount,
                ),
                style = KnowlyTextStyles.Description,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag("live_room_create_clamped"),
            )
            else -> Unit
        }
        state.createError?.let { error ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyBanner(
                title = stringResource(R.string.live_room_error_title),
                body = stringResource(
                    when (error) {
                        LiveRoomCreateError.NO_ELIGIBLE_QUESTIONS ->
                            R.string.live_room_create_no_eligible_generic
                        LiveRoomCreateError.SNAPSHOT_FAILED ->
                            R.string.live_room_create_snapshot_failed
                        LiveRoomCreateError.ROOM_FAILED ->
                            R.string.live_room_create_room_failed
                    },
                ),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("live_room_create_error_banner"),
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (state.creating) {
                    R.string.live_room_creating
                } else {
                    R.string.live_room_create_button
                },
            ),
            onClick = { callbacks.onCreateRoom(requestedCount) },
            enabled = !state.creating && selected?.canHost == true,
            loading = state.creating,
            leadingIcon = KnowlyIcons.Plus,
            modifier = Modifier.testTag("live_room_create_button"),
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LiveRoomCard(
    room: LiveRoom,
    myAccountId: AccountId?,
    onOpen: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("live_room_${room.id}"),
        onClick = onOpen,
        contentDescription = stringResource(
            R.string.live_room_open,
            LiveRoomCodes.format(room.code),
        ),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = room.deckTitle.ifBlank {
                stringResource(
                    R.string.live_room_code_value,
                    LiveRoomCodes.format(room.code),
                )
            },
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(
                R.string.live_room_code_value,
                LiveRoomCodes.format(room.code),
            ),
            style = KnowlyTextStyles.MonoCount,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyChip(text = liveStatusLabel(room), selected = true)
            KnowlyChip(
                text = pluralStringResource(
                    R.plurals.live_room_question_count,
                    room.questionCount,
                    room.questionCount,
                ),
            )
            if (room.isHost(myAccountId)) {
                KnowlyChip(text = stringResource(R.string.live_room_host_chip))
            }
            liveDisplayQuestionNumber(room)?.let { number ->
                KnowlyChip(
                    text = stringResource(
                        R.string.live_room_question_progress,
                        number,
                        room.questionCount,
                    ),
                )
            }
        }
    }
}

@Composable
private fun liveStatusLabel(room: LiveRoom): String = when (room.status) {
    LiveRoomStatus.LOBBY -> stringResource(R.string.live_room_status_lobby)
    LiveRoomStatus.ACTIVE -> stringResource(R.string.live_room_status_active)
    LiveRoomStatus.FINISHED ->
        stringResource(R.string.live_room_status_finished)
    LiveRoomStatus.UNKNOWN -> stringResource(
        R.string.live_room_status_unknown,
        room.statusWire.ifBlank { "?" },
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LiveRoomDetail(
    detail: LiveRoomDetailState,
    myAccountId: AccountId?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    gameplay: LiveGameplayCallbacks = LiveGameplayCallbacks(),
) {
    val palette = LocalKnowlyPalette.current
    val room = detail.room
    KnowlyButton(
        text = stringResource(R.string.live_room_back),
        onClick = onBack,
        variant = KnowlyButtonVariant.Ghost,
        leadingIcon = KnowlyIcons.ArrowLeft,
        modifier = Modifier.testTag("live_room_back_button"),
    )

    if (detail.loadError) {
        KnowlyBanner(
            title = stringResource(R.string.live_room_detail_error_title),
            body = stringResource(R.string.live_room_detail_error_body),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("live_room_detail_error_banner"),
        )
        KnowlyButton(
            text = stringResource(R.string.live_room_retry),
            onClick = onRefresh,
            modifier = Modifier.testTag("live_room_detail_retry_button"),
        )
    }
    if (detail.loading) {
        Text(
            text = stringResource(R.string.live_room_loading),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("live_room_detail_loading"),
        )
    }

    // Lobby code panel (web live-lobby): big mono code, host, status.
    KnowlyCard(
        modifier = Modifier.testTag("live_room_detail_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        if (room.deckTitle.isNotBlank()) {
            Text(
                text = room.deckTitle,
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            text = stringResource(R.string.live_room_code_label),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        val codeDescription = stringResource(
            R.string.live_room_code_value,
            LiveRoomCodes.format(room.code),
        )
        Text(
            text = LiveRoomCodes.format(room.code),
            style = KnowlyTextStyles.KpiValue,
            modifier = Modifier
                .testTag("live_room_code")
                .semantics { contentDescription = codeDescription },
        )
        Text(
            text = stringResource(
                if (room.isHost(myAccountId)) {
                    R.string.live_room_host_you
                } else {
                    R.string.live_room_host_other
                },
            ),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyChip(text = liveStatusLabel(room), selected = true)
            KnowlyChip(
                text = pluralStringResource(
                    R.plurals.live_room_question_count,
                    room.questionCount,
                    room.questionCount,
                ),
            )
            liveDisplayQuestionNumber(room)?.let { number ->
                KnowlyChip(
                    text = stringResource(
                        R.string.live_room_question_progress,
                        number,
                        room.questionCount,
                    ),
                    modifier = Modifier.testTag("live_room_question_progress"),
                )
            }
            liveBroadcastAhead(room, detail.broadcastQuestionIndex)
                ?.let { ahead ->
                    KnowlyChip(
                        text = stringResource(
                            R.string.live_room_question_starting,
                            ahead + 1,
                        ),
                        modifier = Modifier
                            .testTag("live_room_question_starting"),
                    )
                }
        }
        when (room.status) {
            LiveRoomStatus.LOBBY -> Text(
                text = stringResource(R.string.live_room_lobby_waiting),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
            LiveRoomStatus.FINISHED -> Text(
                text = stringResource(R.string.live_room_finished_body),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
            else -> Unit
        }
    }

    // Realtime honesty: joined shows presence; anything else hides
    // it and offers REST refresh. Never stale, never guessed.
    when (detail.realtimeStatus) {
        RealtimeStatus.JOINED -> KnowlyBanner(
            title = stringResource(R.string.live_room_realtime_joined_title),
            body = if (detail.presentNames.isEmpty()) {
                stringResource(R.string.live_room_realtime_joined_body)
            } else {
                stringResource(
                    R.string.live_room_present_now,
                    detail.presentNames.joinToString(", "),
                )
            },
            status = KnowlyStatus.Success,
            icon = KnowlyIcons.CircleCheck,
            modifier = Modifier.testTag("live_room_realtime_joined_banner"),
        )
        RealtimeStatus.JOINING -> KnowlyBanner(
            title = stringResource(R.string.live_room_realtime_joining_title),
            body = stringResource(R.string.live_room_realtime_joining_body),
            status = KnowlyStatus.Info,
            icon = KnowlyIcons.Clock,
            modifier = Modifier.testTag("live_room_realtime_joining_banner"),
        )
        else -> {
            KnowlyBanner(
                title = stringResource(
                    R.string.live_room_realtime_unavailable_title,
                ),
                body = stringResource(
                    R.string.live_room_realtime_unavailable_body,
                ),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier
                    .testTag("live_room_realtime_unavailable_banner"),
            )
            KnowlyButton(
                text = stringResource(R.string.live_room_refresh),
                onClick = onRefresh,
                variant = KnowlyButtonVariant.Outline,
                leadingIcon = KnowlyIcons.RotateCcw,
                modifier = Modifier.testTag("live_room_refresh_button"),
            )
        }
    }

    LiveRoomGameplaySection(
        detail = detail,
        myAccountId = myAccountId,
        callbacks = gameplay,
    )

    KnowlySectionHeader(
        text = stringResource(
            if (room.status == LiveRoomStatus.FINISHED) {
                R.string.live_game_final_title
            } else {
                R.string.live_room_players_title
            },
        ),
    )
    if (detail.players.isEmpty() && !detail.loading) {
        KnowlyEmptyState(
            title = stringResource(R.string.live_room_players_empty_title),
            body = stringResource(R.string.live_room_players_empty_body),
            icon = KnowlyIcons.User,
            modifier = Modifier.testTag("live_room_players_empty"),
        )
        return
    }
    val rows = liveLeaderboard(
        detail.players,
        // Presence only counts when the channel actually joined.
        if (detail.realtimeStatus == RealtimeStatus.JOINED) {
            detail.presentUserIds
        } else {
            null
        },
    )
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        for (row in rows) {
            val player = row.player
            KnowlyCard(
                modifier = Modifier.testTag(
                    "live_room_player_${player.userId.value}",
                ),
                variant = KnowlyCardVariant.Flat,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "#${row.rank} ${player.displayName}",
                        style = KnowlyTextStyles.CardTitle,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(
                            R.string.live_room_player_score,
                            player.score,
                            player.correctCount,
                        ),
                        style = KnowlyTextStyles.MonoCount,
                        color = palette.mutedForeground,
                    )
                }
                FlowRow(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (player.userId == room.hostId) {
                        KnowlyChip(
                            text = stringResource(
                                R.string.live_room_host_chip,
                            ),
                        )
                    }
                    if (myAccountId != null && player.userId == myAccountId) {
                        KnowlyChip(
                            text = stringResource(R.string.live_room_you_chip),
                            selected = true,
                        )
                    }
                    if (room.status != LiveRoomStatus.LOBBY) {
                        KnowlyChip(
                            text = stringResource(
                                R.string.live_game_player_answered,
                                player.answers.size,
                                room.questionCount,
                            ),
                        )
                    }
                    when (row.presence) {
                        LivePlayerPresence.ONLINE -> KnowlyChip(
                            text = stringResource(
                                R.string.live_room_presence_online,
                            ),
                        )
                        LivePlayerPresence.AWAY -> KnowlyChip(
                            text = stringResource(
                                R.string.live_room_presence_away,
                            ),
                        )
                        LivePlayerPresence.LEFT -> KnowlyChip(
                            text = stringResource(
                                R.string.live_room_presence_left,
                            ),
                        )
                        // Unknown presence renders no chip at all.
                        LivePlayerPresence.UNKNOWN -> Unit
                    }
                }
            }
        }
    }
}

/**
 * Stateful live-room route: REST list/detail via [repository],
 * `room:<id>` realtime (presence + question broadcast + change
 * signals) via [realtime] when available. Realtime is an
 * enhancement only — join failure clears presence and the
 * [SocialRealtime] fallback refreshes over REST (immediate + poll).
 * [decks] are the host's local decks for the create picker;
 * hosting prepares the share-link snapshot from the picked deck
 * ([SocialRepository.hostLiveRoom]). Empty keeps the honest
 * create-unavailable state. Never calls join-by-code.
 */
@Composable
fun LiveRoomRoute(
    repository: SocialRepository?,
    realtime: SocialRealtime?,
    myAccountId: AccountId?,
    displayName: String,
    decks: List<Deck> = emptyList(),
    modifier: Modifier = Modifier,
    /**
     * Finished-room XP award (Track Y): app-layer session
     * recording callback, web `recordSession` parity. Called
     * once per finished room+player; true means this call
     * recorded it, and only then is the `live_room` activity
     * event logged (subject to [privacy]). Null = no local
     * library to record into, no award attempted.
     */
    onRecordLiveRoomSession: LiveRoomSessionRecorder? = null,
    privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
) {
    val scope = rememberCoroutineScope()
    val deckOptions = remember(decks) {
        decks.map { it.toLiveRoomDeckOption() }
    }
    var state by remember {
        mutableStateOf(
            LiveRoomsUiState(
                gateOpen = repository != null,
                myAccountId = myAccountId,
                deckOptions = deckOptions,
                // Default to the first deck that can actually
                // host; the picker still shows the choice and
                // every other deck stays one tap away.
                selectedDeckId = deckOptions
                    .firstOrNull { it.canHost }?.deckId
                    ?: deckOptions.firstOrNull()?.deckId,
            ),
        )
    }
    // Library edits while the route is open: refresh the picker,
    // keep the host's selection while that deck still exists.
    LaunchedEffect(deckOptions) {
        val selected = state.selectedDeckId
            ?.takeIf { id -> deckOptions.any { it.deckId == id } }
            ?: deckOptions.firstOrNull { it.canHost }?.deckId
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
            state = state.copy(rooms = repo.liveRooms(), loading = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = state.copy(loading = false, loadError = true)
        }
    }

    suspend fun loadDetail(roomId: String, silent: Boolean = false) {
        val repo = repository ?: return
        val existing = state.openRoom?.takeIf { it.room.id == roomId }
        if (!silent && existing == null) {
            // Placeholder from the list row so the detail opens
            // immediately; replaced by the fresh row on load.
            state.rooms.firstOrNull { it.id == roomId }?.let { room ->
                state = state.copy(
                    openRoom = LiveRoomDetailState(room = room, loading = true),
                )
            }
        }
        try {
            val room = repo.liveRoom(roomId)
            val players = repo.liveRoomPlayers(roomId)
            val current = state.openRoom
            if (current != null && current.room.id == roomId) {
                state = state.copy(
                    openRoom = current.copy(
                        room = room,
                        players = players,
                        loading = false,
                        loadError = false,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val current = state.openRoom
            if (current != null && current.room.id == roomId) {
                state = state.copy(
                    openRoom = current.copy(
                        loading = false,
                        loadError = true,
                    ),
                )
            }
        }
    }


    // -- Gameplay (Track V) route wiring. REST row is truth;
    // realtime broadcast only nudges loadDetail. --

    var roomHandle by remember {
        mutableStateOf<RoomRealtimeHandle?>(null)
    }

    fun updateDetail(transform: (LiveRoomDetailState) -> LiveRoomDetailState) {
        state.openRoom?.let { detail ->
            state = state.copy(openRoom = transform(detail))
        }
    }

    suspend fun loadQuestions(room: LiveRoom, force: Boolean = false) {
        val repo = repository ?: return
        val detail = state.openRoom?.takeIf { it.room.id == room.id }
            ?: return
        if (!force && detail.questionsForRoomId == room.id &&
            (detail.questions != null || detail.questionsError ||
                detail.questionsLoading)
        ) {
            return
        }
        updateDetail {
            it.copy(questionsLoading = true, questionsError = false)
        }
        try {
            val questions = repo.liveRoomQuestions(room)
            if (state.openRoom?.room?.id == room.id) {
                updateDetail {
                    it.copy(
                        questions = questions,
                        questionsForRoomId = room.id,
                        questionsLoading = false,
                        // Fewer than the room asks for cannot run
                        // fairly; surface it, never pad.
                        questionsError =
                            questions.size < room.questionCount,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state.openRoom?.room?.id == room.id) {
                updateDetail {
                    it.copy(
                        questions = null,
                        questionsForRoomId = room.id,
                        questionsLoading = false,
                        questionsError = true,
                    )
                }
            }
        }
    }

    suspend fun runGameAction(
        action: LiveGameAction,
        block: suspend (SocialRepository, LiveRoomDetailState) -> Unit,
    ) {
        val repo = repository ?: return
        val detail = state.openRoom ?: return
        if (detail.gameAction != null) return
        updateDetail { it.copy(gameAction = action, gameError = false) }
        try {
            block(repo, detail)
            updateDetail { it.copy(gameAction = null) }
        } catch (e: CancellationException) {
            updateDetail { it.copy(gameAction = null) }
            throw e
        } catch (e: Exception) {
            // Honest failure + REST truth: the room may have moved
            // on (host advanced, answer already stored, ...).
            updateDetail { it.copy(gameAction = null, gameError = true) }
            loadDetail(detail.room.id, silent = true)
        }
    }

    LaunchedEffect(repository) { loadList() }

    val openRoomId = state.openRoom?.room?.id
    DisposableEffect(realtime, openRoomId, myAccountId) {
        val rt = realtime
        if (rt == null || openRoomId == null || myAccountId == null) {
            // No realtime: detail shows the unavailable state and
            // REST refresh; presence stays hidden.
            if (openRoomId != null) {
                state.openRoom?.let { detail ->
                    state = state.copy(
                        openRoom = detail.copy(
                            realtimeStatus = null,
                            presentUserIds = null,
                            presentNames = emptyList(),
                        ),
                    )
                }
            }
            onDispose { }
        } else {
            val handle = rt.room(
                roomId = openRoomId,
                me = myAccountId,
                displayName = displayName,
                onChanged = { scope.launch { loadDetail(openRoomId, silent = true) } },
                onPresence = { entries ->
                    state.openRoom?.let { detail ->
                        if (detail.room.id == openRoomId) {
                            state = state.copy(
                                openRoom = detail.copy(
                                    presentUserIds =
                                        entries.map { it.userId }.toSet(),
                                    presentNames = entries
                                        .filter { it.userId != myAccountId.value }
                                        .mapNotNull { it.displayName }
                                        .distinct(),
                                ),
                            )
                        }
                    }
                },
                onQuestion = { index ->
                    state.openRoom?.let { detail ->
                        if (detail.room.id == openRoomId) {
                            state = state.copy(
                                openRoom = detail.copy(
                                    broadcastQuestionIndex = index,
                                ),
                            )
                        }
                    }
                    // Broadcast is a nudge; the DB row is truth.
                    scope.launch { loadDetail(openRoomId, silent = true) }
                },
                onRefresh = { scope.launch { loadDetail(openRoomId, silent = true) } },
                onStatus = { status ->
                    state.openRoom?.let { detail ->
                        if (detail.room.id == openRoomId) {
                            state = state.copy(
                                openRoom = detail.copy(
                                    realtimeStatus = status,
                                    // Clear presence the moment the
                                    // channel is not joined: never
                                    // stale, never faked.
                                    presentUserIds =
                                        if (status == RealtimeStatus.JOINED) {
                                            detail.presentUserIds
                                        } else {
                                            null
                                        },
                                    presentNames =
                                        if (status == RealtimeStatus.JOINED) {
                                            detail.presentNames
                                        } else {
                                            emptyList()
                                        },
                                ),
                            )
                        }
                    }
                },
            )
            roomHandle = handle
            onDispose {
                if (roomHandle === handle) roomHandle = null
                handle.close()
            }
        }
    }

    val openRoom = state.openRoom?.room
    LaunchedEffect(openRoom?.id, openRoom?.deckSnapshotId) {
        openRoom?.let { loadQuestions(it) }
    }
    LaunchedEffect(openRoom?.id, openRoom?.status) {
        val repo = repository ?: return@LaunchedEffect
        val room = openRoom ?: return@LaunchedEffect
        if (room.status == LiveRoomStatus.FINISHED ||
            room.status == LiveRoomStatus.UNKNOWN
        ) {
            return@LaunchedEffect
        }
        while (true) {
            delay(LIVE_HEARTBEAT_INTERVAL_MS)
            // Web heartbeats fire-and-forget; a missed beat only
            // ages last_seen_at, it never blocks gameplay.
            runCatching { repo.heartbeatLiveRoom(room.id) }
        }
    }

    // Finished-room XP award (Track Y, web Item 65): when the
    // open room is finished and I answered something, record my
    // session through the app callback exactly once per
    // room+player (in-memory attempt guard here, persistent
    // guard + deterministic session id in the app layer), then
    // log the one `live_room` activity event. Feed failure never
    // un-records the XP; a recorder failure leaves the attempt
    // unmarked so a later refresh can retry.
    val awardAttempts = remember { mutableSetOf<String>() }
    val openDetail = state.openRoom
    LaunchedEffect(
        openDetail?.room?.id,
        openDetail?.room?.status,
        openDetail?.players,
        myAccountId,
        onRecordLiveRoomSession,
    ) {
        val repo = repository ?: return@LaunchedEffect
        val recorder = onRecordLiveRoomSession ?: return@LaunchedEffect
        val detail = openDetail ?: return@LaunchedEffect
        val award = liveRoomXpAward(detail.room, detail.players, myAccountId)
            ?: return@LaunchedEffect
        if (!awardAttempts.add(award.awardKey)) return@LaunchedEffect
        val recorded = try {
            recorder(award)
        } catch (e: CancellationException) {
            awardAttempts.remove(award.awardKey)
            throw e
        } catch (e: Exception) {
            awardAttempts.remove(award.awardKey)
            false
        }
        if (recorded) {
            // Exactly one feed event, only for a fresh recording;
            // privacy opt-out inside logActivityEvent writes
            // nothing. Failure is non-fatal (web parity).
            try {
                repo.logActivityEvent(award.activityEvent(), privacy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // XP is already recorded; the feed is best-effort.
            }
        }
    }

    LiveRoomsScreen(
        state = state,
        callbacks = LiveRoomsCallbacks(
            onOpenRoom = { roomId ->
                scope.launch { loadDetail(roomId) }
            },
            onCloseRoom = {
                state = state.copy(openRoom = null)
                scope.launch { loadList(silent = true) }
            },
            onRetry = { scope.launch { loadList() } },
            onRefreshRoom = {
                openRoomId?.let { roomId ->
                    scope.launch {
                        loadDetail(roomId)
                        state.openRoom?.room?.let {
                            loadQuestions(it, force = true)
                        }
                    }
                }
            },
            onSelectDeck = { deckId ->
                state = state.copy(
                    selectedDeckId = deckId,
                    createError = null,
                )
            },
            onCreateRoom = { questionCount ->
                val repo = repository
                val deck = decks.firstOrNull {
                    it.id.value == state.selectedDeckId
                }
                when {
                    repo == null -> Unit
                    deck == null ||
                        liveRoomEligibleQuestions(deck).isEmpty() ->
                        state = state.copy(
                            createError =
                                LiveRoomCreateError.NO_ELIGIBLE_QUESTIONS,
                        )
                    else -> {
                        state = state.copy(
                            creating = true,
                            createError = null,
                            actionError = false,
                        )
                        scope.launch {
                            try {
                                val room = repo.hostLiveRoom(
                                    deck = deck,
                                    questionCount = questionCount,
                                    seed = java.util.UUID.randomUUID()
                                        .toString(),
                                    displayName = displayName,
                                )
                                state = state.copy(
                                    creating = false,
                                    rooms = listOf(room) + state.rooms
                                        .filter { it.id != room.id },
                                )
                                loadDetail(room.id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: LiveRoomSnapshotException) {
                                state = state.copy(
                                    creating = false,
                                    createError =
                                        LiveRoomCreateError.SNAPSHOT_FAILED,
                                )
                            } catch (e: Exception) {
                                state = state.copy(
                                    creating = false,
                                    createError =
                                        LiveRoomCreateError.ROOM_FAILED,
                                )
                            }
                        }
                    }
                }
            },
            gameplay = LiveGameplayCallbacks(
                onStart = {
                    scope.launch {
                        runGameAction(LiveGameAction.START) { repo, detail ->
                            val room = repo.startLiveRoom(detail.room.id)
                            updateDetail { it.copy(room = room) }
                            loadDetail(room.id, silent = true)
                        }
                    }
                },
                onAdvance = {
                    scope.launch {
                        runGameAction(LiveGameAction.ADVANCE) { repo, detail ->
                            val room = repo.advanceLiveRoom(detail.room.id)
                            updateDetail { it.copy(room = room) }
                            // Instant nudge; DB row stays truth.
                            roomHandle?.broadcastQuestion(
                                room.currentQuestionIndex,
                            )
                            loadDetail(room.id, silent = true)
                        }
                    }
                },
                onFinish = {
                    scope.launch {
                        runGameAction(LiveGameAction.FINISH) { repo, detail ->
                            val room = repo.finishLiveRoom(detail.room.id)
                            updateDetail { it.copy(room = room) }
                            loadDetail(room.id, silent = true)
                        }
                    }
                },
                onLeave = {
                    scope.launch {
                        var left = false
                        runGameAction(LiveGameAction.LEAVE) { repo, detail ->
                            repo.leaveLiveRoom(detail.room.id)
                            left = true
                        }
                        if (left) {
                            state = state.copy(openRoom = null)
                            loadList(silent = true)
                        }
                    }
                },
                onSubmitAnswer = { submission, given, elapsed, timedOut ->
                    val detail = state.openRoom
                    val question = detail?.questions
                        ?.getOrNull(detail.room.currentQuestionIndex)
                    val mine = detail?.players?.firstOrNull {
                        it.userId == myAccountId
                    }
                    if (detail != null && question != null &&
                        detail.gameAction == null &&
                        mine?.hasAnswered(
                            detail.room.currentQuestionIndex,
                        ) != true
                    ) {
                        val index = detail.room.currentQuestionIndex
                        val correct = !timedOut &&
                            liveGradeAnswer(question, submission)
                        scope.launch {
                            runGameAction(LiveGameAction.SUBMIT) { repo, d ->
                                val player = repo.submitLiveRoomAnswer(
                                    roomId = d.room.id,
                                    answer = LiveRoomAnswer(
                                        questionIndex = index,
                                        correct = correct,
                                        timeMs = elapsed,
                                    ),
                                )
                                updateDetail {
                                    it.copy(
                                        players = it.players.map { p ->
                                            if (p.userId == player.userId) {
                                                player
                                            } else {
                                                p
                                            }
                                        },
                                        submittedGiven =
                                            it.submittedGiven +
                                                (index to given),
                                        timedOutIndex = if (timedOut) {
                                            index
                                        } else {
                                            it.timedOutIndex
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            ),
        ),
        modifier = modifier,
    )
}
