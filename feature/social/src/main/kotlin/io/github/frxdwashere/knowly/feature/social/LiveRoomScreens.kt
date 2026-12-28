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
import kotlinx.coroutines.CancellationException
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
 * - Create form only when the caller supplies a prepared deck
 *   snapshot ([LiveRoomsUiState.createDeckTitle] non-null): the
 *   transport can create, but Android cannot build the share-link
 *   deck snapshot a playable room needs yet.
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
)

data class LiveRoomsUiState(
    val gateOpen: Boolean = false,
    val rooms: List<LiveRoom> = emptyList(),
    val openRoom: LiveRoomDetailState? = null,
    val myAccountId: AccountId? = null,
    /** Non-null only with a prepared deck snapshot ready to host. */
    val createDeckTitle: String? = null,
    val creating: Boolean = false,
    val loading: Boolean = false,
    val loadError: Boolean = false,
    val actionError: Boolean = false,
)

data class LiveRoomsCallbacks(
    val onOpenRoom: (String) -> Unit = {},
    val onCloseRoom: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onRefreshRoom: () -> Unit = {},
    /** Question count chosen in the create form (web 5/10/15/20). */
    val onCreateRoom: (Int) -> Unit = {},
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
private fun CreateRoomSection(
    state: LiveRoomsUiState,
    callbacks: LiveRoomsCallbacks,
) {
    val deckTitle = state.createDeckTitle
    if (deckTitle == null) {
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
            text = stringResource(R.string.live_room_create_body, deckTitle),
            style = KnowlyTextStyles.Description,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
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
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (state.creating) {
                    R.string.live_room_creating
                } else {
                    R.string.live_room_create_button
                },
            ),
            onClick = {
                callbacks.onCreateRoom(
                    LIVE_QUESTION_COUNT_OPTIONS[countIndex],
                )
            },
            enabled = !state.creating,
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

    KnowlySectionHeader(
        text = stringResource(R.string.live_room_players_title),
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
 * [createDeckSnapshotId]/[createDeckTitle] are supplied by the
 * caller only when a real deck snapshot exists; null keeps the
 * honest create-unavailable state. Never calls join-by-code.
 */
@Composable
fun LiveRoomRoute(
    repository: SocialRepository?,
    realtime: SocialRealtime?,
    myAccountId: AccountId?,
    displayName: String,
    createDeckSnapshotId: String? = null,
    createDeckTitle: String? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var state by remember {
        mutableStateOf(
            LiveRoomsUiState(
                gateOpen = repository != null,
                myAccountId = myAccountId,
                createDeckTitle = createDeckTitle
                    ?.takeIf { createDeckSnapshotId != null },
            ),
        )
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
            onDispose { handle.close() }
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
                openRoomId?.let { scope.launch { loadDetail(it) } }
            },
            onCreateRoom = { questionCount ->
                val repo = repository
                val snapshotId = createDeckSnapshotId
                if (repo != null && snapshotId != null) {
                    state = state.copy(creating = true, actionError = false)
                    scope.launch {
                        try {
                            val room = repo.createLiveRoom(
                                deckSnapshotId = snapshotId,
                                deckTitle = createDeckTitle.orEmpty(),
                                questionCount = questionCount,
                                seed = java.util.UUID.randomUUID().toString(),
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
                        } catch (e: Exception) {
                            state = state.copy(
                                creating = false,
                                actionError = true,
                            )
                        }
                    }
                }
            },
        ),
        modifier = modifier,
    )
}
