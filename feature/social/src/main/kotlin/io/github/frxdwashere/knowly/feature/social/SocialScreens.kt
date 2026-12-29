package io.github.frxdwashere.knowly.feature.social

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Social surface (friends/chat/rooms/duels/leagues/activity),
 * state-hoisted for QA. Live per owner ruling 2026-12-27: signed-in
 * account users load real backend data. [SocialUiState.gateOpen]
 * false now means demo / signed out / unconfigured — the screen
 * renders the honest sign-in (or demo) state and no transport call
 * is made. Loading and server/RLS/network errors are explicit
 * states with retry; empty lists are honest empties, never fake
 * friends. Bound Edition components only; every control is ≥48dp
 * via the design system, headings are semantic, and status is never
 * colour-only (chips/banners carry text).
 */
data class SocialUiState(
    val profileKind: ProfileKind = ProfileKind.LOCAL,
    val gateOpen: Boolean = false,
    val friends: List<Friend> = emptyList(),
    val threads: List<ChatThread> = emptyList(),
    /** Open thread + its messages; only ever populated behind the gate. */
    val openThread: ChatThread? = null,
    val openThreadMessages: List<ChatMessage> = emptyList(),
    val authorNames: Map<AccountId, String> = emptyMap(),
    val myAccountId: AccountId? = null,
    val rooms: List<StudyRoom> = emptyList(),
    val duels: List<Duel> = emptyList(),
    val league: List<LeagueEntry> = emptyList(),
    val activity: List<ActivityItem> = emptyList(),
    val privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
    val reportSent: Boolean = false,
    /** Live load in flight (initial or retry). */
    val loading: Boolean = false,
    /** Load/action failed (network/auth/RLS); shown with retry. */
    val loadError: Boolean = false,
    /** Transient action failure banner (send/block/report/…). */
    val actionError: Boolean = false,
    /** Own social profile, when the account has one. */
    val myProfile: SocialProfile? = null,
    /**
     * Realtime presence/typing for the open thread. Populated only
     * from server presence/broadcast on the private thread channel;
     * empty whenever realtime is unavailable (never faked, never
     * stale — the wiring clears both on disconnect).
     */
    val presentNames: List<String> = emptyList(),
    val typingNames: List<String> = emptyList(),
    /**
     * Notification counts behind the summary card, tab suffixes,
     * per-thread unread chips, and the shell's More/Social badge.
     * REST-derived only (see SocialNotificationCounts); zero for
     * demo/signed-out, never seeded.
     */
    val notifications: SocialNotificationCounts =
        SocialNotificationCounts.Zero,
    /** Preview of a share link the user opened; null until opened. */
    val sharedResource: SharedResource? = null,
    val shareOpening: Boolean = false,
    val shareOpenError: ShareOpenError? = null,
    val shareImporting: Boolean = false,
    val shareImported: Boolean = false,
    val shareImportError: Boolean = false,
    /**
     * League privacy is off: weekly XP was not synced and stays
     * on-device. The Leagues tab says so instead of implying an
     * empty board means nobody studied.
     */
    val leagueOptedOut: Boolean = false,
    /**
     * Viewed other-user profile (Track Z), loaded by the shell
     * via SocialRepository.loadPublicProfile. Null = panel
     * closed; a tap still opens the panel locally from the
     * known row data until/unless the shell supplies this.
     */
    val viewedProfile: PublicProfileUiState? = null,
    /** Reactions for the open thread (Track AC); empty = none loaded. */
    val openThreadReactions: List<ChatReaction> = emptyList(),
    /** Cross-thread search results; null = no search run. */
    val chatSearchResults: List<ChatMessage>? = null,
    /** Specific chat-media failure (Track AD); null = none. */
    val chatMediaError: ChatMediaError? = null,
    /** Voice note recording in progress (shell-owned recorder). */
    val voiceRecording: Boolean = false,
    /** My invite code (Track AE); null until loaded/created. */
    val myInviteCode: String? = null,
    /** Add-friend exact-match lookup state (Track AE). */
    val lookupBusy: Boolean = false,
    val lookupError: FriendLookupError? = null,
    val lookupResult: SocialProfile? = null,
    val lookupSent: Boolean = false,
    /** Activity feed paging (Track AE): a full page loaded. */
    val activityHasMore: Boolean = false,
    val activityLoadingMore: Boolean = false,
    /**
     * Bulletin board posts (Track AH), newest first. Empty is
     * the honest empty board; the section only renders when
     * the shell wires a bulletin callback, so an unwired shell
     * never shows a board it did not load.
     */
    val bulletinPosts: List<BulletinPost> = emptyList(),
)

/** Honest chat-media failure kinds for the banner (Track AD). */
enum class ChatMediaError {
    TOO_LARGE, BLOCKED_TYPE, UNAVAILABLE, INVALID, FAILED
}

