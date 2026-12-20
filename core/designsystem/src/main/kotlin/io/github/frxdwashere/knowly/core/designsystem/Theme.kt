package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Paper & Ink, Bound Edition tokens (Phase 0 design extraction, Wave 4 H8).
 *
 * Every Material 3 colour role is specified explicitly in both schemes:
 * an unmapped role falls back to the M3 baseline (lavender-grey containers,
 * purple-grey selected pills), which is exactly the "dark grey boxes"
 * failure Fred's rule forbids. In dark theme every surface/container role
 * equals the background exactly; separation comes from spacing, type, and
 * accent colour, never from a grey fill. Dynamic colour is OFF.
 * Papers always render light (see [PaperSurface]).
 */
object KnowlyColors {
    // Light: warm paper, espresso ink, coral + grape accents.
    val PaperBackground = Color(0xFFFCF9F3)
    val PaperSurface = Color(0xFFFFFFFF)
    val PaperSurface2 = Color(0xFFF2EDE2)
    val Ink = Color(0xFF1B1610)
    val InkVariant = Color(0xFF5A5248)
    val Coral = Color(0xFFC1282E)
    val CoralContainer = Color(0xFFF7DAD6)
    val OnCoralContainer = Color(0xFF5C1417)
    val Grape = Color(0xFF8A4ADA)
    val GrapeContainer = Color(0xFFE9DEFA)
    val OnGrapeContainer = Color(0xFF34115E)
    val Teal = Color(0xFF0F766E)
    val TealContainer = Color(0xFFD3ECE8)
    val OnTealContainer = Color(0xFF07332E)
    val LightError = Color(0xFF9E1B1B)
    val LightErrorContainer = Color(0xFFF9DEDC)
    val OnLightErrorContainer = Color(0xFF410E0B)
    val LightOutline = Color(0xFF7A7264)
    val LightOutlineVariant = Color(0xFFD8D0C2)

    // Dark: warm near-black; containers match the background exactly.
    val NightBackground = Color(0xFF151310)
    val NightOnBackground = Color(0xFFEDE8DF)
    val NightOnSurfaceVariant = Color(0xFFB8B0A4)
    val NightCoral = Color(0xFFD8796F)
    val NightCoralContainer = Color(0xFF5C2A26)
    val OnNightCoralContainer = Color(0xFFF7DAD6)
    val NightGrape = Color(0xFF9E80D1)
    val NightGrapeContainer = Color(0xFF3A2560)
    val OnNightGrapeContainer = Color(0xFFE9DEFA)
    val NightTeal = Color(0xFF7FC8BC)
    val NightTealContainer = Color(0xFF134E46)
    val OnNightTealContainer = Color(0xFFD3ECE8)
    val NightError = Color(0xFFF2B8B5)
    val NightErrorContainer = Color(0xFF8C1D18)
    val OnNightErrorContainer = Color(0xFFF9DEDC)
    val NightOutline = Color(0xFF9A9286)
    val NightOutlineVariant = Color(0xFF4A443C)

    // Paper (always light, even inside dark chrome).
    val PaperSheet = Color(0xFFFFFFFF)
    val PaperSheetForeground = Color(0xFF1F2937)
}

/**
 * Bundled OFL brand families (Space Grotesk, DM Sans, JetBrains Mono;
 * latin subsets in res/font, licences in assets/licenses). Bundled,
 * never downloaded: 0.1 is offline and zero-network.
 */
object KnowlyFontFamilies {
    const val DISPLAY_NAME = "Space Grotesk"
    const val BODY_NAME = "DM Sans"
    const val MONO_NAME = "JetBrains Mono"

