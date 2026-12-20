package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape

/**
 * Keyboard / D-pad focus visibility (WCAG 2.2 focus-visible, adapted):
 * every interactive primitive shows a 2dp ring in the palette ring
 * colour when it holds input focus. Touch and TalkBack focus do not
 * trigger [onFocusChanged] the same way, so this never draws the red
 * box around titles that touch focus caused earlier — it is input
 * focus only, on controls that are actually focusable.
 *
 * Usage: `val focus = rememberKnowlyFocus()` then
 * `.then(focus.modifier(shape, palette.ring))` in the chain,
 * before `clickable`/`selectable` so the ring tracks the same node.
 */
class KnowlyFocusState internal constructor() {
    var focused by mutableStateOf(false)
        internal set

    /** Focus tracking only, for controls that draw their own border. */
    fun tracking(): Modifier =
        Modifier.onFocusChanged { focused = it.isFocused }

    /** Focus-tracking + ring modifiers for a control of [shape]. */
    fun modifier(shape: Shape, color: Color): Modifier =
        Modifier
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (focused) {
                    Modifier.border(KnowlyBorder.Focus, color, shape)
                } else {
                    Modifier
                },
            )
}

@Composable
fun rememberKnowlyFocus(): KnowlyFocusState = remember { KnowlyFocusState() }
