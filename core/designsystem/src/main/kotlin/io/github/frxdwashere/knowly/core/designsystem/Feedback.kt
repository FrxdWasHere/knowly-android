package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Bottom sheet (web sheet): floating inset-12 panel, 28dp corners,
 * overlay elevation, hairline, grab handle, flat scrim. Content
 * scrolls; the sheet caps at 90% of the window height.
 */
@Composable
fun KnowlySheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            // Own the insets below instead of the decor eating them.
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.scrim)
                // Scrim tap dismisses. Without this the full-size
                // scrim Box swallowed every outside tap, so the
                // sheet could only be closed by Back. The sheet
                // consumes its own taps; no semantics node is added
                // (Back remains the accessible dismissal).
                .pointerInput(onDismiss) {
                    detectTapGestures { onDismiss() }
                }
                .navigationBarsPadding()
                .imePadding()
                .padding(KnowlySpacing.SheetInset),
            contentAlignment = Alignment.BottomCenter,
        ) {
            KnowlyGatedSurface(
                modifier = modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .heightIn(max = 720.dp)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(KnowlyRadius.Sheet),
                color = palette.surface,
                contentColor = palette.foreground,
                border = BorderStroke(KnowlyBorder.Hairline, palette.border),
                shadowElevation = motion.elevation(KnowlyElevation.Overlay, palette.isDark),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = KnowlySpacing.Xl,
                            vertical = KnowlySpacing.Md,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(palette.mutedForeground.copy(alpha = 0.4f)),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    Column(modifier = Modifier.fillMaxWidth()) { content() }
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                }
            }
        }
    }
}

/** Toast/snackbar payload for [KnowlyToastHost]. */
data class KnowlyToastData(
    val title: String,
    val description: String? = null,
    val status: KnowlyStatus = KnowlyStatus.Neutral,
    val actionText: String? = null,
)

/**
 * Floating sheet toast (web Sonner): 20dp radius, float elevation,
 * display title, status icon, pill action, optional close. Announced
 * as a polite live region. Replaces the stock M3 Snackbar.
 */
@Composable
fun KnowlyToast(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    status: KnowlyStatus = KnowlyStatus.Neutral,
    icon: ImageVector? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    closeContentDescription: String? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val (accent, _) = palette.statusColors(status)
    val resolvedIcon = icon ?: when (status) {
        KnowlyStatus.Success -> KnowlyIcons.CircleCheck
        KnowlyStatus.Warning -> KnowlyIcons.TriangleAlert
        KnowlyStatus.Destructive -> KnowlyIcons.CircleX
        KnowlyStatus.Info -> KnowlyIcons.Info
        KnowlyStatus.Neutral -> null
    }
    KnowlyGatedSurface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 480.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(KnowlyRadius.Toast),
        color = palette.surface,
        contentColor = palette.foreground,
        border = BorderStroke(KnowlyBorder.Hairline, palette.border),
        shadowElevation = motion.elevation(KnowlyElevation.Float, palette.isDark),
    ) {
        Row(
            modifier = Modifier.padding(KnowlySpacing.Md),
            verticalAlignment = Alignment.Top,
        ) {
            if (resolvedIcon != null) {
                KnowlyIcon(
                    icon = resolvedIcon,
                    size = KnowlyIconSize.Default,
                    tint = accent,
                )
                Spacer(Modifier.width(KnowlySpacing.Sm))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.foreground,
                )
                if (description != null) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                    )
                }
                if (actionText != null && onAction != null) {
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                        KnowlyButton(
                            text = actionText,
                            onClick = onAction,
                            size = KnowlyControlSize.Small,
                        )
                    }
                }
            }
            if (closeContentDescription != null && onDismiss != null) {
                KnowlyIconButton(
                    icon = KnowlyIcons.X,
                    contentDescription = closeContentDescription,
                    onClick = onDismiss,
                    tint = palette.mutedForeground,
                )
            }
        }
    }
}

/** Snackbar alias: the toast sheet is the snackbar primitive. */
@Composable
fun KnowlySnackbar(
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    status: KnowlyStatus = KnowlyStatus.Neutral,
) = KnowlyToast(
    title = message,
    modifier = modifier,
    status = status,
    actionText = actionText,
    onAction = onAction,
)

/**
 * Toast host: bottom-centred, inset above [bottomPadding] (nav height
 * + air), fade+rise on the emphasized token, stilled by
 * Potato/reduced-motion. The caller owns timing/queueing.
 */
@Composable
fun KnowlyToastHost(
    toast: KnowlyToastData?,
    modifier: Modifier = Modifier,
    bottomPadding: androidx.compose.ui.unit.Dp = KnowlySpacing.Xl,
    onAction: (() -> Unit)? = null,
    closeContentDescription: String? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val motion = LocalKnowlyMotion.current
    val duration = motion.duration(KnowlyMotion.EMPHASIZED_MS)
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = KnowlySpacing.Md)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(duration, easing = KnowlyMotion.EaseOutPaper)) +
                slideInVertically(tween(duration, easing = KnowlyMotion.EaseOutPaper)) { it / 4 },
            exit = fadeOut(tween(motion.duration(KnowlyMotion.EXIT_MS))) +
                slideOutVertically(tween(motion.duration(KnowlyMotion.EXIT_MS))) { it / 4 },
        ) {
            if (toast != null) {
                KnowlyToast(
                    title = toast.title,
                    description = toast.description,
                    status = toast.status,
                    actionText = toast.actionText,
                    onAction = onAction,
                    closeContentDescription = closeContentDescription,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}
