package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * One destination in [KnowlySidebar]. [group] is the expanded sheet's
 * section heading (null = ungrouped); [keywords] are extra search
 * synonyms the sheet's filter matches alongside label and group, so
 * e.g. "decks" can find Library.
 */
data class KnowlyNavItem(
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
    val badgeContentDescription: String? = null,
    val group: String? = null,
    val keywords: String = "",
)

/**
 * Indices of [items] matching [query] in the expanded sheet's search:
 * every whitespace-separated token must appear (case-insensitively)
 * in the label, group, or keywords. Blank query = everything, in
 * original order, so selection/test tags keep their indices.
 */
internal fun knowlyNavVisibleIndices(
    items: List<KnowlyNavItem>,
    query: String,
): List<Int> {
    val tokens = query.trim().lowercase()
        .split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return items.indices.toList()
    return items.indices.filter { index ->
        val item = items[index]
        val haystack = listOfNotNull(item.label, item.group, item.keywords)
            .joinToString(" ").lowercase()
        tokens.all { it in haystack }
    }
}

/**
 * [visible] indices bucketed by group, preserving first-seen group
 * order and item order inside each group. Groups with no visible
 * items (filtered out by search) are dropped, heading included.
 */
internal fun knowlyNavGroups(
    items: List<KnowlyNavItem>,
    visible: List<Int>,
): List<Pair<String?, List<Int>>> {
    val buckets = LinkedHashMap<String?, MutableList<Int>>()
    for (index in visible) {
        buckets.getOrPut(items[index].group) { mutableListOf() }.add(index)
    }
    return buckets.map { (group, indices) -> group to indices.toList() }
}

