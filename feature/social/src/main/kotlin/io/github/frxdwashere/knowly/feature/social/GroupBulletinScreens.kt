package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.AccountId
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Bulletin board + group-admin UI (Track AH), hosted in the
 * Chat tab / open group thread. State-hoisted like the rest of
 * the social surface: every action is a nullable callback, so
 * an unwired shell hides the control instead of dead-ending
 * (house pattern). Role checks here only decide what renders —
 * the RPCs/RLS re-check server-side.
 */

/** Posts shown before the "show more" chip (board holds ≤50). */
const val BULLETIN_VISIBLE_PAGE = 10

private fun bulletinTimeLabel(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .format(
            Instant.ofEpochMilli(epochMs)
                .atZone(ZoneId.systemDefault()),
        )
}

/**
 * The board: composer (when wired), then posts newest first.
 * Own posts get Delete; other people's get Report (moderation)
 * — never both, mirroring web (delete own, report others).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulletinBoardSection(
    posts: List<BulletinPost>,
    myAccountId: AccountId?,
    authorNames: Map<AccountId, String> = emptyMap(),
    onPost: ((String) -> Unit)? = null,
    onDeletePost: ((String) -> Unit)? = null,
    onReportPost: ((BulletinPost, ReportReason, String?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    var draft by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<BulletinPost?>(null) }
    var reportTarget by remember { mutableStateOf<BulletinPost?>(null) }
    val visible = if (expanded) {
        posts
    } else {
        posts.take(BULLETIN_VISIBLE_PAGE)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("bulletin_board"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        Text(
            text = stringResource(R.string.social_bulletin_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.social_bulletin_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        if (onPost != null) {
            KnowlyTextField(
                value = draft,
                onValueChange = { draft = it },
                label = stringResource(
                    R.string.social_bulletin_composer_label,
                ),
                placeholder = stringResource(
                    R.string.social_bulletin_composer_placeholder,
                ),
                singleLine = false,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "bulletin_composer",
            )
            KnowlyButton(
                text = stringResource(R.string.social_bulletin_post),
                onClick = {
                    onPost(draft.trim())
                    draft = ""
                },
                enabled = draft.isNotBlank() &&
                    draft.trim().length <= BULLETIN_MAX_LENGTH,
                modifier = Modifier.testTag("bulletin_post_button"),
            )
        }
        if (posts.isEmpty()) {
            KnowlyEmptyState(
                title = stringResource(
                    R.string.social_bulletin_empty_title,
                ),
                body = stringResource(
                    R.string.social_bulletin_empty_body,
                ),
                icon = KnowlyIcons.Inbox,
                modifier = Modifier.testTag("bulletin_empty"),
            )
        }
        for (post in visible) {
            val mine = post.isMine(myAccountId)
            KnowlyCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bulletin_post_${post.id}"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    Text(
                        text = when {
                            mine -> stringResource(
                                R.string.social_bulletin_you,
                            )
                            else -> post.authorName
                                ?: authorNames[post.authorId]
                                ?: stringResource(
                                    R.string.social_bulletin_someone,
                                )
                        },
                        style = KnowlyTextStyles.CardTitle,
                    )
                    val time = bulletinTimeLabel(post.createdAtEpochMs)
                    if (time.isNotEmpty()) {
                        Text(
                            text = time,
                            style = KnowlyTextStyles.Meta,
                            color = palette.mutedForeground,
                        )
                    }
                    Text(
                        text = post.body,
                        style = KnowlyTextStyles.Description,
                    )
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        if (mine && onDeletePost != null) {
                            KnowlyChip(
                                text = stringResource(
                                    R.string.social_bulletin_delete,
                                ),
                                onClick = { deleteTarget = post },
                                modifier = Modifier.testTag(
                                    "bulletin_delete_${post.id}",
                                ),
                            )
                        }
                        if (!mine && onReportPost != null) {
                            KnowlyChip(
                                text = stringResource(
                                    R.string.social_bulletin_report,
                                ),
                                onClick = { reportTarget = post },
                                modifier = Modifier.testTag(
                                    "bulletin_report_${post.id}",
                                ),
                            )
                        }
                    }
                }
            }
        }
        if (posts.size > BULLETIN_VISIBLE_PAGE) {
            KnowlyChip(
                text = stringResource(
                    if (expanded) {
                        R.string.social_bulletin_show_less
                    } else {
                        R.string.social_bulletin_show_more
                    },
                ),
                selected = expanded,
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("bulletin_show_more"),
            )
        }
    }

    deleteTarget?.let { post ->
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.social_bulletin_delete_title,
            ),
            body = stringResource(
                R.string.social_bulletin_delete_body,
            ),
            confirmText = stringResource(
                R.string.social_bulletin_delete,
            ),
            dismissText = stringResource(R.string.social_cancel),
            onConfirm = {
                onDeletePost?.invoke(post.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
            destructive = true,
            closeContentDescription = stringResource(
                R.string.social_close,
            ),
            confirmModifier = Modifier.testTag(
                "bulletin_delete_confirm",
            ),
        )
    }
    reportTarget?.let { post ->
        ReportDialog(
            onSubmit = { reason, details ->
                onReportPost?.invoke(post, reason, details)
                reportTarget = null
            },
            onDismiss = { reportTarget = null },
        )
    }
}

/**
 * Group members + admin controls for an open group thread
 * (web Item 67 panel): member list with role chips, rename /
 * remove / delete / icon for admins, leave for every member,
 * and the honest admin-only note for everyone else. Renders
 * nothing for DMs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupAdminSection(
    thread: ChatThread,
    myAccountId: AccountId?,
    authorNames: Map<AccountId, String> = emptyMap(),
    onRenameGroup: ((String, String) -> Unit)? = null,
    onRemoveMember: ((String, AccountId) -> Unit)? = null,
    onLeaveGroup: ((String) -> Unit)? = null,
    onDeleteGroup: ((String) -> Unit)? = null,
    onPickGroupIcon: ((String) -> Unit)? = null,
    onClearGroupIcon: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (!thread.isGroup) return
    val palette = LocalKnowlyPalette.current
    val amAdmin = thread.isGroupAdmin(myAccountId)
    var renameDraft by remember(thread.id, thread.title) {
        mutableStateOf(thread.title)
    }
    var removeTarget by remember {
        mutableStateOf<Pair<AccountId, String>?>(null)
    }
    var leaveConfirm by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }

    val youLabel = stringResource(R.string.social_group_you)
    val someoneLabel = stringResource(R.string.social_bulletin_someone)
    fun nameOf(id: AccountId): String = when {
        id == myAccountId -> youLabel
        else -> authorNames[id] ?: someoneLabel
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("group_admin"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        Text(
            text = stringResource(R.string.social_group_members_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        if (thread.iconImage != null) {
            KnowlyChip(
                text = stringResource(R.string.social_group_icon_set),
                selected = true,
                modifier = Modifier.testTag("group_icon_set"),
            )
        }
        for (memberId in thread.participantIds) {
            val role = thread.memberRoles[memberId]
                ?: GroupMemberRole.MEMBER
            KnowlyCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("group_member_${memberId.value}"),
                variant = KnowlyCardVariant.Flat,
            ) {
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    Text(
                        text = nameOf(memberId),
                        style = KnowlyTextStyles.Description,
                    )
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        KnowlyChip(
                            text = stringResource(
                                if (role == GroupMemberRole.ADMIN) {
                                    R.string.social_group_role_admin
                                } else {
                                    R.string.social_group_role_member
                                },
                            ),
                            selected = role == GroupMemberRole.ADMIN,
                            modifier = Modifier.testTag(
                                "group_role_${memberId.value}",
                            ),
                        )
                        if (onRemoveMember != null &&
                            thread.canRemoveMember(myAccountId, memberId)
                        ) {
                            KnowlyChip(
                                text = stringResource(
                                    R.string.social_group_remove_member,
                                    nameOf(memberId),
                                ),
                                onClick = {
                                    removeTarget =
                                        memberId to nameOf(memberId)
                                },
                                modifier = Modifier.testTag(
                                    "group_remove_${memberId.value}",
                                ),
                            )
                        }
                    }
                }
            }
        }
        if (amAdmin) {
            if (onRenameGroup != null) {
                KnowlyTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = stringResource(
                        R.string.social_group_rename_label,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    fieldTestTag = "group_rename_field",
                )
                KnowlyButton(
                    text = stringResource(R.string.social_group_rename),
                    onClick = {
                        onRenameGroup(thread.id, renameDraft.trim())
                    },
                    enabled = renameDraft.isNotBlank() &&
                        renameDraft.trim() != thread.title &&
                        renameDraft.trim().length <=
                        CHAT_GROUP_TITLE_MAX,
                    variant = KnowlyButtonVariant.Secondary,
                    modifier = Modifier.testTag("group_rename_button"),
                )
            }
            FlowRow(
                horizontalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                if (onPickGroupIcon != null) {
                    KnowlyChip(
                        text = stringResource(
                            R.string.social_group_icon_pick,
                        ),
                        onClick = { onPickGroupIcon(thread.id) },
                        modifier = Modifier.testTag("group_icon_pick"),
                    )
                }
                if (onClearGroupIcon != null &&
                    thread.iconImage != null
                ) {
                    KnowlyChip(
                        text = stringResource(
                            R.string.social_group_icon_clear,
                        ),
                        onClick = { onClearGroupIcon(thread.id) },
                        modifier = Modifier.testTag("group_icon_clear"),
                    )
                }
            }
            if (onDeleteGroup != null) {
                KnowlyButton(
                    text = stringResource(R.string.social_group_delete),
                    onClick = { deleteConfirm = true },
                    variant = KnowlyButtonVariant.Destructive,
                    modifier = Modifier.testTag("group_delete_button"),
                )
            }
        } else {
            Text(
                text = stringResource(
                    R.string.social_group_admin_only_note,
                ),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("group_admin_only_note"),
            )
        }
        if (onLeaveGroup != null && myAccountId != null &&
            myAccountId in thread.participantIds
        ) {
            KnowlyButton(
                text = stringResource(R.string.social_group_leave),
                onClick = { leaveConfirm = true },
                variant = KnowlyButtonVariant.Secondary,
                modifier = Modifier.testTag("group_leave_button"),
            )
        }
    }

    removeTarget?.let { (memberId, name) ->
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.social_group_remove_title, name,
            ),
            body = stringResource(R.string.social_group_remove_body),
            confirmText = stringResource(
                R.string.social_group_remove_confirm,
            ),
            dismissText = stringResource(R.string.social_cancel),
            onConfirm = {
                onRemoveMember?.invoke(thread.id, memberId)
                removeTarget = null
            },
            onDismiss = { removeTarget = null },
            destructive = true,
            closeContentDescription = stringResource(
                R.string.social_close,
            ),
        )
    }
    if (leaveConfirm) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.social_group_leave_title),
            body = stringResource(R.string.social_group_leave_body),
            confirmText = stringResource(R.string.social_group_leave),
            dismissText = stringResource(R.string.social_cancel),
            onConfirm = {
                onLeaveGroup?.invoke(thread.id)
                leaveConfirm = false
            },
            onDismiss = { leaveConfirm = false },
            destructive = true,
            closeContentDescription = stringResource(
                R.string.social_close,
            ),
            confirmModifier = Modifier.testTag(
                "group_leave_confirm",
            ),
        )
    }
    if (deleteConfirm) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.social_group_delete_title),
            body = stringResource(R.string.social_group_delete_body),
            confirmText = stringResource(R.string.social_group_delete),
            dismissText = stringResource(R.string.social_cancel),
            onConfirm = {
                onDeleteGroup?.invoke(thread.id)
                deleteConfirm = false
            },
            onDismiss = { deleteConfirm = false },
            destructive = true,
            closeContentDescription = stringResource(
                R.string.social_close,
            ),
        )
    }
}
