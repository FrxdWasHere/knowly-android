package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.AccountId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Study-room surfaces (Track AB), state-hoisted like
 * [LiveRoomsScreen]. Web parity (`study-rooms-hub.tsx` +
 * `study-room-pane.tsx`): create (title + focus length), join by
 * 6-char code, open-room list, then the room itself — shared
 * Pomodoro timer from the one server timestamp, "what are you
 * studying", member list with heartbeat presence, host-away
 * claim, leave (host hands over) / close (host only).
 *
 * There is deliberately NO chat in the room: web study rooms have
 * no messages; chat is the separate DM/group surface.
 *
 * Presence honesty: "Online now" renders only from a joined
 * realtime presence set ([StudyRoomDetailState.presentUserIds]
 * non-null); otherwise members show Here/Away from the
 * `last_seen` heartbeat alone. Bound Edition components only;
 * every control ≥48dp; status is never colour-only.
 */
data class StudyRoomDetailState(
    val room: StudyRoom,
    val members: List<StudyRoomMember> = emptyList(),
    /** Null = realtime not joined, online-now unknown (hidden). */
    val presentUserIds: Set<String>? = null,
    val realtimeStatus: RealtimeStatus? = null,
    val loading: Boolean = false,
    val loadError: Boolean = false,
    /** In-flight room action; controls disable while set. */
    val actionBusy: Boolean = false,
    val actionError: Boolean = false,
    val studyingSaving: Boolean = false,
)

/** Why a join failed, so the copy can say so honestly (web). */
enum class StudyRoomJoinError { INVALID, NOT_FOUND, FULL, FAILED }

data class StudyRoomsUiState(
    val gateOpen: Boolean = false,
    val rooms: List<StudyRoom> = emptyList(),
    val openRoom: StudyRoomDetailState? = null,
    val myAccountId: AccountId? = null,
    val loading: Boolean = false,
    val loadError: Boolean = false,
    val creating: Boolean = false,
    val joining: Boolean = false,
    val joinError: StudyRoomJoinError? = null,
    val actionError: Boolean = false,
)

data class StudyRoomsCallbacks(
    val onCreateRoom: (title: String, focusMinutes: Int) -> Unit =
        { _, _ -> },
    val onJoinByCode: (String) -> Unit = {},
    /** List row tapped: join by its code (idempotent, web hub). */
    val onJoinListedRoom: (StudyRoom) -> Unit = {},
    val onBack: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onRefreshRoom: () -> Unit = {},
    val onStartFocus: () -> Unit = {},
    val onSaveStudying: (String) -> Unit = {},
    val onLeaveRoom: () -> Unit = {},
    val onCloseRoom: () -> Unit = {},
    val onClaimHost: () -> Unit = {},
)