    val Display: FontFamily = FontFamily(
        Font(R.font.space_grotesk_400, FontWeight.Normal),
        Font(R.font.space_grotesk_500, FontWeight.Medium),
        Font(R.font.space_grotesk_600, FontWeight.SemiBold),
        Font(R.font.space_grotesk_700, FontWeight.Bold),
    )
    val Body: FontFamily = FontFamily(
        Font(R.font.dm_sans_400, FontWeight.Normal),
        Font(R.font.dm_sans_500, FontWeight.Medium),
        Font(R.font.dm_sans_600, FontWeight.SemiBold),
        Font(R.font.dm_sans_700, FontWeight.Bold),
    )
    val Mono: FontFamily = FontFamily(
        Font(R.font.jetbrains_mono_400, FontWeight.Normal),
        Font(R.font.jetbrains_mono_500, FontWeight.Medium),
        Font(R.font.jetbrains_mono_600, FontWeight.SemiBold),
        Font(R.font.jetbrains_mono_700, FontWeight.Bold),
    )
}

/** Full Material type scale mapped to Knowly sizes; system scaling respected. */
val KnowlyTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.5).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = KnowlyFontFamilies.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

/** Tabular counts/code style (XP, combo, deck counts). */
val KnowlyMonoTextStyle = TextStyle(
    fontFamily = KnowlyFontFamilies.Mono,
    fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp,
    lineHeight = 20.sp,
)

val KnowlyLightColorScheme: ColorScheme = lightColorScheme(
    primary = KnowlyColors.Coral,
    onPrimary = Color.White,
    primaryContainer = KnowlyColors.CoralContainer,
    onPrimaryContainer = KnowlyColors.OnCoralContainer,
    inversePrimary = Color(0xFFF2A49C),
    secondary = KnowlyColors.Grape,
    onSecondary = Color.White,
    secondaryContainer = KnowlyColors.GrapeContainer,
    onSecondaryContainer = KnowlyColors.OnGrapeContainer,
    tertiary = KnowlyColors.Teal,
    onTertiary = Color.White,
    tertiaryContainer = KnowlyColors.TealContainer,
    onTertiaryContainer = KnowlyColors.OnTealContainer,
    background = KnowlyColors.PaperBackground,
    onBackground = KnowlyColors.Ink,
    surface = KnowlyColors.PaperSurface,
    onSurface = KnowlyColors.Ink,
    surfaceVariant = KnowlyColors.PaperSurface2,
    onSurfaceVariant = KnowlyColors.InkVariant,
    surfaceTint = Color.Transparent,
    inverseSurface = KnowlyColors.Ink,
    inverseOnSurface = KnowlyColors.PaperBackground,
    error = KnowlyColors.LightError,
    onError = Color.White,
    errorContainer = KnowlyColors.LightErrorContainer,
    onErrorContainer = KnowlyColors.OnLightErrorContainer,
    outline = KnowlyColors.LightOutline,
    outlineVariant = KnowlyColors.LightOutlineVariant,
    scrim = KnowlyColors.Ink,
    surfaceBright = KnowlyColors.PaperSurface,
    surfaceDim = Color(0xFFEDE6D8),
    surfaceContainerLowest = KnowlyColors.PaperSurface,
    surfaceContainerLow = Color(0xFFFAF6EE),
    surfaceContainer = Color(0xFFF6F1E7),
    surfaceContainerHigh = KnowlyColors.PaperSurface2,
    surfaceContainerHighest = Color(0xFFEAE2D2),
    primaryFixed = KnowlyColors.CoralContainer,
    primaryFixedDim = Color(0xFFEFB3AC),
    onPrimaryFixed = KnowlyColors.OnLightErrorContainer,
    onPrimaryFixedVariant = Color(0xFF7A1F24),
    secondaryFixed = KnowlyColors.GrapeContainer,
    secondaryFixedDim = Color(0xFFD6C2F5),
    onSecondaryFixed = Color(0xFF24104A),
    onSecondaryFixedVariant = Color(0xFF4B2A7A),
    tertiaryFixed = KnowlyColors.TealContainer,
    tertiaryFixedDim = Color(0xFFA9D8D0),
    onTertiaryFixed = KnowlyColors.OnTealContainer,
    onTertiaryFixedVariant = Color(0xFF0B4F47),
)

