package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.LabelChipsRow
import io.github.frxdwashere.knowly.core.designsystem.binderLabelDisplayText
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLoadingSpinner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.wash
import io.github.frxdwashere.knowly.core.model.BinderLabel
import kotlinx.coroutines.delay

/** Shared reader chrome: header, message banner, load states, meta rows. */

/**
 * Calm reader chrome (spacious redesign, Fred 2026-12-23): the back
 * control and actions get their own quiet top row, then the eyebrow
 * and a full-width display title — the title is never squeezed
 * between buttons. Content sits in a centred reading column capped
 * at [READER_COLUMN_MAX] with an adaptive gutter, so lessons stay a
 * comfortable measure on tablets/foldables instead of stretching
 * edge to edge, and the title wraps freely at 200% text.
 */
internal val READER_COLUMN_MAX = 680.dp

@Composable
fun ReaderScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    message: ReaderMessage? = null,
    onClearMessage: () -> Unit = {},
    actions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    LaunchedEffect(message) {
        if (message != null) {
            delay(6_000)
            onClearMessage()
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val gutter = KnowlySpacing.gutterForWidth(maxWidth)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = READER_COLUMN_MAX + gutter * 2)
                .fillMaxSize()
                .padding(horizontal = gutter),
        ) {
            Spacer(Modifier.height(KnowlySpacing.Md))
            if (onBack != null || actions != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (onBack != null) {
                        KnowlyIconButton(
                            icon = KnowlyIcons.ChevronLeft,
                            contentDescription = stringResource(
                                R.string.reader_back,
                            ),
                            onClick = onBack,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    actions?.invoke()
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }
            if (eyebrow != null) {
                KnowlyEyebrow(text = eyebrow)
                Spacer(Modifier.height(KnowlySpacing.Xs))
            }
            Text(
                text = title,
                // The header is fixed above the scrolling column,
                // so detail/reading titles step down one size —
                // calm and full width without eating the viewport.
                style = if (onBack == null) {
                    KnowlyTextStyles.PageTitleCompact
                } else {
                    MaterialTheme.typography.headlineLarge
                },
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(KnowlySpacing.Lg))
            if (message != null) {
                ReaderMessageBanner(message, onClearMessage)
                Spacer(Modifier.height(KnowlySpacing.Lg))
            }
            Box(modifier = Modifier.weight(1f)) { content() }
        }
    }
}

@Composable
fun ReaderMessageBanner(message: ReaderMessage, onDismiss: () -> Unit) {
    val (titleRes, status) = when (message) {
        ReaderMessage.SAVED -> R.string.reader_saved to KnowlyStatus.Success
        ReaderMessage.ANSWER_RECORDED ->
            R.string.reader_answer_saved to KnowlyStatus.Success
        ReaderMessage.SAVE_FAILED ->
            R.string.reader_save_failed to KnowlyStatus.Destructive
        ReaderMessage.EXPORT_FAILED ->
            R.string.reader_export_failed to KnowlyStatus.Destructive
        ReaderMessage.DELETE_FAILED ->
            R.string.reader_delete_failed to KnowlyStatus.Destructive
        ReaderMessage.DEMO_NOT_SAVED ->
            R.string.reader_demo_not_saved to KnowlyStatus.Warning
    }
    KnowlyBanner(
        title = stringResource(titleRes),
        status = status,
        actionText = stringResource(R.string.reader_dismiss),
        onAction = onDismiss,
    )
}

@Composable
fun ReaderDemoBanner() {
    KnowlyBanner(
        title = stringResource(R.string.reader_demo_title),
        body = stringResource(R.string.reader_demo_body),
        status = KnowlyStatus.Info,
        icon = KnowlyIcons.EyeOff,
    )
}