data class SocialCallbacks(
    val onAcceptFriend: (AccountId) -> Unit = {},
    val onDeclineFriend: (AccountId) -> Unit = {},
    val onBlock: (AccountId) -> Unit = {},
    val onUnblock: (AccountId) -> Unit = {},
    val onReportUser: (AccountId, ReportReason, String?) -> Unit = { _, _, _ -> },
    val onOpenThread: (String) -> Unit = {},
    val onCloseThread: () -> Unit = {},
    val onSendMessage: (String, String) -> Unit = { _, _ -> },
    /** Composer typing state for the open thread (realtime). */
    val onTypingChange: (Boolean) -> Unit = {},
    val onJoinRoom: (String) -> Unit = {},
    val onPrivacyChange: (PrivacySettings) -> Unit = {},
    val onRetry: () -> Unit = {},
    /**
     * Open a pasted share link/token (see
     * SocialRepository.openSharedLink). Null hides the share card
     * entirely — no dead button until the shell wires it.
     */
    val onOpenSharedLink: ((String) -> Unit)? = null,
    /**
     * Import the previewed shared deck into the library. Null
     * hides the import button; preview still works.
     */
    val onImportSharedResource: ((SharedResource) -> Unit)? = null,
    /**
     * A friend/league/activity row was tapped: load that user's
     * profile + published decks into
     * [SocialUiState.viewedProfile]. Null still opens the local
     * card from known row data (decks honestly unavailable).
     */
    val onOpenProfile: ((AccountId) -> Unit)? = null,
    val onCloseProfile: () -> Unit = {},
    val onRetryProfile: (() -> Unit)? = null,
    /**
     * Remix a published deck: shell runs
     * SocialRepository.remixPublishedDeck + the shared-deck
     * importer, then reflects remixing/remixed/error in
     * [SocialUiState.viewedProfile]. Null hides remix buttons.
     */
    val onRemixDeck: ((PublishedDeck) -> Unit)? = null,
    // Chat depth (Track AC). Nullable = shell not wired yet, the
    // control hides instead of dead-ending (house pattern).
    val onSendReply: ((String, String, String) -> Unit)? = null,
    val onToggleReaction: ((String, String) -> Unit)? = null,
    val onEditMessage: ((String, String) -> Unit)? = null,
    val onDeleteMessageForMe: ((String) -> Unit)? = null,
    val onUnsendMessage: ((ChatMessage) -> Unit)? = null,
    val onSetMessagePin: ((String, Boolean) -> Unit)? = null,
    val onSearchChat: ((String) -> Unit)? = null,
    val onCreateGroup: ((String, List<AccountId>) -> Unit)? = null,
    val onAddGroupMember: ((String, AccountId) -> Unit)? = null,
    val onSetThreadMuted: ((String, Boolean) -> Unit)? = null,
    // Chat media (Track AD). Nullable = shell not wired / not
    // live, the control hides instead of dead-ending.
    /** Open the system picker; caption is the current draft. */
    val onAttachFile: ((String, String) -> Unit)? = null,
    val onSendSticker: ((String, String) -> Unit)? = null,
    /** Start/stop voice recording for the thread. */
    val onToggleVoice: ((String) -> Unit)? = null,
    val onForwardMessage: ((ChatMessage, String) -> Unit)? = null,
    /** Persisted composer draft for a thread (device-local). */
    val onLoadDraft: ((String) -> String?)? = null,
    val onDraftChange: ((String, String) -> Unit)? = null,
    /** Thumbnail bytes for image/gif messages; null = failed. */
    val onLoadAttachmentThumbnail:
        (suspend (ChatMessage) -> ByteArray?)? = null,
    /** Open file/video/voice/image externally via signed URL. */
    val onOpenAttachment: ((ChatMessage) -> Unit)? = null,
    // Friends/activity depth (Track AE). Nullable = shell not
    // wired / not live, the control hides (house pattern).
    val onLookupFriend: ((FriendLookupKind, String) -> Unit)? = null,
    val onSendFriendRequest: ((AccountId) -> Unit)? = null,
    val onCancelOutgoingRequest: ((AccountId) -> Unit)? = null,
    val onRemoveFriend: ((AccountId) -> Unit)? = null,
    val onLoadMoreActivity: (() -> Unit)? = null,
    val onDeleteActivity: ((String) -> Unit)? = null,
    // Bulletin + group admin (Track AH). Nullable = shell not
    // wired / not live, the control hides (house pattern). The
    // board section renders when any bulletin callback is set.
    val onPostBulletin: ((String) -> Unit)? = null,
    val onDeleteBulletinPost: ((String) -> Unit)? = null,
    val onReportBulletinPost:
        ((BulletinPost, ReportReason, String?) -> Unit)? = null,
    val onRenameGroup: ((String, String) -> Unit)? = null,
    val onRemoveGroupMember: ((String, AccountId) -> Unit)? = null,
    val onLeaveGroup: ((String) -> Unit)? = null,
    val onDeleteGroup: ((String) -> Unit)? = null,
    /** Open the system picker for a group icon (shell uploads). */
    val onPickGroupIcon: ((String) -> Unit)? = null,
    val onClearGroupIcon: ((String) -> Unit)? = null,
)

