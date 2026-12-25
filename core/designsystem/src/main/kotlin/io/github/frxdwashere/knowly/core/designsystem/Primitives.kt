package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ripple
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Index Edition section label (web #120): mono uppercase index tab
 * with a coral tick. Uppercase is visual only — semantics keep the
 * caller's original text, as web CSS text-transform does.
 */
@Composable
fun KnowlyEyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalKnowlyPalette.current.mutedForeground,
) {
    val palette = LocalKnowlyPalette.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 10.dp, height = 3.dp)
                .background(palette.primary)
                .clearAndSetSemantics { },
        )
        Spacer(Modifier.width(KnowlySpacing.Xs))
        Text(
            text = text.uppercase(java.util.Locale.ROOT),
            style = KnowlyTextStyles.Eyebrow,
            color = color,
            // Visual uppercase only: semantics text stays original.
            modifier = Modifier.semantics {
                this.text = androidx.compose.ui.text.AnnotatedString(text)
            },
        )
    }
}

/** KPI figure over quiet label (web `kpi-value` / `kpi-label`). */
@Composable
fun KnowlyKpi(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color = LocalKnowlyPalette.current.foreground,
    icon: ImageVector? = null,
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$label: $value"
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                KnowlyIcon(icon = icon, size = KnowlyIconSize.Small, tint = valueColor)
                Spacer(Modifier.width(KnowlySpacing.Xxs))
            }
            Text(text = value, style = KnowlyTextStyles.KpiValue, color = valueColor)
        }
        // Index Edition: KPI labels go mono-uppercase (web #120);
        // the merged semantics above keep the original label.
        Text(
            text = label.uppercase(java.util.Locale.ROOT),
            style = KnowlyTextStyles.KpiLabel,
            color = palette.mutedForeground,
            modifier = Modifier.semantics {
                this.text = androidx.compose.ui.text.AnnotatedString(label)
            },
        )
    }
}

/**
 * Selected-chip fill: the web primary/10 wash in both modes. The
 * precomputed dark primaryContainer is the surface-hover state
 * colour, so a selected chip resting in a row read as a static grey
 * box in dark; the wash keeps the coral identity instead. In light
 * the wash is exactly primaryContainer. Pure so it is unit-tested.
 */
internal fun knowlyChipSelectedFill(palette: KnowlyPalette): Color =
    palette.primary.wash(
        if (palette.isDark) palette.background else palette.surface,
        0.10f,
    )

/**
 * Icon-tile container: a 10% wash of the tint (web `bg-primary/10`),
 * never the dark primaryContainer surface-hover grey box a resting
 * tile used to paint. Pure so it is unit-tested.
 */
internal fun knowlyIconTileContainer(palette: KnowlyPalette, tint: Color): Color =
    tint.wash(
        if (palette.isDark) palette.background else palette.surface,
        0.10f,
    )

/**
 * Banner fill: the status container in light; in dark a 10% wash of
 * the status accent over the background. Dark status containers are
 * the surface-hover state colour, so a resting full-width banner
 * was the largest static grey box in the app. Neutral stays the
 * background (surface-2 in dark) — a foreground wash would be grey.
 * Pure so it is unit-tested.
 */
internal fun knowlyBannerFill(palette: KnowlyPalette, status: KnowlyStatus): Color {
    val (container, _) = palette.statusContainer(status)
    if (status == KnowlyStatus.Neutral) return container
    val (accent, _) = palette.statusColors(status)
    return palette.containerFill(accent, container)
}

/**
 * Widest a chip label may lay out on one line before wrapping.
 * Inside a horizontal-scroll row a chip is measured with infinite
 * width, so an uncapped label never wraps: at 200% text the
 * longest Filipino chip labels (~24 mono chars, ~375dp) exceed a
 * 360dp viewport and are never fully visible at once. Capping
 * the label (not the chip, so fillMaxWidth option chips keep
 * their width) wraps it instead; 264dp + padding/icon stays
 * inside a 320dp viewport. Pure token so it is unit-tested.
 */
internal val KnowlyChipLabelMaxWidth = 264.dp

