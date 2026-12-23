package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ripple
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/** Minimum interactive target everywhere (ruling: 48dp, superseding web 44px). */
val KnowlyMinTarget = 48.dp

/** Card anatomy: floating sheet, flat sheet, recessed quiet well, or outline only. */
enum class KnowlyCardVariant {
    /** Sheet fill + hairline + sheet shadow (light). Hero/standalone cards. */
    Sheet,

    /**
     * Sheet fill + hairline, never a shadow layer. For list items:
     * a per-item shadow RenderNode in a scrolling list is pure cost,
     * and the hairline already carries the edge. Identical to [Sheet]
     * in dark/Potato, where Sheet is already flat.
     */
    Flat,
    Quiet,
    Outline,
}

/**
 * Which expensive layers one card pays for. [pressLayer] is the
 * press-settle graphicsLayer; [shadowElevation] > 0 routes through
 * the M3 shadow layer, 0 paints as a plain clipped box
 * (see KnowlyGatedSurface). Pure so the gating matrix is unit-tested.
 */
internal data class KnowlyCardLayers(
    val pressLayer: Boolean,
    val shadowElevation: Dp,
)

internal fun knowlyCardLayers(
    variant: KnowlyCardVariant,
    elevation: KnowlyElevation,
    clickable: Boolean,
    motion: KnowlyMotionPolicy,
    isDark: Boolean,
): KnowlyCardLayers = KnowlyCardLayers(
    // A non-clickable card never presses, and a still (Potato /
    // reduced-motion) card's press scale is pinned at 1f: either way
    // the layer would be identity for its whole lifetime.
    pressLayer = clickable && !motion.still,
    shadowElevation = if (variant == KnowlyCardVariant.Sheet) {
        motion.elevation(elevation, isDark)
    } else {
        0.dp
    },
)

/**
 * Bound Edition card: 18dp sheet, 1dp hairline in BOTH modes (web keeps
 * `--border` in dark; only the fill matches the background), layered
 * sheet elevation in light, flat in dark, flattened by Potato. Clickable
 * cards press-settle (0.98) with a primary-tinted ripple; keyboard focus
 * gets a 2dp primary outline. Use [KnowlyCardVariant.Flat] for list
 * items so scrolling rows carry no shadow layer; press/shadow layers
 * are gated off entirely when they cannot change a pixel (see
 * [knowlyCardLayers]).
 */
@Composable
fun KnowlyCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    variant: KnowlyCardVariant = KnowlyCardVariant.Sheet,
    elevation: KnowlyElevation = KnowlyElevation.Sheet,
    contentPadding: PaddingValues = PaddingValues(KnowlySpacing.CardPadding),
    fillWidth: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val layers = knowlyCardLayers(
        variant = variant,
        elevation = elevation,
        clickable = onClick != null,
        motion = motion,
        isDark = palette.isDark,
    )
    var cardModifier = modifier
    if (fillWidth) cardModifier = cardModifier.fillMaxWidth()
    if (layers.pressLayer) {
        val pressed by interaction.collectIsPressedAsState()
        // State (not delegated) so the press animation is read in the
        // layer phase only — no recomposition per animation frame.
        val scaleState = animateFloatAsState(
            targetValue = if (pressed) motion.pressScale else 1f,
            animationSpec = tween(motion.duration(KnowlyMotion.FAST_MS), easing = KnowlyMotion.EaseOutPaper),
            label = "cardPressScale",
        )
        cardModifier = cardModifier.graphicsLayer {
            scaleX = scaleState.value
            scaleY = scaleState.value
        }
    }
    if (onClick != null) {
        cardModifier = cardModifier
            .heightIn(min = KnowlyMinTarget)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = palette.primary),
                role = Role.Button,
                onClick = onClick,
            )
    }
    if (contentDescription != null) {
        cardModifier = cardModifier.semantics(mergeDescendants = true) {
            this.contentDescription = contentDescription
        }
    }
    val fill = when (variant) {
        KnowlyCardVariant.Sheet, KnowlyCardVariant.Flat -> palette.surface
        KnowlyCardVariant.Quiet -> palette.surface2
        KnowlyCardVariant.Outline -> Color.Transparent
    }
    KnowlyGatedSurface(
        modifier = cardModifier,
        shape = RoundedCornerShape(KnowlyRadius.Card),
        color = fill,
        contentColor = palette.foreground,
        border = BorderStroke(
            width = if (focused) KnowlyBorder.Focus else KnowlyBorder.Hairline,
            color = if (focused) palette.primary else palette.border,
        ),
        shadowElevation = layers.shadowElevation,
    ) {
        Column(modifier = Modifier.padding(contentPadding)) { content() }
    }
}

