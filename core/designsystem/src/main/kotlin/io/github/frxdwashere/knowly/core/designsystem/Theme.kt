package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.OverscrollConfiguration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Paper & Ink, Bound Edition theme (UI parity audit §12.1).
 *
 * Values live in [KnowlyPalettes] (Tokens.kt), mirrored from the web
 * source of truth. Every Material 3 role is mapped explicitly from the
 * palette: an unmapped role falls back to the M3 baseline (lavender-grey
 * containers, purple-grey pills) — the generic-Material tell. Web has
 * no tonal containers, so container roles are accent washes (light) or
 * the surface-hover state colour (dark), tertiary is the foreground
 * (grape is the only second voice; the old teal is retired), and the
 * surface-container ladder collapses to background / surface /
 * surface-2 / surface-hover. Fixed roles mirror the washes and are
 * documented inert — components read [LocalKnowlyPalette], not Fixed.
 *
 * Dark rule (Fred): every static surface/container fill equals the
 * background exactly; separation is the retained hairline, spacing,
 * and accent. Dynamic colour is OFF. Papers always render light
 * (see [PaperSurface]).
 */
object KnowlyColors {
    // Light: warm paper, espresso ink, Coral Ink + grape.
    val PaperBackground = KnowlyPalettes.Light.background
    val PaperSurface = KnowlyPalettes.Light.surface
    val PaperSurface2 = KnowlyPalettes.Light.surface2
    val PaperSurfaceHover = KnowlyPalettes.Light.surfaceHover
    val Ink = KnowlyPalettes.Light.foreground
    val InkVariant = KnowlyPalettes.Light.mutedForeground
    val Coral = KnowlyPalettes.Light.primary
    val CoralHover = KnowlyPalettes.Light.primaryHover
    val CoralGlow = KnowlyPalettes.Light.primaryGlow
    val CoralContainer = KnowlyPalettes.Light.primaryContainer
    val OnCoralContainer = KnowlyPalettes.Light.onPrimaryContainer
    val Grape = KnowlyPalettes.Light.accent
    val GrapeContainer = KnowlyPalettes.Light.accentContainer
    val OnGrapeContainer = KnowlyPalettes.Light.onAccentContainer
    val Success = KnowlyPalettes.Light.success
    val Warning = KnowlyPalettes.Light.warning
    val LightError = KnowlyPalettes.Light.destructive
    val LightErrorContainer = KnowlyPalettes.Light.destructiveContainer
    val OnLightErrorContainer = KnowlyPalettes.Light.onDestructiveContainer
    val LightOutline = KnowlyPalettes.Light.input
    val LightOutlineVariant = KnowlyPalettes.Light.border

    // Dark: warm near-black; static fills match the background exactly.
    val NightBackground = KnowlyPalettes.Dark.background
    val NightOnBackground = KnowlyPalettes.Dark.foreground
    val NightOnSurfaceVariant = KnowlyPalettes.Dark.mutedForeground
    val NightSurfaceHover = KnowlyPalettes.Dark.surfaceHover
    val NightCoral = KnowlyPalettes.Dark.primary
    val NightCoralHover = KnowlyPalettes.Dark.primaryHover
    val NightCoralContainer = KnowlyPalettes.Dark.primaryContainer
    val OnNightCoralContainer = KnowlyPalettes.Dark.onPrimaryContainer
    val NightGrape = KnowlyPalettes.Dark.accent
    val NightGrapeContainer = KnowlyPalettes.Dark.accentContainer
    val OnNightGrapeContainer = KnowlyPalettes.Dark.onAccentContainer
    val NightSuccess = KnowlyPalettes.Dark.success
    val NightWarning = KnowlyPalettes.Dark.warning
    val NightError = KnowlyPalettes.Dark.destructive
    val NightErrorContainer = KnowlyPalettes.Dark.destructiveContainer
    val OnNightErrorContainer = KnowlyPalettes.Dark.onDestructiveContainer
    val NightOutline = KnowlyPalettes.Dark.input
    val NightOutlineVariant = KnowlyPalettes.Dark.border