@Composable
fun SocialScreen(
    state: SocialUiState,
    callbacks: SocialCallbacks = SocialCallbacks(),
    modifier: Modifier = Modifier,
    /**
     * Live-room surface (Track R [LiveRoomRoute]), hosted under the
     * Rooms tab when the caller wires it. Null renders nothing —
     * the study-room list above is unchanged either way.
     */
    liveRoomsContent: (@Composable () -> Unit)? = null,
    /**
     * Study-room surface (Track AB [StudyRoomRoute]), hosted
     * under the Rooms tab when the caller wires it. Null keeps
     * the legacy summary list + join field above it.
     */
    studyRoomsContent: (@Composable () -> Unit)? = null,
    /**
     * Deck share-link creation (Track Y [ShareCreateCard]),
     * hosted above the tabs next to the open-a-link card when
     * the caller wires it (signed-in account with local decks).
     * Null renders nothing.
     */
    shareCreateContent: (@Composable () -> Unit)? = null,
    /**
     * Duel surface (Track X [DuelRoute]), hosted under the Duels
     * tab when the caller wires it. Null keeps the summary list.
     */
    duelsContent: (@Composable () -> Unit)? = null,
    /**
     * Streak-race surface (Track AG [StreakRacesScreen]), hosted
     * under the Duels tab below the duels when the caller wires
     * it — competition lives on one tab; a seventh segment would
     * drop every tab target under 48dp on narrow phones. Null
     * renders nothing.
     */
    streakRacesContent: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKnowlyPalette.current
    var tab by remember { mutableIntStateOf(0) }
    var blockTarget by remember { mutableStateOf<Friend?>(null) }
    var reportTarget by remember { mutableStateOf<Friend?>(null) }
    var roomCode by remember { mutableStateOf("") }
    // Track Z: tapping a person opens their profile panel from
    // the row data already on screen; the shell's loaded
    // viewedProfile (fresh row + decks) replaces it when wired.
    var localViewed by remember {
        mutableStateOf<PublicProfileUiState?>(null)
    }
    fun openProfile(profile: SocialProfile) {
        localViewed = PublicProfileUiState(
            profile = profile,
            loading = callbacks.onOpenProfile != null,
            decksUnavailable = callbacks.onOpenProfile == null,
            recentActivity = state.activity
                .filter { it.actor.accountId == profile.accountId }
                .maxByOrNull { it.atEpochMs },
        )
        callbacks.onOpenProfile?.invoke(profile.accountId)
    }
    val viewedProfile = state.viewedProfile ?: localViewed

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.GutterCompact)
            .testTag("social_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        KnowlyPageHeader(
            title = stringResource(R.string.social_title),
            eyebrow = stringResource(R.string.social_eyebrow),
        )

        if (state.reportSent) {
            ReportSentBanner()
        }

        if (!state.gateOpen) {
            // Signed out / demo / unconfigured: no fake friends,
            // no fictional graph, zero network calls.
            if (state.profileKind == ProfileKind.DEMO) {
                KnowlyBanner(
                    title = stringResource(R.string.social_demo_title),
                    body = stringResource(R.string.social_demo_body),
                    status = KnowlyStatus.Info,
                    icon = KnowlyIcons.WifiOff,
                    modifier = Modifier.testTag("social_demo_banner"),
                )
            } else {
                KnowlyBanner(
                    title = stringResource(R.string.social_gated_title),
                    body = stringResource(R.string.social_gated_body),
                    status = KnowlyStatus.Info,
                    icon = KnowlyIcons.ShieldCheck,
                    modifier = Modifier.testTag("social_gated_banner"),
                )
            }
            return@Column
        }

        if (state.actionError) {
            KnowlyBanner(
                title = stringResource(R.string.social_error_title),
                body = stringResource(R.string.social_action_failed),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("social_action_error_banner"),
            )
        }

        state.chatMediaError?.let { mediaError ->
            KnowlyBanner(
                title = stringResource(R.string.social_error_title),
                body = stringResource(
                    when (mediaError) {
                        ChatMediaError.TOO_LARGE ->
                            R.string.social_chat_media_too_large
                        ChatMediaError.BLOCKED_TYPE ->
                            R.string.social_chat_media_blocked
                        ChatMediaError.UNAVAILABLE ->
                            R.string.social_chat_media_unavailable
                        ChatMediaError.INVALID ->
                            R.string.social_chat_media_invalid
                        ChatMediaError.FAILED ->
                            R.string.social_chat_media_failed
                    },
                ),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("chat_media_error_banner"),
            )
        }

        if (state.loading) {
            Text(
                text = stringResource(R.string.social_loading),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("social_loading"),
            )
        }

        if (state.loadError) {
            KnowlyBanner(
                title = stringResource(R.string.social_error_title),
                body = stringResource(R.string.social_error_body),
                status = KnowlyStatus.Warning,
                icon = KnowlyIcons.WifiOff,
                modifier = Modifier.testTag("social_error_banner"),
            )
            KnowlyButton(
                text = stringResource(R.string.social_retry),
                onClick = callbacks.onRetry,
                modifier = Modifier.testTag("social_retry_button"),
            )
        }

        state.myProfile?.let { profile ->
            Column(
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                modifier = Modifier.testTag("social_my_profile"),
            ) {
                Text(
                    text = stringResource(R.string.social_profile_you),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
                ProfileCardContent(profile = profile)
            }
        }

        viewedProfile?.let { viewed ->
            PublicProfilePanel(
                state = viewed,
                onClose = {
                    localViewed = null
                    callbacks.onCloseProfile()
                },
                onRetry = callbacks.onRetryProfile,
                onRemixDeck = callbacks.onRemixDeck,
            )
        }

        if (state.notifications.total > 0) {
            NotificationsCard(state.notifications)
        }

        callbacks.onOpenSharedLink?.let { onOpen ->
            ShareOpenCard(
                resource = state.sharedResource,
                opening = state.shareOpening,
                error = state.shareOpenError,
                importing = state.shareImporting,
                imported = state.shareImported,
                importError = state.shareImportError,
                onOpen = onOpen,
                onImport = callbacks.onImportSharedResource,
            )
        }

        shareCreateContent?.invoke()

        val tabs = listOf(
            tabLabel(
                stringResource(R.string.social_tab_friends),
                state.notifications.incomingFriendRequests,
            ),
            tabLabel(
                stringResource(R.string.social_tab_chat),
                state.notifications.unreadMessages,
            ),
            stringResource(R.string.social_tab_rooms),
            stringResource(R.string.social_tab_duels),
            stringResource(R.string.social_tab_leagues),
            stringResource(R.string.social_tab_activity),
        )
        KnowlySegmented(
            options = tabs,
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.testTag("social_tabs"),
        )

        when (tab) {
            0 -> FriendsTab(
                state = state,
                callbacks = callbacks,
                onBlock = { blockTarget = it },
                onReport = { reportTarget = it },
                onOpenProfile = ::openProfile,
            )
            1 -> ChatTab(
                threads = state.threads,
                openThread = state.openThread,
                openThreadMessages = state.openThreadMessages,
                authorNames = state.authorNames,
                myAccountId = state.myAccountId,
                onOpenThread = callbacks.onOpenThread,
                onCloseThread = callbacks.onCloseThread,
                onSendMessage = callbacks.onSendMessage,
                presentNames = state.presentNames,
                typingNames = state.typingNames,
                onTypingChange = callbacks.onTypingChange,
                friends = state.friends.filter {
                    it.state == FriendshipState.ACCEPTED
                },
                reactions = state.openThreadReactions,
                searchResults = state.chatSearchResults,
                voiceRecording = state.voiceRecording,
                bulletinPosts = state.bulletinPosts,
                callbacks = callbacks,
            )
            2 -> Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                if (studyRoomsContent != null) {
                    // Track AB hub+detail replaces the legacy
                    // summary list/join field when wired.
                    studyRoomsContent.invoke()
                } else {
                    RoomsTab(state.rooms)
                    KnowlyTextField(
                        value = roomCode,
                        onValueChange = { roomCode = it },
                        label = stringResource(R.string.social_room_join_label),
                        fieldTestTag = "room_code_field",
                    )
                    KnowlyButton(
                        text = stringResource(R.string.social_room_join),
                        onClick = { callbacks.onJoinRoom(roomCode.trim()) },
                        enabled = roomCode.isNotBlank(),
                        modifier = Modifier.testTag("room_join_button"),
                    )
                }
                liveRoomsContent?.invoke()
            }
            3 -> Column(
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                duelsContent?.invoke() ?: DuelsTab(state.duels)
                streakRacesContent?.invoke()
            }
            4 -> LeagueTab(state.league, state.leagueOptedOut, ::openProfile)
            else -> ActivityTab(
                activity = state.activity,
                hasMore = state.activityHasMore,
                loadingMore = state.activityLoadingMore,
                onLoadMore = callbacks.onLoadMoreActivity,
                onDelete = callbacks.onDeleteActivity,
                onOpenProfile = ::openProfile,
            )
        }

        Spacer(Modifier.height(KnowlySpacing.Sm))
        PrivacySection(state.privacy, callbacks.onPrivacyChange)

        Text(
            text = stringResource(R.string.social_duels_empty_body),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
    }

    blockTarget?.let { friend ->
        BlockConfirmDialog(
            displayName = friend.profile.displayName,
            onConfirm = {
                callbacks.onBlock(friend.profile.accountId)
                blockTarget = null
            },
            onDismiss = { blockTarget = null },
        )
    }
    reportTarget?.let { friend ->
        ReportDialog(
            onSubmit = { reason, details ->
                callbacks.onReportUser(friend.profile.accountId, reason, details)
                reportTarget = null
            },
            onDismiss = { reportTarget = null },
        )
    }
}


/** Tab label with its notification count, e.g. "Chat (3)". */
private fun tabLabel(label: String, count: Int): String =
    if (count > 0) "$label ($count)" else label

/**
 * In-app notification summary (no push): exact unread-message and
 * incoming-friend-request counts from REST, refreshed live by the
 * chat-notifications / friendships realtime channels. Rendered
 * only when something is actually waiting — a zero state would be
 * noise, and demo/signed-out never reach here (gate banner above).
 */
