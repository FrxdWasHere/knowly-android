package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLogo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.sync.ConflictChoice

/**
 * Account, sync-status, conflict-resolution, and account-deletion UI.
 * Gated by default: when the ACCOUNT/SYNC gates are closed the screen
 * says so plainly and offers no sign-in form that would fake a live
 * path. Deletion copy never claims success the server did not prove.
 */
data class AccountUiState(
    val profileKind: ProfileKind = ProfileKind.LOCAL,
    val gateOpen: Boolean = false,
    val signedInEmail: String? = null,
    val deletionUnproven: Boolean = false,
    val deletionNeedsReauth: Boolean = false,
    val deleting: Boolean = false,
)

data class AccountCallbacks(
    /** Demo/local switch from the gated login hero. */
    val onToggleDemo: () -> Unit = {},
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

        if (!state.gateOpen) {
            LoginHero()
            Text(
                text = stringResource(R.string.login_headline),
                style = KnowlyTextStyles.PageTitleCompact,
                color = LocalKnowlyPalette.current.foreground,
            )
            Text(
                text = stringResource(R.string.login_sub),
                style = KnowlyTextStyles.Description,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            // Honest gated form: fields visible but disabled, Connect
            // disabled, no social buttons we cannot honour.
            KnowlyTextField(
                value = "",
                onValueChange = {},
                label = stringResource(R.string.login_email_label),
                placeholder = stringResource(R.string.login_email_placeholder),
                enabled = false,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.testTag("login_email_field"),
            )
            KnowlyTextField(
                value = "",
                onValueChange = {},
                label = stringResource(R.string.login_password_label),
                placeholder = stringResource(R.string.login_password_placeholder),
                enabled = false,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.testTag("login_password_field"),
            )
            KnowlyPrimaryButton(
                text = stringResource(R.string.login_connect),
                onClick = {},
                enabled = false,
            )
            Text(
                text = stringResource(R.string.login_gated_note),
                style = KnowlyTextStyles.Description,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            KnowlyPrimaryButton(
                text = stringResource(
                    if (state.profileKind == ProfileKind.DEMO) {
                        R.string.login_local_cta
                    } else {
                        R.string.login_demo_cta
                    },
                ),
                onClick = callbacks.onToggleDemo,
                leadingIcon = KnowlyIcons.FlaskConical,
            )
            Text(
                text = stringResource(R.string.login_terms),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            Text(
                text = stringResource(R.string.login_no_social),
                style = KnowlyTextStyles.Meta,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            KnowlyBanner(
                title = stringResource(R.string.account_gated_title),
                body = stringResource(R.string.account_gated_body),
                status = KnowlyStatus.Info,
                icon = KnowlyIcons.ShieldCheck,
                modifier = Modifier.testTag("account_gated_banner"),
            )
            KnowlySectionHeader(text = stringResource(R.string.sync_status_title))
            Text(
                text = stringResource(R.string.sync_status_off_body),
                style = KnowlyTextStyles.Description,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            return@Column
        }

        state.signedInEmail?.let { email ->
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
        Text(
            text = stringResource(R.string.sync_conflict_body),
            style = KnowlyTextStyles.Description,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        KnowlyButton(
            text = stringResource(R.string.sync_conflict_keep_both),
            onClick = { onChoice(ConflictChoice.KEEP_BOTH) },
            fillWidth = true,
            modifier = Modifier.testTag("conflict_keep_both"),
        )
        KnowlyButton(
            text = stringResource(R.string.sync_conflict_take_cloud),
            onClick = { onChoice(ConflictChoice.TAKE_REMOTE) },
            variant = KnowlyButtonVariant.Outline,
            fillWidth = true,
            modifier = Modifier.testTag("conflict_take_cloud"),
        )
        KnowlyButton(
            text = stringResource(R.string.sync_conflict_keep_mine),
            onClick = { onChoice(ConflictChoice.KEEP_LOCAL_FORCE) },
            variant = KnowlyButtonVariant.Ghost,
            fillWidth = true,
            modifier = Modifier.testTag("conflict_keep_mine"),
        )
    }
}

/**
 * Bold coral/grape login hero (Fred's inspo, original motif): canvas
 * clouds + sparkles over a coral block, Knowly flame logo and book
 * glyph. Static canvas — no animation cost, Potato-safe.
 */
@Composable
private fun LoginHero() {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(KnowlyRadius.Card))
            .background(palette.blockCoral),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cloud = palette.blockPink.copy(alpha = 0.55f)
            val grape = palette.blockGrape.copy(alpha = 0.35f)
            // Clouds: overlapping circles along the top edge.
            listOf(
                Triple(0.12f, 0.10f, 0.20f),
                Triple(0.30f, 0.04f, 0.26f),
                Triple(0.78f, 0.08f, 0.24f),
                Triple(0.95f, 0.16f, 0.18f),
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
                    size.height * 1.05f,
                ),
            )
            // Sparkles: four-point stars.
            val sparkle = palette.surface.copy(alpha = 0.9f)
            listOf(0.16f to 0.42f, 0.84f to 0.36f, 0.68f to 0.62f).forEach { (fx, fy) ->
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            KnowlyLogo(size = 72.dp)
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnowlyIcon(icon = KnowlyIcons.BookOpen, tint = palette.ink)
                Spacer(Modifier.size(KnowlySpacing.Xs))
                Text(
                    text = stringResource(R.string.account_title),
                    style = KnowlyTextStyles.CardTitle,
                    color = palette.ink,
                )
            }
        }
    }
}
