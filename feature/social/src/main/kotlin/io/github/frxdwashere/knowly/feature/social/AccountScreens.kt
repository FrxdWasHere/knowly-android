package io.github.frxdwashere.knowly.feature.social

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLogo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyMotion
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.CredentialPolicy
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.sync.CloudSnapshotCodec
import io.github.frxdwashere.knowly.core.sync.ConflictChoice

/**
 * Login page, account, sync-status, conflict-resolution, and
 * account-deletion UI. Fred's entry ruling: login is the first page;
 * a new account or a local account chosen there goes through
 * onboarding to the dashboard, an existing account goes straight to
 * the dashboard. Gated by default: when the ACCOUNT/SYNC gates are
 * closed the account form says so plainly and stays disabled — no
 * fake live path — while the local/demo paths are real. Deletion
 * copy never claims success the server did not prove.
 */
data class AccountUiState(
    val profileKind: ProfileKind = ProfileKind.LOCAL,
    /** Account login configured + gate open: the form is live. */
    val gateOpen: Boolean = false,
    val signedInEmail: String? = null,
    /** Sign-in/sign-up in flight: CTA shows progress, form locks. */
    val authBusy: Boolean = false,
    /** Localized auth failure to show; null when none. */
    val authError: String? = null,
    /** Sign-up accepted, mailbox confirmation outstanding for this email. */
    val awaitingConfirmationEmail: String? = null,
    /** Password-reset link requested for this email; mailbox next. */
    val resetLinkSentEmail: String? = null,
    /**
     * Sync live (valid config + signed in; gates removed
     * 2026-12-27). False only when signed out/unconfigured/demo.
     */
    val syncGateOpen: Boolean = false,
    /** Last sync attempt outcome line; null when none yet. */
    val syncStatusMessage: String? = null,
    /** A CAS conflict is waiting for the user's choice. */
    val syncConflictPending: Boolean = false,
    /**
     * Per-side library counts for the pending conflict, as
     * computed by SyncCoordinator (Outcome.Conflict mine /
     * theirs); null when no conflict counts are known, in
     * which case the choices render without count lines.
     */
    val syncConflictMine: CloudSnapshotCodec.SnapshotCounts? = null,
    val syncConflictTheirs: CloudSnapshotCodec.SnapshotCounts? = null,
    /** Conflict resolution in flight: choices lock. */
    val syncBusy: Boolean = false,
    val deletionUnproven: Boolean = false,
    val deletionNeedsReauth: Boolean = false,
    val deleting: Boolean = false,
)

data class AccountCallbacks(
    /** Local account chosen on the login page: onboarding next. */
    val onLocalAccount: () -> Unit = {},
    /** Demo chosen on the login page: onboarding next, demo profile. */
    val onExploreDemo: () -> Unit = {},
    /**
     * Create-account submit. The shell runs real auth; only a proved
     * session routes to onboarding. Never fired while gated.
     * Passwords pass through once and are never stored in state.
     */
    val onCreateAccount: (email: String, password: String, confirm: String) -> Unit =
        { _, _, _ -> },
    /**
     * Existing-account sign-in submit. The shell runs real auth; only
     * a proved session routes straight to the dashboard. Never fired
     * while gated.
     */
    val onSignInExisting: (email: String, password: String) -> Unit = { _, _ -> },
    /**
     * Forgot-password submit from the login page. The shell requests
     * the reset email; the link returns as a deep link and the shell
     * then shows [PasswordResetScreen]. Never fired while gated.
     */
    val onForgotPassword: (email: String) -> Unit = {},
    /**
     * New-password submit on [PasswordResetScreen] after a reset
     * link signed the user in. Passwords pass through once and are
     * never stored in state.
     */
    val onSubmitNewPassword: (newPassword: String, confirm: String) -> Unit =
        { _, _ -> },
    /**
     * Abandon the reset: the shell signs the reset-link session out
     * and returns to the login page, so a half-finished reset never
     * silently becomes a normal signed-in session.
     */
    val onCancelPasswordReset: () -> Unit = {},
    /** Conflict choice; only fired when sync is live. */
    val onSyncChoice: (ConflictChoice) -> Unit = {},
    /** Manual sync check/run; only fired when sync is live. */
    val onSyncNow: () -> Unit = {},
    val onSignOut: () -> Unit = {},
    val onSignOutEverywhere: () -> Unit = {},
    /** Password is re-proved by the repository; never stored in state. */
    val onDeleteAccount: (password: String, typedPhrase: String) -> Unit = { _, _ -> },
)