    // Paper (always light, even inside dark chrome).
    val PaperSheet = KnowlyPalettes.Paper.surface
    val PaperSheetForeground = KnowlyPalettes.Paper.foreground
    val PaperMutedForeground = KnowlyPalettes.Paper.mutedForeground
    val PaperBorder = KnowlyPalettes.Paper.border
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

private fun displayStyle(
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    trackingEm: Float = -0.02f,
) = TextStyle(
    fontFamily = KnowlyFontFamilies.Display,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = (size * trackingEm).sp,
)

private fun bodyStyle(size: Int, lineHeight: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontFamily = KnowlyFontFamilies.Body,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
    )

/**
 * Knowly type hierarchy on the M3 slots (audit §12.1, web 6.0 PR #99
 * density): page title is displayLarge (32 bold, −0.02em; phone step
 * 28), section 22, card title 18 display
 * semibold, body 15/25 (web 15/1.7), dense 14, meta 13. Stems that need
 * the deliberate +1 step use [KnowlyTextStyles.Stem] (16/27).
 */
val KnowlyTypography = Typography(
    displayLarge = displayStyle(32, 35, FontWeight.Bold),
    displayMedium = displayStyle(28, 31, FontWeight.Bold),
    displaySmall = displayStyle(26, 30, FontWeight.Bold),
    headlineLarge = displayStyle(24, 28, FontWeight.SemiBold),
    headlineMedium = displayStyle(22, 26, FontWeight.SemiBold),
    headlineSmall = displayStyle(20, 24, FontWeight.SemiBold),
    titleLarge = displayStyle(18, 23, FontWeight.SemiBold),
    titleMedium = displayStyle(16, 21, FontWeight.SemiBold),
    titleSmall = bodyStyle(14, 19, FontWeight.SemiBold),
    bodyLarge = bodyStyle(15, 25),
    bodyMedium = bodyStyle(14, 21),
    bodySmall = bodyStyle(13, 18),
    labelLarge = bodyStyle(15, 20, FontWeight.SemiBold),
    labelMedium = bodyStyle(13, 17, FontWeight.SemiBold),
    labelSmall = bodyStyle(11, 14, FontWeight.SemiBold),
)

/**
 * Named Knowly styles beyond the M3 slots: eyebrow, KPI, mono counts,
 * page/section/card titles, description, stem. Tabular figures via
 * `tnum` so counts never jitter.
 */
object KnowlyTextStyles {
    /** Mono 12 sentence-case muted label above a title (web `eyebrow`). */
    val Eyebrow = TextStyle(
        fontFamily = KnowlyFontFamilies.Mono,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.12.sp,
    )

    /** Page title 32 bold (web 6.0 sm:text-[32px]); compact = phone 28. */
    val PageTitle = KnowlyTypography.displayLarge
    val PageTitleCompact = KnowlyTypography.displayMedium
    val SectionTitle = KnowlyTypography.headlineMedium
    val CardTitle = KnowlyTypography.titleLarge

    /** 28 display bold tabular figure (web `kpi-value`). */
    val KpiValue = displayStyle(28, 31, FontWeight.Bold)
        .copy(fontFeatureSettings = "tnum")
    // Index Edition (web #120): KPI labels are mono, like eyebrows.
    val KpiLabel = TextStyle(
        fontFamily = KnowlyFontFamilies.Mono,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.12.sp,
    )

    /** Calm 15/24 muted description under a title (web 6.0 leading-6). */
    val Description = bodyStyle(15, 24)

    /** Study stem: deliberate +1 over body for reading surfaces. */
    val Stem = bodyStyle(16, 27)

    val Meta = bodyStyle(13, 18)