@Composable
private fun NotificationsCard(counts: SocialNotificationCounts) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("social_notifications"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            KnowlyIcon(
                icon = KnowlyIcons.Bell,
                tint = palette.primary,
            )
            Text(
                text = stringResource(R.string.social_notifications_title),
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (counts.unreadMessages > 0) {
            Text(
                text = pluralStringResource(
                    R.plurals.social_notifications_unread,
                    counts.unreadMessages,
                    counts.unreadMessages,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("social_notifications_unread"),
            )
        }
        if (counts.incomingFriendRequests > 0) {
            Text(
                text = pluralStringResource(
                    R.plurals.social_notifications_requests,
                    counts.incomingFriendRequests,
                    counts.incomingFriendRequests,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("social_notifications_requests"),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatTab(
    threads: List<ChatThread>,
    openThread: ChatThread?,
    openThreadMessages: List<ChatMessage>,
    authorNames: Map<AccountId, String>,
    myAccountId: AccountId?,
    onOpenThread: (String) -> Unit,
    onCloseThread: () -> Unit,
    onSendMessage: (String, String) -> Unit,
    presentNames: List<String> = emptyList(),
    typingNames: List<String> = emptyList(),
    onTypingChange: (Boolean) -> Unit = {},
    friends: List<Friend> = emptyList(),
    reactions: List<ChatReaction> = emptyList(),
    searchResults: List<ChatMessage>? = null,
    voiceRecording: Boolean = false,
    bulletinPosts: List<BulletinPost> = emptyList(),
    callbacks: SocialCallbacks = SocialCallbacks(),
) {
    if (openThread != null) {
        ChatThreadView(
            thread = openThread,
            messages = openThreadMessages,
            authorNames = authorNames,
            myAccountId = myAccountId,
            onCloseThread = onCloseThread,
            onSendMessage = onSendMessage,
            presentNames = presentNames,
            typingNames = typingNames,
            onTypingChange = onTypingChange,
            friends = friends,
            reactions = reactions,
            allThreads = threads,
            voiceRecording = voiceRecording,
            callbacks = callbacks,
        )
        return
    }
    var search by remember { mutableStateOf("") }
    var groupTitle by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Set<AccountId>>(emptySet()) }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (callbacks.onSearchChat != null) {
            KnowlyTextField(
                value = search,
                onValueChange = { search = it },
                label = stringResource(R.string.social_chat_search_label),
                placeholder = stringResource(R.string.social_chat_search_placeholder),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "chat_search",
            )
            KnowlyButton(
                text = stringResource(R.string.social_chat_search_label),
                onClick = { callbacks.onSearchChat.invoke(search.trim()) },
                enabled = search.isNotBlank(),
                variant = KnowlyButtonVariant.Secondary,
                modifier = Modifier.testTag("chat_search_button"),
            )
            searchResults?.let { results ->
                if (results.isEmpty()) {
                    Text(
                        text = stringResource(R.string.social_chat_search_no_results),
                        style = KnowlyTextStyles.Meta,
                        modifier = Modifier.testTag("chat_search_empty"),
                    )
                }
                for (hit in results) {
                    KnowlyCard(
                        onClick = { onOpenThread(hit.threadId) },
                        contentDescription = hit.body,
                        modifier = Modifier.testTag("chat_search_hit_${hit.id}"),
                        variant = KnowlyCardVariant.Flat,
                    ) {
                        Text(text = quoteExcerpt(hit.body), style = KnowlyTextStyles.Description)
                    }
                }
            }
        }
        if (callbacks.onCreateGroup != null && friends.isNotEmpty()) {
            Text(
                text = stringResource(R.string.social_chat_new_group),
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.semantics { heading() },
            )
            KnowlyTextField(
                value = groupTitle,
                onValueChange = { groupTitle = it },
                label = stringResource(R.string.social_chat_group_title_label),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "chat_group_title",
            )
            Text(
                text = stringResource(R.string.social_chat_pick_friends),
                style = KnowlyTextStyles.Meta,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                for (friend in friends) {
                    val id = friend.profile.accountId
                    KnowlyChip(
                        text = friend.profile.displayName,
                        selected = id in picked,
                        onClick = {
                            picked = if (id in picked) picked - id else picked + id
                        },
                        modifier = Modifier.testTag("chat_group_pick_${id.value}"),
                    )
                }
            }
            KnowlyButton(
                text = stringResource(R.string.social_chat_create_group),
                onClick = {
                    callbacks.onCreateGroup.invoke(groupTitle.trim(), picked.toList())
                    groupTitle = ""; picked = emptySet()
                },
                enabled = groupTitle.isNotBlank() && picked.isNotEmpty() &&
                    picked.size < CHAT_GROUP_MEMBER_CAP,
                modifier = Modifier.testTag("chat_create_group"),
            )
        }
        // Bulletin board (Track AH): friends-only posts under
        // the chat tab, where web originally hosted it. Renders
        // only when the shell wired at least one bulletin action.
        if (callbacks.onPostBulletin != null ||
            callbacks.onDeleteBulletinPost != null ||
            callbacks.onReportBulletinPost != null
        ) {
            BulletinBoardSection(
                posts = bulletinPosts,
                myAccountId = myAccountId,
                authorNames = authorNames,
                onPost = callbacks.onPostBulletin,
                onDeletePost = callbacks.onDeleteBulletinPost,
                onReportPost = callbacks.onReportBulletinPost,
            )
        }
        if (threads.isEmpty()) {
            KnowlyEmptyState(
                title = stringResource(R.string.social_chat_empty_title),
                body = stringResource(R.string.social_chat_empty_body),
                icon = KnowlyIcons.Inbox,
                modifier = Modifier.testTag("chat_empty"),
            )
        }
        for (thread in threads) {
            KnowlyCard(
                onClick = { onOpenThread(thread.id) },
                contentDescription = thread.title,
                modifier = Modifier.testTag("thread_${thread.id}"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Text(text = thread.title, style = KnowlyTextStyles.CardTitle)
                thread.lastMessagePreview?.let { preview ->
                    Text(
                        text = preview,
                        style = KnowlyTextStyles.Meta,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    if (thread.isGroup) {
                        KnowlyChip(text = stringResource(R.string.social_chat_group_label))
                    }
                    if (thread.muted) {
                        KnowlyChip(
                            text = stringResource(R.string.social_chat_muted),
                            selected = true,
                        )
                    }
                    if (thread.unreadCount > 0) {
                        KnowlyChip(
                            text = stringResource(
                                R.string.social_chat_unread, thread.unreadCount,
                            ),
                            selected = true,
                        )
                    }
                    callbacks.onSetThreadMuted?.let { onMute ->
                        KnowlyChip(
                            text = stringResource(
                                if (thread.muted) R.string.social_chat_unmute
                                else R.string.social_chat_mute,
                            ),
                            selected = thread.muted,
                            onClick = { onMute(thread.id, !thread.muted) },
                            modifier = Modifier.testTag("thread_mute_${thread.id}"),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Chat thread (web `1f31f7c`): all authors share the same
 * left-aligned flow — own messages are plain text on the left like
 * everyone else's, never a right-aligned bubble.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatThreadView(
    thread: ChatThread,
    messages: List<ChatMessage>,
    authorNames: Map<AccountId, String>,
    myAccountId: AccountId?,
    onCloseThread: () -> Unit,
    onSendMessage: (String, String) -> Unit,
    presentNames: List<String> = emptyList(),
    typingNames: List<String> = emptyList(),
    onTypingChange: (Boolean) -> Unit = {},
    friends: List<Friend> = emptyList(),
    reactions: List<ChatReaction> = emptyList(),
    allThreads: List<ChatThread> = emptyList(),
    voiceRecording: Boolean = false,
    callbacks: SocialCallbacks = SocialCallbacks(),
) {
    // Draft persistence (Track AD, web chat-organize): restore the
    // device-local draft for this thread, save on every change
    // (except while editing an existing message), clear on send.
    var draft by remember(thread.id) {
        mutableStateOf(callbacks.onLoadDraft?.invoke(thread.id) ?: "")
    }
    var replyTo by remember(thread.id) { mutableStateOf<ChatMessage?>(null) }
    var editing by remember(thread.id) { mutableStateOf<ChatMessage?>(null) }
    var stickersOpen by remember(thread.id) { mutableStateOf(false) }
    var forwarding by remember(thread.id) {
        mutableStateOf<ChatMessage?>(null)
    }
    fun updateDraft(text: String) {
        draft = text
        if (editing == null) {
            callbacks.onDraftChange?.invoke(thread.id, text)
        }
        onTypingChange(text.isNotBlank())
    }
    fun clearDraft() {
        draft = ""
        callbacks.onDraftChange?.invoke(thread.id, "")
    }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("chat_thread"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        KnowlyButton(
            text = stringResource(R.string.social_chat_back),
            onClick = onCloseThread,
            variant = KnowlyButtonVariant.Secondary,
            modifier = Modifier.testTag("chat_back"),
        )
        Text(
            text = thread.title,
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        if (thread.isGroup && callbacks.onAddGroupMember != null) {
            val addable = friends.filter {
                it.profile.accountId !in thread.participantIds
            }
            if (addable.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.social_chat_add_member),
                    style = KnowlyTextStyles.Meta,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    for (friend in addable) {
                        KnowlyChip(
                            text = friend.profile.displayName,
                            onClick = {
                                callbacks.onAddGroupMember.invoke(
                                    thread.id, friend.profile.accountId,
                                )
                            },
                            modifier = Modifier.testTag(
                                "chat_add_member_${friend.profile.accountId.value}",
                            ),
                        )
                    }
                }
            }
        }
        // Group members + admin (Track AH): roles, rename /
        // remove / delete / icon for admins, leave for members.
        // Renders nothing for DMs (GroupAdminSection guards).
        if (thread.isGroup) {
            GroupAdminSection(
                thread = thread,
                myAccountId = myAccountId,
                authorNames = authorNames,
                onRenameGroup = callbacks.onRenameGroup,
                onRemoveMember = callbacks.onRemoveGroupMember,
                onLeaveGroup = callbacks.onLeaveGroup,
                onDeleteGroup = callbacks.onDeleteGroup,
                onPickGroupIcon = callbacks.onPickGroupIcon,
                onClearGroupIcon = callbacks.onClearGroupIcon,
            )
        }
        if (presentNames.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.social_chat_present,
                    presentNames.joinToString(", "),
                ),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag("chat_present"),
            )
        }
        if (messages.isEmpty()) {
            KnowlyEmptyState(
                title = stringResource(R.string.social_chat_no_messages_title),
                body = stringResource(R.string.social_chat_no_messages_body),
                icon = KnowlyIcons.Inbox,
                modifier = Modifier.testTag("chat_no_messages"),
            )
        } else {
            ChatMessageList(
                messages, authorNames, myAccountId,
                reactions = reactions,
                callbacks = callbacks,
                onReply = { replyTo = it },
                onEdit = { editing = it; draft = it.body },
                onForward = { forwarding = it },
            )
        }
        if (typingNames.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.social_chat_typing,
                    typingNames.joinToString(", "),
                ),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag("chat_typing"),
            )
        }
        forwarding?.let { target ->
            Text(
                text = stringResource(R.string.social_chat_forward_to),
                style = KnowlyTextStyles.Meta,
                modifier = Modifier.testTag("chat_forwarding"),
            )
            val destinations = allThreads.filter { it.id != thread.id }
            if (destinations.isEmpty()) {
                Text(
                    text = stringResource(
                        R.string.social_chat_forward_none,
                    ),
                    style = KnowlyTextStyles.Meta,
                )
            }
            FlowRow(
                horizontalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                for (dest in destinations) {
                    KnowlyChip(
                        text = dest.title,
                        onClick = {
                            callbacks.onForwardMessage
                                ?.invoke(target, dest.id)
                            forwarding = null
                        },
                        modifier = Modifier.testTag(
                            "chat_forward_to_${dest.id}",
                        ),
                    )
                }
                KnowlyChip(
                    text = stringResource(
                        R.string.social_chat_cancel_forward,
                    ),
                    onClick = { forwarding = null },
                    modifier = Modifier.testTag("chat_cancel_forward"),
                )
            }
        }
        replyTo?.let { target ->
            Text(
                text = stringResource(
                    R.string.social_chat_replying_to, quoteExcerpt(target.body),
                ),
                style = KnowlyTextStyles.Meta,
                modifier = Modifier.testTag("chat_replying"),
            )
            KnowlyButton(
                text = stringResource(R.string.social_chat_cancel_reply),
                onClick = { replyTo = null },
                variant = KnowlyButtonVariant.Secondary,
                modifier = Modifier.testTag("chat_cancel_reply"),
            )
        }
        // @mention autocomplete (web chat-logic): caret is the
        // end of the draft (the text field is value-hoisted), so
        // the query is the trailing @token. Only thread members
        // who are known friends are offered; a mention that
        // matches nobody is never faked.
        val mentionQuery = if (editing == null) {
            parseChatMentionQuery(draft, draft.length)
        } else {
            null
        }
        if (mentionQuery != null) {
            val mentionable = friends.filter {
                it.profile.accountId in thread.participantIds &&
                    it.profile.accountId != myAccountId
            }.filter { friend ->
                val token = chatMentionToken(friend.profile)
                token.contains(mentionQuery.query, ignoreCase = true) ||
                    friend.profile.displayName.contains(
                        mentionQuery.query, ignoreCase = true,
                    )
            }
            if (mentionable.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                    modifier = Modifier.testTag("chat_mentions"),
                ) {
                    for (friend in mentionable) {
                        val token = chatMentionToken(friend.profile)
                        KnowlyChip(
                            text = "@$token",
                            onClick = {
                                updateDraft(
                                    insertChatMention(
                                        draft, mentionQuery, token,
                                    ).first,
                                )
                            },
                            modifier = Modifier.testTag(
                                "chat_mention_${friend.profile.accountId.value}",
                            ),
                        )
                    }
                }
            }
        }
        if (stickersOpen && callbacks.onSendSticker != null) {
            FlowRow(
                horizontalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                modifier = Modifier.testTag("chat_stickers"),
            ) {
                for (sticker in CHAT_STICKERS) {
                    KnowlyChip(
                        text = sticker.emoji,
                        onClick = {
                            callbacks.onSendSticker
                                .invoke(thread.id, sticker.id)
                            stickersOpen = false
                        },
                        modifier = Modifier.testTag(
                            "chat_sticker_${sticker.id}",
                        ),
                    )
                }
            }
        }
        KnowlyTextField(
            value = draft,
            onValueChange = { updateDraft(it) },
            label = stringResource(R.string.social_chat_message_label),
            placeholder = stringResource(R.string.social_chat_message_placeholder),
            singleLine = false,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
            fieldTestTag = "chat_composer",
        )
        KnowlyButton(
            text = stringResource(
                if (editing != null) R.string.social_chat_save_edit
                else R.string.social_chat_send,
            ),
            onClick = {
                onTypingChange(false)
                val target = editing
                val reply = replyTo
                when {
                    target != null ->
                        callbacks.onEditMessage?.invoke(target.id, draft.trim())
                    reply != null && callbacks.onSendReply != null ->
                        callbacks.onSendReply.invoke(thread.id, draft.trim(), reply.id)
                    else -> onSendMessage(thread.id, draft.trim())
                }
                clearDraft(); replyTo = null; editing = null
            },
            enabled = draft.isNotBlank(),
            modifier = Modifier.testTag("chat_send"),
        )
        // Chat media row (Track AD): attach (picker in the shell),
        // stickers (built-in pack), voice note (shell recorder).
        // Each hides when the shell has not wired it / not live.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        ) {
            callbacks.onAttachFile?.let { onAttach ->
                KnowlyChip(
                    text = stringResource(R.string.social_chat_attach),
                    onClick = {
                        val caption = draft.trim()
                        onAttach(thread.id, caption)
                        if (editing == null) clearDraft()
                    },
                    modifier = Modifier.testTag("chat_attach"),
                )
            }
            if (callbacks.onSendSticker != null) {
                KnowlyChip(
                    text = stringResource(R.string.social_chat_stickers),
                    selected = stickersOpen,
                    onClick = { stickersOpen = !stickersOpen },
                    modifier = Modifier.testTag("chat_stickers_toggle"),
                )
            }
            callbacks.onToggleVoice?.let { onVoice ->
                KnowlyChip(
                    text = stringResource(
                        if (voiceRecording) {
                            R.string.social_chat_voice_stop
                        } else {
                            R.string.social_chat_voice_record
                        },
                    ),
                    selected = voiceRecording,
                    onClick = { onVoice(thread.id) },
                    modifier = Modifier.testTag("chat_voice"),
                )
            }
            if (voiceRecording) {
                Text(
                    text = stringResource(
                        R.string.social_chat_voice_recording,
                    ),
                    style = KnowlyTextStyles.Meta,
                    modifier = Modifier.testTag("chat_voice_recording"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatMessageList(
    messages: List<ChatMessage>,
    authorNames: Map<AccountId, String>,
    myAccountId: AccountId?,
    modifier: Modifier = Modifier,
    reactions: List<ChatReaction> = emptyList(),
    callbacks: SocialCallbacks = SocialCallbacks(),
    onReply: (ChatMessage) -> Unit = {},
    onEdit: (ChatMessage) -> Unit = {},
    onForward: (ChatMessage) -> Unit = {},
) {
    val palette = LocalKnowlyPalette.current
    val runStarts = chatRunStarts(messages)
    val byId = messages.associateBy { it.id }
    val timeFormat = remember {
        DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
    }
    Column(
        modifier = modifier.fillMaxWidth().testTag("chat_messages"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
    ) {
        messages.forEachIndexed { index, message ->
            val runStart = runStarts[index]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (runStart && index > 0) KnowlySpacing.Sm else 0.dp)
                    .testTag("chat_message_${message.id}"),
                horizontalAlignment = Alignment.Start,
            ) {
                if (runStart) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                message.authorId == myAccountId ->
                                    stringResource(R.string.social_chat_me)
                                else -> authorNames[message.authorId]
                                    ?: stringResource(R.string.social_chat_unknown_author)
                            },
                            style = KnowlyTextStyles.Description.copy(fontWeight = FontWeight.SemiBold),
                            textAlign = TextAlign.Start,
                        )
                        Text(
                            text = timeFormat.format(Instant.ofEpochMilli(message.sentAtEpochMs)),
                            style = KnowlyTextStyles.Meta,
                            color = palette.mutedForeground,
                            textAlign = TextAlign.Start,
                        )
                        if (message.editedAtEpochMs != null) {
                            Text(
                                text = stringResource(R.string.social_chat_edited),
                                style = KnowlyTextStyles.Meta,
                                color = palette.mutedForeground,
                            )
                        }
                        if (message.pinnedAtEpochMs != null) {
                            KnowlyChip(text = stringResource(R.string.social_chat_pinned))
                        }
                    }
                }
                message.replyToMessageId?.let { parentId ->
                    byId[parentId]?.let { parent ->
                        Text(
                            text = stringResource(
                                R.string.social_chat_quoted,
                                quoteExcerpt(parent.body),
                            ),
                            style = KnowlyTextStyles.Meta,
                            color = palette.mutedForeground,
                            modifier = Modifier.testTag("chat_quote_${message.id}"),
                        )
                    }
                }
                if (message.forwardedFrom != null) {
                    Text(
                        text = stringResource(
                            R.string.social_chat_forwarded,
                        ),
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                        modifier = Modifier.testTag(
                            "chat_forwarded_${message.id}",
                        ),
                    )
                }
                Text(
                    text = message.body,
                    style = KnowlyTextStyles.Description,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (message.kind != "text" &&
                    message.attachmentId != null
                ) {
                    ChatAttachmentView(message, callbacks)
                }
                val grouped = groupReactions(reactions, message.id, myAccountId)
                if (grouped.isNotEmpty() || callbacks.onToggleReaction != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        for (group in grouped) {
                            KnowlyChip(
                                text = "${group.emoji} ${group.count}",
                                selected = group.reactedByMe,
                                onClick = callbacks.onToggleReaction?.let { toggle ->
                                    { toggle(message.id, group.emoji) }
                                },
                                modifier = Modifier.testTag(
                                    "chat_reaction_${message.id}_${group.emoji}",
                                ),
                            )
                        }
                        if (callbacks.onToggleReaction != null) {
                            for (emoji in CHAT_REACTION_EMOJIS) {
                                if (grouped.any { it.emoji == emoji }) continue
                                KnowlyChip(
                                    text = emoji,
                                    onClick = {
                                        callbacks.onToggleReaction.invoke(message.id, emoji)
                                    },
                                    modifier = Modifier.testTag(
                                        "chat_react_${message.id}_$emoji",
                                    ),
                                )
                            }
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    if (callbacks.onSendReply != null) {
                        KnowlyChip(
                            text = stringResource(R.string.social_chat_reply),
                            onClick = { onReply(message) },
                            modifier = Modifier.testTag("chat_reply_${message.id}"),
                        )
                    }
                    if (callbacks.onForwardMessage != null) {
                        KnowlyChip(
                            text = stringResource(
                                R.string.social_chat_forward,
                            ),
                            onClick = { onForward(message) },
                            modifier = Modifier.testTag(
                                "chat_forward_${message.id}",
                            ),
                        )
                    }
                    if (message.authorId == myAccountId &&
                        callbacks.onEditMessage != null
                    ) {
                        KnowlyChip(
                            text = stringResource(R.string.social_chat_edit),
                            onClick = { onEdit(message) },
                            modifier = Modifier.testTag("chat_edit_${message.id}"),
                        )
                    }
                    callbacks.onSetMessagePin?.let { onPin ->
                        KnowlyChip(
                            text = stringResource(
                                if (message.pinnedAtEpochMs != null) {
                                    R.string.social_chat_unpin
                                } else {
                                    R.string.social_chat_pin
                                },
                            ),
                            selected = message.pinnedAtEpochMs != null,
                            onClick = { onPin(message.id, message.pinnedAtEpochMs == null) },
                            modifier = Modifier.testTag("chat_pin_${message.id}"),
                        )
                    }
                    callbacks.onDeleteMessageForMe?.let { onDelete ->
                        KnowlyChip(
                            text = stringResource(R.string.social_chat_delete_for_me),
                            onClick = { onDelete(message.id) },
                            modifier = Modifier.testTag("chat_delete_me_${message.id}"),
                        )
                    }
                    if (canUnsend(message, myAccountId, System.currentTimeMillis()) &&
                        callbacks.onUnsendMessage != null
                    ) {
                        KnowlyChip(
                            text = stringResource(R.string.social_chat_unsend),
                            onClick = { callbacks.onUnsendMessage.invoke(message) },
                            modifier = Modifier.testTag("chat_unsend_${message.id}"),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Inline attachment (Track AD, web chat-message-media): sticker
 * glyph large; image/gif thumbnail fetched through the shell
 * loader (signed URL inside the repository) and decoded
 * downsampled; file/video/voice as a named card with an Open
 * action. Loading and failure are explicit states with retry —
 * never a broken-image glyph or a fake preview. Unsafe stored
 * URLs (non-https, web SEC-36) render as unavailable.
 */
@Composable
private fun ChatAttachmentView(
    message: ChatMessage,
    callbacks: SocialCallbacks,
) {
    val palette = LocalKnowlyPalette.current
    val stored = message.attachmentId ?: return
    val meta = message.attachmentMeta
    if (message.kind == "sticker") {
        val sticker = findChatSticker(stored.removePrefix("sticker://"))
        Text(
            text = sticker?.emoji ?: "⭐",
            style = KnowlyTextStyles.Description.copy(fontSize = 48.sp),
            modifier = Modifier.testTag("chat_sticker_msg_${message.id}"),
        )
        return
    }
    val isMarker = parseChatAttachmentMarker(stored) != null
    if (!isMarker && !isSafeChatHttpsUrl(stored)) {
        Text(
            text = stringResource(R.string.social_chat_media_not_available),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("chat_media_bad_${message.id}"),
        )
        return
    }
    if ((message.kind == "image" || message.kind == "gif") &&
        callbacks.onLoadAttachmentThumbnail != null
    ) {
        var attempt by remember(message.id) { mutableIntStateOf(0) }
        var bytes by remember(message.id) {
            mutableStateOf<ByteArray?>(null)
        }
        var failed by remember(message.id) { mutableStateOf(false) }
        LaunchedEffect(message.id, attempt) {
            failed = false
            val loaded = try {
                callbacks.onLoadAttachmentThumbnail.invoke(message)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    throw e
                }
                null
            }
            if (loaded == null) failed = true else bytes = loaded
        }
        val bitmap = remember(bytes) {
            bytes?.let { decodeChatThumbnail(it) }
        }
        when {
            bitmap != null -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = meta?.name ?: stringResource(
                    R.string.social_chat_media, message.kind,
                ),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .testTag("chat_media_image_${message.id}"),
            )
            failed -> Row(
                horizontalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.social_chat_media_load_failed,
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag(
                        "chat_media_failed_${message.id}",
                    ),
                )
                KnowlyChip(
                    text = stringResource(R.string.social_retry),
                    onClick = { attempt++ },
                    modifier = Modifier.testTag(
                        "chat_media_retry_${message.id}",
                    ),
                )
            }
            else -> Text(
                text = stringResource(
                    R.string.social_chat_media_loading,
                ),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag(
                    "chat_media_loading_${message.id}",
                ),
            )
        }
        return
    }
    // File / video / voice card (also image/gif when no loader is
    // wired: named card + open, never a fake thumbnail).
    val detail = listOfNotNull(
        meta?.sizeBytes?.let { formatChatFileSize(it) },
        meta?.durationMs?.let { formatVoiceDuration(it) },
        meta?.mime,
    ).joinToString(" · ")
    Column(
        modifier = Modifier.testTag("chat_media_card_${message.id}"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
    ) {
        Text(
            text = meta?.name ?: stringResource(
                R.string.social_chat_media, message.kind,
            ),
            style = KnowlyTextStyles.Description,
        )
        if (detail.isNotEmpty()) {
            Text(
                text = detail,
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
        callbacks.onOpenAttachment?.let { onOpen ->
            KnowlyChip(
                text = stringResource(R.string.social_chat_media_open),
                onClick = { onOpen(message) },
                modifier = Modifier.testTag(
                    "chat_media_open_${message.id}",
                ),
            )
        }
    }
}

/** Downsampled decode (max ~1024px) so thumbnails stay cheap. */
private fun decodeChatThumbnail(bytes: ByteArray): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 1024 ||
        bounds.outHeight / (sample * 2) >= 1024
    ) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

@Composable
private fun RoomsTab(rooms: List<StudyRoom>) {
    if (rooms.isEmpty()) {
        KnowlyEmptyState(
            title = stringResource(R.string.social_rooms_empty_title),
            body = stringResource(R.string.social_rooms_empty_body),
            icon = KnowlyIcons.BookOpen,
            modifier = Modifier.testTag("rooms_empty"),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        for (room in rooms) {
            KnowlyCard(
                modifier = Modifier.testTag("room_${room.id}"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Text(text = room.title, style = KnowlyTextStyles.CardTitle)
                Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                    KnowlyChip(
                        text = pluralStringResource(R.plurals.social_room_members, room.memberIds.size, room.memberIds.size),
                    )
                    if (room.locked) {
                        KnowlyChip(text = stringResource(R.string.social_room_locked))
                    }
                }
            }
        }
    }
}

@Composable
private fun DuelsTab(duels: List<Duel>) {
    if (duels.isEmpty()) {
        KnowlyEmptyState(
            title = stringResource(R.string.social_duels_empty_title),
            body = stringResource(R.string.social_duels_empty_body),
            icon = KnowlyIcons.Zap,
            modifier = Modifier.testTag("duels_empty"),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        for (duel in duels) {
            KnowlyCard(
                modifier = Modifier.testTag("duel_${duel.id}"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Text(text = duel.opponent.displayName, style = KnowlyTextStyles.CardTitle)
                // Casual labelling is mandatory: scores are client-counted.
                KnowlyChip(text = stringResource(R.string.social_duel_casual))
                if (duel.myScore != null && duel.opponentScore != null) {
                    Text(
                        text = "${duel.myScore} – ${duel.opponentScore}",
                        style = KnowlyTextStyles.MonoCount,
                    )
                }
            }
        }
    }
}

@Composable
private fun LeagueTab(
    league: List<LeagueEntry>,
    optedOut: Boolean = false,
    onOpenProfile: (SocialProfile) -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (optedOut) {
            KnowlyBanner(
                title = stringResource(R.string.social_league_opted_out_title),
                body = stringResource(R.string.social_league_opted_out_body),
                status = KnowlyStatus.Info,
                icon = KnowlyIcons.ShieldCheck,
                modifier = Modifier.testTag("league_opted_out_banner"),
            )
        }
        LeagueStandings(league, onOpenProfile)
    }
}

@Composable
private fun LeagueStandings(
    league: List<LeagueEntry>,
    onOpenProfile: (SocialProfile) -> Unit = {},
) {
    if (league.isEmpty()) {
        KnowlyEmptyState(
            title = stringResource(R.string.social_leagues_empty_title),
            body = stringResource(R.string.social_leagues_empty_body),
            icon = KnowlyIcons.Trophy,
            modifier = Modifier.testTag("league_empty"),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        for (entry in league) {
            KnowlyCard(
                onClick = { onOpenProfile(entry.profile) },
                contentDescription = stringResource(
                    R.string.social_profile_view,
                ) + ": " + entry.profile.displayName,
                modifier = Modifier.testTag("league_${entry.rank}"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "#${entry.rank} ${entry.profile.displayName}",
                        style = KnowlyTextStyles.CardTitle,
                    )
                    if (entry.isMe) {
                        KnowlyChip(
                            text = stringResource(R.string.social_league_you),
                            selected = true,
                        )
                    }
                    Text(
                        text = stringResource(R.string.social_league_xp, entry.xp),
                        style = KnowlyTextStyles.MonoCount,
                    )
                }
            }
        }
    }
}

@Composable
fun PrivacySection(
    privacy: PrivacySettings,
    onPrivacyChange: (PrivacySettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.testTag("privacy_section"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        KnowlySectionHeader(text = stringResource(R.string.social_privacy_title))
        Text(
            text = stringResource(R.string.social_privacy_body),
            style = KnowlyTextStyles.Description,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_profile),
            checked = privacy.profilePublic,
        ) { onPrivacyChange(privacy.copy(profilePublic = it)) }
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_activity),
            checked = privacy.activityVisibleToFriends,
        ) { onPrivacyChange(privacy.copy(activityVisibleToFriends = it)) }
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_presence),
            checked = privacy.presenceVisible,
        ) { onPrivacyChange(privacy.copy(presenceVisible = it)) }
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_typing),
            checked = privacy.typingIndicators,
        ) { onPrivacyChange(privacy.copy(typingIndicators = it)) }
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_receipts),
            checked = privacy.readReceipts,
        ) { onPrivacyChange(privacy.copy(readReceipts = it)) }
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_league),
            checked = privacy.leagueVisible,
        ) { onPrivacyChange(privacy.copy(leagueVisible = it)) }
        PrivacyToggle(
            label = stringResource(R.string.social_privacy_previews),
            checked = privacy.notificationPreviews,
        ) { onPrivacyChange(privacy.copy(notificationPreviews = it)) }
    }
}

@Composable
private fun PrivacyToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = KnowlyTextStyles.Stem,
            modifier = Modifier.weight(1f),
        )
        KnowlySwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            contentDescription = label,
        )
    }
}

/**
 * Paste-a-share-link card: accepts a web `/share/<id>` URL, a
 * `knowly://share/<id>` deep link, or the bare token/slug. Shows an
 * honest preview (title/subject/question count from the frozen
 * snapshot) before any import; import is a separate explicit tap
 * and only offered for decks the library can take.
 */
@Composable
private fun ShareOpenCard(
    resource: SharedResource?,
    opening: Boolean,
    error: ShareOpenError?,
    importing: Boolean = false,
    imported: Boolean = false,
    importError: Boolean = false,
    onOpen: (String) -> Unit,
    onImport: ((SharedResource) -> Unit)?,
) {
    val palette = LocalKnowlyPalette.current
    var link by remember { mutableStateOf("") }
    KnowlyCard(
        modifier = Modifier.fillMaxWidth().testTag("share_open_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.social_share_open_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.social_share_open_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        KnowlyTextField(
            value = link,
            onValueChange = { link = it },
            label = stringResource(R.string.social_share_open_label),
            fieldTestTag = "share_link_field",
        )
        KnowlyButton(
            text = stringResource(
                if (opening) {
                    R.string.social_share_opening
                } else {
                    R.string.social_share_open_button
                },
            ),
            onClick = { onOpen(link.trim()) },
            enabled = link.isNotBlank() && !opening,
            modifier = Modifier.testTag("share_open_button"),
        )
        if (error != null) {
            Text(
                text = stringResource(
                    when (error) {
                        ShareOpenError.INVALID_LINK ->
                            R.string.social_share_error_invalid
                        ShareOpenError.NOT_FOUND ->
                            R.string.social_share_error_not_found
                        ShareOpenError.FAILED ->
                            R.string.social_share_error_failed
                    },
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("share_open_error"),
            )
        }
        if (resource != null) {
            Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                modifier = Modifier.testTag("share_preview"),
            ) {
                Text(
                    text = resource.title,
                    style = KnowlyTextStyles.CardTitle,
                    modifier = Modifier.semantics { heading() },
                )
                val meta = listOfNotNull(
                    resource.subject,
                    resource.questionCount?.let { count ->
                        pluralStringResource(
                            R.plurals.social_share_questions,
                            count,
                            count,
                        )
                    },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                }
                if (resource.isDeck && onImport != null) {
                    KnowlyButton(
                        text = stringResource(
                            if (importing) {
                                R.string.social_share_importing
                            } else {
                                R.string.social_share_import_button
                            },
                        ),
                        onClick = { onImport(resource) },
                        enabled = !importing && !imported,
                        modifier = Modifier.testTag("share_import_button"),
                    )
                    if (imported) {
                        Text(
                            text = stringResource(
                                R.string.social_share_imported,
                            ),
                            style = KnowlyTextStyles.Description,
                            color = palette.mutedForeground,
                            modifier = Modifier.testTag("share_imported"),
                        )
                    }
                    if (importError) {
                        Text(
                            text = stringResource(
                                R.string.social_share_import_error,
                            ),
                            style = KnowlyTextStyles.Description,
                            color = palette.mutedForeground,
                            modifier = Modifier.testTag(
                                "share_import_error",
                            ),
                        )
                    }
                } else if (!resource.isDeck) {
                    Text(
                        text = stringResource(
                            R.string.social_share_not_deck,
                        ),
                        style = KnowlyTextStyles.Description,
                        color = palette.mutedForeground,
                    )
                }
            }
        }
    }
}