val KnowlyDarkColorScheme: ColorScheme = darkColorScheme(
    primary = KnowlyColors.NightCoral,
    onPrimary = Color(0xFF2A100D),
    primaryContainer = KnowlyColors.NightCoralContainer,
    onPrimaryContainer = KnowlyColors.OnNightCoralContainer,
    inversePrimary = KnowlyColors.Coral,
    secondary = KnowlyColors.NightGrape,
    onSecondary = Color(0xFF24104A),
    secondaryContainer = KnowlyColors.NightGrapeContainer,
    onSecondaryContainer = KnowlyColors.OnNightGrapeContainer,
    tertiary = KnowlyColors.NightTeal,
    onTertiary = KnowlyColors.OnTealContainer,
    tertiaryContainer = KnowlyColors.NightTealContainer,
    onTertiaryContainer = KnowlyColors.OnNightTealContainer,
    background = KnowlyColors.NightBackground,
    onBackground = KnowlyColors.NightOnBackground,
    // Fred's rule: a dark content box matches the background exactly or
    // does not exist. Every surface/container role is the background.
    surface = KnowlyColors.NightBackground,
    onSurface = KnowlyColors.NightOnBackground,
    surfaceVariant = KnowlyColors.NightBackground,
    onSurfaceVariant = KnowlyColors.NightOnSurfaceVariant,
    surfaceTint = Color.Transparent,
    inverseSurface = KnowlyColors.NightOnBackground,
    inverseOnSurface = KnowlyColors.Ink,
    error = KnowlyColors.NightError,
    onError = Color(0xFF601410),
    errorContainer = KnowlyColors.NightErrorContainer,
    onErrorContainer = KnowlyColors.OnNightErrorContainer,
    outline = KnowlyColors.NightOutline,
    outlineVariant = KnowlyColors.NightOutlineVariant,
    scrim = Color.Black,
    surfaceBright = KnowlyColors.NightBackground,
    surfaceDim = KnowlyColors.NightBackground,
    surfaceContainerLowest = KnowlyColors.NightBackground,
    surfaceContainerLow = KnowlyColors.NightBackground,
    surfaceContainer = KnowlyColors.NightBackground,
    surfaceContainerHigh = KnowlyColors.NightBackground,
    surfaceContainerHighest = KnowlyColors.NightBackground,
    primaryFixed = KnowlyColors.CoralContainer,
    primaryFixedDim = Color(0xFFEFB3AC),
    onPrimaryFixed = KnowlyColors.OnLightErrorContainer,
    onPrimaryFixedVariant = Color(0xFF7A1F24),
    secondaryFixed = KnowlyColors.GrapeContainer,
    secondaryFixedDim = Color(0xFFD6C2F5),
    onSecondaryFixed = Color(0xFF24104A),
    onSecondaryFixedVariant = Color(0xFF4B2A7A),
    tertiaryFixed = KnowlyColors.TealContainer,
    tertiaryFixedDim = Color(0xFFA9D8D0),
    onTertiaryFixed = KnowlyColors.OnTealContainer,
    onTertiaryFixedVariant = Color(0xFF0B4F47),
)

/** Cards 18dp, fields 16dp (call sites), sheets/dialogs 28dp (Bound Edition). */
val KnowlyShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * True when the surrounding chrome is dark. Components use this for the
 * dark border rule (no hairline boxes in dark) instead of guessing from
 * colour values. [PaperSurface] resets it to false for its subtree.
 */
val LocalKnowlyDarkTheme = staticCompositionLocalOf { false }

@Composable
fun KnowlyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalKnowlyDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = if (darkTheme) KnowlyDarkColorScheme else KnowlyLightColorScheme,
            typography = KnowlyTypography,
            shapes = KnowlyShapes,
            content = content,
        )
    }
}