enum class KnowlyButtonVariant { Primary, Outline, Secondary, Ghost, Link, Destructive }

/**
 * Hard offset ink shadow (Bound Edition) for one button variant:
 * [rest] offset at rest, [pressed] offset left showing while pressed.
 * The button itself travels `rest - pressed` toward the shadow, so
 * the shadow never moves or repaints — only the button's layer does.
 */
internal data class KnowlyButtonShadow(val rest: Dp, val pressed: Dp) {
    val travel: Dp get() = rest - pressed
}

/**
 * Shadow per variant: solid pills (Primary/Destructive) carry the
 * full 3dp ink offset, sheet buttons (Outline/Secondary) a quieter
 * 2dp, Ghost/Link none. Light mode only (dark keeps the hairline,
 * per the surviving-shadow ruling). Potato reduces to a 1dp static
 * offset instead of removing it; reduced-motion keeps the offset
 * and snaps the press (duration 0 via [KnowlyMotionPolicy]).
 */
internal fun knowlyButtonShadow(
    variant: KnowlyButtonVariant,
    isDark: Boolean,
    potato: Boolean,
): KnowlyButtonShadow {
    val base = when (variant) {
        KnowlyButtonVariant.Primary, KnowlyButtonVariant.Destructive ->
            KnowlyButtonShadow(rest = 3.dp, pressed = 1.dp)
        KnowlyButtonVariant.Outline, KnowlyButtonVariant.Secondary ->
            KnowlyButtonShadow(rest = 2.dp, pressed = 1.dp)
        KnowlyButtonVariant.Ghost, KnowlyButtonVariant.Link ->
            KnowlyButtonShadow(rest = 0.dp, pressed = 0.dp)
    }
    return when {
        isDark -> KnowlyButtonShadow(rest = 0.dp, pressed = 0.dp)
        potato && base.rest > 0.dp ->
            KnowlyButtonShadow(rest = 1.dp, pressed = 0.dp)
        else -> base
    }
}

/**
 * Layout space reserved for the shadow, by variant alone: geometry
 * must not jump when a button disables, loads, enters Potato, or the
 * theme flips to dark (where the offset is not drawn).
 */
internal fun knowlyButtonShadowReserve(variant: KnowlyButtonVariant): Dp =
    when (variant) {
        KnowlyButtonVariant.Primary, KnowlyButtonVariant.Destructive -> 3.dp
        KnowlyButtonVariant.Outline, KnowlyButtonVariant.Secondary -> 2.dp
        KnowlyButtonVariant.Ghost, KnowlyButtonVariant.Link -> 0.dp
    }

/**
 * Press ripple colour: coral on quiet/sheet variants (the same
 * ripple every other Knowly clickable carries), the on-colour ink
 * on solid fills where coral would vanish into itself. The stock
 * M3 Button this replaces rippled in the content colour — ink-grey
 * on outline/ghost/secondary, the last generic-Material press in
 * the system. Pure so the pairing is unit-tested.
 */
internal fun knowlyButtonRipple(
    palette: KnowlyPalette,
    variant: KnowlyButtonVariant,
): Color = when (variant) {
    KnowlyButtonVariant.Primary -> palette.onPrimary
    KnowlyButtonVariant.Destructive -> palette.onDestructive
    else -> palette.primary
}

/** Hover fill (web button hover): solid deepens, quiet takes the
 *  surface-hover state step, Link stays transparent. Pure. */
internal fun knowlyButtonHoverContainer(
    palette: KnowlyPalette,
    variant: KnowlyButtonVariant,
): Color = when (variant) {
    KnowlyButtonVariant.Primary -> palette.primaryHover
    KnowlyButtonVariant.Destructive -> palette.destructiveHover
    KnowlyButtonVariant.Link -> Color.Transparent
    else -> palette.surfaceHover
}

/**
 * Knowly button. Primary/Destructive are pills (ruling 10); Outline
 * is a white sheet with hairline; Secondary is the inset surface-2
 * fill; Ghost/Link are quiet. Solid and sheet buttons carry the
 * hard offset ink shadow above, pressed by travelling toward it on
 * the layer phase only — press progress is driven straight from the
 * interaction stream into an [Animatable] read inside
 * `graphicsLayer`, so a press recomposes nothing and relayouts
 * nothing. Disabled is 50% opacity of solid and shadow alike (web),
 * loading keeps the label beside a spinner and blocks clicks.
 * Content-width by default; [fillWidth] opts into full width.
 */
