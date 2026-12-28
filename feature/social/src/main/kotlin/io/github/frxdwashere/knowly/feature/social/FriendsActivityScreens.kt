package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.AccountId

/**
 * Friends + activity tabs (Track AE), mirroring web
 * `friends.tsx` / `activity.tsx`: my invite code, exact-match
 * add-friend (username or invite code — no search, no email),
 * requests (incoming accept/decline, outgoing cancel),
 * friends (remove/block/report), blocked (unblock only when
 * the block is mine to lift), and the friends-only feed with
 * local filters, load-more paging and delete-own. Declined
 * rows render in no section, exactly like web.
 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FriendsTab(
    state: SocialUiState,
    callbacks: SocialCallbacks,
    onBlock: (Friend) -> Unit,
    onReport: (Friend) -> Unit,
    onOpenProfile: (SocialProfile) -> Unit = {},
) {
    val palette = LocalKnowlyPalette.current
    val sections = splitFriendSections(state.friends)
    var removeTarget by remember { mutableStateOf<Friend?>(null) }
    var unblockTarget by remember { mutableStateOf<Friend?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        state.myInviteCode?.let { code ->
            KnowlyCard(
                modifier = Modifier.fillMaxWidth()
                    .testTag("my_invite_code"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Text(
                    text = stringResource(R.string.social_invite_title),
                    style = KnowlyTextStyles.CardTitle,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = formatInviteCode(code),
                    style = KnowlyTextStyles.CardTitle,
                    modifier = Modifier.testTag("my_invite_code_value"),
                )
                Text(
                    text = stringResource(R.string.social_invite_body),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
            }
        }

        callbacks.onLookupFriend?.let { onLookup ->
            AddFriendCard(
                state = state,
                onLookup = onLookup,
                onSend = callbacks.onSendFriendRequest,
            )
        }

        KnowlySectionHeader(
            text = stringResource(R.string.social_requests_title) +
                if (sections.requestCount > 0) {
                    " (${sections.requestCount})"
                } else {
                    ""
                },
        )
        if (sections.requestCount == 0) {
            Text(
                text = stringResource(R.string.social_requests_empty),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("requests_empty"),
            )
        }
        for (friend in sections.incoming) {
            FriendRow(friend, onOpenProfile) {
                KnowlyChip(
                    text = stringResource(
                        R.string.social_friend_pending_in,
                    ),
                    selected = true,
                )
                KnowlyButton(
                    text = stringResource(R.string.social_friend_accept),
                    onClick = {
                        callbacks.onAcceptFriend(
                            friend.profile.accountId,
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag(
                            "accept_${friend.profile.accountId.value}",
                        ),
                )
                KnowlyButton(
                    text = stringResource(
                        R.string.social_friend_decline,
                    ),
                    onClick = {
                        callbacks.onDeclineFriend(
                            friend.profile.accountId,
                        )
                    },
                    variant = KnowlyButtonVariant.Ghost,
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag(
                            "decline_${friend.profile.accountId.value}",
                        ),
                )
            }
        }
        for (friend in sections.outgoing) {
            FriendRow(friend, onOpenProfile) {
                KnowlyChip(
                    text = stringResource(
                        R.string.social_friend_pending_out,
                    ),
                )
                callbacks.onCancelOutgoingRequest?.let { onCancel ->
                    KnowlyButton(
                        text = stringResource(
                            R.string.social_friend_cancel_request,
                        ),
                        onClick = {
                            onCancel(friend.profile.accountId)
                        },
                        variant = KnowlyButtonVariant.Outline,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .testTag(
                                "cancel_request_${friend.profile.accountId.value}",
                            ),
                    )
                }
            }
        }

        KnowlySectionHeader(
            text = stringResource(R.string.social_friends_title) +
                if (sections.friends.isNotEmpty()) {
                    " (${sections.friends.size})"
                } else {
                    ""
                },
        )
        if (sections.friends.isEmpty()) {
            KnowlyEmptyState(
                title = stringResource(
                    R.string.social_friends_empty_title,
                ),
                body = stringResource(
                    R.string.social_friends_empty_body,
                ),
                icon = KnowlyIcons.User,
                modifier = Modifier.testTag("friends_empty"),
            )
        }
        for (friend in sections.friends) {
            FriendRow(friend, onOpenProfile) {
                callbacks.onRemoveFriend?.let {
                    KnowlyButton(
                        text = stringResource(
                            R.string.social_friend_remove,
                        ),
                        onClick = { removeTarget = friend },
                        variant = KnowlyButtonVariant.Outline,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .testTag(
                                "remove_${friend.profile.accountId.value}",
                            ),
                    )
                }
                KnowlyButton(
                    text = stringResource(R.string.social_block),
                    onClick = { onBlock(friend) },
                    variant = KnowlyButtonVariant.Outline,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                KnowlyButton(
                    text = stringResource(R.string.social_report),
                    onClick = { onReport(friend) },
                    variant = KnowlyButtonVariant.Ghost,
                    leadingIcon = KnowlyIcons.Flag,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        KnowlySectionHeader(
            text = stringResource(R.string.social_blocked_title) +
                if (sections.blocked.isNotEmpty()) {
                    " (${sections.blocked.size})"
                } else {
                    ""
                },
        )
        if (sections.blocked.isEmpty()) {
            Text(
                text = stringResource(R.string.social_blocked_empty),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("blocked_empty"),
            )
        }
        for (friend in sections.blocked) {
            FriendRow(friend, onOpenProfile = null) {
                KnowlyChip(
                    text = stringResource(R.string.social_blocked_label),
                    selected = true,
                )
                if (friend.canUnblock) {
                    KnowlyButton(
                        text = stringResource(R.string.social_unblock),
                        onClick = { unblockTarget = friend },
                        variant = KnowlyButtonVariant.Outline,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .testTag(
                                "unblock_${friend.profile.accountId.value}",
                            ),
                    )
                } else {
                    // They blocked me: no control that pretends
                    // I can lift someone else's boundary.
                    Text(
                        text = stringResource(
                            R.string.social_blocked_by_them,
                        ),
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.social_friends_privacy_note),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
    }

    removeTarget?.let { friend ->
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.social_remove_title,
                displayNameOrUnknown(friend.profile),
            ),
            body = stringResource(R.string.social_remove_body),
            confirmText = stringResource(R.string.social_remove_confirm),
            dismissText = stringResource(R.string.social_cancel),
            onConfirm = {
                callbacks.onRemoveFriend
                    ?.invoke(friend.profile.accountId)
                removeTarget = null
            },
            onDismiss = { removeTarget = null },
            destructive = true,
            closeContentDescription =
                stringResource(R.string.social_close),
            confirmModifier = Modifier.testTag("remove_confirm"),
        )
    }
    unblockTarget?.let { friend ->
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.social_unblock_title,
                displayNameOrUnknown(friend.profile),
            ),
            body = stringResource(R.string.social_unblock_body),
            confirmText = stringResource(R.string.social_unblock),
            dismissText = stringResource(R.string.social_cancel),
            onConfirm = {
                callbacks.onUnblock(friend.profile.accountId)
                unblockTarget = null
            },
            onDismiss = { unblockTarget = null },
            closeContentDescription =
                stringResource(R.string.social_close),
            confirmModifier = Modifier.testTag("unblock_confirm"),
        )
    }
}

@Composable
private fun displayNameOrUnknown(profile: SocialProfile): String =
    profile.displayName.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.social_person_unknown)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FriendRow(
    friend: Friend,
    onOpenProfile: ((SocialProfile) -> Unit)?,
    actions: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = Modifier
            .testTag("friend_${friend.profile.accountId.value}"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = displayNameOrUnknown(friend.profile),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        if (friend.profile.username.isNotBlank()) {
            Text(
                text = "@${friend.profile.username}",
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
        val xp = friend.profile.totalXp
        val streak = friend.profile.currentStreak
        if (xp != null && streak != null) {
            Text(
                text = stringResource(
                    R.string.social_friend_stats, xp, streak,
                ),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
        FlowRow(
            horizontalArrangement =
                Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement =
                Arrangement.spacedBy(KnowlySpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (onOpenProfile != null &&
                friend.state != FriendshipState.BLOCKED
            ) {
                KnowlyButton(
                    text = stringResource(R.string.social_profile_view),
                    onClick = { onOpenProfile(friend.profile) },
                    variant = KnowlyButtonVariant.Outline,
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag(
                            "view_profile_${friend.profile.accountId.value}",
                        ),
                )
            }
            actions()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddFriendCard(
    state: SocialUiState,
    onLookup: (FriendLookupKind, String) -> Unit,
    onSend: ((AccountId) -> Unit)?,
) {
    val palette = LocalKnowlyPalette.current
    var kindIndex by remember { mutableIntStateOf(0) }
    var input by remember { mutableStateOf("") }
    val kind = if (kindIndex == 0) {
        FriendLookupKind.USERNAME
    } else {
        FriendLookupKind.INVITE_CODE
    }
    KnowlyCard(
        modifier = Modifier.fillMaxWidth().testTag("add_friend_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.social_add_friend_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.social_add_friend_body),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        KnowlySegmented(
            options = listOf(
                stringResource(R.string.social_add_by_username),
                stringResource(R.string.social_add_by_code),
            ),
            selectedIndex = kindIndex,
            onSelect = { kindIndex = it },
            modifier = Modifier.testTag("add_friend_kind"),
        )
        KnowlyTextField(
            value = input,
            onValueChange = { raw ->
                // Web forgiving input: suggest the normalized
                // form back as they type.
                input = when (kind) {
                    FriendLookupKind.USERNAME ->
                        normalizeUsername(raw)
                    FriendLookupKind.INVITE_CODE ->
                        normalizeInviteCode(raw)
                }
            },
            label = stringResource(
                if (kind == FriendLookupKind.USERNAME) {
                    R.string.social_add_username_label
                } else {
                    R.string.social_add_code_label
                },
            ),
            modifier = Modifier.fillMaxWidth(),
            fieldTestTag = "add_friend_field",
        )
        Text(
            text = stringResource(
                if (kind == FriendLookupKind.USERNAME) {
                    R.string.social_add_username_hint
                } else {
                    R.string.social_add_code_hint
                },
            ),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        KnowlyButton(
            text = stringResource(
                if (state.lookupBusy) {
                    R.string.social_add_looking
                } else {
                    R.string.social_add_lookup
                },
            ),
            onClick = { onLookup(kind, input) },
            enabled = input.isNotBlank() && !state.lookupBusy,
            modifier = Modifier.heightIn(min = 48.dp)
                .testTag("add_friend_lookup"),
        )
        state.lookupError?.let { error ->
            Text(
                text = stringResource(lookupErrorRes(error)),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("add_friend_error"),
            )
        }
        if (state.lookupSent) {
            Text(
                text = stringResource(R.string.social_add_sent),
                style = KnowlyTextStyles.Meta,
                modifier = Modifier.testTag("add_friend_sent"),
            )
        }
        state.lookupResult?.let { found ->
            val existing = state.friends.firstOrNull {
                it.profile.accountId == found.accountId
            }
            val reason = addFriendBlockReason(
                existing = existing,
                targetIsMe = state.myAccountId == found.accountId,
            )
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = stringResource(R.string.social_add_found),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            Text(
                text = displayNameOrUnknown(found),
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.testTag("add_friend_found"),
            )
            if (found.username.isNotBlank()) {
                Text(
                    text = "@${found.username}",
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
            }
            when {
                state.lookupSent -> Unit
                reason != null -> Text(
                    text = stringResource(lookupErrorRes(reason)),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("add_friend_reason"),
                )
                onSend != null -> KnowlyButton(
                    text = stringResource(R.string.social_add_send),
                    onClick = { onSend(found.accountId) },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("add_friend_send"),
                )
            }
        }
    }
}

private fun lookupErrorRes(error: FriendLookupError): Int =
    when (error) {
        FriendLookupError.INVALID_USERNAME ->
            R.string.social_lookup_invalid_username
        FriendLookupError.INVALID_INVITE_CODE ->
            R.string.social_lookup_invalid_code
        FriendLookupError.NOT_FOUND ->
            R.string.social_lookup_not_found
        FriendLookupError.SELF -> R.string.social_lookup_self
        FriendLookupError.ALREADY_FRIENDS ->
            R.string.social_lookup_already_friends
        FriendLookupError.REQUEST_SENT ->
            R.string.social_lookup_request_sent
        FriendLookupError.REQUEST_INCOMING ->
            R.string.social_lookup_request_incoming
        FriendLookupError.BLOCKED -> R.string.social_lookup_blocked
        FriendLookupError.DECLINE_COOLDOWN ->
            R.string.social_lookup_cooldown
        FriendLookupError.FAILED -> R.string.social_lookup_failed
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActivityTab(
    activity: List<ActivityItem>,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    onDelete: ((String) -> Unit)? = null,
    onOpenProfile: (SocialProfile) -> Unit = {},
) {
    val palette = LocalKnowlyPalette.current
    var filter by remember { mutableStateOf(ActivityFilter.ALL) }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        FlowRow(
            horizontalArrangement =
                Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement =
                Arrangement.spacedBy(KnowlySpacing.Xs),
        ) {
            for (option in ActivityFilter.entries) {
                KnowlyChip(
                    text = stringResource(
                        when (option) {
                            ActivityFilter.ALL ->
                                R.string.social_activity_filter_all
                            ActivityFilter.STUDY ->
                                R.string.social_activity_filter_study
                            ActivityFilter.DUELS ->
                                R.string.social_activity_filter_duels
                            ActivityFilter.MILESTONES ->
                                R.string.social_activity_filter_milestones
                            ActivityFilter.PUBLISHED ->
                                R.string.social_activity_filter_published
                        },
                    ),
                    selected = filter == option,
                    onClick = { filter = option },
                    modifier = Modifier
                        .testTag("activity_filter_${option.name}"),
                )
            }
        }
        if (activity.isEmpty()) {
            KnowlyEmptyState(
                title = stringResource(
                    R.string.social_activity_empty_title,
                ),
                body = stringResource(
                    R.string.social_activity_empty_body,
                ),
                icon = KnowlyIcons.Flame,
                modifier = Modifier.testTag("activity_empty"),
            )
        } else {
            val visible = activity.filter { filter.matches(it) }
            if (visible.isEmpty()) {
                Text(
                    text = stringResource(
                        R.string.social_activity_filter_empty,
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("activity_filter_empty"),
                )
            }
            for (item in visible) {
                KnowlyCard(
                    onClick = { onOpenProfile(item.actor) },
                    contentDescription = stringResource(
                        R.string.social_profile_view,
                    ) + ": " + displayNameOrUnknown(item.actor),
                    modifier = Modifier.testTag("activity_${item.id}"),
                    variant = KnowlyCardVariant.Flat,
                ) {
                    Text(
                        text = if (item.isMe) {
                            stringResource(R.string.social_activity_you)
                        } else {
                            displayNameOrUnknown(item.actor)
                        },
                        style = KnowlyTextStyles.CardTitle,
                    )
                    Text(
                        text = activitySummary(item),
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                        itemVerticalAlignment =
                            Alignment.CenterVertically,
                    ) {
                        item.xpEarned?.takeIf { it > 0 }?.let { xp ->
                            KnowlyChip(
                                text = stringResource(
                                    R.string.social_activity_xp, xp,
                                ),
                                selected = true,
                            )
                        }
                        if (item.isMe && onDelete != null) {
                            KnowlyButton(
                                text = stringResource(
                                    R.string.social_activity_delete,
                                ),
                                onClick = { onDelete(item.id) },
                                variant = KnowlyButtonVariant.Ghost,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "activity_delete_${item.id}",
                                    ),
                            )
                        }
                    }
                }
            }
        }
        if (hasMore && onLoadMore != null) {
            KnowlyButton(
                text = stringResource(
                    if (loadingMore) {
                        R.string.social_activity_loading_more
                    } else {
                        R.string.social_activity_load_more
                    },
                ),
                onClick = onLoadMore,
                enabled = !loadingMore,
                variant = KnowlyButtonVariant.Outline,
                modifier = Modifier.heightIn(min = 48.dp)
                    .testTag("activity_load_more"),
            )
        }
    }
}

/**
 * Localized feed sentence (web `feedText`): verb by exact
 * action_type, deck title, then percentage/score detail.
 * Legacy items without an action type keep their summary.
 */