    /** Mono tabular count (XP, streak, due, deck counts). */
    val MonoCount = TextStyle(
        fontFamily = KnowlyFontFamilies.Mono,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )
}

/** Tabular counts/code style (XP, combo, deck counts). */
val KnowlyMonoTextStyle = TextStyle(
    fontFamily = KnowlyFontFamilies.Mono,
    fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)

private fun KnowlyPalette.toLightScheme(): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = primaryHover,
    secondary = accent,
    onSecondary = onAccent,
    secondaryContainer = accentContainer,
    onSecondaryContainer = onAccentContainer,
    // Grape is the only second voice; tertiary is plain foreground.
    tertiary = foreground,
    onTertiary = background,
    tertiaryContainer = surface2,
    onTertiaryContainer = foreground,
    background = background,
    onBackground = foreground,
    surface = surface,
    onSurface = foreground,
    surfaceVariant = surface2,
    onSurfaceVariant = mutedForeground,
    surfaceTint = Color.Transparent,
    inverseSurface = foreground,
    inverseOnSurface = background,
    error = destructive,
    onError = onDestructive,
    errorContainer = destructiveContainer,
    onErrorContainer = onDestructiveContainer,
    outline = input,
    outlineVariant = border,
    scrim = scrim,
    surfaceBright = surface,
    surfaceDim = surface2,
    surfaceContainerLowest = surface,
    surfaceContainerLow = surface,
    surfaceContainer = background,
    surfaceContainerHigh = surface2,
    surfaceContainerHighest = surfaceHover,
    // Fixed roles: inert mirrors of the washes (documented in Tokens).
    primaryFixed = primaryContainer,
    primaryFixedDim = surfaceHover,
    onPrimaryFixed = onPrimaryContainer,
    onPrimaryFixedVariant = primaryHover,
    secondaryFixed = accentContainer,
    secondaryFixedDim = surfaceHover,
    onSecondaryFixed = onAccentContainer,
    onSecondaryFixedVariant = accent,
    tertiaryFixed = surface2,
    tertiaryFixedDim = surfaceHover,
    onTertiaryFixed = foreground,
    onTertiaryFixedVariant = mutedForeground,
)

private fun KnowlyPalette.toDarkScheme(): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = KnowlyPalettes.Light.primary,
    secondary = accent,
    onSecondary = onAccent,
    secondaryContainer = accentContainer,
    onSecondaryContainer = onAccentContainer,
    tertiary = foreground,
    onTertiary = background,
    tertiaryContainer = surfaceHover,
    onTertiaryContainer = foreground,
    background = background,
    onBackground = foreground,
    // No grey boxes: every static surface role is the background.
    // surfaceContainerHighest is the one documented state exception
    // (surface-hover), for pressed/selected fills only.
    surface = surface,
    onSurface = foreground,
    surfaceVariant = surface2,
    onSurfaceVariant = mutedForeground,
    surfaceTint = Color.Transparent,
    inverseSurface = foreground,
    inverseOnSurface = background,
    error = destructive,
    onError = onDestructive,
    errorContainer = destructiveContainer,
    onErrorContainer = onDestructiveContainer,
    outline = input,
    outlineVariant = border,
    scrim = scrim,
    surfaceBright = background,
    surfaceDim = background,
    surfaceContainerLowest = background,
    surfaceContainerLow = background,
    surfaceContainer = background,
    surfaceContainerHigh = background,
    surfaceContainerHighest = surfaceHover,
    primaryFixed = KnowlyPalettes.Light.primaryContainer,
    primaryFixedDim = KnowlyPalettes.Light.surfaceHover,
    onPrimaryFixed = KnowlyPalettes.Light.onPrimaryContainer,
    onPrimaryFixedVariant = KnowlyPalettes.Light.primaryHover,
    secondaryFixed = KnowlyPalettes.Light.accentContainer,
    secondaryFixedDim = KnowlyPalettes.Light.surfaceHover,
    onSecondaryFixed = KnowlyPalettes.Light.onAccentContainer,
    onSecondaryFixedVariant = KnowlyPalettes.Light.accent,
    tertiaryFixed = KnowlyPalettes.Light.surface2,
    tertiaryFixedDim = KnowlyPalettes.Light.surfaceHover,
    onTertiaryFixed = KnowlyPalettes.Light.foreground,
    onTertiaryFixedVariant = KnowlyPalettes.Light.mutedForeground,
)