@Composable
fun KnowlyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: KnowlyButtonVariant = KnowlyButtonVariant.Primary,
    size: KnowlyControlSize = KnowlyControlSize.Default,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    fillWidth: Boolean = false,
    loadingContentDescription: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val interaction = remember { MutableInteractionSource() }
    val focus = rememberKnowlyFocus()
    val shape = when (variant) {
        KnowlyButtonVariant.Primary, KnowlyButtonVariant.Destructive ->
            RoundedCornerShape(percent = 50)
        else -> RoundedCornerShape(KnowlyRadius.Md)
    }
    val container = when (variant) {
        KnowlyButtonVariant.Primary -> palette.primary
        KnowlyButtonVariant.Destructive -> palette.destructive
        KnowlyButtonVariant.Outline -> palette.surface
        KnowlyButtonVariant.Secondary -> palette.surface2
        KnowlyButtonVariant.Ghost, KnowlyButtonVariant.Link -> Color.Transparent
    }
    val content = when (variant) {
        KnowlyButtonVariant.Primary -> palette.onPrimary
        KnowlyButtonVariant.Destructive -> palette.onDestructive
        KnowlyButtonVariant.Link -> palette.primary
        else -> palette.foreground
    }
    val shadow = knowlyButtonShadow(variant, palette.isDark, motion.potato)
    val reserve = knowlyButtonShadowReserve(variant)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Press progress 0..1, fed by the interaction stream and read
    // only in the layer phase below: no recomposition on press, no
    // per-frame relayout while it animates.
    val pressProgress = remember { Animatable(0f) }
    LaunchedEffect(interaction, motion.still, shadow.travel) {
        if (shadow.travel == 0.dp) return@LaunchedEffect
        interaction.interactions.collect { event ->
            val target = when (event) {
                is PressInteraction.Press -> 1f
                is PressInteraction.Release, is PressInteraction.Cancel -> 0f
                else -> null
            }
            if (target != null) {
                launch {
                    pressProgress.animateTo(
                        targetValue = target,
                        animationSpec = tween(
                            durationMillis = motion.duration(
                                KnowlyMotion.FAST_MS,
                            ),
                            easing = KnowlyMotion.EaseOutPaper,
                        ),
                    )
                }
            }
        }
    }
    val buttonModifier = Modifier
        .onFocusChanged { focus.focused = it.isFocused }
        .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
        .heightIn(min = size.height)
        // Stock M3 Button silently enforced a 58dp minimum width;
        // the paper button keeps it so short labels ("OK") never
        // shrink under the 48dp target floor on either axis.
        .widthIn(min = 58.dp)
        .knowlyDisabledAlpha(enabled)
    val hovered by interaction.collectIsHoveredAsState()
    @Composable
    fun buttonBody() {
        // Paper button, not stock M3 Button: M3 hard-codes its own
        // ripple in the content colour (ink-grey on quiet variants)
        // and a grey hover/focus state layer — generic Material
        // leakage no colour parameter could theme away. This is the
        // same anatomy (pill/12dp sheet, ink offset shadow, focus
        // border) on a plain clickable with the coral ripple every
        // other Knowly control carries.
        Row(
            modifier = buttonModifier
                .clip(shape)
                .background(if (hovered && enabled) {
                    knowlyButtonHoverContainer(palette, variant)
                } else {
                    container
                })
                .then(
                    when {
                        focus.focused -> Modifier.border(
                            KnowlyBorder.Focus, palette.ring, shape,
                        )
                        variant == KnowlyButtonVariant.Outline ->
                            Modifier.border(
                                KnowlyBorder.Hairline, palette.border, shape,
                            )
                        else -> Modifier
                    },
                )
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(
                        color = knowlyButtonRipple(palette, variant),
                    ),
                    enabled = enabled && !loading,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = size.horizontalPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                // Paper ring, not stock M3: stills under
                // reduced-motion and tints from the button ink.
                KnowlyLoadingSpinner(size = 18.dp, color = content)
                Spacer(Modifier.width(KnowlySpacing.Xs))
            } else if (leadingIcon != null) {
                KnowlyIcon(
                    icon = leadingIcon,
                    size = KnowlyIconSize.Small,
                    tint = content,
                )
                Spacer(Modifier.width(KnowlySpacing.Xs))
            }
            Text(
                text = text,
                color = content,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = when (size) {
                    KnowlyControlSize.Small -> MaterialTheme.typography.labelMedium
                    KnowlyControlSize.Default -> MaterialTheme.typography.labelLarge
                    KnowlyControlSize.Large -> MaterialTheme.typography.labelLarge
                        .copy(fontSize = MaterialTheme.typography.labelLarge.fontSize * 1.07f)
                },
            )
        }
    }
    // Reserve the offset inside the layout bounds: drawn past the
    // edge it clipped against scroll/sheet bounds (login CTA). The
    // shadow is a sibling sized to the button itself
    // (matchParentSize inside a wrap-content box), never to this
    // outer box: an external width/weight/fillMaxWidth modifier can
    // stretch the outer box well past a content-width button, and a
    // shadow derived from the outer size then renders as a giant
    // ink pill displaced from the button (onboarding Next). The
    // offset modifier places relative to layout direction, so the
    // shadow sits toward the end edge in RTL too; pressing
    // translates the button toward it, shrinking the visible offset
    // to the pressed value.
    // Captured outside the semantics lambda, where `text` and
    // `onClick` name the receiver's properties instead.
    val buttonLabel = text
    val buttonClick = onClick
    Box(
        modifier = modifier
            // One semantics node for the whole button, on the
            // wrapper that carries the caller's modifier (test
            // tag, content description): role + label + OnClick
            // here, mirroring the inner clickable's enabled
            // gate. The clickable Row below is its own merging
            // boundary, so its OnClick never merged up into this
            // wrapper — a tagged button's node had no OnClick
            // and performClick/semantics clicks on the tag threw
            // (papers sitting save, CI 51396910056), while
            // TalkBack met an empty merged node above the real
            // button. Touch, ripple, hover and keyboard focus
            // stay on the inner clickable; only its semantics
            // are cleared, below, so this node is the sole stop.
            // The body is centred in this wrapper: when a caller
            // weight/fill stretches the wrapper past a
            // content-width button (assessment Previous/Next,
            // fillWidth=false + weight(1f)), start alignment put
            // the pill at the wrapper's edge and the semantics
            // node's centre — where performClick/TalkBack aim —
            // fell on empty space beside it, silently missing
            // the touch target (CI 51400386350 reader). Centred,
            // the node centre is the pill centre at any stretch;
            // wrap-content and fillWidth buttons are unchanged.
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.text = androidx.compose.ui.text
                    .AnnotatedString(buttonLabel)
                if (!enabled || loading) disabled()
                if (loading && loadingContentDescription != null) {
                    stateDescription = loadingContentDescription
                }
                onClick {
                    if (enabled && !loading) {
                        buttonClick()
                        true
                    } else {
                        false
                    }
                }
            }
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .then(
                if (reserve > 0.dp) {
                    Modifier.padding(end = reserve, bottom = reserve)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = Modifier.clearAndSetSemantics {}) {
            if (shadow.rest > 0.dp) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = shadow.rest, y = shadow.rest)
                        .background(
                            color = palette.shadowInk.copy(
                                alpha = if (enabled) 1f else 0.5f,
                            ),
                            shape = shape,
                        ),
                )
            }
            if (shadow.travel > 0.dp) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val travelPx =
                            shadow.travel.toPx() * pressProgress.value
                        translationX = if (rtl) -travelPx else travelPx
                        translationY = travelPx
                    },
                ) {
                    buttonBody()
                }
            } else {
                buttonBody()
            }
        }
    }
}

