package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One destination in [KnowlyBottomBar]. */
data class KnowlyNavItem(
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
    val badgeContentDescription: String? = null,
)

/** Screenshot/QA hooks: stable tags for the bottom bar and its items. */
object KnowlyBottomBarTags {
    const val ROOT = "knowly_bottom_bar"
    fun item(index: Int): String = "bottom_bar_item_$index"
}

/** Height of the bar itself, before the gesture-bar inset. */
val KnowlyBottomBarHeight = 72.dp

/**
 * Paper & Ink bottom navigation (Fred's 2026-12-23 ruling: the
 * sidebar did not play nice, back to a bottom bar). A paper sheet
 * pinned to the bottom edge with a hairline seam on top — never a
 * stock Material NavigationBar: the active destination is a solid
 * coral pill with on-primary icon+label, inactive is muted, and the
 * due badge is a primary pill riding the icon corner. Every item is
 * labelled (Import keeps its own item, never buried in More) and at
 * least 48dp tall; on wide windows the row caps its width and
 * centres instead of stretching five items across a tablet.
 *
 * Accessibility: the bar is a named pane ([navigationLabel]), items
 * form a selectable group of tabs with merged semantics (label +
 * badge description, selected state), and keyboard/D-pad focus
 * draws the ring. Insets are the caller's via [contentPadding]: the
 * sheet bleeds to the bottom/side edges while its items stay clear
 * of the gesture bar and any landscape cutout.
 */
@Composable
fun KnowlyBottomBar(
    items: List<KnowlyNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    navigationLabel: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.surface)
            .testTag(KnowlyBottomBarTags.ROOT)
            .semantics {
                if (navigationLabel != null) paneTitle = navigationLabel
            },
    ) {
        // Hairline seam on the top edge only: the sheet edge, not a box.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(KnowlyBorder.Hairline)
                .background(palette.border),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
                .padding(horizontal = KnowlySpacing.Xs),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    BottomBarItem(
                        item = item,
                        selected = index == selectedIndex,
                        onClick = { onSelect(index) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(KnowlyBottomBarTags.item(index)),
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomBarItem(
    item: KnowlyNavItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val content = if (selected) palette.onPrimary else palette.mutedForeground
    val focus = rememberKnowlyFocus()
    val shape = RoundedCornerShape(KnowlyRadius.Md)
    Column(
        modifier = modifier
            .heightIn(min = KnowlyBottomBarHeight)
            .padding(vertical = KnowlySpacing.Xs, horizontal = 2.dp)
            .clip(shape)
            .background(if (selected) palette.primary else Color.Transparent)
            .then(focus.modifier(shape, palette.ring))
            // Canonical tab semantics: selectable is the one merge
            // root carrying OnClick + selected + Role.Tab (the old
            // clickable + hand-rolled semantics pair is the pattern
            // that broke merged OnClick on KnowlyChip). The label /
            // badge description merges into that root.
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics {
                contentDescription = listOfNotNull(
                    item.label,
                    item.badgeContentDescription,
                ).joinToString(". ")
            }
            .padding(horizontal = 2.dp, vertical = KnowlySpacing.Xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            KnowlyIcon(
                icon = item.icon,
                size = KnowlyIconSize.Default,
                tint = content,
            )
            if (item.badgeCount > 0) {
                KnowlyBadge(
                    count = item.badgeCount,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 14.dp, y = (-6).dp),
                )
            }
        }
        // No fontScale cap: capping at 1.3x (the old behaviour)
        // silently defeated the user's 200% font-size setting on
        // the app's only navigation chrome. Labels now scale with
        // the system setting and ellipsize on one line instead; the
        // item's heightIn(min = KnowlyBottomBarHeight) lets the bar
        // grow taller rather than clip, and the merged semantics
        // still announce the full label. Proven at fontScale 2.0
        // in BottomBarTest (docs/ACCESSIBILITY.md).
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            // One line, never mid-word ("Revie/w" at 200%);
            // merged semantics still announce the full label.
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