@Composable
fun AccountScreen(
    state: AccountUiState,
    callbacks: AccountCallbacks = AccountCallbacks(),
    modifier: Modifier = Modifier,
) {
    // Not signed in: the account page is the login page — the same
    // surface the shell opens with — not a settings page with a form
    // buried in it. The form itself is live only when the gate is
    // open; gated, it says so and stays disabled.
    if (state.signedInEmail == null) {
        LoginScreen(state = state, callbacks = callbacks, modifier = modifier)
        return
    }
    var showDeletion by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.GutterCompact)
            .testTag("account_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        KnowlyPageHeader(
            title = stringResource(R.string.account_title),
            eyebrow = stringResource(R.string.account_eyebrow),
        )

        state.signedInEmail.let { email ->
            KnowlyCard(modifier = Modifier.testTag("account_signed_in_card")) {
                Text(
                    text = stringResource(R.string.account_signed_in_as, email),
                    style = KnowlyTextStyles.CardTitle,
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Text(
                    text = stringResource(R.string.account_sync_not_e2e),
                    style = KnowlyTextStyles.Meta,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
        }

        SyncSection(state = state, callbacks = callbacks)

        if (state.deletionUnproven) {
            KnowlyBanner(
                title = stringResource(R.string.account_delete_unproven_title),
                body = stringResource(R.string.account_delete_unproven_body),
                status = KnowlyStatus.Destructive,
                icon = KnowlyIcons.TriangleAlert,
                modifier = Modifier.testTag("deletion_unproven_banner"),
            )
        }
        if (state.deletionNeedsReauth) {
            KnowlyBanner(
                title = stringResource(R.string.account_delete_title),
                body = stringResource(R.string.account_delete_reauth_body),
                status = KnowlyStatus.Warning,
                modifier = Modifier.testTag("deletion_reauth_banner"),
            )
        }

        KnowlyButton(
            text = stringResource(R.string.account_sign_out),
            onClick = callbacks.onSignOut,
            variant = KnowlyButtonVariant.Outline,
            fillWidth = true,
            modifier = Modifier.testTag("sign_out_button"),
        )
        KnowlyButton(
            text = stringResource(R.string.account_sign_out_everywhere),
            onClick = callbacks.onSignOutEverywhere,
            variant = KnowlyButtonVariant.Ghost,
            fillWidth = true,
            modifier = Modifier.testTag("sign_out_everywhere_button"),
        )

        if (!showDeletion) {
            KnowlyButton(
                text = stringResource(R.string.account_delete_entry),
                onClick = { showDeletion = true },
                variant = KnowlyButtonVariant.Destructive,
                fillWidth = true,
                modifier = Modifier.testTag("delete_entry_button"),
            )
        } else {
            AccountDeletionSection(
                deleting = state.deleting,
                onDelete = callbacks.onDeleteAccount,
                onCancel = { showDeletion = false },
            )
        }
    }
}

/**
 * Deletion flow: export reminder → password re-proof → typed DELETE.
 * The confirm button stays disabled until all three are satisfied;
 * the repository re-checks recent-auth and phrase server-side.
 */
@Composable
fun AccountDeletionSection(
    deleting: Boolean,
    onDelete: (password: String, typedPhrase: String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var exported by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    val canDelete = exported && password.isNotEmpty() && phrase.trim() == "DELETE"

    KnowlyCard(modifier = modifier.testTag("account_deletion_section")) {
        Text(
            text = stringResource(R.string.account_delete_title),
            style = KnowlyTextStyles.CardTitle,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = stringResource(R.string.account_delete_body),
            style = KnowlyTextStyles.Description,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.account_delete_export_reminder),
                style = KnowlyTextStyles.Stem,
                modifier = Modifier.weight(1f),
            )
            KnowlySwitch(
                checked = exported,
                onCheckedChange = { exported = it },
                contentDescription = stringResource(
                    R.string.account_delete_export_reminder,
                ),
                modifier = Modifier.testTag("deletion_export_switch"),
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyTextField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.account_delete_password_label),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            fieldTestTag = "deletion_password_field",
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyTextField(
            value = phrase,
            onValueChange = { phrase = it },
            label = stringResource(R.string.account_delete_phrase_label),
            fieldTestTag = "deletion_phrase_field",
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlyButton(
            text = stringResource(R.string.account_delete_confirm),
            onClick = { onDelete(password, phrase) },
            variant = KnowlyButtonVariant.Destructive,
            enabled = canDelete,
            loading = deleting,
            fillWidth = true,
            modifier = Modifier.testTag("deletion_confirm_button"),
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        KnowlyButton(
            text = stringResource(R.string.social_cancel),
            onClick = onCancel,
            variant = KnowlyButtonVariant.Ghost,
            enabled = !deleting,
            fillWidth = true,
        )
    }
}

/**
 * CAS conflict resolution. Nothing was overwritten; the user chooses.
 * Recovery-copy behaviour is stated before any choice is offered.
 */
@Composable
fun SyncConflictScreen(
    onChoice: (ConflictChoice) -> Unit,
    modifier: Modifier = Modifier,
    mine: CloudSnapshotCodec.SnapshotCounts? = null,
    theirs: CloudSnapshotCodec.SnapshotCounts? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.GutterCompact)
            .testTag("sync_conflict_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        KnowlyPageHeader(
            title = stringResource(R.string.sync_conflict_title),
            eyebrow = stringResource(R.string.sync_status_title),
        )
        SyncConflictChoices(
            onChoice = onChoice,
            enabled = true,
            mine = mine,
            theirs = theirs,
        )
    }
}

/**
 * The three conflict choices; Keep both merges both
 * libraries. When the coordinator's per-side counts are
 * known they render above the choices — this device vs
 * cloud — so the choice is made on sizes, not just labels.
 */
@Composable
fun SyncConflictChoices(
    onChoice: (ConflictChoice) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    mine: CloudSnapshotCodec.SnapshotCounts? = null,
    theirs: CloudSnapshotCodec.SnapshotCounts? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        Text(
            text = stringResource(R.string.sync_conflict_body),
            style = KnowlyTextStyles.Description,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        if (mine != null) {
            Text(
                text = stringResource(
                    R.string.sync_conflict_counts_mine,
                    mine.decks, mine.cards, mine.courses,
                    mine.modules, mine.exams, mine.sessions,
                    mine.notebooks, mine.notebookPages,
                ),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag(
                    "sync_conflict_counts_mine",
                ),
            )
        }
        if (theirs != null) {
            Text(
                text = stringResource(
                    R.string.sync_conflict_counts_theirs,
                    theirs.decks, theirs.cards, theirs.courses,
                    theirs.modules, theirs.exams, theirs.sessions,
                    theirs.notebooks, theirs.notebookPages,
                ),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag(
                    "sync_conflict_counts_theirs",
                ),
            )
        }
        KnowlyButton(
            text = stringResource(R.string.sync_conflict_keep_both),
            onClick = { onChoice(ConflictChoice.KEEP_BOTH) },
            enabled = enabled,
            fillWidth = true,
            modifier = Modifier.testTag("conflict_keep_both"),
        )
        KnowlyButton(
            text = stringResource(R.string.sync_conflict_take_cloud),
            onClick = { onChoice(ConflictChoice.TAKE_REMOTE) },
            variant = KnowlyButtonVariant.Outline,
            enabled = enabled,
            fillWidth = true,
            modifier = Modifier.testTag("conflict_take_cloud"),
        )
        KnowlyButton(
            text = stringResource(R.string.sync_conflict_keep_mine),
            onClick = { onChoice(ConflictChoice.KEEP_LOCAL_FORCE) },
            variant = KnowlyButtonVariant.Ghost,
            enabled = enabled,
            fillWidth = true,
            modifier = Modifier.testTag("conflict_keep_mine"),
        )
    }
}

/**
 * Sync status on the account page. Signed out/unconfigured: honest
 * off copy, no choices. Live: ready copy + Sync now; conflict
 * pending shows the Keep both / cloud / mine choices, locked while
 * resolving. Errors from the last attempt show as status text.
 */
@Composable
fun SyncSection(
    state: AccountUiState,
    callbacks: AccountCallbacks,
    modifier: Modifier = Modifier,
) {
    KnowlyCard(
        modifier = modifier.testTag(
            if (state.syncGateOpen) "sync_card" else "sync_gated_card",
        ),
    ) {
        Text(
            text = stringResource(R.string.sync_status_title),
            style = KnowlyTextStyles.CardTitle,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        when {
            !state.syncGateOpen -> Text(
                text = stringResource(R.string.sync_status_off_body),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            state.syncConflictPending -> {
                Text(
                    text = stringResource(R.string.sync_conflict_title),
                    style = KnowlyTextStyles.Stem,
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                SyncConflictChoices(
                    onChoice = callbacks.onSyncChoice,
                    enabled = !state.syncBusy,
                    mine = state.syncConflictMine,
                    theirs = state.syncConflictTheirs,
                )
            }
            else -> {
                Text(
                    text = stringResource(R.string.sync_status_ready_body),
                    style = KnowlyTextStyles.Meta,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                KnowlyButton(
                    text = stringResource(R.string.sync_now),
                    onClick = callbacks.onSyncNow,
                    enabled = !state.syncBusy,
                    modifier = Modifier.testTag("sync_now_button"),
                )
            }
        }
        state.syncStatusMessage?.let { message ->
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = message,
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.testTag("sync_status_message"),
            )
        }
    }
}

/**
 * The login page — the first page of the app (Fred's entry ruling).
 * Structure follows his inspo only: a bold full-bleed hero band with
 * an original clouds/sparkles motif, then a paper sheet with a big
 * headline, the account form, an "or" divider, and outlined
 * alternatives. Paper & Ink wins over the inspo: Knowly coral/ink,
 * bound-edition sheet radius, no copied artwork, data, or values,
 * and no social sign-in buttons Knowly cannot honour.
 *
 * Three real paths: existing account (straight to dashboard) and
 * new account (onboarding first) fire only when the gate is open and
 * the form validates — while gated they stay disabled with the
 * reason on screen. The local account (onboarding first) and demo
 * paths always work, so the page is never a dead end.
 */
@Composable
fun LoginScreen(
    state: AccountUiState,
    callbacks: AccountCallbacks = AccountCallbacks(),
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    var createAccount by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    val formValid = state.gateOpen && !state.authBusy &&
        CredentialPolicy.isEmailShapeValid(email) &&
        CredentialPolicy.passwordProblem(password) == null &&
        (!createAccount || password == confirm)

    // The paths that work today, as one prominent panel: local
    // account (onboarding -> dashboard) carries the strong fill,
    // demo sits right under it at the same size — never buried
    // below a disabled form, and never dressed up as social sign-in.
    val startPanel: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(KnowlyRadius.Card))
                .background(palette.surface2)
                .border(
                    1.dp,
                    palette.border,
                    RoundedCornerShape(KnowlyRadius.Card),
                )
                .padding(KnowlySpacing.Md)
                .testTag("login_start_panel"),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.login_start_heading),
                style = KnowlyTextStyles.CardTitle,
                color = palette.foreground,
            )
            KnowlyPrimaryButton(
                text = stringResource(R.string.login_local_cta),
                onClick = callbacks.onLocalAccount,
                leadingIcon = KnowlyIcons.BookOpen,
                size = KnowlyControlSize.Large,
                modifier = Modifier.testTag("login_local_cta"),
            )
            Text(
                text = stringResource(R.string.login_local_note),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            KnowlyButton(
                text = stringResource(R.string.login_demo_cta),
                onClick = callbacks.onExploreDemo,
                variant = KnowlyButtonVariant.Outline,
                leadingIcon = KnowlyIcons.FlaskConical,
                size = KnowlyControlSize.Large,
                fillWidth = true,
                modifier = Modifier.testTag("login_demo_cta"),
            )
            Text(
                text = stringResource(R.string.login_demo_note),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
    }

    // The account form, clean and grouped: mode toggle, fields,
    // one CTA, then the honest state banners. While gated the
    // fields stay visible but disabled; nothing is sent anywhere.
    val accountForm: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth().testTag("login_account_form"),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.login_account_heading),
                style = KnowlyTextStyles.CardTitle,
                color = palette.foreground,
            )
            // Existing vs new account: the two account paths of the
            // entry ruling, one tap apart.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(percent = 50))
                    .background(palette.surface2)
                    .border(
                        1.dp,
                        palette.border,
                        RoundedCornerShape(percent = 50),
                    )
                    .padding(4.dp)
                    .selectableGroup()
                    .testTag("login_mode_toggle"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                LoginModePill(
                    text = stringResource(R.string.login_mode_existing),
                    selected = !createAccount,
                    onClick = { createAccount = false },
                    modifier = Modifier.weight(1f).testTag("login_mode_existing"),
                )
                LoginModePill(
                    text = stringResource(R.string.login_mode_new),
                    selected = createAccount,
                    onClick = { createAccount = true },
                    modifier = Modifier.weight(1f).testTag("login_mode_new"),
                )
            }
            KnowlyTextField(
                value = email,
                onValueChange = { email = it },
                label = stringResource(R.string.login_email_label),
                placeholder = stringResource(R.string.login_email_placeholder),
                enabled = state.gateOpen && !state.authBusy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "login_email_field",
            )
            KnowlyTextField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(R.string.login_password_label),
                placeholder = stringResource(R.string.login_password_placeholder),
                enabled = state.gateOpen && !state.authBusy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "login_password_field",
            )
            if (createAccount) {
                KnowlyTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = stringResource(R.string.login_confirm_label),
                    placeholder = stringResource(R.string.login_confirm_placeholder),
                    enabled = state.gateOpen && !state.authBusy,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                    ),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    fieldTestTag = "login_confirm_field",
                )
            }
            KnowlyPrimaryButton(
                text = stringResource(
                    if (createAccount) {
                        R.string.login_create_cta
                    } else {
                        R.string.login_connect
                    },
                ),
                onClick = {
                    if (createAccount) {
                        callbacks.onCreateAccount(email.trim(), password, confirm)
                    } else {
                        callbacks.onSignInExisting(email.trim(), password)
                    }
                },
                enabled = formValid,
                loading = state.authBusy,
                size = KnowlyControlSize.Large,
                modifier = Modifier.testTag("login_account_cta"),
            )
            if (!createAccount) {
                KnowlyButton(
                    text = stringResource(R.string.login_forgot_cta),
                    onClick = { callbacks.onForgotPassword(email.trim()) },
                    variant = KnowlyButtonVariant.Link,
                    enabled = state.gateOpen && !state.authBusy &&
                        CredentialPolicy.isEmailShapeValid(email),
                    fillWidth = true,
                    modifier = Modifier.testTag("login_forgot_cta"),
                )
            }
            if (!state.gateOpen) {
                KnowlyBanner(
                    title = stringResource(R.string.account_gated_title),
                    body = stringResource(R.string.login_gated_note),
                    status = KnowlyStatus.Info,
                    icon = KnowlyIcons.ShieldCheck,
                    modifier = Modifier.testTag("account_gated_banner"),
                )
            }
            state.awaitingConfirmationEmail?.let { pendingEmail ->
                KnowlyBanner(
                    title = stringResource(R.string.login_awaiting_title),
                    body = stringResource(
                        R.string.login_awaiting_body,
                        pendingEmail,
                    ),
                    status = KnowlyStatus.Info,
                    icon = KnowlyIcons.ShieldCheck,
                    modifier = Modifier.testTag("login_awaiting_confirmation"),
                )
            }
            state.resetLinkSentEmail?.let { resetEmail ->
                KnowlyBanner(
                    title = stringResource(R.string.login_reset_sent_title),
                    body = stringResource(
                        R.string.login_reset_sent_body,
                        resetEmail,
                    ),
                    status = KnowlyStatus.Info,
                    icon = KnowlyIcons.ShieldCheck,
                    modifier = Modifier.testTag("login_reset_sent"),
                )
            }
            state.authError?.let { error ->
                KnowlyBanner(
                    title = stringResource(R.string.login_error_title),
                    body = error,
                    status = KnowlyStatus.Destructive,
                    icon = KnowlyIcons.TriangleAlert,
                    modifier = Modifier.testTag("login_auth_error"),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            // Entry screens own their bottom inset (the shell spacer
            // is skipped for full-bleed entry): shrink the scroll
            // viewport above the nav bar / keyboard so the CTA never
            // sits under either at first paint or while typing.
            .windowInsetsPadding(
                WindowInsets.navigationBars
                    .union(WindowInsets.ime)
                    .only(WindowInsetsSides.Bottom),
            )
            .verticalScroll(rememberScrollState())
            .testTag("login_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHero()
        // Paper sheet pulled up over the hero's bottom edge.
        Column(
            modifier = Modifier
                .offset(y = (-KnowlySpacing.Xl))
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(
                    RoundedCornerShape(
                        topStart = KnowlyRadius.Sheet,
                        topEnd = KnowlyRadius.Sheet,
                    ),
                )
                .background(palette.background)
                // Side cutout only (landscape punch-hole): the outer
                // column already owns the bottom inset, so padding
                // nav bars again here would double it.
                .windowInsetsPadding(
                    WindowInsets.displayCutout
                        .only(WindowInsetsSides.Horizontal),
                )
                .padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Md,
                    bottom = KnowlySpacing.Xl,
                )
                .testTag("login_sheet"),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.login_headline),
                style = KnowlyTextStyles.PageTitleCompact,
                color = palette.foreground,
            )
            Text(
                text = stringResource(R.string.login_sub),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
            // Gate open: the account form leads, start panel is the
            // alternative. Gate closed (shipped default): the paths
            // that actually work lead, the disabled form follows.
            if (state.gateOpen) {
                accountForm()
                LoginDivider()
                startPanel()
            } else {
                startPanel()
                LoginDivider()
                accountForm()
            }
            Text(
                text = stringResource(R.string.login_terms),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            Text(
                text = stringResource(R.string.login_no_social),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
    }
}

/**
 * Password-entry screen completing a password-reset deep link:
 * exchanging the reset code already signed the user in, and this
 * collects the new password (the repository enforces the
 * recent-auth window and confirmation match). It owns the whole
 * window like the login page until the password is set — routing
 * then goes straight to the dashboard as an existing account — or
 * the reset is cancelled, which signs the reset-link session out
 * back to login. Password fields are plain `remember`, never
 * saveable: a new password must not land in saved instance state.
 */
@Composable
fun PasswordResetScreen(
    state: AccountUiState,
    callbacks: AccountCallbacks = AccountCallbacks(),
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val formValid = !state.authBusy &&
        CredentialPolicy.passwordProblem(newPassword) == null &&
        newPassword == confirm

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .windowInsetsPadding(
                WindowInsets.navigationBars
                    .union(WindowInsets.ime)
                    .only(WindowInsetsSides.Bottom),
            )
            .verticalScroll(rememberScrollState())
            .testTag("password_reset_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHero()
        Column(
            modifier = Modifier
                .offset(y = (-KnowlySpacing.Xl))
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(
                    RoundedCornerShape(
                        topStart = KnowlyRadius.Sheet,
                        topEnd = KnowlyRadius.Sheet,
                    ),
                )
                .background(palette.background)
                .windowInsetsPadding(
                    WindowInsets.displayCutout
                        .only(WindowInsetsSides.Horizontal),
                )
                .padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Md,
                    bottom = KnowlySpacing.Xl,
                )
                .testTag("password_reset_sheet"),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.password_reset_headline),
                style = KnowlyTextStyles.PageTitleCompact,
                color = palette.foreground,
            )
            Text(
                text = if (state.signedInEmail != null) {
                    stringResource(
                        R.string.password_reset_sub_email,
                        state.signedInEmail,
                    )
                } else {
                    stringResource(R.string.password_reset_sub)
                },
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
            KnowlyTextField(
                value = newPassword,
                onValueChange = { newPassword = it },
                label = stringResource(R.string.password_reset_new_label),
                placeholder = stringResource(
                    R.string.password_reset_new_placeholder,
                ),
                enabled = !state.authBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                ),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "password_reset_new_field",
            )
            KnowlyTextField(
                value = confirm,
                onValueChange = { confirm = it },
                label = stringResource(R.string.login_confirm_label),
                placeholder = stringResource(
                    R.string.login_confirm_placeholder,
                ),
                enabled = !state.authBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                ),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "password_reset_confirm_field",
            )
            KnowlyPrimaryButton(
                text = stringResource(R.string.password_reset_cta),
                onClick = {
                    callbacks.onSubmitNewPassword(newPassword, confirm)
                },
                enabled = formValid,
                loading = state.authBusy,
                size = KnowlyControlSize.Large,
                modifier = Modifier.testTag("password_reset_cta"),
            )
            state.authError?.let { error ->
                KnowlyBanner(
                    title = stringResource(R.string.password_reset_error_title),
                    body = error,
                    status = KnowlyStatus.Destructive,
                    icon = KnowlyIcons.TriangleAlert,
                    modifier = Modifier.testTag("password_reset_error"),
                )
            }
            KnowlyButton(
                text = stringResource(R.string.password_reset_cancel),
                onClick = callbacks.onCancelPasswordReset,
                variant = KnowlyButtonVariant.Outline,
                enabled = !state.authBusy,
                fillWidth = true,
                modifier = Modifier.testTag("password_reset_cancel"),
            )
            Text(
                text = stringResource(R.string.password_reset_cancel_note),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LoginModePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) palette.foreground else Color.Transparent)
            // Canonical tab semantics: selectable is the one merge
            // root carrying OnClick + selected + Role.Tab, so the
            // label is spoken once and which of existing/new
            // account is active is announced (the old clickable +
            // hand-rolled semantics pair is the pattern that broke
            // merged OnClick on KnowlyChip).
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = KnowlyTextStyles.CardTitle,
            color = if (selected) palette.background else palette.mutedForeground,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoginDivider() {
    val palette = LocalKnowlyPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        Box(
            Modifier.weight(1f).height(1.dp).background(palette.border),
        )
        Text(
            text = stringResource(R.string.login_or),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Box(
            Modifier.weight(1f).height(1.dp).background(palette.border),
        )
    }
}

