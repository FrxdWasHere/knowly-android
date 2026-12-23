package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDialog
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
 * Report dialog on the paper KnowlyDialog shell (not a hand-rolled
 * stock M3 surface): the shell scrolls, rides above the keyboard
 * via imePadding for the details field, and stacks the actions on
 * narrow widths so long EN/FIL labels never squeeze. The reason
 * picker stays inside the dialog so TalkBack order is title →
 * explanation → reasons → details → actions. Submit stays disabled
 * until a reason is chosen; while submitting the shell is not
 * dismissible and the confirm shows its loading state.
 */
@Composable
fun ReportDialog(
    onSubmit: (ReportReason, String?) -> Unit,
    onDismiss: () -> Unit,
    submitting: Boolean = false,
) {
    val palette = LocalKnowlyPalette.current
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    KnowlyDialog(
        title = stringResource(R.string.social_report_title),
        confirmText = stringResource(R.string.social_report_submit),
        dismissText = stringResource(R.string.social_cancel),
        confirmEnabled = reason != null,
        loading = submitting,
        closeContentDescription = stringResource(R.string.social_close),
        modifier = Modifier.testTag("report_dialog"),
        confirmModifier = Modifier.testTag("report_submit"),
        onConfirm = {
            reason?.let {
                onSubmit(it, details.takeIf { d -> d.isNotBlank() })
            }
        },
        onDismiss = onDismiss,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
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
