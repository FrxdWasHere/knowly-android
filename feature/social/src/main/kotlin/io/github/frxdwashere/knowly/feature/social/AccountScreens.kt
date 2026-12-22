package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.CredentialPolicy
import io.github.frxdwashere.knowly.core.identity.ProfileKind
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
     * Sync gate open (config + SYNC feature gate + signed in).
     * Fail-closed by construction: the shell passes false until
     * live sync is wired and proven, so conflict choices are
     * unreachable in the shipped default.
     */
    val syncGateOpen: Boolean = false,
    /** A CAS conflict is waiting for the user's choice. */
    val syncConflictPending: Boolean = false,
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
    /** Conflict choice; only fired when the sync gate is open. */
    val onSyncChoice: (ConflictChoice) -> Unit = {},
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
            modifier = Modifier.testTag("deletion_password_field"),
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyTextField(
            value = phrase,
            onValueChange = { phrase = it },
            label = stringResource(R.string.account_delete_phrase_label),
            modifier = Modifier.testTag("deletion_phrase_field"),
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
        SyncConflictChoices(onChoice = onChoice, enabled = true)
    }
}

/** The three conflict choices; Keep both merges both libraries. */
@Composable
fun SyncConflictChoices(
    onChoice: (ConflictChoice) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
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
 * Sync status on the account page. Gate closed (shipped default):
 * honest off copy, no choices. Gate open + conflict pending: the
 * Keep both / cloud / mine choices, locked while resolving.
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
                )
            }
            else -> Text(
                text = stringResource(R.string.sync_status_ready_body),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            // Entry screens own their bottom inset (the shell spacer
            // is skipped for full-bleed entry): shrink the scroll
            // viewport above the nav bar so the CTA never sits under
            // it at first paint, not only after scrolling to the end.
            .windowInsetsPadding(
                WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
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
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout),
                )
                .padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Lg,
                    bottom = KnowlySpacing.Xl,
                )
                .testTag("login_sheet"),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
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

            // Honest gated form: fields visible but disabled while
            // accounts are not switched on; nothing is sent anywhere.
            KnowlyTextField(
                value = email,
                onValueChange = { email = it },
                label = stringResource(R.string.login_email_label),
                placeholder = stringResource(R.string.login_email_placeholder),
                enabled = state.gateOpen && !state.authBusy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().testTag("login_email_field"),
            )
            KnowlyTextField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(R.string.login_password_label),
                placeholder = stringResource(R.string.login_password_placeholder),
                enabled = state.gateOpen && !state.authBusy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("login_password_field"),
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
                    modifier = Modifier.fillMaxWidth()
                        .testTag("login_confirm_field"),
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

            LoginDivider()

            // The working path today, so it carries the strong fill:
            // local account -> onboarding -> dashboard.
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
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            KnowlyButton(
                text = stringResource(R.string.login_demo_cta),
                onClick = callbacks.onExploreDemo,
                variant = KnowlyButtonVariant.Outline,
                leadingIcon = KnowlyIcons.FlaskConical,
                fillWidth = true,
                modifier = Modifier.testTag("login_demo_cta"),
            )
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
                WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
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
                    WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout),
                )
                .padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Lg,
                    bottom = KnowlySpacing.Xl,
                )
                .testTag("password_reset_sheet"),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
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
                modifier = Modifier.fillMaxWidth()
                    .testTag("password_reset_new_field"),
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
                modifier = Modifier.fillMaxWidth()
                    .testTag("password_reset_confirm_field"),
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
            .background(if (selected) palette.ink else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = text }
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
 * Bold coral login hero (Fred's inspo structure, original motif):
 * canvas clouds + sparkles + a grape arc over a coral block, Knowly
 * flame logo and wordmark. Static canvas — no animation cost,
 * Potato-safe. Bleeds under the status bar/cutout; only the logo
 * block is inset-safe.
 */
@Composable
private fun LoginHero() {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .background(palette.blockCoral)
            .testTag("login_hero"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cloud = palette.blockPink.copy(alpha = 0.45f)
            val grape = palette.blockGrape.copy(alpha = 0.35f)
            // Clouds: overlapping circles along the top edge.
            listOf(
                Triple(0.10f, 0.10f, 0.20f),
                Triple(0.30f, 0.03f, 0.26f),
                Triple(0.78f, 0.07f, 0.24f),
                Triple(0.97f, 0.16f, 0.18f),
            ).forEach { (fx, fy, fr) ->
                drawCircle(
                    color = cloud,
                    radius = size.width * fr,
                    center = androidx.compose.ui.geometry.Offset(
                        size.width * fx,
                        size.height * fy,
                    ),
                )
            }
            drawCircle(
                color = grape,
                radius = size.width * 0.30f,
                center = androidx.compose.ui.geometry.Offset(
                    size.width * 1.02f,
                    size.height * 1.02f,
                ),
            )
            // Sparkles: four-point stars.
            val sparkle = palette.surface.copy(alpha = 0.9f)
            listOf(0.16f to 0.42f, 0.84f to 0.36f, 0.68f to 0.62f, 0.26f to 0.70f)
                .forEach { (fx, fy) ->
                    val cx = size.width * fx
                    val cy = size.height * fy
                    val r = 12f
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(cx, cy - r)
                        quadraticTo(cx, cy, cx + r, cy)
                        quadraticTo(cx, cy, cx, cy + r)
                        quadraticTo(cx, cy, cx - r, cy)
                        quadraticTo(cx, cy, cx, cy - r)
                        close()
                    }
                    drawPath(path, sparkle)
                }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.windowInsetsPadding(
                WindowInsets.statusBars.union(WindowInsets.displayCutout),
            ),
        ) {
            KnowlyLogo(size = 88.dp)
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = stringResource(R.string.login_brand),
                style = KnowlyTextStyles.PageTitleCompact,
                color = palette.ink,
            )
        }
    }
}