/**
 * Bold coral/grape login hero (Fred's inspo structure, original
 * motif): a coral block carrying the Paper & Ink dot-grid, paper
 * clouds, a solid grape disc with an ink ring bleeding off the
 * corner, four-point sparkles, and the flame logo stamped in a
 * paper disc over the wordmark and a lemon tagline pill. Block
 * colours are identical in both themes and pair with ink only, so
 * dark mode keeps the same hero. Static canvas — no animation at
 * all, so reduced-motion is inherent and Potato only drops the
 * dot-grid texture (the design system's own rule). Bleeds under
 * the status bar/cutout; only the brand block is inset-safe, and
 * the status bar gets dark icons while the coral is on screen
 * (restored to the theme style on the way out, like onboarding).
 */
@Composable
private fun LoginHero() {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current

    // Coral is light in both themes: dark status icons even when
    // the app theme is dark. LocalContext may be the shell's
    // localized configuration context, so unwrap to the activity.
    val localContext = LocalContext.current
    val activity = remember(localContext) {
        generateSequence(localContext) {
            (it as? ContextWrapper)?.baseContext
        }.filterIsInstance<ComponentActivity>().firstOrNull()
    }
    val darkBackground = palette.isDark
    SideEffect {
        activity?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ) { darkBackground },
        )
    }
    DisposableEffect(activity, darkBackground) {
        onDispose {
            activity?.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { darkBackground },
                navigationBarStyle = SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { darkBackground },
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            // Sized so the sheet's leading CTA starts above the
            // fold on a small phone; 300dp buried it. Min, not
            // fixed: at 200% text the brand block outgrows 216dp
            // and the tagline clipped under the sheet. Bottom
            // padding reserves the sheet's Xl overlap so the
            // tagline never sits beneath it.
            .heightIn(min = 216.dp)
            .background(palette.blockCoral)
            .padding(bottom = KnowlySpacing.Xl)
            .testTag("login_hero"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Paper dot-grid texture (off in Potato).
            if (motion.dotGridVisible) {
                val step = 28.dp.toPx()
                var x = step / 2f
                while (x < size.width) {
                    var y = step / 2f
                    while (y < size.height) {
                        drawCircle(
                            color = palette.ink.copy(alpha = 0.13f),
                            radius = 1.6.dp.toPx(),
                            center = Offset(x, y),
                        )
                        y += step
                    }
                    x += step
                }
            }
            // Paper clouds: overlapping circles along the top edge.
            val cloud = Color.White.copy(alpha = 0.30f)
            listOf(
                Triple(0.08f, 0.06f, 0.20f),
                Triple(0.28f, 0.00f, 0.24f),
                Triple(0.76f, 0.02f, 0.22f),
                Triple(0.96f, 0.12f, 0.17f),
            ).forEach { (fx, fy, fr) ->
                drawCircle(
                    color = cloud,
                    radius = size.width * fr,
                    center = Offset(size.width * fx, size.height * fy),
                )
            }
            // Grape disc bleeding off the bottom-right corner, ink
            // ring so it reads as a bound-edition stamp, not a wash.
            val grapeCenter = Offset(size.width * 1.00f, size.height * 1.04f)
            val grapeRadius = size.width * 0.34f
            drawCircle(palette.blockGrape, grapeRadius, grapeCenter)
            drawCircle(
                color = palette.ink,
                radius = grapeRadius,
                center = grapeCenter,
                style = Stroke(width = 2.dp.toPx()),
            )
            // Lemon disc top-left, same stamp treatment, smaller.
            val lemonCenter = Offset(size.width * 0.02f, size.height * 0.52f)
            val lemonRadius = size.width * 0.11f
            drawCircle(palette.blockLemon, lemonRadius, lemonCenter)
            drawCircle(
                color = palette.ink,
                radius = lemonRadius,
                center = lemonCenter,
                style = Stroke(width = 2.dp.toPx()),
            )
            // Thin ink arc sweeping behind the brand block.
            drawArc(
                color = palette.ink.copy(alpha = 0.35f),
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(-size.width * 0.10f, size.height * 0.18f),
                size = androidx.compose.ui.geometry.Size(
                    size.width * 1.20f,
                    size.height * 0.95f,
                ),
                style = Stroke(width = 1.5.dp.toPx()),
            )
            // Sparkles: four-point stars, dp-scaled so they hold
            // their size on every density.
            listOf(
                Triple(0.16f, 0.34f, 11.dp),
                Triple(0.85f, 0.30f, 13.dp),
                Triple(0.70f, 0.58f, 8.dp),
                Triple(0.24f, 0.72f, 8.dp),
                Triple(0.90f, 0.68f, 7.dp),
            ).forEach { (fx, fy, radius) ->
                val cx = size.width * fx
                val cy = size.height * fy
                val r = radius.toPx()
                val path = Path().apply {
                    moveTo(cx, cy - r)
                    quadraticTo(cx, cy, cx + r, cy)
                    quadraticTo(cx, cy, cx, cy + r)
                    quadraticTo(cx, cy, cx - r, cy)
                    quadraticTo(cx, cy, cx, cy - r)
                    close()
                }
                drawPath(path, Color.White.copy(alpha = 0.92f))
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                // Brand block clears the punch-hole/status bar;
                // the coral itself bleeds under both. Top +
                // horizontal only, so a landscape cutout never
                // shoves the block up from the bottom.
                .windowInsetsPadding(
                    WindowInsets.statusBars.only(WindowInsetsSides.Top),
                )
                .windowInsetsPadding(
                    WindowInsets.displayCutout
                        .only(WindowInsetsSides.Horizontal),
                )
                .padding(bottom = KnowlySpacing.Md),
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, palette.ink, CircleShape)
                    .testTag("login_hero_stamp"),
                contentAlignment = Alignment.Center,
            ) {
                KnowlyLogo(size = 54.dp)
            }
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = stringResource(R.string.login_brand),
                style = KnowlyTextStyles.PageTitleCompact,
                color = palette.ink,
            )
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = stringResource(R.string.login_hero_tagline),
                style = KnowlyTextStyles.Meta,
                color = palette.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(palette.blockLemon)
                    .border(
                        1.dp,
                        palette.ink,
                        RoundedCornerShape(percent = 50),
                    )
                    .padding(
                        horizontal = KnowlySpacing.Sm,
                        vertical = KnowlySpacing.Xxs,
                    )
                    .testTag("login_hero_tagline"),
            )
        }
    }
}
