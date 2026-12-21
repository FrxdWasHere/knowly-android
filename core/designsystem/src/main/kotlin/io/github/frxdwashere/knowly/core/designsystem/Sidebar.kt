package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** One destination in [KnowlySidebar]. */
data class KnowlyNavItem(
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
    val badgeContentDescription: String? = null,
)

/** Screenshot/QA hooks: stable tags for the sidebar and its controls. */
object KnowlySidebarTags {
    const val ROOT = "knowly_sidebar"
    const val TOGGLE = "sidebar_toggle"
    fun item(index: Int): String = "sidebar_item_$index"
}

/** Rail (icon-only) and expanded widths of [KnowlySidebar]. */
object KnowlySidebarWidths {
    val Rail = 72.dp
    val Expanded = 248.dp
}

/**
 * Adaptive sidebar (web Paper & Ink shell): a paper sheet pinned to the
 * start edge with a hairline seam — never a bottom bar. Collapsed it is
 * a 72dp icon rail (labels live in each item's content description);
 * expanded it is a 248dp sheet with the brand wordmark and labelled
 * rows. The active destination is a solid coral pill with on-primary
 * icon+label (never a pastel M3 indicator), inactive is muted, and the
 * due badge is a primary pill — the same anatomy the floating bar had,
 * turned on its side.
 *
 * The shell decides the mode from the window width (rail on phones,
 * expanded on wide windows, expanded-over-content with a scrim when a
 * phone user expands it) and owns the toggle state; this component only
 * animates between the two widths. Width is the single animated value,
 * the duration comes from [LocalKnowlyMotion] (Potato/reduced-motion
 * snap instantly), and there is no blur or layered shadow to repaint —
 * [overlay] adds one float shadow so the sheet reads above content.
 *
 * Accessibility: items form a selectable group of tabs with merged
 * semantics (label + badge description, selected state), every target
 * is at least 52dp tall, keyboard/D-pad focus draws the ring, and the
 * toggle announces its action. Insets are the caller's via
 * [contentPadding]: the sheet itself bleeds to every edge while its
 * content stays clear of the status bar, cutout, and gesture bar.
 */
@Composable
fun KnowlySidebar(
    items: List<KnowlyNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    brandLabel: String,
    expandLabel: String,
    collapseLabel: String,
    modifier: Modifier = Modifier,
    overlay: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val width by animateDpAsState(
        targetValue = if (expanded) {
            KnowlySidebarWidths.Expanded
        } else {
            KnowlySidebarWidths.Rail
        },
        animationSpec = tween(
            durationMillis = motion.duration(KnowlyMotion.STANDARD_MS),
            easing = KnowlyMotion.EaseOutPaper,
        ),
        label = "sidebarWidth",
    )
    Row(
        modifier = modifier
            .fillMaxHeight()
            .width(width)
            .then(
                if (overlay) {
                    Modifier.shadow(
                        elevation = motion.elevation(
                            KnowlyElevation.Float,
                            palette.isDark,
                        ),
                    )
                } else {
                    Modifier
                },
            )
            .background(palette.surface)
            .testTag(KnowlySidebarTags.ROOT),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(contentPadding)
                .padding(
                    horizontal = KnowlySpacing.Sm,
                    vertical = KnowlySpacing.Md,
                ),
        ) {
            // Brand: logo tile always; wordmark joins it when expanded.
            // The merged description names the brand once for TalkBack
            // in both modes (the visible text is not read twice).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = brandLabel
                    }
                    .padding(horizontal = KnowlySpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) {
                    Arrangement.Start
                } else {
                    Arrangement.Center
                },
            ) {
                KnowlyLogo()
                if (expanded) {
                    Spacer(Modifier.width(KnowlySpacing.Sm))
                    Text(
                        text = brandLabel,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            // Items scroll on short windows (landscape phones) while the
            // brand and toggle stay pinned.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            ) {
                items.forEachIndexed { index, item ->
                    key(index) {
                        SidebarItem(
                            item = item,
                            selected = index == selectedIndex,
                            expanded = expanded,
                            onClick = { onSelect(index) },
                            modifier = Modifier.testTag(
                                KnowlySidebarTags.item(index),
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(KnowlySpacing.Sm))
            SidebarToggle(
                expanded = expanded,
                expandLabel = expandLabel,
                collapseLabel = collapseLabel,
                onClick = onToggleExpanded,
            )
        }
        // Hairline seam on the end edge only: the sheet edge, not a box.
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(KnowlyBorder.Hairline)
                .background(palette.border),
        )
    }
}

@Composable
private fun SidebarItem(
    item: KnowlyNavItem,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val content = if (selected) palette.onPrimary else palette.mutedForeground
    val focus = rememberKnowlyFocus()
    val shape = RoundedCornerShape(KnowlyRadius.Md)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(if (selected) palette.primary else Color.Transparent)
            .then(focus.modifier(shape, palette.ring))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.Tab
                contentDescription = listOfNotNull(
                    item.label,
                    item.badgeContentDescription,
                ).joinToString(". ")
            }
            .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) {
            Arrangement.Start
        } else {
            Arrangement.Center
        },
    ) {
        Box {
            KnowlyIcon(
                icon = item.icon,
                size = KnowlyIconSize.Default,
                tint = content,
            )
            // Rail: badge rides the icon corner. Expanded: it moves to
            // the row end below, where it cannot clip the label.
            if (!expanded && item.badgeCount > 0) {
                KnowlyBadge(
                    count = item.badgeCount,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 14.dp, y = (-6).dp),
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                color = content,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (item.badgeCount > 0) {
                KnowlyBadge(count = item.badgeCount)
            }
        }
    }
}

@Composable
private fun SidebarToggle(
    expanded: Boolean,
    expandLabel: String,
    collapseLabel: String,
    onClick: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val focus = rememberKnowlyFocus()
    val shape = RoundedCornerShape(KnowlyRadius.Md)
    // Chevron points the way the sheet will move: toward the content to
    // expand, back toward the edge to collapse (mirrored in RTL, where
    // the sidebar sits on the right).
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val icon = if (expanded == rtl) {
        KnowlyIcons.ChevronRight
    } else {
        KnowlyIcons.ChevronLeft
    }
    val actionLabel = if (expanded) collapseLabel else expandLabel
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .then(focus.modifier(shape, palette.ring))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = actionLabel
            }
            .testTag(KnowlySidebarTags.TOGGLE)
            .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) {
            Arrangement.Start
        } else {
            Arrangement.Center
        },
    ) {
        KnowlyIcon(
            icon = icon,
            size = KnowlyIconSize.Default,
            tint = palette.mutedForeground,
        )
        if (expanded) {
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = palette.mutedForeground,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