val KnowlyLightColorScheme: ColorScheme = KnowlyPalettes.Light.toLightScheme()
val KnowlyDarkColorScheme: ColorScheme = KnowlyPalettes.Dark.toDarkScheme()

/** Web radius scale: sm 10 / md 12 / lg 16 / card 18 / sheet+dialog split. */
val KnowlyShapes = Shapes(
    extraSmall = RoundedCornerShape(KnowlyRadius.Sm),
    small = RoundedCornerShape(KnowlyRadius.Md),
    medium = RoundedCornerShape(KnowlyRadius.Card),
    large = RoundedCornerShape(KnowlyRadius.Xl),
    extraLarge = RoundedCornerShape(KnowlyRadius.Sheet),
)

/**
 * True when the surrounding chrome is dark. [PaperSurface] resets it to
 * false for its subtree. Note the dark hairline is retained now (web
 * keeps `--border`); this local is for elevation/state choices, not for
 * dropping borders.
 */
val LocalKnowlyDarkTheme = staticCompositionLocalOf { false }

/**
 * Text-selection chrome from the palette: coral handles over the web
 * `::selection` wash (primary at 35%, the [KnowlyPalette.selection]
 * token). Without this, M3's MaterialTheme default (primary at 40%)
 * leaks into every field and SelectionContainer, and the token only
 * ever tinted reader links. Pure so the pairing is unit-tested.
 */
internal fun knowlyTextSelectionColors(
    palette: KnowlyPalette,
): TextSelectionColors = TextSelectionColors(
    handleColor = palette.primary,
    backgroundColor = palette.selection,
)

/**
 * Overscroll edge glow in coral instead of the platform black glow,
 * which read as a grey smear on paper and vanished in dark. Potato
 * drops the effect entirely (null): the glow is decoration with a
 * per-fling edge-effect draw, flattened like elevation/dot-grid.
 * Reduced-motion keeps the tinted glow — it is end-of-scroll
 * feedback, not travelling motion. Pure so it is unit-tested.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun knowlyOverscrollConfiguration(
    palette: KnowlyPalette,
    potato: Boolean,
): OverscrollConfiguration? = if (potato) {
    null
} else {
    OverscrollConfiguration(glowColor = palette.primary)
}

/**
 * Knowly theme. [potato] and [reducedMotion] feed [LocalKnowlyMotion]
 * and [LocalKnowlyPotato] so every design-system component stills and
 * flattens through one path (web Potato central override). Integrators:
 * pass `settings.potatoMode` and the system reduced-motion state;
 * defaults preserve the old call shape.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KnowlyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    potato: Boolean = false,
    reducedMotion: Boolean = false,
    animationSpeed: Float = 1f,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) KnowlyPalettes.Dark else KnowlyPalettes.Light
    CompositionLocalProvider(
        LocalKnowlyDarkTheme provides darkTheme,
        LocalKnowlyPalette provides palette,
        LocalKnowlyPotato provides potato,
        LocalKnowlyMotion provides KnowlyMotionPolicy(
            potato = potato,
            reducedMotion = reducedMotion,
            speed = animationSpeed,
        ),
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) KnowlyDarkColorScheme else KnowlyLightColorScheme,
            typography = KnowlyTypography,
            shapes = KnowlyShapes,
        ) {
            // Inside MaterialTheme so these win over its stock
            // selection colours; remembered so a theme recomposition
            // never invalidates the whole subtree on identity alone.
            val selectionColors = remember(palette) {
                knowlyTextSelectionColors(palette)
            }
            val overscroll = remember(palette, potato) {
                knowlyOverscrollConfiguration(palette, potato)
            }
            CompositionLocalProvider(
                LocalTextSelectionColors provides selectionColors,
                LocalOverscrollConfiguration provides overscroll,
                content = content,
            )
        }
    }
}
