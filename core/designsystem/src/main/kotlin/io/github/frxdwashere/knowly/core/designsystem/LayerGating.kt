package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Layer gating (perf): a `graphicsLayer` / shadow / alpha modifier
 * allocates a RenderNode per node even when its value is identity
 * (scale 1, alpha 1, shadowElevation 0), and alpha < 1 forces an
 * offscreen saveLayer. In lazy lists that is one layer per item for
 * decoration that is not moving. The helpers here keep the exact
 * Paper & Ink look while only paying for a layer when it can change
 * a pixel: press layers only on clickable, non-still controls;
 * shadow only above 0dp; disabled alpha only while disabled.
 */

/** True only when the disabled dim actually paints (alpha layer). */
internal fun knowlyDisabledAlphaNeeded(enabled: Boolean): Boolean = !enabled

/**
 * 50% disabled dim, with no alpha layer at all while [enabled]
 * (identity alpha still allocated a layer per control).
 */
internal fun Modifier.knowlyDisabledAlpha(enabled: Boolean): Modifier =
    if (knowlyDisabledAlphaNeeded(enabled)) alpha(0.5f) else this

/**
 * [Surface] with the shadow layer gated on [shadowElevation] > 0.
 * At 0dp (Potato, dark sheet, Quiet/Outline/Flat cards, unselected
 * option rows) M3 Surface still routes through a shadow
 * graphicsLayer; a plain clipped [Box] with the same fill, hairline
 * and content colour paints identically with no layer. Above 0dp
 * this is exactly the stock Surface, so the default look is
 * unchanged.
 */
@Composable
internal fun KnowlyGatedSurface(
    modifier: Modifier = Modifier,
    shape: Shape,
    color: Color,
    contentColor: Color,
    border: BorderStroke? = null,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    if (shadowElevation > 0.dp) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = contentColor,
            border = border,
            shadowElevation = shadowElevation,
            content = content,
        )
    } else {
        var boxModifier = modifier
        if (color != Color.Transparent) {
            boxModifier = boxModifier.background(color, shape)
        }
        if (border != null) {
            boxModifier = boxModifier.border(border, shape)
        }
        Box(modifier = boxModifier.clip(shape)) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                content()
            }
        }
    }
}