/**
 * Quiet meta pill (web `chip`): surface-2 fill, hairline, 12 semibold
 * muted. [selected] switches to the primary wash; [onClick] makes it a
 * 48dp-target toggle chip. Solid accent fills belong to [KnowlyBadge].
 * [swatchColor] paints a colour dot before the label (print accent
 * picker: the choice itself must be visible, not just named).
 */
@Composable
fun KnowlyChip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    swatchColor: Color? = null,
) {
    val palette = LocalKnowlyPalette.current
    val focus = rememberKnowlyFocus()
    val fill = if (selected) knowlyChipSelectedFill(palette) else palette.surface2
    val content = if (selected) palette.onPrimaryContainer else palette.mutedForeground
    // Index Edition: chips square off to mono (web #120), not pills.
    var chipModifier = modifier
        .clip(RoundedCornerShape(KnowlyRadius.Index))
        .background(fill)
        .border(
            if (focus.focused) KnowlyBorder.Focus else KnowlyBorder.Hairline,
            when {
                focus.focused -> palette.ring
                selected -> palette.primary.copy(alpha = 0.6f)
                else -> palette.border
            },
            RoundedCornerShape(KnowlyRadius.Index),
        )
        .then(if (onClick != null) focus.tracking() else Modifier)
    if (onClick != null) {
        chipModifier = chipModifier
            // Both axes: short labels ("1.", "A.", "mm") were ~30dp
            // wide targets despite the 48dp height.
            .heightIn(min = KnowlyMinTarget)
            .widthIn(min = KnowlyMinTarget)
            // Canonical toggle semantics: one merge root carrying
            // OnClick + toggleableState + Role.Checkbox. The old
            // clickable + separate semantics{toggleableState} pair
            // left the merged (TalkBack / ui-test) node's OnClick a
            // silent no-op — only the unmerged clickable node's
            // action fired (deck-detail favourite/Suspend chips,
            // CI 51316378486..51326203213).
            .toggleable(
                value = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
    }
    Row(
        modifier = chipModifier
            .knowlyDisabledAlpha(enabled)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (swatchColor != null) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(KnowlyBorder.Hairline, palette.border, CircleShape)
                    .clearAndSetSemantics { },
            )
            Spacer(Modifier.width(6.dp))
        }
        if (icon != null) {
            KnowlyIcon(icon = icon, size = KnowlyIconSize.Inline, tint = content)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = KnowlyTextStyles.MonoCount,
            color = content,
            // Wrap long labels (200% text / Filipino expansion in
            // scroll rows) instead of running past the viewport.
            modifier = Modifier.widthIn(max = KnowlyChipLabelMaxWidth),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** Solid count badge (nav due count): primary pill, 10 bold tabular, 99+ cap. */
@Composable
fun KnowlyBadge(
    count: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    if (count <= 0) return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(palette.primary)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier.clearAndSetSemantics { }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = KnowlyTextStyles.MonoCount.copy(
                fontSize = MaterialTheme.typography.labelSmall.fontSize,
                fontWeight = FontWeight.Bold,
            ),
            color = palette.onPrimary,
        )
    }
}

/** Tinted square an icon sits in (web `icon-tile`, 14dp radius). */
@Composable
fun KnowlyIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = LocalKnowlyPalette.current.primary,
    containerColor: Color = knowlyIconTileContainer(LocalKnowlyPalette.current, tint),
    size: Dp = 32.dp,
    iconSize: Dp = KnowlyIconSize.Default,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(KnowlyRadius.IconTile))
            .background(containerColor)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        KnowlyIcon(icon = icon, size = iconSize, tint = tint)
    }
}

/** Brand block tile: fixed block colour, black ink only, both modes. */
@Composable
fun KnowlyBlockTile(
    blockIndex: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyGatedSurface(
        modifier = modifier,
        shape = RoundedCornerShape(KnowlyRadius.Card),
        color = palette.blockColors[Math.floorMod(blockIndex, palette.blockColors.size)],
        contentColor = palette.ink,
    ) {
        Box(modifier = Modifier.padding(KnowlySpacing.Md)) { content() }
    }
}

/**
 * Empty state, Index Edition (web #120): a ruled blank index card —
 * dashed hairline, faint ruled lines, ink icon tile, display title,
 * muted body, optional action. The dashed edge says "nothing here
 * yet"; the ruling says "write here".
 */