/** Primary action: full pill, 52dp tall. One per screen where possible. */
@Composable
fun KnowlyPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    fillWidth: Boolean = true,
    size: KnowlyControlSize = KnowlyControlSize.Default,
) = KnowlyButton(
    text = text,
    onClick = onClick,
    modifier = modifier,
    variant = KnowlyButtonVariant.Primary,
    size = size,
    enabled = enabled,
    loading = loading,
    leadingIcon = leadingIcon,
    fillWidth = fillWidth,
)

/** Secondary action: 12dp outlined sheet, at least 48dp tall. */
@Composable
fun KnowlySecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    fillWidth: Boolean = true,
    size: KnowlyControlSize = KnowlyControlSize.Small,
) = KnowlyButton(
    text = text,
    onClick = onClick,
    modifier = modifier,
    variant = KnowlyButtonVariant.Outline,
    size = size,
    enabled = enabled,
    loading = loading,
    leadingIcon = leadingIcon,
    fillWidth = fillWidth,
)

/** Quiet 48dp icon button; [contentDescription] is required (icon-only). */
@Composable
fun KnowlyIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalKnowlyPalette.current.foreground,
    containerColor: Color = Color.Transparent,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focus = rememberKnowlyFocus()
    // Press layer only when the scale can move: still (Potato /
    // reduced-motion) pins it at 1f, an identity layer per button.
    val pressModifier = if (motion.still) {
        Modifier
    } else {
        val scaleState = animateFloatAsState(
            targetValue = if (pressed) motion.pressScale else 1f,
            animationSpec = tween(motion.duration(KnowlyMotion.FAST_MS), easing = KnowlyMotion.EaseOutPaper),
            label = "iconButtonPressScale",
        )
        Modifier.graphicsLayer { scaleX = scaleState.value; scaleY = scaleState.value }
    }
    Box(
        modifier = modifier
            .size(KnowlyMinTarget)
            .then(pressModifier)
            .knowlyDisabledAlpha(enabled)
            .clip(CircleShape)
            .background(if (pressed) palette.surfaceHover else containerColor)
            .then(focus.modifier(CircleShape, palette.ring))
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = palette.primary),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        KnowlyIcon(icon = icon, size = KnowlyIconSize.Default, tint = tint)
    }
}

