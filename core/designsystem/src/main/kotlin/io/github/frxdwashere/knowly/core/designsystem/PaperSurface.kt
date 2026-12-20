package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier

/**
 * A sheet of paper: always light, regardless of app theme. Chrome around
 * it follows the theme; the paper itself never does.
 *
 * The whole light scheme (not just a white background) is forced for the
 * subtree, the palette local swaps to the paper set (paper status
 * colours, paper border), and the sheet carries its hairline + sheet
 * elevation so it keeps an edge inside dark chrome. Potato flattens the
 * elevation; the hairline stays.
 */
@Composable
fun PaperSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = LocalKnowlyMotion.current
    CompositionLocalProvider(
        LocalKnowlyDarkTheme provides false,
        LocalKnowlyPalette provides KnowlyPalettes.Paper,
    ) {
        MaterialTheme(
            colorScheme = KnowlyLightColorScheme,
            typography = KnowlyTypography,
            shapes = KnowlyShapes,
        ) {
            Surface(
                modifier = modifier,
                shape = RoundedCornerShape(KnowlyRadius.Card),
                color = KnowlyPalettes.Paper.surface,
                contentColor = KnowlyPalettes.Paper.foreground,
                border = BorderStroke(KnowlyBorder.Hairline, KnowlyPalettes.Paper.border),
                shadowElevation = motion.elevation(KnowlyElevation.Sheet, dark = false),
            ) {
                content()
            }
        }
    }
}