@Composable
fun KnowlyEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = KnowlyIcons.Inbox,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = LocalKnowlyPalette.current
    val borderColor = palette.border
    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                // Ruled lines first (clipped by the card edge in
                // practice: they stop one gutter short each side).
                val ruleColor = borderColor.copy(alpha = 0.55f)
                val pitch = 28.dp.toPx()
                var y = pitch
                while (y < size.height) {
                    drawLine(
                        color = ruleColor,
                        start = androidx.compose.ui.geometry.Offset(16.dp.toPx(), y),
                        end = androidx.compose.ui.geometry.Offset(size.width - 16.dp.toPx(), y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    y += pitch
                }
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(KnowlyRadius.Card.toPx()),
                    style = Stroke(
                        width = KnowlyBorder.Dashed.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    ),
                )
            }
            .padding(horizontal = KnowlySpacing.Xl, vertical = KnowlySpacing.Xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        // Ink tile (web #120): foreground fill, background glyph —
        // inverts with the theme, never a grey box.
        KnowlyIconTile(
            icon = icon,
            size = 48.dp,
            iconSize = KnowlyIconSize.Large,
            tint = palette.background,
            containerColor = palette.foreground,
        )
        Text(
            text = title,
            style = KnowlyTextStyles.CardTitle,
            color = palette.foreground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
            textAlign = TextAlign.Center,
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            KnowlyButton(text = actionText, onClick = onAction)
        }
    }
}

/**
 * Loading placeholder bar (web `skeleton`): surface-hover fill, opacity
 * pulse 1.6s, stilled by Potato/reduced-motion. Decorative semantics.
 */
@Composable
fun KnowlySkeleton(
    modifier: Modifier = Modifier,
    height: Dp = 16.dp,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val alphaState = if (motion.skeletonAnimates) {
        val transition = rememberInfiniteTransition(label = "skeletonPulse")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    (KnowlyMotion.SKELETON_MS / 2 / motion.speed.coerceAtLeast(0.01f)).toInt(),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeletonAlpha",
        )
    } else {
        null
    }
    Box(
        modifier = modifier
            .height(height)
            .then(
                if (alphaState != null) {
                    // Layer-phase alpha read: pulse without recomposing.
                    Modifier.graphicsLayer { alpha = alphaState.value }
                } else {
                    // Still (Potato/reduced-motion): bake the resting
                    // 0.7 into the fill below instead of holding an
                    // alpha<1 layer (offscreen saveLayer) per bar.
                    Modifier
                },
            )
            // Index Edition: skeletons square off (web #120).
            .clip(RoundedCornerShape(KnowlyRadius.Index))
            .background(
                if (alphaState != null) {
                    palette.surfaceHover
                } else {
                    palette.surfaceHover.copy(
                        alpha = palette.surfaceHover.alpha * 0.7f,
                    )
                },
            )
            .clearAndSetSemantics { },
    )
}

/** Skeleton lines preserving a text block's layout while loading. */
@Composable
fun KnowlySkeletonLines(
    modifier: Modifier = Modifier,
    lines: Int = 3,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
    ) {
        repeat(lines) { index ->
            KnowlySkeleton(
                modifier = Modifier.fillMaxWidth(if (index == lines - 1) 0.6f else 1f),
            )
        }
    }
}

/** Skeleton card: sheet outline with title + lines, no layout jump. */
@Composable
fun KnowlySkeletonCard(modifier: Modifier = Modifier) {
    KnowlyCard(modifier = modifier) {
        KnowlySkeleton(modifier = Modifier.fillMaxWidth(0.5f), height = 20.dp)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlySkeletonLines(lines = 2)
    }
}

/**
 * Spinner ring/arc pair. Default is the web loading panel
 * (surface-hover ring, primary arc); a [color] override (e.g. a
 * primary button's on-primary ink, where a primary arc would vanish
 * into the fill) tints the arc and fades the ring from the same ink.
 * Pure so the pairing is unit-tested.
 */
internal fun knowlySpinnerColors(
    palette: KnowlyPalette,
    color: Color?,
): Pair<Color, Color> = if (color == null) {
    palette.surfaceHover to palette.primary
} else {
    color.copy(alpha = 0.35f) to color
}