/** Screenshot/QA hooks: stable tags for the sidebar and its controls. */
object KnowlySidebarTags {
    const val ROOT = "knowly_sidebar"
    const val TOGGLE = "sidebar_toggle"
    const val SEARCH = "sidebar_search"
    const val SEARCH_CLEAR = "sidebar_search_clear"
    const val NO_RESULTS = "sidebar_no_results"
    fun item(index: Int): String = "sidebar_item_$index"
    fun group(firstIndex: Int): String = "sidebar_group_$firstIndex"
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
 * expanded it is a 248dp sheet with the brand wordmark, a destination
 * search (when [searchLabel] is given), group headings, and labelled
 * rows. The active destination is a solid coral pill with on-primary
 * icon+label (never a pastel M3 indicator), inactive is muted, and the
 * due badge is a primary pill — the same anatomy the floating bar had,
 * turned on its side.
 *
 * The shell decides the mode from the window width (rail below the
 * wide breakpoint, expanded sheet on wide windows) and owns the
 * toggle state. Expanding the rail below that breakpoint is an
 * [overlay] sheet over the content (shell adds the scrim): it slides
 * in on the layer phase only (translation, no relayout per frame),
 * with rounded end corners and one float shadow. Inline, only the
 * width animates. Durations come from [LocalKnowlyMotion];
 * Potato/reduced-motion snap instantly. Search never auto-focuses —
 * expanding must not pop the keyboard over the sheet.
 *
 * Accessibility: the sheet is a named pane ([navigationLabel]),
 * items form a selectable group of tabs with merged semantics
 * (label + badge description, selected state), group headings are
 * headings, the empty-search message is a polite live region, every
 * target is at least 48dp (rows/toggle/search 52dp, clear 48dp),
 * keyboard/D-pad focus draws the ring, and the toggle announces its
 * action. Insets are the caller's via [contentPadding]: the sheet
 * itself bleeds to every edge while its content stays clear of the
 * status bar, cutout, and gesture bar.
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
    navigationLabel: String? = null,
    searchLabel: String? = null,
    searchPlaceholder: String? = null,
    clearSearchLabel: String? = null,
    noResultsLabel: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Search lives in the sheet only: collapsing clears it so the next
    // expansion always shows every destination again.
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(expanded) { if (!expanded) query = "" }
    val visibleIndices = remember(items, query, expanded) {
        if (expanded) {
            knowlyNavVisibleIndices(items, query)
        } else {
            items.indices.toList()
        }
    }
    val groups = remember(items, visibleIndices) {
        knowlyNavGroups(items, visibleIndices)
    }
    // Layout-phase width read (below): reading the animated width in
    // composition recomposed the whole rail/sheet every frame of the
    // expand/collapse; the measure pass is the only consumer.
    val widthState = animateDpAsState(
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
    // Overlay entrance: fixed expanded width, layer-phase slide from
    // the start edge. No width animation, so content behind the sheet
    // never relayouts while it opens.
    val slide = remember {
        Animatable(if (overlay && !motion.still) 0f else 1f)
    }
    LaunchedEffect(overlay, motion.still) {
        if (overlay) {
            slide.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = motion.duration(KnowlyMotion.STANDARD_MS),
                    easing = KnowlyMotion.EaseOutPaper,
                ),
            )
        } else {
            slide.snapTo(1f)
        }
    }
    val sheetShape = RoundedCornerShape(
        topEnd = KnowlyRadius.Lg,
        bottomEnd = KnowlyRadius.Lg,
    )
    Row(
        modifier = modifier
            .fillMaxHeight()
            .then(
                if (overlay) {
                    Modifier.width(KnowlySidebarWidths.Expanded)
                } else {
                    Modifier.layout { measurable, constraints ->
                        val target = widthState.value.roundToPx()
                            .coerceIn(constraints.minWidth, constraints.maxWidth)
                        val placeable = measurable.measure(
                            constraints.copy(minWidth = target, maxWidth = target),
                        )
                        layout(placeable.width, placeable.height) {
                            placeable.placeRelative(0, 0)
                        }
                    }
                },
            )
            .then(
                if (overlay) {
                    // Layer gating: still (Potato/reduced-motion)
                    // pins the slide at rest, and Potato zeroes the
                    // float elevation — neither identity layer is
                    // allocated; the clip always applies.
                    val shadowElevation = motion.elevation(
                        KnowlyElevation.Float,
                        palette.isDark,
                    )
                    Modifier
                        .then(
                            if (motion.still) {
                                Modifier
                            } else {
                                Modifier.graphicsLayer {
                                    val direction = if (rtl) 1f else -1f
                                    translationX = direction *
                                        (1f - slide.value) *
                                        KnowlySidebarWidths.Expanded.toPx()
                                }
                            },
                        )
                        .then(
                            if (shadowElevation > 0.dp) {
                                Modifier.shadow(
                                    elevation = shadowElevation,
                                    shape = sheetShape,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clip(sheetShape)
                } else {
                    Modifier
                },
            )
            .background(palette.surface)
            .semantics {
                paneTitle = navigationLabel ?: brandLabel
            }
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
            if (expanded && searchLabel != null) {
                Spacer(Modifier.height(KnowlySpacing.Md))
                SidebarSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    label = searchLabel,
                    placeholder = searchPlaceholder ?: searchLabel,
                    clearLabel = clearSearchLabel,
                    onSubmit = {
                        visibleIndices.firstOrNull()?.let(onSelect)
                    },
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            // Items scroll on short windows (landscape phones) while the
            // brand, search, and toggle stay pinned.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            ) {
                if (expanded && visibleIndices.isEmpty() &&
                    noResultsLabel != null
                ) {
                    Text(
                        text = noResultsLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                            }
                            .testTag(KnowlySidebarTags.NO_RESULTS)
                            .padding(
                                horizontal = KnowlySpacing.Sm,
                                vertical = KnowlySpacing.Xs,
                            ),
                    )
                }
                groups.forEachIndexed { groupPosition, (group, indices) ->
                    if (group != null && expanded) {
                        key("group-$group") {
                            KnowlyEyebrow(
                                text = group,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { heading() }
                                    .testTag(
                                        KnowlySidebarTags.group(indices.first()),
                                    )
                                    .padding(
                                        start = KnowlySpacing.Sm,
                                        top = if (groupPosition == 0) {
                                            0.dp
                                        } else {
                                            KnowlySpacing.Sm
                                        },
                                        bottom = KnowlySpacing.Xxs,
                                    ),
                            )
                        }
                    } else if (group != null && groupPosition > 0) {
                        // Rail: a hairline marks the group boundary the
                        // heading would name in the sheet.
                        key("divider-$group") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = KnowlySpacing.Sm,
                                        vertical = KnowlySpacing.Xxs,
                                    )
                                    .height(KnowlyBorder.Hairline)
                                    .background(palette.border),
                            )
                        }
                    }
                    indices.forEach { index ->
                        key(index) {
                            SidebarItem(
                                item = items[index],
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

/**
 * Compact destination search for the expanded sheet: 52dp field,
 * search glyph, placeholder, and a 48dp clear target when there is a
 * query. Focus is coral-bordered (never colour-only: the field keeps
 * its hairline and label). IME Search opens the first match.
 */
@Composable
private fun SidebarSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    placeholder: String,
    clearLabel: String?,
    onSubmit: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(KnowlyRadius.Md)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            // surface2 in both modes: in dark it equals the
            // background, so the field is its hairline, not a
            // static surface-hover grey box (state step only).
            .background(palette.surface2)
            .border(
                width = if (focused) {
                    KnowlyBorder.Focus
                } else {
                    KnowlyBorder.Hairline
                },
                color = if (focused) palette.primary else palette.input,
                shape = shape,
            )
            .padding(start = KnowlySpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KnowlyIcon(
            icon = KnowlyIcons.Search,
            size = KnowlyIconSize.Default,
            tint = palette.mutedForeground,
        )
        Spacer(Modifier.width(KnowlySpacing.Xs))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label }
                .testTag(KnowlySidebarTags.SEARCH),
            singleLine = true,
            textStyle = MaterialTheme.typography.labelLarge.copy(
                color = palette.foreground,
            ),
            cursorBrush = SolidColor(palette.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { innerTextField ->
                // 48dp editable target, text/placeholder centred in it.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.mutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (query.isNotEmpty() && clearLabel != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = ripple(color = palette.primary),
                        role = Role.Button,
                        onClick = { onQueryChange("") },
                    )
                    .semantics { contentDescription = clearLabel }
                    .testTag(KnowlySidebarTags.SEARCH_CLEAR),
                contentAlignment = Alignment.Center,
            ) {
                KnowlyIcon(
                    icon = KnowlyIcons.X,
                    size = KnowlyIconSize.Small,
                    tint = palette.mutedForeground,
                )
            }
        } else {
            Spacer(Modifier.width(KnowlySpacing.Sm))
        }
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