@Composable
fun KnowlySectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
) {
    Column(modifier = modifier) {
        if (eyebrow != null) {
            KnowlyEyebrow(text = eyebrow)
            Spacer(Modifier.height(KnowlySpacing.Xxs))
        }
        Text(
            text = text,
            modifier = Modifier.semantics { heading() },
            style = KnowlyTextStyles.SectionTitle,
            color = LocalKnowlyPalette.current.foreground,
        )
    }
}

/**
 * Slim progress: 6dp inset track (surface-2 light, hairline-step dark),
 * coral fill, rounded caps, fill animated on the standard token and
 * stilled by Potato/reduced-motion.
 */
@Composable
fun KnowlyProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    color: Color = LocalKnowlyPalette.current.primary,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val target = progress().coerceIn(0f, 1f)
    val animatedState = animateFloatAsState(
        targetValue = target,
        animationSpec = tween(
            motion.duration(KnowlyMotion.STANDARD_MS),
            easing = KnowlyMotion.EaseStandard,
        ),
        label = "progressFill",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (palette.isDark) palette.border else palette.surface2)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f)
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    // Layer-phase read: animating the fill must not
                    // relayout/recompose the bar every frame.
                    scaleX = animatedState.value
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .height(6.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(color),
        )
    }
}

/**
 * Paper dialog shell, web anatomy: 18dp sheet (28 is the sheet
 * radius), 24dp interior, display title, round quiet close, flat
 * black-40/55 scrim, hairline in both modes. Focus moves to the
 * title on open (TalkBack and keyboard start at the question).
 * Content scrolls so 200% text / long FIL copy never clips the
 * actions. This replaces stock M3 AlertDialog everywhere: its
 * default width, tonal surface and button-row layout read as
 * generic Material and squeezed long EN/FIL action labels.
 */
@Composable
private fun KnowlyDialogShell(
    title: String,
    onDismiss: () -> Unit,
    closeContentDescription: String?,
    dismissible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { titleFocus.requestFocus() }
    }
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissible,
            usePlatformDefaultWidth = false,
            // Without this the decor consumes the IME inset and
            // imePadding below never sees the keyboard (the pattern
            // the notebook create dialog proved out).
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                // Full-size: the scrim must cover the whole window.
                // At wrap height it painted only a strip around the
                // sheet and left the rest of the screen undimmed
                // (Compose Dialog disables the platform dim).
                .fillMaxSize()
                .background(palette.scrim)
                .then(
                    if (dismissible) {
                        // Tap on the scrim dismisses; the sheet below
                        // consumes its own taps. No semantics node:
                        // dismissal is also Back / the close button.
                        Modifier.pointerInput(onDismiss) {
                            detectTapGestures { onDismiss() }
                        }
                    } else {
                        Modifier
                    },
                )
                // Text-field dialogs (library tag, notebook rename,
                // notebook create, report details) must ride above
                // the keyboard instead of being occluded by it, and
                // a tall dialog stays clear of the system bars
                // (decorFitsSystemWindows is off above).
                .systemBarsPadding()
                .imePadding()
                .padding(
                    horizontal = KnowlySpacing.Lg,
                    vertical = KnowlySpacing.Md,
                ),
            contentAlignment = Alignment.Center,
        ) {
            KnowlyGatedSurface(
                modifier = modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(KnowlyRadius.Dialog),
                color = palette.surface,
                contentColor = palette.foreground,
                border = BorderStroke(KnowlyBorder.Hairline, palette.border),
                shadowElevation = motion.elevation(KnowlyElevation.Overlay, palette.isDark),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(KnowlySpacing.DialogPadding),
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(titleFocus)
                                .semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Polite
                                },
                        )
                        if (closeContentDescription != null) {
                            KnowlyIconButton(
                                icon = KnowlyIcons.X,
                                contentDescription = closeContentDescription,
                                onClick = onDismiss,
                                enabled = dismissible,
                                tint = palette.mutedForeground,
                            )
                        }
                    }
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    content()
                }
            }
        }
    }
}