/**
 * Ring spinner (web loading panel): surface-hover ring, primary arc.
 * Keeps spinning in Potato; stills under reduced-motion. This is the
 * only spinner: the stock M3 CircularProgressIndicator ignores the
 * motion policy and reads as generic Material inside Knowly buttons.
 */
@Composable
fun KnowlyLoadingSpinner(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    contentDescription: String? = null,
    color: Color? = null,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val rotationState = if (motion.spinnerAnimates) {
        val transition = rememberInfiniteTransition(label = "spinner")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "spinnerRotation",
        )
    } else {
        null
    }
    Canvas(
        modifier = modifier
            .size(size)
            .then(
                if (rotationState != null) {
                    Modifier.graphicsLayer { rotationZ = rotationState.value }
                } else {
                    // Reduced-motion: rotation pinned at 0, no layer.
                    Modifier
                },
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics {
                        this.contentDescription = contentDescription
                        stateDescription = contentDescription
                    }
                } else {
                    Modifier.clearAndSetSemantics { }
                },
            ),
    ) {
        val (ring, arc) = knowlySpinnerColors(palette, color)
        val stroke = 3.dp.toPx()
        drawArc(
            color = ring,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = stroke),
        )
        drawArc(
            color = arc,
            startAngle = -90f,
            sweepAngle = 100f,
            useCenter = false,
            style = Stroke(width = stroke),
        )
    }
}

/**
 * Switch (web: 48×28 pill, coral when on, white thumb with sheet
 * shadow) inside a 48dp target. [contentDescription] names the setting.
 */
