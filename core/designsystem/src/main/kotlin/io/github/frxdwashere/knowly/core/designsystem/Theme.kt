package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Paper & Ink, Bound Edition tokens (Phase 0 design extraction).
 * Dynamic colour is OFF. Dark containers match the background exactly —
 * never a grey box. Papers always render light (see [PaperSurface]).
 */
object KnowlyColors {
    val PaperBackground = Color(0xFFFCF9F3)
    val PaperSurface = Color(0xFFFFFFFF)
    val PaperSurface2 = Color(0xFFF2EDE2)
    val Ink = Color(0xFF1B1610)
    val Coral = Color(0xFFC1282E)
    val Grape = Color(0xFF8A4ADA)

    val NightBackground = Color(0xFF151310)
    val NightOnBackground = Color(0xFFE7E4DE)
    val NightOnSurfaceVariant = Color(0xFFA8A49E)
    val NightCoral = Color(0xFFD8796F)
    val NightGrape = Color(0xFF9E80D1)
    val NightOutline = Color(0xFF78746D)
    val NightOutlineVariant = Color(0xFF433F3A)

    // Paper (always light, even inside dark chrome).
    val PaperSheet = Color(0xFFFFFFFF)
    val PaperSheetForeground = Color(0xFF1F2937)
}

private val LightScheme = lightColorScheme(
    primary = KnowlyColors.Coral,
    onPrimary = Color.White,
    secondary = KnowlyColors.Grape,
    background = KnowlyColors.PaperBackground,
    onBackground = KnowlyColors.Ink,
    surface = KnowlyColors.PaperSurface,
    onSurface = KnowlyColors.Ink,
    surfaceVariant = KnowlyColors.PaperSurface2,
    surfaceTint = Color.Transparent,
)

private val DarkScheme = darkColorScheme(
    primary = KnowlyColors.NightCoral,
    onPrimary = Color(0xFF161310),
    secondary = KnowlyColors.NightGrape,
    background = KnowlyColors.NightBackground,
    onBackground = KnowlyColors.NightOnBackground,
    surface = KnowlyColors.NightBackground,
    onSurface = KnowlyColors.NightOnBackground,
    surfaceVariant = KnowlyColors.NightBackground,
    onSurfaceVariant = KnowlyColors.NightOnSurfaceVariant,
    surfaceContainerLowest = KnowlyColors.NightBackground,
    surfaceContainerLow = KnowlyColors.NightBackground,
    surfaceContainer = KnowlyColors.NightBackground,
    surfaceContainerHigh = KnowlyColors.NightBackground,
    surfaceContainerHighest = KnowlyColors.NightBackground,
    outline = KnowlyColors.NightOutline,
    outlineVariant = KnowlyColors.NightOutlineVariant,
    surfaceTint = Color.Transparent,
)

/** Cards 18dp, fields 16dp, sheets 28dp (Bound Edition). */
val KnowlyShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun KnowlyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        shapes = KnowlyShapes,
        content = content,
    )
}