/**
 * Dialog actions: pill confirm + quiet dismiss (plus an optional
 * outline [extraText] action, e.g. Clear in the note editor),
 * stacked full-width on narrow widths so long EN/FIL labels never
 * squeeze, end-aligned row otherwise.
 */
@Composable
private fun KnowlyDialogActions(
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean,
    destructive: Boolean,
    loading: Boolean,
    extraText: String? = null,
    onExtra: (() -> Unit)? = null,
    confirmModifier: Modifier = Modifier,
) {
    val confirmVariant = if (destructive) {
        KnowlyButtonVariant.Destructive
    } else {
        KnowlyButtonVariant.Primary
    }
    BoxWithConstraints {
        if (maxWidth < 360.dp) {
            Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                KnowlyButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = confirmModifier,
                    variant = confirmVariant,
                    enabled = confirmEnabled,
                    loading = loading,
                    fillWidth = true,
                )
                if (extraText != null && onExtra != null) {
                    KnowlyButton(
                        text = extraText,
                        onClick = onExtra,
                        variant = KnowlyButtonVariant.Outline,
                        enabled = !loading,
                        fillWidth = true,
                    )
                }
                KnowlyButton(
                    text = dismissText,
                    onClick = onDismiss,
                    variant = KnowlyButtonVariant.Ghost,
                    enabled = !loading,
                    fillWidth = true,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KnowlyButton(
                    text = dismissText,
                    onClick = onDismiss,
                    variant = KnowlyButtonVariant.Ghost,
                    enabled = !loading,
                )
                if (extraText != null && onExtra != null) {
                    Spacer(Modifier.width(KnowlySpacing.Xs))
                    KnowlyButton(
                        text = extraText,
                        onClick = onExtra,
                        variant = KnowlyButtonVariant.Outline,
                        enabled = !loading,
                    )
                }
                Spacer(Modifier.width(KnowlySpacing.Xs))
                KnowlyButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = confirmModifier,
                    variant = confirmVariant,
                    enabled = confirmEnabled,
                    loading = loading,
                )
            }
        }
    }
}

/**
 * Confirmation dialog on the paper shell. [destructive] paints the
 * confirm action destructive; [loading] keeps the dialog open with
 * a spinner confirm. [closeContentDescription] localises the close
 * button.
 */
@Composable
fun KnowlyConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    loading: Boolean = false,
    closeContentDescription: String? = null,
    modifier: Modifier = Modifier,
    confirmModifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyDialogShell(
        title = title,
        onDismiss = onDismiss,
        closeContentDescription = closeContentDescription,
        dismissible = !loading,
        modifier = modifier,
    ) {
        Text(
            text = body,
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xl))
        KnowlyDialogActions(
            confirmText = confirmText,
            dismissText = dismissText,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            confirmEnabled = confirmEnabled,
            destructive = destructive,
            loading = loading,
            confirmModifier = confirmModifier,
        )
    }
}

/**
 * Paper dialog with caller content (e.g. a text field) between the
 * title and the standard actions — the AlertDialog replacement for
 * editors. [extraText]/[onExtra] add a third outline action.
 * [modifier] lands on the dialog surface and [confirmModifier] on
 * the confirm button (e.g. QA test tags carried over from a
 * hand-rolled dialog).
 */