@Composable
fun KnowlySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /**
     * False when a surrounding row already owns the toggle target
     * and semantics (print studio switch rows): the switch then
     * paints only, with no second focusable/clickable node hiding
     * inside the row's.
     */
    interactive: Boolean = true,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val focus = rememberKnowlyFocus()
    val thumbOffset by animateFloatAsState(
        targetValue = if (checked) 20f else 0f,
        animationSpec = tween(
            motion.duration(KnowlyMotion.STANDARD_MS),
            easing = KnowlyMotion.EaseStandard,
        ),
        label = "switchThumb",
    )
    Box(
        modifier = modifier
            .size(width = KnowlyMinTarget, height = KnowlyMinTarget)
            .knowlyDisabledAlpha(enabled)
            .then(
                if (interactive) {
                    Modifier
                        .then(
                            focus.modifier(
                                RoundedCornerShape(percent = 50),
                                palette.ring,
                            ),
                        )
                        // Canonical toggle semantics (same fix as
                        // KnowlyChip): toggleable is the one merge
                        // root carrying OnClick + toggleableState +
                        // Role.Switch; the old clickable + separate
                        // semantics{toggleableState} pair left the
                        // merged node's OnClick a silent no-op.
                        // The label semantics merge into that root.
                        .toggleable(
                            value = checked,
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = ripple(
                                color = palette.primary,
                                bounded = false,
                            ),
                            enabled = enabled,
                            role = Role.Switch,
                            onValueChange = onCheckedChange,
                        )
                        .semantics {
                            this.contentDescription = contentDescription
                        }
                } else {
                    Modifier.clearAndSetSemantics { }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(if (checked) palette.primary else palette.surfaceHover)
                .border(
                    KnowlyBorder.Hairline,
                    if (checked) palette.primary else palette.border,
                    RoundedCornerShape(percent = 50),
                )
                .padding(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(thumbOffset.dp.roundToPx(), 0) }
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

/**
 * Paper slider: coral thumb/active track, hairline inactive track
 * (never the stock M3 grey box in dark), no tick dots, 48dp target.
 * The only slider: stock M3 defaults read as generic Material and
 * their grey inactive track breaks the dark no-grey-box rule.
 */
@Composable
fun KnowlySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
) {
    val palette = LocalKnowlyPalette.current
    Slider(
        value = value,
        onValueChange = onValueChange,
        // Merge descendants so a caller-supplied contentDescription
        // (in [modifier]) and the slider's own progress/SetProgress
        // semantics land on one node: a screen reader announces
        // label + value together, and tests can drive SetProgress
        // on the labelled node instead of hunting a child.
        modifier = modifier.heightIn(min = KnowlyMinTarget)
            .semantics(mergeDescendants = true) {},
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        colors = SliderDefaults.colors(
            thumbColor = palette.primary,
            activeTrackColor = palette.primary,
            inactiveTrackColor = palette.border,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
            disabledThumbColor = palette.mutedForeground,
            disabledActiveTrackColor = palette.mutedForeground,
            disabledInactiveTrackColor = palette.border,
            disabledActiveTickColor = Color.Transparent,
            disabledInactiveTickColor = Color.Transparent,
        ),
    )
}

/**
 * Segmented track/selected fills. The track is surface-2 in both
 * modes — in dark that equals the background, so the control is a
 * hairline outline, never a static surface-hover grey box
 * (surfaceHover is a state step only, see Tokens). The selected
 * segment carries the state fill instead: raised sheet in light,
 * the surface-hover step in dark, solid primary when [coral].
 * Pure so the dark no-grey-box rule is unit-tested.
 */
internal fun knowlySegmentedTrack(palette: KnowlyPalette): Color =
    palette.surface2

internal fun knowlySegmentedSelectedFill(
    palette: KnowlyPalette,
    coral: Boolean,
): Color = when {
    coral -> palette.primary
    palette.isDark -> palette.surfaceHover
    else -> palette.surface
}

/**
 * Segmented control: surface-2 track, selected segment is a raised
 * sheet with hairline; [coral] paints the selected segment solid
 * primary (nav-style). Each segment is a 48dp target with radio
 * semantics.
 */
@Composable
fun KnowlySegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    coral: Boolean = false,
    icons: List<ImageVector>? = null,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(percent = 50))
            .background(knowlySegmentedTrack(palette))
            .border(KnowlyBorder.Hairline, palette.border, RoundedCornerShape(percent = 50))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val fill = if (!selected) {
                Color.Transparent
            } else {
                knowlySegmentedSelectedFill(palette, coral)
            }
            val content = when {
                !selected -> palette.mutedForeground
                coral -> palette.onPrimary
                else -> palette.foreground
            }
            val segmentFocus = androidx.compose.runtime.key(index) {
                rememberKnowlyFocus()
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = KnowlyMinTarget)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(fill)
                    .then(segmentFocus.modifier(RoundedCornerShape(percent = 50), palette.ring))
                    .then(
                        if (selected && !coral) {
                            Modifier.border(
                                KnowlyBorder.Hairline,
                                palette.border,
                                RoundedCornerShape(percent = 50),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .selectable(
                        selected = selected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = palette.primary),
                        role = Role.RadioButton,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Xs),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icons?.getOrNull(index)?.let { icon ->
                    KnowlyIcon(icon = icon, size = KnowlyIconSize.Small, tint = content)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = content,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    // Never break mid-word (FIL "Maliwanag" wrapped
                    // as Maliwana/g at 100%): one line, ellipsis.
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    // Motion policy is read so Potato stills future segment animation;
    // selection itself is an instant fill swap, as on web.
    @Suppress("UNUSED_EXPRESSION") motion
}

/**
 * Status banner: status wash + border + Lucide icon (demo/error/info).
 * Never a full-width tonal strip. [compact] is the one-line strip
 * form (demo label): tighter padding so an in-flow banner pinned
 * under a screen's content reads as a strip, not a floating card
 * eating the last row of the list above it.
 */
@Composable
fun KnowlyBanner(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    status: KnowlyStatus = KnowlyStatus.Info,
    icon: ImageVector? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val palette = LocalKnowlyPalette.current
    val (_, onContainer) = palette.statusContainer(status)
    val container = knowlyBannerFill(palette, status)
    val (accent, _) = palette.statusColors(status)
    val resolvedIcon = icon ?: when (status) {
        KnowlyStatus.Success -> KnowlyIcons.CircleCheck
        KnowlyStatus.Warning -> KnowlyIcons.TriangleAlert
        KnowlyStatus.Destructive -> KnowlyIcons.CircleX
        KnowlyStatus.Info -> KnowlyIcons.Info
        KnowlyStatus.Neutral -> KnowlyIcons.Info
    }
    KnowlyGatedSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(KnowlyRadius.Card),
        color = container,
        contentColor = palette.foreground,
        border = BorderStroke(KnowlyBorder.Hairline, accent.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = KnowlySpacing.Md,
                vertical = if (compact) KnowlySpacing.Xs else KnowlySpacing.Md,
            ),
            verticalAlignment = if (compact) {
                Alignment.CenterVertically
            } else {
                Alignment.Top
            },
        ) {
            KnowlyIcon(
                icon = resolvedIcon,
                size = if (compact) {
                    KnowlyIconSize.Small
                } else {
                    KnowlyIconSize.Default
                },
                tint = accent,
            )
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (status == KnowlyStatus.Neutral) palette.foreground else onContainer,
                )
                if (body != null) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                    )
                }
                if (actionText != null && onAction != null) {
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    KnowlyButton(
                        text = actionText,
                        onClick = onAction,
                        variant = KnowlyButtonVariant.Link,
                        size = KnowlyControlSize.Small,
                    )
                }
            }
        }
    }
}

