package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette

/**
 * Block/report flows (audit §5.5). Copy is honest: block is total and
 * silent, the reporter is never exposed, and a report goes to a
 * staffed moderation queue — the SOCIAL gate includes the MOD drill,
 * so these dialogs are unreachable until that is proven.
 */

@Composable
fun BlockConfirmDialog(
    displayName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    KnowlyConfirmDialog(
        title = stringResource(R.string.social_block_title, displayName),
        body = stringResource(R.string.social_block_body),
        confirmText = stringResource(R.string.social_block_confirm),
        dismissText = stringResource(R.string.social_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
        closeContentDescription = stringResource(R.string.social_close),
    )
}

/**
 * Report dialog with the reason picker inside the dialog surface so
 * TalkBack order stays title → explanation → reasons → details →
 * actions. Submit stays disabled until a reason is chosen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportDialog(
    onSubmit: (ReportReason, String?) -> Unit,
    onDismiss: () -> Unit,
    submitting: Boolean = false,
) {
    val palette = LocalKnowlyPalette.current
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    Dialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !submitting,
            dismissOnClickOutside = !submitting,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KnowlySpacing.Lg)
                .widthIn(max = 480.dp)
                .testTag("report_dialog"),
            shape = RoundedCornerShape(KnowlyRadius.Dialog),
            color = palette.surface,
            contentColor = palette.foreground,
            border = BorderStroke(KnowlyBorder.Hairline, palette.border),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(KnowlySpacing.DialogPadding),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                Text(
                    text = stringResource(R.string.social_report_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                )
                Text(
                    text = stringResource(R.string.social_report_body),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
                ReportReasonPicker(
                    selected = reason,
                    onSelect = { reason = it },
                    details = details,
                    onDetailsChange = { details = it },
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    KnowlyButton(
                        text = stringResource(R.string.social_cancel),
                        onClick = onDismiss,
                        variant = KnowlyButtonVariant.Ghost,
                        enabled = !submitting,
                    )
                    Spacer(Modifier.padding(horizontal = KnowlySpacing.Xxs))
                    KnowlyButton(
                        text = stringResource(R.string.social_report_submit),
                        onClick = {
                            reason?.let {
                                onSubmit(it, details.takeIf { d -> d.isNotBlank() })
                            }
                        },
                        enabled = reason != null,
                        loading = submitting,
                        modifier = Modifier.testTag("report_submit"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportReasonPicker(
    selected: ReportReason?,
    onSelect: (ReportReason) -> Unit,
    details: String,
    onDetailsChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reasons = listOf(
        ReportReason.HARASSMENT to R.string.social_report_reason_harassment,
        ReportReason.HATE to R.string.social_report_reason_hate,
        ReportReason.SEXUAL_CONTENT to R.string.social_report_reason_sexual,
        ReportReason.VIOLENCE_OR_THREATS to R.string.social_report_reason_threats,
        ReportReason.SELF_HARM to R.string.social_report_reason_self_harm,
        ReportReason.SPAM_OR_SCAM to R.string.social_report_reason_spam,
        ReportReason.PRIVACY to R.string.social_report_reason_privacy,
        ReportReason.OTHER to R.string.social_report_reason_other,
    )
    Column(
        modifier = modifier.testTag("report_reason_picker"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        ) {
            for ((value, labelRes) in reasons) {
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = selected == value,
                    onClick = { onSelect(value) },
                )
            }
        }
        KnowlyTextField(
            value = details,
            onValueChange = onDetailsChange,
            label = stringResource(R.string.social_report_details_label),
            singleLine = false,
            minLines = 2,
        )
    }
}

@Composable
fun ReportSentBanner(modifier: Modifier = Modifier) {
    KnowlyBanner(
        title = stringResource(R.string.social_report_sent_title),
        body = stringResource(R.string.social_report_sent_body),
        status = KnowlyStatus.Success,
        modifier = modifier.testTag("report_sent"),
    )
}
