package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ripple
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One destination in [KnowlyNavBar] / [KnowlyNavRail]. */
data class KnowlyNavItem(
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
    val badgeContentDescription: String? = null,
)

/**
 * Floating mobile nav bar (web shell): inset sheet, 18dp radius,
 * hairline, float elevation, 6dp padding; the active destination is a
 * solid coral pill with on-primary icon+label (never a pastel M3
 * indicator), inactive is muted. Due badge is a primary pill.
 * Integrators place it inset 12dp with bottom safe-area + 12, and pad
 * content by bar height + 24.
 */
@Composable
fun KnowlyNavBar(
    items: List<KnowlyNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(KnowlyRadius.NavBar),
        color = palette.surface,
        contentColor = palette.foreground,
        border = BorderStroke(KnowlyBorder.Hairline, palette.border),
        shadowElevation = motion.elevation(KnowlyElevation.Float, palette.isDark),
    ) {
        Row(
            modifier = Modifier
                .padding(6.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val content = if (selected) palette.onPrimary else palette.mutedForeground
                val itemFocus = androidx.compose.runtime.key(index) {
                    rememberKnowlyFocus()
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(KnowlyRadius.Md))
                        .background(if (selected) palette.primary else Color.Transparent)
                        .then(itemFocus.modifier(RoundedCornerShape(KnowlyRadius.Md), palette.ring))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = palette.primary),
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        )
                        .semantics(mergeDescendants = true) {
                            this.selected = selected
                            role = Role.Tab
                            contentDescription = listOfNotNull(
                                item.label,
                                item.badgeContentDescription,
                            ).joinToString(". ")
                        }
                        .padding(vertical = 6.dp),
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
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = content,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/**
 * Expanded-window rail: same item anatomy as [KnowlyNavBar], vertical
 * sheet with hairline edge and solid coral active pill.
 */
@Composable
fun KnowlyNavRail(
    items: List<KnowlyNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKnowlyPalette.current
    Surface(
        modifier = modifier.fillMaxHeight(),
        color = palette.surface,
        contentColor = palette.foreground,
        border = BorderStroke(KnowlyBorder.Hairline, palette.border),
    ) {
        Column(
            modifier = Modifier
                .width(88.dp)
                .padding(KnowlySpacing.Sm)
                .selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (header != null) {
                header()
                Spacer(Modifier.height(KnowlySpacing.Md))
            }
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val content = if (selected) palette.onPrimary else palette.mutedForeground
                val itemFocus = androidx.compose.runtime.key(index) {
                    rememberKnowlyFocus()
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(KnowlyRadius.Md))
                        .background(if (selected) palette.primary else Color.Transparent)
                        .then(itemFocus.modifier(RoundedCornerShape(KnowlyRadius.Md), palette.ring))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = palette.primary),
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        )
                        .semantics(mergeDescendants = true) {
                            this.selected = selected
                            role = Role.Tab
                            contentDescription = listOfNotNull(
                                item.label,
                                item.badgeContentDescription,
                            ).joinToString(". ")
                        }
                        .padding(vertical = 6.dp),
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
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = content,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