/**
 * Page header (web PageHeader): coral rule, optional eyebrow, display
 * title, calm description, actions below the title when space is
 * limited — actions never collapse the title column.
 */
@Composable
fun KnowlyPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    description: String? = null,
    compactTitle: Boolean = false,
    actions: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKnowlyPalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(palette.primary)
                .clearAndSetSemantics { },
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        if (eyebrow != null) {
            KnowlyEyebrow(text = eyebrow)
            Spacer(Modifier.height(KnowlySpacing.Sm))
        }
        Text(
            text = title,
            style = if (compactTitle) {
                KnowlyTextStyles.PageTitleCompact
            } else {
                KnowlyTextStyles.PageTitle
            },
            color = palette.foreground,
            modifier = Modifier.semantics { heading() },
        )
        // Index Edition editorial rule (web #120): the title sits
        // over a thick ink rule, full column width.
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(palette.foreground)
                .clearAndSetSemantics { },
        )
        if (description != null) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = description,
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
        }
        if (actions != null) {
            Spacer(Modifier.height(KnowlySpacing.Md))
            actions()
        }
    }
}

/**
 * Dot-grid paper texture (foreground 5%, 32dp pitch). Threshold
 * surfaces only (Home/empty/celebration), never behind study text;
 * off in Potato.
 */
@Composable
fun Modifier.knowlyDotGrid(): Modifier {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    if (!motion.dotGridVisible) return this
    val dot = palette.foreground.copy(alpha = 0.05f)
    // Perf (Fred: "laggy" on device): the grid is hundreds of circles;
    // rasterise once per size/theme into a cached bitmap and blit it,
    // instead of re-issuing every drawCircle on each invalidation
    // behind scrolling content. Potato still skips it entirely.
    return this.drawWithCache {
        // Half-resolution raster: the texture is soft dots at 5%
        // alpha, so full-res costs ~4x the bitmap memory/bandwidth
        // (~10 MB at 1080x2400) for no visible gain on device.
        val scale = 0.5f
        val pitch = 32.dp.toPx() * scale
        val radius = 1.dp.toPx() * scale
        val bitmap = ImageBitmap(
            (size.width * scale).toInt().coerceAtLeast(1),
            (size.height * scale).toInt().coerceAtLeast(1),
        )
        val canvas = Canvas(bitmap)
        val paint = androidx.compose.ui.graphics.Paint().apply { color = dot }
        var x = pitch / 2
        while (x < size.width * scale) {
            var y = pitch / 2
            while (y < size.height * scale) {
                canvas.drawCircle(
                    center = androidx.compose.ui.geometry.Offset(x, y),
                    radius = radius,
                    paint = paint,
                )
                y += pitch
            }
            x += pitch
        }
        onDrawBehind {
            drawImage(
                bitmap,
                dstSize = androidx.compose.ui.unit.IntSize(
                    size.width.toInt().coerceAtLeast(1),
                    size.height.toInt().coerceAtLeast(1),
                ),
            )
        }
    }
}