@Composable
fun KnowlyDialog(
    title: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    loading: Boolean = false,
    closeContentDescription: String? = null,
    extraText: String? = null,
    onExtra: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    confirmModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    KnowlyDialogShell(
        title = title,
        onDismiss = onDismiss,
        closeContentDescription = closeContentDescription,
        dismissible = !loading,
        modifier = modifier,
    ) {
        content()
        Spacer(Modifier.height(KnowlySpacing.Xl))
        KnowlyDialogActions(
            confirmText = confirmText,
            dismissText = dismissText,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            confirmEnabled = confirmEnabled,
            destructive = destructive,
            loading = loading,
            extraText = extraText,
            onExtra = onExtra,
            confirmModifier = confirmModifier,
        )
    }
}

/**
 * One merged, tappable deck row with deck-colour identity tile and
 * Lucide chevron. [meta] is a phrase (e.g. "20 questions"), never a
 * bare number, so TalkBack announces it as a sentence fragment.
 * [actionLabel] names what tapping does ("Open deck", "Start review").
 * [deckColorIndex] picks the deck identity colour; [favourite] shows a
 * coral star (also folded into the spoken description by the caller).
 */
@Composable
fun KnowlyDeckRow(
    title: String,
    subtitle: String,
    meta: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    deckColorIndex: Int? = null,
    favourite: Boolean = false,
    icon: ImageVector = KnowlyIcons.BookOpen,
) {
    val palette = LocalKnowlyPalette.current
    val description = listOfNotNull(
        actionLabel?.takeIf { it.isNotBlank() },
        title,
        subtitle.takeIf { it.isNotBlank() },
        meta,
    ).joinToString(". ")
    val deckColor = deckColorIndex?.let { palette.deckColor(it) } ?: palette.primary
    KnowlyCard(
        modifier = modifier,
        onClick = onClick,
        variant = KnowlyCardVariant.Flat,
        contentDescription = description,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KnowlyIconTile(
                icon = icon,
                tint = deckColor,
                containerColor = deckColor.wash(
                    if (palette.isDark) palette.background else palette.surface,
                    0.12f,
                ),
                size = 40.dp,
            )
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = KnowlyTextStyles.CardTitle,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (favourite) {
                        Spacer(Modifier.width(KnowlySpacing.Xs))
                        KnowlyIcon(
                            icon = KnowlyIcons.Star,
                            size = KnowlyIconSize.Inline,
                            tint = palette.primary,
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                    )
                }
                Text(
                    text = meta,
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
            }
            Spacer(Modifier.width(KnowlySpacing.Sm))
            // Decorative affordance only; the row itself carries the action.
            KnowlyIcon(
                icon = KnowlyIcons.ChevronRight,
                size = KnowlyIconSize.Default,
                tint = palette.mutedForeground,
                modifier = Modifier
                    .scale(
                        scaleX = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
                            -1f
                        } else {
                            1f
                        },
                        scaleY = 1f,
                    )
                    .clearAndSetSemantics { },
            )
        }
    }
}

/** Revealed answer state for [KnowlyOptionRow] (study feedback). */
enum class KnowlyOptionState { Default, Correct, Incorrect }

/**
 * Index Edition answer key (web #120): A, B, C… for the first 26
 * options, then the plain number. Pure, unit-tested.
 */
fun knowlyOptionKeyLabel(index: Int): String =
    if (index in 0 until 26) ('A' + index).toString() else (index + 1).toString()

/**
 * Selectable option row, web anatomy: 18dp, surface-2/40 fill, hairline
 * border; selected = primary/10 wash + primary/60 border + sheet
 * shadow; revealed correct/incorrect use the success/destructive
 * washes and borders (never grape/coral). Selection is never
 * colour-only: Lucide marker, semibold text, and semantics state all
 * carry it. Checkbox rows expose `toggleableState`; radio rows expose
 * `selected` inside a caller-supplied `selectableGroup()`.
 */
