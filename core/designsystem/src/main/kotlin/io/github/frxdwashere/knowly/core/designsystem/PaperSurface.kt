package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A sheet of paper: always light, regardless of app theme. Chrome around
 * it follows the theme; the paper itself never does.
 *
 * The whole light scheme (not just a white background) is forced for the
 * subtree, and the content colour is pinned to the paper foreground, so
 * a component that reads MaterialTheme colours inside the paper cannot
 * paint dark-theme text or containers onto the sheet (Wave 4 H8).
 */
@Composable
fun PaperSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalKnowlyDarkTheme provides false) {
        MaterialTheme(
            colorScheme = KnowlyLightColorScheme,
            typography = KnowlyTypography,
            shapes = KnowlyShapes,
        ) {
            Surface(
                modifier = modifier,
                shape = RoundedCornerShape(18.dp),
                color = KnowlyColors.PaperSheet,
                contentColor = KnowlyColors.PaperSheetForeground,
            ) {
                content()
            }
        }
    }
}