/**
 * General app background, recreated in Compose canvas from Fred's
 * reference pattern (lavender paper, wavy contour lines, grape/coral
 * edge blobs, dot-grid clusters) — deliberately NOT the 1152x2048
 * bitmap: rasterised once per size/theme into a cached bitmap and
 * blitted, so scroll cost is one drawImage. Potato returns plain
 * paper; dark keeps the same shapes at lower alpha so cards/text
 * stay readable. Drawn behind content only; insets are the shell's.
 */
@Composable
fun Modifier.knowlyPaperBackground(): Modifier {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    if (motion.potato) return this
    val dark = palette.isDark
    val grape = palette.accent.copy(alpha = if (dark) 0.10f else 0.16f)
    val grapeDeep = palette.accent.copy(alpha = if (dark) 0.14f else 0.22f)
    val coral = palette.primaryGlow.copy(alpha = if (dark) 0.08f else 0.20f)
    val contour = palette.accent.copy(alpha = if (dark) 0.12f else 0.20f)
    val dot = palette.accent.copy(alpha = if (dark) 0.14f else 0.22f)
    // Index Edition graph paper (web #120): faint ruled grid over
    // the whole canvas, under the blobs. Cached in the same bitmap,
    // so scroll cost is unchanged; Potato already returned above.
    val rule = palette.foreground.copy(alpha = if (dark) 0.045f else 0.055f)
    return this.drawWithCache {
        // Half-resolution raster (soft blobs/contours/dots): a
        // full-screen ARGB bitmap is ~10 MB at 1080x2400 and several
        // surfaces can hold one at once; half-res is a quarter of
        // that and indistinguishable behind cards. Potato skips it.
        val scale = 0.5f
        val w = size.width * scale
        val h = size.height * scale
        val bitmap = ImageBitmap(
            w.toInt().coerceAtLeast(1),
            h.toInt().coerceAtLeast(1),
        )
        val canvas = Canvas(bitmap)
        val rulePaint = androidx.compose.ui.graphics.Paint().apply { color = rule }
        val rulePitch = 28.dp.toPx() * scale
        var ruleX = rulePitch
        while (ruleX < w) {
            canvas.drawLine(
                androidx.compose.ui.geometry.Offset(ruleX, 0f),
                androidx.compose.ui.geometry.Offset(ruleX, h),
                rulePaint,
            )
            ruleX += rulePitch
        }
        var ruleY = rulePitch
        while (ruleY < h) {
            canvas.drawLine(
                androidx.compose.ui.geometry.Offset(0f, ruleY),
                androidx.compose.ui.geometry.Offset(w, ruleY),
                rulePaint,
            )
            ruleY += rulePitch
        }
        fun blob(cx: Float, cy: Float, r: Float, color: androidx.compose.ui.graphics.Color) {
            canvas.drawCircle(
                center = androidx.compose.ui.geometry.Offset(cx, cy),
                radius = r,
                paint = androidx.compose.ui.graphics.Paint().apply { this.color = color },
            )
        }
        // Edge blobs (corners only; centre stays clean for cards).
        blob(-w * 0.08f, -h * 0.04f, w * 0.42f, grape)
        blob(w * 0.10f, h * 0.03f, w * 0.26f, coral)
        blob(w * 1.06f, -h * 0.05f, w * 0.44f, grapeDeep)
        blob(w * 0.98f, h * 0.06f, w * 0.24f, coral)
        blob(-w * 0.10f, h * 1.03f, w * 0.40f, grape)
        blob(w * 0.04f, h * 0.97f, w * 0.22f, coral)
        blob(w * 1.08f, h * 1.02f, w * 0.46f, grapeDeep)
        blob(w * 0.94f, h * 0.94f, w * 0.26f, coral)
        // Wavy contour lines hugging the left/right edges.
        val contourPaint = androidx.compose.ui.graphics.Paint().apply {
            color = contour
            style = androidx.compose.ui.graphics.PaintingStyle.Stroke
            strokeWidth = 1.2.dp.toPx() * scale
        }
        for (i in 0 until 4) {
            val inset = w * (0.02f + i * 0.035f)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w - inset, -h * 0.02f)
                cubicTo(
                    w - inset - w * 0.16f, h * 0.10f,
                    w - inset + w * 0.02f, h * 0.20f,
                    w - inset - w * 0.10f, h * 0.34f,
                )
            }
            canvas.drawPath(path, contourPaint)
            val left = androidx.compose.ui.graphics.Path().apply {
                moveTo(inset, h * 1.02f)
                cubicTo(
                    inset + w * 0.16f, h * 0.90f,
                    inset - w * 0.02f, h * 0.80f,
                    inset + w * 0.10f, h * 0.66f,
                )
            }
            canvas.drawPath(left, contourPaint)
        }
        // Dot-grid clusters near two corners.
        val dotPaint = androidx.compose.ui.graphics.Paint().apply { color = dot }
        val pitch = 14.dp.toPx() * scale
        val radius = 1.1.dp.toPx() * scale
        for (col in 0 until 6) {
            for (row in 0 until 5) {
                canvas.drawCircle(
                    center = androidx.compose.ui.geometry.Offset(
                        w * 0.06f + col * pitch,
                        h * 0.16f + row * pitch,
                    ),
                    radius = radius,
                    paint = dotPaint,
                )
                canvas.drawCircle(
                    center = androidx.compose.ui.geometry.Offset(
                        w * 0.80f + col * pitch,
                        h * 0.78f + row * pitch,
                    ),
                    radius = radius,
                    paint = dotPaint,
                )
            }
        }
        onDrawBehind {
            drawImage(
                bitmap,
                dstSize = androidx.compose.ui.unit.IntSize(
                    size.width.toInt().coerceAtLeast(1),
                    size.height.toInt().coerceAtLeast(1),
                ),
            )
        }
    }
}