@Composable
fun ReaderLoading() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(KnowlySpacing.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        KnowlyLoadingSpinner(
            contentDescription = stringResource(R.string.reader_loading),
        )
        Text(
            text = stringResource(R.string.reader_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

@Composable
fun ReaderLoadFailed(onRetry: () -> Unit) {
    KnowlyEmptyState(
        title = stringResource(R.string.reader_load_failed_title),
        body = stringResource(R.string.reader_load_failed_body),
        icon = KnowlyIcons.TriangleAlert,
        actionText = stringResource(R.string.reader_retry),
        onAction = onRetry,
    )
}

@Composable
fun ReaderNotFound() {
    KnowlyEmptyState(
        title = stringResource(R.string.reader_not_found_title),
        body = stringResource(R.string.reader_not_found_body),
        icon = KnowlyIcons.Inbox,
    )
}

/** Parse an authored `#rrggbb`/`#aarrggbb` colour token; null if invalid. */
fun parseHexColor(token: String?): Color? {
    val hex = token?.trim()?.removePrefix("#") ?: return null
    if (hex.length != 6 && hex.length != 8) return null
    val value = hex.toLongOrNull(16) ?: return null
    return if (hex.length == 6) {
        Color(0xFF000000 or value)
    } else {
        Color(value)
    }
}

/** Identity tile: authored emoji on its colour wash, else a Lucide icon. */
@Composable
fun ReaderIdentityTile(
    emoji: String?,
    colorToken: String?,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 48.dp,
) {
    val palette = LocalKnowlyPalette.current
    val color = parseHexColor(colorToken) ?: palette.primary
    val washBase = if (palette.isDark) palette.background else palette.surface
    Box(
        modifier = modifier
            .size(size)
            .background(
                color.wash(washBase, 0.16f),
                RoundedCornerShape(KnowlySpacing.Sm),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!emoji.isNullOrBlank()) {
            Text(text = emoji, style = MaterialTheme.typography.titleLarge)
        } else {
            KnowlyIcon(icon = fallbackIcon, tint = color)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderMetaChips(chips: List<String>, modifier: Modifier = Modifier) {
    val visible = chips.filter { it.isNotBlank() }
    if (visible.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        visible.forEach { chip -> KnowlyChip(text = chip) }
    }
}

/** Progress bar with a spoken/text percent (never colour-only). */
@Composable
fun ReaderProgressRow(fraction: Double, modifier: Modifier = Modifier) {
    val percent = percentOf(fraction)
    val description = stringResource(R.string.reader_percent_complete, percent)
    Column(modifier = modifier.fillMaxWidth()) {
        KnowlyProgressIndicator(
            progress = { fraction.coerceIn(0.0, 1.0).toFloat() },
            contentDescription = description,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

/** Tappable library/detail row card with identity tile and meta text. */
@Composable
fun ReaderRowCard(
    title: String,
    subtitle: String?,
    meta: String,
    emoji: String?,
    colorToken: String?,
    fallbackIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    archived: Boolean = false,
    progressFraction: Double? = null,
    binderLabels: List<BinderLabel> = emptyList(),
    labelIds: List<String> = emptyList(),
) {
    val palette = LocalKnowlyPalette.current
    val stuckLabels = labelIds.mapNotNull { id ->
        binderLabels.firstOrNull { it.id == id }
    }
    val description = listOfNotNull(
        title,
        subtitle?.takeIf { it.isNotBlank() },
        meta,
        if (favorite) stringResource(R.string.reader_favorite) else null,
        if (archived) stringResource(R.string.reader_archived) else null,
        stuckLabels.takeIf { it.isNotEmpty() }?.joinToString(", ") {
            binderLabelDisplayText(it)
        },
    ).joinToString(". ")
    KnowlyCard(
        modifier = modifier,
        onClick = onClick,
        contentDescription = description,
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ReaderIdentityTile(
                emoji, colorToken, fallbackIcon, size = 56.dp,
            )
            Spacer(Modifier.width(KnowlySpacing.Md))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (favorite) {
                        Spacer(Modifier.width(KnowlySpacing.Xs))
                        KnowlyIcon(
                            icon = KnowlyIcons.Star,
                            tint = palette.primary,
                        )
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(KnowlySpacing.Xxs))
                    Text(
                        text = subtitle,
                        style = KnowlyTextStyles.Description,
                        color = palette.mutedForeground,
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
                if (stuckLabels.isNotEmpty()) {
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    LabelChipsRow(
                        labels = binderLabels,
                        labelIds = labelIds,
                    )
                }
                if (progressFraction != null && progressFraction > 0.0) {
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    ReaderProgressRow(progressFraction)
                }
            }
            Spacer(Modifier.width(KnowlySpacing.Sm))
            KnowlyIcon(
                icon = KnowlyIcons.ChevronRight,
                tint = palette.mutedForeground,
            )
        }
    }
}

/**
 * Favorite / export / delete actions. Export is the one clear
 * action; favourite/delete stay quiet icon controls. On a narrow
 * column or at large font scale the row stacks — Export full width
 * first, icons below — instead of crushing the Export label
 * between two 48dp targets (200% text, long Filipino copy).
 */
@Composable
fun ReaderDetailActions(
    favorite: Boolean?,
    busy: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val fontScale = LocalDensity.current.fontScale
    @Composable
    fun FavoriteButton() {
        if (favorite != null && onToggleFavorite != null) {
            KnowlyIconButton(
                icon = KnowlyIcons.Star,
                contentDescription = stringResource(
                    if (favorite) {
                        R.string.reader_favorite_remove
                    } else {
                        R.string.reader_favorite_add
                    },
                ),
                onClick = onToggleFavorite,
                enabled = !busy,
                tint = if (favorite) palette.primary else palette.mutedForeground,
            )
        }
    }
    @Composable
    fun DeleteButton() {
        KnowlyIconButton(
            icon = KnowlyIcons.Trash,
            contentDescription = stringResource(R.string.reader_delete),
            onClick = onDelete,
            enabled = !busy,
            tint = palette.destructive,
        )
    }
    @Composable
    fun ExportButton() {
        io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton(
            text = stringResource(R.string.reader_export),
            leadingIcon = KnowlyIcons.Upload,
            enabled = !busy,
            onClick = onExport,
        )
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        if (maxWidth < 380.dp || fontScale >= 1.5f) {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                ExportButton()
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    FavoriteButton()
                    DeleteButton()
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                FavoriteButton()
                Box(modifier = Modifier.weight(1f)) { ExportButton() }
                DeleteButton()
            }
        }
    }
}

/** Primary call-to-action kept for screens that need a single action. */
@Composable
fun ReaderPrimaryAction(text: String, onClick: () -> Unit) {
    KnowlyPrimaryButton(text = text, onClick = onClick)
}

/**
 * Build-exam / Forge-exam actions: side by side when there is room,
 * stacked full width on narrow columns / large font so neither
 * label is squeezed (200% text).
 */
@Composable
fun ReaderExamActions(
    onBuildExam: () -> Unit,
    onForgeExam: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    @Composable
    fun BuildButton() {
        io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton(
            text = stringResource(R.string.reader_build_exam),
            leadingIcon = KnowlyIcons.ListChecks,
            onClick = onBuildExam,
        )
    }
    @Composable
    fun ForgeButton() {
        io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton(
            text = stringResource(R.string.reader_forge_exam),
            leadingIcon = KnowlyIcons.Sparkles,
            onClick = onForgeExam,
        )
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        if (maxWidth < 440.dp || fontScale >= 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                BuildButton()
                ForgeButton()
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                Box(modifier = Modifier.weight(1f)) { BuildButton() }
                Box(modifier = Modifier.weight(1f)) { ForgeButton() }
            }
        }
    }
}

/**
 * Binder labels on a course/module detail header: stuck chips
 * plus the picker entry (hidden read-only/demo, like deck
 * detail). The picker dialog itself is the shared designsystem
 * one; the caller owns showing it.
 */
@Composable
fun ReaderLabelActions(
    binderLabels: List<BinderLabel>,
    labelIds: List<String>,
    readOnly: Boolean,
    pickerTestTag: String,
    onOpenPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (labelIds.isEmpty() && readOnly) return
    Column(
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        modifier = modifier,
    ) {
        if (labelIds.isNotEmpty() && binderLabels.isNotEmpty()) {
            LabelChipsRow(labels = binderLabels, labelIds = labelIds)
        }
        if (!readOnly) {
            KnowlyChip(
                text = stringResource(R.string.reader_labels),
                icon = KnowlyIcons.Tag,
                onClick = onOpenPicker,
                modifier = Modifier.testTag(pickerTestTag),
            )
        }
    }
}