@Composable
fun KnowlyOptionRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkbox: Boolean = false,
    stateDescription: String? = null,
    revealedState: KnowlyOptionState = KnowlyOptionState.Default,
    // Index Edition mono A/B/C/D key chip (web #120); decorative —
    // the option text and radio/checkbox semantics carry the row.
    keyLabel: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    val motion = LocalKnowlyMotion.current
    var focused by remember { mutableStateOf(false) }
    val washBase = if (palette.isDark) palette.background else palette.surface
    val fill = when (revealedState) {
        KnowlyOptionState.Correct -> palette.success.wash(washBase, 0.10f)
        KnowlyOptionState.Incorrect -> palette.destructive.wash(washBase, 0.10f)
        KnowlyOptionState.Default -> if (selected) {
            palette.primary.wash(washBase, 0.10f)
        } else if (palette.isDark) {
            palette.surface
        } else {
            palette.surface2.wash(palette.surface, 0.4f)
        }
    }
    val borderColor = when {
        focused -> palette.primary
        revealedState == KnowlyOptionState.Correct -> palette.success.copy(alpha = 0.6f)
        revealedState == KnowlyOptionState.Incorrect -> palette.destructive.copy(alpha = 0.6f)
        selected -> palette.primary.copy(alpha = 0.6f)
        enabled -> palette.border
        else -> palette.border.copy(alpha = 0.6f)
    }
    val textColor = when (revealedState) {
        KnowlyOptionState.Correct -> palette.success
        KnowlyOptionState.Incorrect -> palette.destructive
        KnowlyOptionState.Default ->
            if (enabled) palette.foreground else palette.mutedForeground
    }
    val markerIcon = when {
        revealedState == KnowlyOptionState.Correct -> KnowlyIcons.Check
        revealedState == KnowlyOptionState.Incorrect -> KnowlyIcons.X
        checkbox && selected -> KnowlyIcons.SquareCheck
        checkbox -> KnowlyIcons.Square
        else -> KnowlyIcons.Circle
    }
    val markerTint = when {
        revealedState == KnowlyOptionState.Correct -> palette.success
        revealedState == KnowlyOptionState.Incorrect -> palette.destructive
        selected -> palette.primary
        else -> palette.mutedForeground
    }
    KnowlyGatedSurface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .onFocusChanged { focused = it.isFocused }
            // Canonical state semantics (KnowlyChip/Switch fix):
            // checkbox rows are toggleable, radio rows selectable —
            // one merge root carrying OnClick + state + role,
            // instead of clickable plus a hand-rolled semantics
            // block whose merged OnClick could go silent. The
            // optional state description merges into that root.
            .then(
                if (checkbox) {
                    Modifier.toggleable(
                        value = selected,
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = ripple(color = palette.primary),
                        enabled = enabled,
                        role = Role.Checkbox,
                        onValueChange = { onClick() },
                    )
                } else {
                    Modifier.selectable(
                        selected = selected,
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = ripple(color = palette.primary),
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = onClick,
                    )
                },
            )
            .then(
                if (stateDescription != null) {
                    Modifier.semantics {
                        this.stateDescription = stateDescription
                    }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(KnowlyRadius.Card),
        color = fill,
        contentColor = textColor,
        border = BorderStroke(
            width = if (focused) KnowlyBorder.Focus else KnowlyBorder.Hairline,
            color = borderColor,
        ),
        shadowElevation = if (selected && revealedState == KnowlyOptionState.Default) {
            motion.elevation(KnowlyElevation.Sheet, palette.isDark)
        } else {
            0.dp
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = KnowlySpacing.Md, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (keyLabel != null) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(KnowlyRadius.Index))
                        .background(
                            when {
                                revealedState == KnowlyOptionState.Correct ->
                                    palette.success.wash(washBase, 0.16f)
                                revealedState == KnowlyOptionState.Incorrect ->
                                    palette.destructive.wash(washBase, 0.16f)
                                selected -> palette.primary.wash(washBase, 0.16f)
                                else -> palette.surface2
                            },
                        )
                        .border(
                            KnowlyBorder.Hairline,
                            borderColor,
                            RoundedCornerShape(KnowlyRadius.Index),
                        )
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = keyLabel,
                        style = KnowlyTextStyles.MonoCount,
                        color = markerTint,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(KnowlySpacing.Sm))
            }
            Box(contentAlignment = Alignment.Center) {
                KnowlyIcon(
                    icon = markerIcon,
                    size = KnowlyIconSize.Default,
                    tint = markerTint,
                    modifier = Modifier.clearAndSetSemantics { },
                )
                if (!checkbox && selected && revealedState == KnowlyOptionState.Default) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.primary)
                            .clearAndSetSemantics { },
                    )
                }
            }
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Text(
                text = text,
                style = KnowlyTextStyles.Stem,
                color = textColor,
                fontWeight = if (selected ||
                    revealedState != KnowlyOptionState.Default
                ) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Normal
                },
            )
        }
    }
}

/** Non-interactive information row. Deliberately not a button. */
@Composable
fun KnowlyInfoRow(title: String, body: String, modifier: Modifier = Modifier) {
    val palette = LocalKnowlyPalette.current
    Column(modifier = modifier.fillMaxWidth().padding(vertical = KnowlySpacing.Xs)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = palette.foreground,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
        )
    }
}
