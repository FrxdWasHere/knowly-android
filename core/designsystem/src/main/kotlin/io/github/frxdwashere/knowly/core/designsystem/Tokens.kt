package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Bound Edition design tokens — the Android mirror of the web source of
 * truth (`knowly-web-source/src/styles.css`, oklch values converted to
 * sRGB hex in the Phase 0 extraction and cross-checked in the UI parity
 * audit §12.1). Features should read [LocalKnowlyPalette] (or the
 * Material 3 scheme, which is mapped from the same values in Theme.kt)
 * instead of hard-coding colours, spacing, radii, or durations.
 *
 * Web has no tonal-container palette: tints are opacity washes of an
 * accent over a surface. [wash] reproduces that; the precomputed
 * `*Container` fields below are the 10% wash on the light surface, and
 * the surface-hover state colour in dark (a state, never a static box —
 * Fred's no-grey-boxes rule).
 */

/** [alpha] of [foreground] over [background], as web `bg-primary/10` does. */
fun Color.wash(background: Color, alpha: Float): Color = Color(
    red = alpha * red + (1f - alpha) * background.red,
    green = alpha * green + (1f - alpha) * background.green,
    blue = alpha * blue + (1f - alpha) * background.blue,
    alpha = 1f,
)

/** One mode's full Bound Edition palette. Light and dark are hand-picked. */
data class KnowlyPalette(
    val isDark: Boolean,
    val background: Color,
    val foreground: Color,
    val surface: Color,
    val surface2: Color,
    /** Pressed/hover/selected fill only; never a static dark box. */
    val surfaceHover: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryHover: Color,
    /** Bright coral; fills only, never text. */
    val primaryGlow: Color,
    /** Grape — the only second accent voice. */
    val accent: Color,
    val onAccent: Color,
    val destructive: Color,
    val onDestructive: Color,
    val destructiveHover: Color,
    val success: Color,
    val onSuccess: Color,
    val warning: Color,
    val onWarning: Color,
    val mutedForeground: Color,
    /** 1dp sheet hairline. Retained in dark (web keeps it; only fill matches bg). */
    val border: Color,
    /** Stronger field/option boundary (web `--input`, ≥3:1 on surface). */
    val input: Color,
    val ring: Color,
    /** Pure black; the only ink allowed on brand blocks, both modes. */
    val ink: Color,
    val shadowInk: Color,
    /** Dialog/sheet overlay: black 40% light, 55% dark (web overlay). */
    val scrim: Color,
    /** Text selection wash (web `::selection`, primary 35%). */
    val selection: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val destructiveContainer: Color,
    val onDestructiveContainer: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    /** Fixed brand blocks, identical in both modes; pair with [ink] only. */
    val blockCoral: Color,
    val blockLemon: Color,
    val blockGrape: Color,
    val blockMint: Color,
    val blockSky: Color,
    val blockPink: Color,
    /** Deck/chart identity colours 1–6, in order. */
    val deckColors: List<Color>,
) {
    val blockColors: List<Color>
        get() = listOf(blockCoral, blockLemon, blockGrape, blockMint, blockSky, blockPink)

    /** Stable deck identity colour for any index (wraps, handles negatives). */
    fun deckColor(index: Int): Color = deckColors[Math.floorMod(index, deckColors.size)]

    /** Status colour pair for banners/toasts/feedback. */
    fun statusColors(status: KnowlyStatus): Pair<Color, Color> = when (status) {
        KnowlyStatus.Success -> success to onSuccess
        KnowlyStatus.Warning -> warning to onWarning
        KnowlyStatus.Destructive -> destructive to onDestructive
        KnowlyStatus.Info -> accent to onAccent
        KnowlyStatus.Neutral -> foreground to background
    }

    /** Tinted wash + readable foreground for a status surface. */
    fun statusContainer(status: KnowlyStatus): Pair<Color, Color> = when (status) {
        KnowlyStatus.Success -> successContainer to onSuccessContainer
        KnowlyStatus.Warning -> warningContainer to onWarningContainer
        KnowlyStatus.Destructive -> destructiveContainer to onDestructiveContainer
        KnowlyStatus.Info -> accentContainer to onAccentContainer
        KnowlyStatus.Neutral -> surface2 to foreground
    }

    /**
     * Static fill for a surface tinted by [accent] (callout, tile,
     * feedback disc): the AA-tuned [container] wash in light, a 10%
     * wash of the accent over the background in dark. The dark
     * `*Container` fields are all the surface-hover state colour, so
     * painting one at rest is a static grey box (no-grey-boxes rule)
     * and every tint collapses to the same grey; the wash keeps the
     * accent identity, as web `bg-primary/10` does. Features must
     * route container fills through here instead of reading a
     * `*Container` field directly. Not for a neutral/foreground
     * accent — that wash is grey; use [surface2] (the background in
     * dark) instead.
     */
    fun containerFill(accent: Color, container: Color): Color =
        if (isDark) accent.wash(background, 0.10f) else container
}

enum class KnowlyStatus { Success, Warning, Destructive, Info, Neutral }

object KnowlyPalettes {
    val Light = KnowlyPalette(
        isDark = false,
        background = Color(0xFFFCF9F3),
        foreground = Color(0xFF1B1610),
        surface = Color(0xFFFFFFFF),
        surface2 = Color(0xFFF2EDE2),
        surfaceHover = Color(0xFFDFD8CB),
        primary = Color(0xFFC1282E),
        onPrimary = Color(0xFFFFFFFF),
        primaryHover = Color(0xFF94151D),
        primaryGlow = Color(0xFFFE6F6B),
        accent = Color(0xFF8A4ADA),
        onAccent = Color(0xFFFFFFFF),
        destructive = Color(0xFFC0272D),
        onDestructive = Color(0xFFFFFFFF),
        destructiveHover = Color(0xFF90121B),
        success = Color(0xFF007750),
        onSuccess = Color(0xFFFFFFFF),
        warning = Color(0xFF9A6500),
        onWarning = Color(0xFFFFFFFF),
        mutedForeground = Color(0xFF5A5249),
        border = Color(0xFFDDD9CF),
        input = Color(0xFF8D8579),
        ring = Color(0xFFC1282E),
        ink = Color(0xFF000000),
        shadowInk = Color(0xFF1B1610),
        scrim = Color.Black.copy(alpha = 0.40f),
        selection = Color(0xFFC1282E).copy(alpha = 0.35f),
        // 10% accent wash on the white surface (web bg-primary/10 etc.).
        primaryContainer = Color(0xFFF9EAEA),
        onPrimaryContainer = Color(0xFFC1282E),
        // 8% wash: grape text on a 10% wash measures 4.498:1, under AA.
        accentContainer = Color(0xFFF6F1FC),
        onAccentContainer = Color(0xFF8A4ADA),
        destructiveContainer = Color(0xFFF9E9EA),
        onDestructiveContainer = Color(0xFFC0272D),
        successContainer = Color(0xFFE6F1EE),
        onSuccessContainer = Color(0xFF007750),
        // 5% wash: warning text on a 10% wash measures 4.37:1, under AA.
        warningContainer = Color(0xFFFAF7F2),
        onWarningContainer = Color(0xFF9A6500),
        blockCoral = Color(0xFFFF6B6B),
        blockLemon = Color(0xFFFFE66D),
        blockGrape = Color(0xFFA855F7),
        blockMint = Color(0xFF35D399),
        blockSky = Color(0xFF60A5FA),
        blockPink = Color(0xFFEC4899),
        deckColors = listOf(
            Color(0xFFC1282E), Color(0xFF8A4ADA), Color(0xFF60A5FA),
            Color(0xFF007750), Color(0xFFEC4899), Color(0xFF9A6500),
        ),
    )

    val Dark = KnowlyPalette(
        isDark = true,
        // Every static surface equals the background exactly (no grey
        // boxes); separation is hairline + spacing + accent. surfaceHover
        // is the single state step.
        background = Color(0xFF151310),
        foreground = Color(0xFFE7E4DE),
        surface = Color(0xFF151310),
        surface2 = Color(0xFF151310),
        surfaceHover = Color(0xFF2D2A25),
        primary = Color(0xFFD8796F),
        onPrimary = Color(0xFF161310),
        primaryHover = Color(0xFFE88F84),
        primaryGlow = Color(0xFFDC8D7D),
        accent = Color(0xFF9E80D1),
        onAccent = Color(0xFF161310),
        destructive = Color(0xFFDF6862),
        onDestructive = Color(0xFF020201),
        destructiveHover = Color(0xFFEB8279),
        success = Color(0xFF49B689),
        onSuccess = Color(0xFF020201),
        warning = Color(0xFFE4B572),
        onWarning = Color(0xFF020201),
        mutedForeground = Color(0xFFA8A49E),
        border = Color(0xFF433F3A),
        input = Color(0xFF78746D),
        ring = Color(0xFFD8796F),
        ink = Color(0xFF000000),
        shadowInk = Color(0xFF6C6864),
        scrim = Color.Black.copy(alpha = 0.55f),
        selection = Color(0xFFD8796F).copy(alpha = 0.35f),
        // Containers are the hover state colour, not tonal boxes. Text on
        // them: primary clears AA on surfaceHover (4.68:1); grape and
        // destructive do not (4.40 / 4.28), so their container text is the
        // foreground and the accent reads from icon/border instead.
        primaryContainer = Color(0xFF2D2A25),
        onPrimaryContainer = Color(0xFFD8796F),
        accentContainer = Color(0xFF2D2A25),
        onAccentContainer = Color(0xFFE7E4DE),
        destructiveContainer = Color(0xFF2D2A25),
        onDestructiveContainer = Color(0xFFE7E4DE),
        successContainer = Color(0xFF2D2A25),
        onSuccessContainer = Color(0xFF49B689),
        warningContainer = Color(0xFF2D2A25),
        onWarningContainer = Color(0xFFE4B572),
        blockCoral = Color(0xFFFF6B6B),
        blockLemon = Color(0xFFFFE66D),
        blockGrape = Color(0xFFA855F7),
        blockMint = Color(0xFF35D399),
        blockSky = Color(0xFF60A5FA),
        blockPink = Color(0xFFEC4899),
        deckColors = listOf(
            Color(0xFFD8796F), Color(0xFF9E80D1), Color(0xFF6795CE),
            Color(0xFF49B689), Color(0xFFC25486), Color(0xFFE4B572),
        ),
    )

    /**
     * Paper skin: always light, even inside dark chrome (study prompts,
     * printed sheets). Status colours are the paper set, not the app set.
     */
    val Paper = Light.copy(
        background = Color(0xFFFFFFFF),
        foreground = Color(0xFF1F2937),
        surface = Color(0xFFFFFFFF),
        surface2 = Color(0xFFEEF1F5),
        surfaceHover = Color(0xFFEEF1F5),
        mutedForeground = Color(0xFF5B6472),
        border = Color(0xFF9CA3AF),
        // Field boundary must clear 3:1 on paper white (WCAG non-text
        // AA); 0xFF9CA3AF measured 2.54:1. Border stays the hairline.
        input = Color(0xFF6B7280),
        success = Color(0xFF127A4A),
        onSuccessContainer = Color(0xFF127A4A),
        warning = Color(0xFFA05E0A),
        onWarningContainer = Color(0xFFA05E0A),
        destructive = Color(0xFFB3261E),
        onDestructiveContainer = Color(0xFFB3261E),
    )
}

/** The palette for the surrounding chrome. [PaperSurface] swaps in Paper. */
val LocalKnowlyPalette = staticCompositionLocalOf { KnowlyPalettes.Light }

/** Spacing scale (dp). Spacious redesign (Fred 2026-12-23: layout
 * felt cramped): 20dp phone gutter, 20dp card padding, 32dp section
 * gaps — breathing room over web 6.0 compact density on Android. */
object KnowlySpacing {
    val Xxs = 4.dp
    val Xs = 8.dp
    val Sm = 12.dp
    val Md = 16.dp
    val Lg = 20.dp
    val Xl = 24.dp
    val Xxl = 32.dp
    val Xxxl = 40.dp
    val Huge = 56.dp

    /** Screen gutter by window class (compact / medium / expanded). */
    val GutterCompact = 20.dp
    val GutterMedium = 24.dp
    val GutterExpanded = 32.dp
    val SectionGap = 32.dp
    val CardPadding = 20.dp
    val CardPaddingRoomy = 24.dp
    val DialogPadding = 20.dp
    val DialogPaddingRoomy = 24.dp
    val SheetInset = 12.dp

    fun gutterForWidth(width: Dp): Dp = when {
        width < 600.dp -> GutterCompact
        width < 840.dp -> GutterMedium
        else -> GutterExpanded
    }
}

/**
 * Corner radii. Card/panel 18 (ruling), dialog 18 (web code; DESIGN.md's
 * 28 is the sheet), sheet 28 inset 12, field 10 (web code), pill primary
 * / 12 secondary (ruling 10).
 */
object KnowlyRadius {
    /** Index Edition (web #120): squared chips/keys/skeletons/bars. */
    val Index = 6.dp
    val Sm = 10.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Card = 18.dp
    val Xl = 22.dp
    val Sheet = 28.dp
    val Dialog = 18.dp
    val Field = 10.dp
    val IconTile = 14.dp
    val Toast = 20.dp
}

/** Border widths: hairline sheets, dashed empty, focus ring + offset. */
object KnowlyBorder {
    val Hairline = 1.dp
    val Dashed = 1.5.dp
    val Focus = 2.dp
    val FocusOffset = 2.dp
    val Selected = 1.dp
}

/**
 * Elevation ladder (Compose shadow dp approximating the web layered
 * warm shadows). Dark: sheet/lift are flat (none), float/overlay keep
 * deep falloff. Potato: everything flattens to the hairline.
 */
enum class KnowlyElevation(val lightDp: Dp, val darkDp: Dp) {
    None(0.dp, 0.dp),
    Sheet(2.dp, 0.dp),
    Lift(6.dp, 0.dp),
    Float(12.dp, 12.dp),
    Overlay(24.dp, 24.dp),
}

/** Control ladder: 48dp floor (ruling) supersedes web 38/44/52. */
enum class KnowlyControlSize(val height: Dp, val horizontalPadding: Dp) {
    Small(48.dp, 16.dp),
    Default(52.dp, 22.dp),
    Large(56.dp, 32.dp),
}

/** Icon size tokens (web Lucide usage: 14 inline, 16 nav, 20–24 tiles). */
object KnowlyIconSize {
    val Inline = 14.dp
    val Small = 16.dp
    val Default = 20.dp
    val Large = 24.dp
}

/**
 * Motion policy: Potato Mode and reduced-motion, one path (web central
 * override). Durations divide by [speed] (Settings animation speed);
 * Potato/reduced-motion collapse them to ~0. The loading spinner is the
 * one exception in Potato (a frozen spinner reads as a hung app), but
 * an explicit reduced-motion request stills it too — mirroring web,
 * where the Potato spinner exception is scoped to no-preference.
 */
data class KnowlyMotionPolicy(
    val potato: Boolean = false,
    val reducedMotion: Boolean = false,
    val speed: Float = 1f,
) {
    val still: Boolean get() = potato || reducedMotion

    /** Effective duration for a token, in milliseconds. */
    fun duration(tokenMs: Int): Int = when {
        still -> 0
        speed <= 0f -> tokenMs
        else -> (tokenMs / speed).toInt().coerceAtLeast(1)
    }

    /** Spinner keeps spinning in Potato, stops under reduced-motion. */
    val spinnerAnimates: Boolean get() = !reducedMotion

    /** Skeleton pulse stills under either Potato or reduced-motion. */
    val skeletonAnimates: Boolean get() = !still

    /** Dot-grid texture is decoration: off in Potato. */
    val dotGridVisible: Boolean get() = !potato

    /** Elevation after Potato flattening and the dark flat-sheet rule. */
    fun elevation(level: KnowlyElevation, dark: Boolean): Dp = when {
        potato -> 0.dp
        dark -> level.darkDp
        else -> level.lightDp
    }

    /** Press settle scale (web `press` 0.98); 1f when still. */
    val pressScale: Float get() = if (still) 1f else 0.98f

    companion object {
        val Default = KnowlyMotionPolicy()
    }
}

/** Web motion tokens: 120/200/240/320/450ms and the three easings. */
object KnowlyMotion {
    const val FAST_MS = 120
    const val STANDARD_MS = 200
    const val EXIT_MS = 240
    const val EMPHASIZED_MS = 320
    const val ENTRANCE_MS = 450
    const val SKELETON_MS = 1600

    val EaseOutPaper: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseStandard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EasePop: Easing = CubicBezierEasing(0.34f, 1.4f, 0.64f, 1f)
}

val LocalKnowlyMotion = staticCompositionLocalOf { KnowlyMotionPolicy.Default }

/** True when Potato Mode is on for the surrounding chrome. */
val LocalKnowlyPotato = staticCompositionLocalOf { false }