@Composable
fun StudyRoomsScreen(
    state: StudyRoomsUiState,
    callbacks: StudyRoomsCallbacks = StudyRoomsCallbacks(),
    modifier: Modifier = Modifier,
    /** Clock for timer/away rendering; the route ticks it 1s. */
    nowMs: Long = System.currentTimeMillis(),
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.GutterCompact)
            .testTag("study_rooms_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        KnowlyPageHeader(
            title = stringResource(R.string.study_room_title),
            eyebrow = stringResource(R.string.study_room_eyebrow),
            description = stringResource(R.string.study_room_description),
        )

        if (!state.gateOpen) {
            KnowlyBanner(
                title = stringResource(R.string.study_room_gated_title),
                body = stringResource(R.string.study_room_gated_body),
                status = KnowlyStatus.Info,
                icon = KnowlyIcons.ShieldCheck,
                modifier = Modifier.testTag("study_room_gated_banner"),
            )
            return@Column
        }

        val detail = state.openRoom
        if (detail != null) {
            StudyRoomDetail(
                detail = detail,
                myAccountId = state.myAccountId,
                callbacks = callbacks,
                nowMs = nowMs,
            )
            return@Column
        }

        if (state.actionError) {
            KnowlyBanner(
                title = stringResource(R.string.study_room_error_title),
                body = stringResource(R.string.study_room_action_failed),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("study_room_action_error_banner"),
            )
        }
        if (state.loading) {
            Text(
                text = stringResource(R.string.study_room_loading),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("study_room_loading"),
            )
        }
        if (state.loadError) {
            KnowlyBanner(
                title = stringResource(R.string.study_room_error_title),
                body = stringResource(R.string.study_room_error_body),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("study_room_error_banner"),
            )
            KnowlyButton(
                text = stringResource(R.string.study_room_retry),
                onClick = callbacks.onRetry,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("study_room_retry_button"),
            )
        }

        CreateStudyRoomCard(
            creating = state.creating,
            onCreate = callbacks.onCreateRoom,
        )
        JoinStudyRoomCard(
            joining = state.joining,
            joinError = state.joinError,
            onJoin = callbacks.onJoinByCode,
        )

        KnowlySectionHeader(
            text = stringResource(
                R.string.study_room_open_title, state.rooms.size,
            ),
        )
        if (state.rooms.isEmpty()) {
            if (!state.loading && !state.loadError) {
                KnowlyEmptyState(
                    title = stringResource(R.string.study_room_open_title, 0),
                    body = stringResource(R.string.study_room_open_empty),
                    icon = KnowlyIcons.BookOpen,
                    modifier = Modifier.testTag("study_rooms_empty"),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                for (room in state.rooms) {
                    OpenStudyRoomRow(
                        room = room,
                        joining = state.joining,
                        onJoin = { callbacks.onJoinListedRoom(room) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateStudyRoomCard(
    creating: Boolean,
    onCreate: (String, Int) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var title by remember { mutableStateOf("") }
    var focusMinutes by remember { mutableIntStateOf(25) }
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("study_room_create_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.study_room_create_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.study_room_create_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyTextField(
            value = title,
            onValueChange = { title = it.take(STUDY_ROOM_TITLE_MAX_LENGTH) },
            label = stringResource(R.string.study_room_create_name_label),
            placeholder = stringResource(
                R.string.study_room_create_name_placeholder,
            ),
            enabled = !creating,
            fieldTestTag = "study_room_title_field",
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.study_room_create_focus_label),
            style = KnowlyTextStyles.Description,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        ) {
            for (minutes in STUDY_FOCUS_OPTIONS) {
                KnowlyChip(
                    text = pluralStringResource(
                        R.plurals.study_room_focus_minutes_option,
                        minutes, minutes,
                    ),
                    selected = minutes == focusMinutes,
                    enabled = !creating,
                    onClick = { focusMinutes = minutes },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("study_room_focus_$minutes"),
                )
            }
        }
        Text(
            text = stringResource(R.string.study_room_create_focus_hint),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (creating) {
                    R.string.study_room_creating
                } else {
                    R.string.study_room_create_button
                },
            ),
            onClick = { onCreate(title.trim(), focusMinutes) },
            enabled = !creating && title.isNotBlank(),
            loading = creating,
            leadingIcon = KnowlyIcons.Plus,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("study_room_create_button"),
        )
    }
}

@Composable
private fun JoinStudyRoomCard(
    joining: Boolean,
    joinError: StudyRoomJoinError?,
    onJoin: (String) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var code by remember { mutableStateOf("") }
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("study_room_join_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.study_room_join_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.study_room_join_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyTextField(
            value = code,
            onValueChange = { code = it.take(7) },
            label = stringResource(R.string.study_room_join_label),
            placeholder = stringResource(R.string.study_room_join_placeholder),
            supportingText = stringResource(R.string.study_room_join_hint),
            errorText = joinError?.let { error ->
                stringResource(
                    when (error) {
                        StudyRoomJoinError.INVALID ->
                            R.string.study_room_join_invalid
                        StudyRoomJoinError.NOT_FOUND ->
                            R.string.study_room_join_not_found
                        StudyRoomJoinError.FULL ->
                            R.string.study_room_join_full
                        StudyRoomJoinError.FAILED ->
                            R.string.study_room_action_failed
                    },
                )
            },
            enabled = !joining,
            fieldTestTag = "study_room_code_field",
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (joining) {
                    R.string.study_room_joining
                } else {
                    R.string.study_room_join_button
                },
            ),
            onClick = { onJoin(code) },
            enabled = !joining && code.isNotBlank(),
            loading = joining,
            variant = KnowlyButtonVariant.Secondary,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("study_room_join_button"),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenStudyRoomRow(
    room: StudyRoom,
    joining: Boolean,
    onJoin: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("study_room_${room.id}"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = room.title,
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(
                R.string.study_room_code_value,
                LiveRoomCodes.format(room.code),
            ) + " · " + stringResource(
                R.string.study_room_focus_length, room.focusMinutes,
            ),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyChip(
                text = stringResource(
                    if (room.focusStartedAtEpochMs != null) {
                        R.string.study_room_focus_running
                    } else {
                        R.string.study_room_focus_not_started
                    },
                ),
                selected = room.focusStartedAtEpochMs != null,
            )
            KnowlyButton(
                text = stringResource(R.string.study_room_join_list_button),
                onClick = onJoin,
                enabled = !joining,
                variant = KnowlyButtonVariant.Secondary,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("study_room_join_${room.id}"),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudyRoomDetail(
    detail: StudyRoomDetailState,
    myAccountId: AccountId?,
    callbacks: StudyRoomsCallbacks,
    nowMs: Long,
) {
    val palette = LocalKnowlyPalette.current
    val room = detail.room
    val isHost = room.isHost(myAccountId)
    val members = sortStudyRoomMembers(detail.members, nowMs)
    val myRow = detail.members.firstOrNull { it.userId == myAccountId }
    val cycle = focusCycleState(room, nowMs)
    // Item 75: crashed host — say who hosting passes to and let
    // that person claim it so the room never freezes.
    val hostRow = detail.members.firstOrNull { it.userId == room.hostId }
    val hostAway = room.isOpen && !isHost &&
        (hostRow == null || hostRow.isAway(nowMs))
    val nextHostId = pickClaimableStudyHost(detail.members, room.hostId, nowMs)

    KnowlyButton(
        text = stringResource(R.string.study_room_back),
        onClick = callbacks.onBack,
        variant = KnowlyButtonVariant.Ghost,
        leadingIcon = KnowlyIcons.ArrowLeft,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("study_room_back_button"),
    )

    if (detail.loadError) {
        KnowlyBanner(
            title = stringResource(R.string.study_room_detail_error_title),
            body = stringResource(R.string.study_room_detail_error_body),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("study_room_detail_error_banner"),
        )
        KnowlyButton(
            text = stringResource(R.string.study_room_refresh),
            onClick = callbacks.onRefreshRoom,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("study_room_refresh_button"),
        )
        return
    }
    if (detail.loading && detail.members.isEmpty()) {
        Text(
            text = stringResource(R.string.study_room_loading),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("study_room_detail_loading"),
        )
    }

    Text(
        text = room.title,
        style = KnowlyTextStyles.CardTitle,
        modifier = Modifier
            .semantics { heading() }
            .testTag("study_room_detail_title"),
    )
    Text(
        text = stringResource(
            R.string.study_room_detail_meta,
            LiveRoomCodes.format(room.code), room.focusMinutes,
        ),
        style = KnowlyTextStyles.Meta,
        color = palette.mutedForeground,
    )
    Text(
        text = stringResource(
            if (isHost) {
                R.string.study_room_host_you_meta
            } else {
                R.string.study_room_host_other_meta
            },
        ),
        style = KnowlyTextStyles.Meta,
        color = palette.mutedForeground,
    )

    if (!room.isOpen) {
        KnowlyBanner(
            title = stringResource(R.string.study_room_closed_title),
            body = stringResource(R.string.study_room_closed_body),
            status = KnowlyStatus.Info,
            icon = KnowlyIcons.Info,
            modifier = Modifier.testTag("study_room_closed_banner"),
        )
        return
    }

    if (detail.actionError) {
        KnowlyBanner(
            title = stringResource(R.string.study_room_error_title),
            body = stringResource(R.string.study_room_action_failed),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("study_room_detail_action_error"),
        )
    }

    when (detail.realtimeStatus) {
        RealtimeStatus.JOINED -> KnowlyBanner(
            title = stringResource(R.string.study_room_realtime_joined_title),
            body = stringResource(R.string.study_room_realtime_joined_body),
            status = KnowlyStatus.Success,
            icon = KnowlyIcons.CircleCheck,
            modifier = Modifier.testTag("study_room_realtime_joined"),
        )
        RealtimeStatus.JOINING -> KnowlyBanner(
            title = stringResource(R.string.study_room_realtime_joining_title),
            body = stringResource(R.string.study_room_realtime_joining_body),
            status = KnowlyStatus.Info,
            icon = KnowlyIcons.Info,
            modifier = Modifier.testTag("study_room_realtime_joining"),
        )
        RealtimeStatus.UNAVAILABLE, RealtimeStatus.CLOSED -> KnowlyBanner(
            title = stringResource(
                R.string.study_room_realtime_unavailable_title,
            ),
            body = stringResource(
                R.string.study_room_realtime_unavailable_body,
            ),
            status = KnowlyStatus.Warning,
            icon = KnowlyIcons.WifiOff,
            modifier = Modifier.testTag("study_room_realtime_unavailable"),
        )
        null -> Unit
    }

    if (hostAway && nextHostId != null) {
        val nextName = detail.members
            .firstOrNull { it.userId == nextHostId }?.displayName
            ?: stringResource(R.string.study_room_host_away_you)
        KnowlyCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("study_room_host_away_card"),
            variant = KnowlyCardVariant.Flat,
        ) {
            Text(
                text = stringResource(
                    R.string.study_room_host_away,
                    if (nextHostId == myAccountId) {
                        stringResource(R.string.study_room_host_away_you)
                    } else {
                        nextName
                    },
                ),
                style = KnowlyTextStyles.Description,
            )
            if (nextHostId == myAccountId) {
                Spacer(Modifier.height(KnowlySpacing.Xs))
                KnowlyButton(
                    text = stringResource(R.string.study_room_claim_button),
                    onClick = callbacks.onClaimHost,
                    enabled = !detail.actionBusy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("study_room_claim_button"),
                )
            }
        }
    }

    // Shared focus timer.
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("study_room_timer_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.study_room_timer_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { heading() },
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        when {
            cycle == null -> {
                Text(
                    text = stringResource(R.string.study_room_timer_idle_body),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                TimerCountdown("${room.focusMinutes}:00")
                if (isHost) {
                    KnowlyButton(
                        text = stringResource(
                            R.string.study_room_timer_start,
                            room.focusMinutes,
                        ),
                        onClick = callbacks.onStartFocus,
                        enabled = !detail.actionBusy,
                        leadingIcon = KnowlyIcons.Play,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("study_room_timer_start_button"),
                    )
                } else {
                    Text(
                        text = stringResource(
                            R.string.study_room_timer_waiting,
                        ),
                        style = KnowlyTextStyles.Description,
                        color = palette.mutedForeground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            cycle.phase == FocusCyclePhase.FOCUS -> {
                Text(
                    text = stringResource(
                        R.string.study_room_timer_focus_body,
                        cycle.cycleIndex + 1,
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                TimerCountdown(formatFocusRemaining(cycle.remainingMs))
                TimerProgress(cycle.progress)
                Text(
                    text = stringResource(
                        R.string.study_room_timer_block_meta,
                        room.focusMinutes,
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isHost) {
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    KnowlyButton(
                        text = stringResource(
                            R.string.study_room_timer_restart,
                        ),
                        onClick = callbacks.onStartFocus,
                        enabled = !detail.actionBusy,
                        variant = KnowlyButtonVariant.Secondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("study_room_timer_restart_button"),
                    )
                }
            }
            else -> {
                Text(
                    text = stringResource(
                        R.string.study_room_timer_break_body,
                        cycle.cycleIndex + 2,
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                TimerCountdown(formatFocusRemaining(cycle.remainingMs))
                TimerProgress(cycle.progress)
                Text(
                    text = stringResource(
                        R.string.study_room_timer_break_meta,
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // What I am studying.
    var studyingDraft by remember(room.id, myRow?.studying) {
        mutableStateOf(myRow?.studying.orEmpty())
    }
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("study_room_studying_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.study_room_studying_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.study_room_studying_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyTextField(
            value = studyingDraft,
            onValueChange = { studyingDraft = it.take(STUDYING_MAX_LENGTH) },
            label = stringResource(R.string.study_room_studying_label),
            placeholder = stringResource(
                R.string.study_room_studying_placeholder,
            ),
            supportingText = stringResource(
                R.string.study_room_studying_count, studyingDraft.length,
            ),
            enabled = !detail.studyingSaving,
            fieldTestTag = "study_room_studying_field",
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (detail.studyingSaving) {
                    R.string.study_room_studying_saving
                } else {
                    R.string.study_room_studying_save
                },
            ),
            onClick = { callbacks.onSaveStudying(studyingDraft) },
            enabled = !detail.studyingSaving &&
                studyingDraft != myRow?.studying.orEmpty(),
            loading = detail.studyingSaving,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("study_room_studying_save_button"),
        )
    }

    // Members + presence.
    KnowlySectionHeader(
        text = stringResource(
            R.string.study_room_members_title, members.size,
        ),
    )
    if (members.isEmpty()) {
        KnowlyEmptyState(
            title = stringResource(R.string.study_room_members_title, 0),
            body = stringResource(
                R.string.study_room_members_empty,
                LiveRoomCodes.format(room.code),
            ),
            icon = KnowlyIcons.User,
            modifier = Modifier.testTag("study_room_members_empty"),
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            for (member in members) {
                StudyRoomMemberRow(
                    member = member,
                    isMe = member.userId == myAccountId,
                    isHost = member.userId == room.hostId,
                    away = member.isAway(nowMs),
                    onlineNow = detail.presentUserIds
                        ?.contains(member.userId.value) == true,
                )
            }
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
    ) {
        KnowlyButton(
            text = stringResource(R.string.study_room_refresh),
            onClick = callbacks.onRefreshRoom,
            variant = KnowlyButtonVariant.Outline,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("study_room_refresh_button"),
        )
        if (isHost) {
            KnowlyButton(
                text = stringResource(R.string.study_room_close_button),
                onClick = callbacks.onCloseRoom,
                enabled = !detail.actionBusy,
                variant = KnowlyButtonVariant.Secondary,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("study_room_close_button"),
            )
        }
        KnowlyButton(
            text = stringResource(R.string.study_room_leave_button),
            onClick = callbacks.onLeaveRoom,
            enabled = !detail.actionBusy,
            variant = KnowlyButtonVariant.Secondary,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("study_room_leave_button"),
        )
    }
}

@Composable
private fun TimerCountdown(text: String) {
    Text(
        text = text,
        style = KnowlyTextStyles.KpiValue,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = KnowlySpacing.Sm)
            .testTag("study_room_timer_countdown"),
    )
}

@Composable
private fun TimerProgress(progress: Float) {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(palette.surface2)
            .testTag("study_room_timer_progress"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(8.dp)
                .background(palette.primary),
        )
    }
    Spacer(Modifier.height(KnowlySpacing.Xs))
}

@Composable
private fun StudyRoomMemberRow(
    member: StudyRoomMember,
    isMe: Boolean,
    isHost: Boolean,
    away: Boolean,
    onlineNow: Boolean,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("study_room_member_${member.userId.value}"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        if (away) palette.mutedForeground else palette.success,
                    ),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        when {
                            isMe && isHost ->
                                R.string.study_room_member_you_host
                            isMe -> R.string.study_room_member_you
                            isHost -> R.string.study_room_member_host
                            else -> R.string.study_room_member_you
                        },
                        member.displayName,
                    ).let { label ->
                        // Non-host, non-me rows show the bare name;
                        // the (you)/host suffixes are the only ones.
                        if (!isMe && !isHost) member.displayName else label
                    },
                    style = KnowlyTextStyles.CardTitle,
                )
                Text(
                    text = member.studyingOrNull
                        ?: stringResource(R.string.study_room_studying_default),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
            }
            KnowlyChip(
                text = stringResource(
                    when {
                        away -> R.string.study_room_presence_away
                        onlineNow -> R.string.study_room_presence_online
                        else -> R.string.study_room_presence_here
                    },
                ),
                selected = !away,
            )
        }
    }
}

/**
 * Stateful study-room route: REST hub/detail via [repository],
 * `study-room:<id>` realtime (room/member changes + presence) via
 * [realtime] when available. Realtime is an enhancement only —
 * join failure clears presence and [SocialRealtime] fallback
 * refreshes over REST (immediate + poll). While a room is open:
 * 60s heartbeat, 1s timer tick. Leaving/closing returns to the
 * hub; the recap activity event is the repository's job.
 */
@Composable
fun StudyRoomRoute(
    repository: SocialRepository?,
    realtime: SocialRealtime?,
    myAccountId: AccountId?,
    displayName: String,
    modifier: Modifier = Modifier,
    privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
) {
    val scope = rememberCoroutineScope()
    var state by remember {
        mutableStateOf(
            StudyRoomsUiState(
                gateOpen = repository != null,
                myAccountId = myAccountId,
            ),
        )
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    fun updateDetail(transform: (StudyRoomDetailState) -> StudyRoomDetailState) {
        state.openRoom?.let { detail ->
            state = state.copy(openRoom = transform(detail))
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
            state = state.copy(rooms = repo.openStudyRooms(), loading = false)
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
            state.rooms.firstOrNull { it.id == roomId }?.let { room ->
                state = state.copy(
                    openRoom = StudyRoomDetailState(room = room, loading = true),
                )
            }
        }
        try {
            val room = repo.studyRoom(roomId)
            val members = repo.studyRoomMembers(roomId)
            val current = state.openRoom
            if (current != null && current.room.id == roomId) {
                state = state.copy(
                    openRoom = current.copy(
                        room = room.copy(
                            memberIds = members.map { it.userId },
                        ),
                        members = members,
                        loading = false,
                        loadError = false,
                    ),
                )
            } else if (existing == null && state.openRoom == null) {
                // Joined/created straight into the room.
                state = state.copy(
                    openRoom = StudyRoomDetailState(
                        room = room.copy(
                            memberIds = members.map { it.userId },
                        ),
                        members = members,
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
            } else {
                state = state.copy(actionError = true)
            }
        }
    }

    suspend fun runRoomAction(
        block: suspend (SocialRepository, StudyRoomDetailState) -> Unit,
    ): Boolean {
        val repo = repository ?: return false
        val detail = state.openRoom ?: return false
        if (detail.actionBusy) return false
        updateDetail { it.copy(actionBusy = true, actionError = false) }
        return try {
            block(repo, detail)
            updateDetail { it.copy(actionBusy = false) }
            true
        } catch (e: CancellationException) {
            updateDetail { it.copy(actionBusy = false) }
            throw e
        } catch (e: Exception) {
            updateDetail { it.copy(actionBusy = false, actionError = true) }
            loadDetail(detail.room.id, silent = true)
            false
        }
    }

    LaunchedEffect(repository) { loadList() }

    val openRoomId = state.openRoom?.room?.id
    DisposableEffect(realtime, openRoomId, myAccountId) {
        val rt = realtime
        if (rt == null || openRoomId == null || myAccountId == null) {
            if (openRoomId != null) {
                updateDetail {
                    it.copy(
                        realtimeStatus = null,
                        presentUserIds = null,
                    )
                }
            }
            onDispose { }
        } else {
            val handle = rt.studyRoom(
                roomId = openRoomId,
                me = myAccountId,
                displayName = displayName,
                onChanged = {
                    scope.launch { loadDetail(openRoomId, silent = true) }
                },
                onPresence = { entries ->
                    if (state.openRoom?.room?.id == openRoomId) {
                        updateDetail {
                            it.copy(
                                presentUserIds =
                                    entries.map { e -> e.userId }.toSet(),
                            )
                        }
                    }
                },
                onRefresh = {
                    scope.launch { loadDetail(openRoomId, silent = true) }
                },
                onStatus = { status ->
                    if (state.openRoom?.room?.id == openRoomId) {
                        updateDetail {
                            it.copy(
                                realtimeStatus = status,
                                // Clear presence the moment the
                                // channel is not joined.
                                presentUserIds =
                                    if (status == RealtimeStatus.JOINED) {
                                        it.presentUserIds
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                },
            )
            onDispose { handle.close() }
        }
    }

    // Heartbeat every 60s while the room is open, plus one now
    // (web pane). Fire-and-forget: a missed beat only ages
    // last_seen, it never blocks the room.
    LaunchedEffect(openRoomId) {
        val repo = repository ?: return@LaunchedEffect
        val roomId = openRoomId ?: return@LaunchedEffect
        while (true) {
            runCatching { repo.heartbeatStudyRoom(roomId) }
            delay(STUDY_HEARTBEAT_INTERVAL_MS)
        }
    }

    // 1s tick for the shared countdown and away states.
    LaunchedEffect(openRoomId) {
        if (openRoomId == null) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000)
        }
    }

    StudyRoomsScreen(
        state = state,
        nowMs = nowMs,
        callbacks = StudyRoomsCallbacks(
            onCreateRoom = { title, focusMinutes ->
                val repo = repository
                if (repo != null && !state.creating) {
                    state = state.copy(
                        creating = true, actionError = false,
                    )
                    scope.launch {
                        try {
                            val room = repo.createStudyRoom(
                                title, focusMinutes, displayName,
                            )
                            state = state.copy(
                                creating = false,
                                rooms = listOf(room) + state.rooms
                                    .filter { it.id != room.id },
                                openRoom = StudyRoomDetailState(
                                    room = room, loading = true,
                                ),
                            )
                            loadDetail(room.id, silent = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            state = state.copy(
                                creating = false, actionError = true,
                            )
                        }
                    }
                }
            },
            onJoinByCode = { code ->
                val repo = repository
                if (repo != null && !state.joining) {
                    val normalized = LiveRoomCodes.normalize(code)
                    if (!LiveRoomCodes.isValid(normalized)) {
                        state = state.copy(
                            joinError = StudyRoomJoinError.INVALID,
                        )
                    } else {
                        state = state.copy(
                            joining = true, joinError = null,
                        )
                        scope.launch {
                            try {
                                val room = repo.joinStudyRoomByCode(
                                    normalized, displayName,
                                )
                                state = state.copy(
                                    joining = false,
                                    openRoom = StudyRoomDetailState(
                                        room = room, loading = true,
                                    ),
                                )
                                loadDetail(room.id, silent = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: SocialException) {
                                state = state.copy(
                                    joining = false,
                                    joinError = when (e.failure) {
                                        SocialFailure.INVALID_INVITE ->
                                            StudyRoomJoinError.NOT_FOUND
                                        SocialFailure.CONFLICT ->
                                            StudyRoomJoinError.FULL
                                        else -> StudyRoomJoinError.FAILED
                                    },
                                )
                            } catch (e: Exception) {
                                state = state.copy(
                                    joining = false,
                                    joinError = StudyRoomJoinError.FAILED,
                                )
                            }
                        }
                    }
                }
            },
            onJoinListedRoom = { room ->
                // Web hub: joining from the list is join-by-code
                // (idempotent), then enter the room.
                val repo = repository
                if (repo != null && !state.joining) {
                    state = state.copy(joining = true, joinError = null)
                    scope.launch {
                        try {
                            val joined = repo.joinStudyRoomByCode(
                                room.code, displayName,
                            )
                            state = state.copy(
                                joining = false,
                                openRoom = StudyRoomDetailState(
                                    room = joined, loading = true,
                                ),
                            )
                            loadDetail(joined.id, silent = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: SocialException) {
                            state = state.copy(
                                joining = false,
                                joinError = when (e.failure) {
                                    SocialFailure.INVALID_INVITE ->
                                        StudyRoomJoinError.NOT_FOUND
                                    SocialFailure.CONFLICT ->
                                        StudyRoomJoinError.FULL
                                    else -> StudyRoomJoinError.FAILED
                                },
                            )
                        } catch (e: Exception) {
                            state = state.copy(
                                joining = false,
                                joinError = StudyRoomJoinError.FAILED,
                            )
                        }
                    }
                }
            },
            onBack = {
                state = state.copy(openRoom = null)
                scope.launch { loadList(silent = true) }
            },
            onRetry = { scope.launch { loadList() } },
            onRefreshRoom = {
                openRoomId?.let { roomId ->
                    scope.launch { loadDetail(roomId) }
                }
            },
            onStartFocus = {
                scope.launch {
                    runRoomAction { repo, detail ->
                        val room = repo.startStudyFocus(detail.room.id)
                        updateDetail { it.copy(room = room) }
                        loadDetail(room.id, silent = true)
                    }
                }
            },
            onSaveStudying = { studying ->
                val repo = repository
                val detail = state.openRoom
                if (repo != null && detail != null &&
                    !detail.studyingSaving
                ) {
                    updateDetail {
                        it.copy(studyingSaving = true, actionError = false)
                    }
                    scope.launch {
                        try {
                            val member = repo.updateMyStudying(
                                detail.room.id, studying,
                            )
                            updateDetail {
                                it.copy(
                                    studyingSaving = false,
                                    members = it.members.map { m ->
                                        if (m.userId == member.userId) {
                                            member
                                        } else {
                                            m
                                        }
                                    },
                                )
                            }
                        } catch (e: CancellationException) {
                            updateDetail { it.copy(studyingSaving = false) }
                            throw e
                        } catch (e: Exception) {
                            updateDetail {
                                it.copy(
                                    studyingSaving = false,
                                    actionError = true,
                                )
                            }
                        }
                    }
                }
            },
            onLeaveRoom = {
                scope.launch {
                    val left = runRoomAction { repo, detail ->
                        repo.leaveStudyRoom(detail.room.id, privacy)
                    }
                    if (left) {
                        state = state.copy(openRoom = null)
                        loadList(silent = true)
                    }
                }
            },
            onCloseRoom = {
                scope.launch {
                    val closed = runRoomAction { repo, detail ->
                        repo.closeStudyRoom(detail.room.id, privacy)
                    }
                    if (closed) {
                        state = state.copy(openRoom = null)
                        loadList(silent = true)
                    }
                }
            },
            onClaimHost = {
                scope.launch {
                    runRoomAction { repo, detail ->
                        val room = repo.claimStudyRoomHost(detail.room.id)
                        updateDetail { it.copy(room = room) }
                        loadDetail(room.id, silent = true)
                    }
                }
            },
        ),
        modifier = modifier,
    )
}