@Composable
private fun activitySummary(item: ActivityItem): String {
    if (item.actionType.isEmpty()) return item.summary
    val verb = stringResource(
        when (item.actionType) {
            "quiz_completed" -> R.string.social_activity_quiz_completed
            "deck_finished" -> R.string.social_activity_deck_finished
            "streak_milestone" ->
                R.string.social_activity_streak_milestone
            "duel_completed" -> R.string.social_activity_duel_completed
            "duel_won" -> R.string.social_activity_duel_won
            "level_up" -> R.string.social_activity_level_up
            "deck_published" -> R.string.social_activity_deck_published
            "live_room" -> R.string.social_activity_live_room
            "rivalry_season_ended" ->
                R.string.social_activity_rivalry_season_ended
            "study_room_recap" ->
                R.string.social_activity_study_room_recap
            else -> R.string.social_activity_studied
        },
    )
    val withTitle = item.deckTitle?.let { title ->
        stringResource(R.string.social_activity_with_title, verb, title)
    } ?: verb
    return when {
        item.actionType == "study_room_recap" &&
            item.score != null -> stringResource(
            R.string.social_activity_focused, withTitle, item.score,
        )
        (item.actionType == "duel_completed" ||
            item.actionType == "duel_won") &&
            item.score != null -> stringResource(
            R.string.social_activity_points, withTitle, item.score,
        )
        item.percentage != null -> stringResource(
            R.string.social_activity_percent,
            withTitle, item.percentage,
        )
        item.score != null -> stringResource(
            R.string.social_activity_correct, withTitle, item.score,
        )
        else -> withTitle
    }
}