/**
 * Sparkline fractions (web #117): values normalised to 0..1 against
 * their own min/max. Flat series sit mid-height; non-finite values
 * read as the series minimum, never as a spike. Pure, unit-tested.
 */
internal fun knowlySparklineFractions(values: List<Float>): List<Float> {
    if (values.isEmpty()) return emptyList()
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return values.map { 0.5f }
    val min = finite.min()
    val max = finite.max()
    if (max == min) return values.map { 0.5f }
    return values.map { value ->
        if (value.isFinite()) (value - min) / (max - min) else 0f
    }
}

/**
 * Real-data sparkline (web #117): a small-multiple line over the
 * caller's own series — hidden under two points, never invented.
 * [contentDescription] carries the text summary (web role="img");
 * without one the chart is decorative and stays out of semantics.
 */
@Composable
fun KnowlySparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    color: Color = LocalKnowlyPalette.current.primary,
) {
    if (values.size < 2) return
    val palette = LocalKnowlyPalette.current
    val fractions = remember(values) { knowlySparklineFractions(values) }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier.clearAndSetSemantics { }
                },
            ),
    ) {
        val pad = 4.dp.toPx()
        val usableW = (size.width - pad * 2).coerceAtLeast(1f)
        val usableH = (size.height - pad * 2).coerceAtLeast(1f)
        fun point(index: Int): androidx.compose.ui.geometry.Offset =
            androidx.compose.ui.geometry.Offset(
                x = pad + usableW * index / (fractions.size - 1),
                y = pad + usableH * (1f - fractions[index]),
            )
        // Hairline baseline, then the series, then today's dot.
        drawLine(
            color = palette.border,
            start = androidx.compose.ui.geometry.Offset(pad, size.height - pad),
            end = androidx.compose.ui.geometry.Offset(size.width - pad, size.height - pad),
            strokeWidth = 1.dp.toPx(),
        )
        for (index in 0 until fractions.size - 1) {
            drawLine(
                color = color,
                start = point(index),
                end = point(index + 1),
                strokeWidth = 2.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
        drawCircle(color = color, radius = 3.dp.toPx(), center = point(fractions.lastIndex))
    }
}

/**
 * Knowly logo (web artwork, 512²) in a rounded tile. Decorative by
 * default; pass [contentDescription] where the brand itself is named.
 */
@Composable
fun KnowlyLogo(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    contentDescription: String? = null,
) {
    Image(
        painter = painterResource(R.drawable.knowly_logo),
        contentDescription = contentDescription,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp)),
    )
}
