# Knowly design system — Bound Edition foundation

Android mirror of the web source of truth (`knowly-web-source/src/styles.css`
+ `DESIGN.md`, as shipped; UI parity audit §12). Features consume this
module; they should not import Material 3 components directly or
hard-code colours/dp/durations.

## Wiring (integrators)

```kotlin
KnowlyTheme(
    darkTheme = darkTheme,
    potato = settings.potatoMode,          // was a dead switch; now live
    reducedMotion = systemReducedMotion,   // animator scale / a11y setting
    animationSpeed = settings.animationSpeed,
) { /* shell */ }
```

All parameters after `darkTheme` default, so existing call sites compile
unchanged — but Potato/reduced-motion only take effect once the shell
passes them. Inside the theme, read:

- `LocalKnowlyPalette.current` — exact light/dark/paper palette
  (success/warning/destructive/block/deck colours included).
- `LocalKnowlyMotion.current` — `duration(tokenMs)`, `elevation(level, dark)`,
  `pressScale`, `spinnerAnimates`, `skeletonAnimates`, `dotGridVisible`.
- `LocalKnowlyPotato.current`, `LocalKnowlyDarkTheme.current`.
- `KnowlySpacing`, `KnowlyRadius`, `KnowlyBorder`, `KnowlyElevation`,
  `KnowlyControlSize`, `KnowlyIconSize`, `KnowlyMotion`, `KnowlyTextStyles`.

## Components

- Cards: `KnowlyCard` (Sheet/Quiet/Outline, elevation, dark hairline kept).
- Buttons: `KnowlyButton` (Primary pill + light offset shadow, Outline,
  Secondary inset, Ghost, Link, Destructive; sizes, loading, icon slot,
  content-width default), legacy `KnowlyPrimaryButton` /
  `KnowlySecondaryButton` (full-width default preserved),
  `KnowlyIconButton`.
- Text: `KnowlyPageHeader`, `KnowlySectionHeader`, `KnowlyEyebrow`,
  `KnowlyKpi`, `KnowlyChip`, `KnowlyBadge`, `KnowlyIconTile`,
  `KnowlyBlockTile`, `KnowlyLogo`.
- Study: `KnowlyOptionRow` (`revealedState = Correct/Incorrect` — use
  success/destructive, never grape/coral), `KnowlyDeckRow`
  (`deckColorIndex`, `favourite`), `KnowlyProgressIndicator`.
- Fields: `KnowlyTextField`, `KnowlySearchField` (label above, halo
  focus; replaces raw `OutlinedTextField`).
- Controls: `KnowlySwitch`, `KnowlySegmented` (coral nav-style option).
- Feedback: `KnowlyConfirmDialog` (18dp, pill actions, `destructive`,
  `loading`, `closeContentDescription`), `KnowlySheet`, `KnowlyToast` /
  `KnowlySnackbar` / `KnowlyToastHost`, `KnowlyBanner`, `KnowlyEmptyState`
  (dashed), `KnowlySkeleton` / `KnowlySkeletonLines` / `KnowlySkeletonCard`,
  `KnowlyLoadingSpinner`.
- Shell: `KnowlySidebar` (rail or expanded labelled sheet, search/
  groups, due badge; Import is its own item). There is no bottom
  bar / `KnowlyNavBar` in the shipped shell. Stop using
  `primaryContainer` for nav/demo chrome — it is now a wash/state
  colour, not a tonal pill.
- Icons: `KnowlyIcons.*` (59 vendored Lucide vectors, ISC; licence in
  `src/main/assets/licenses/lucide-ISC.txt`) via `KnowlyIcon`. No Unicode
  glyph icons.
- `Modifier.knowlyDotGrid()` — threshold surfaces only, off in Potato.
- `KnowlyDesignSystemGallery()` — component sheet for screenshot tests
  (audit row 17); render under light/dark/Potato themes.

## Compatibility / migration notes

- All pre-existing public APIs keep their signatures; new parameters are
  defaulted and appended. `KnowlyColors` legacy names remain, values
  corrected to web (muted, outline, border, error, dark fg/muted/outline).
  Retired: teal tertiary and tonal containers (names removed; tertiary
  role is now foreground, containers are washes/state colour). Grep
  showed no feature usage of the removed names.
- Behaviour changes features will see without edits: cards gain sheet
  elevation (light) and a dark hairline; primary buttons gain the offset
  shadow (light, non-Potato) and 50%-opacity disabled; secondary buttons
  are outlined sheets; option rows are 18dp washes with Lucide markers;
  deck rows gain a deck-colour tile + chevron icon; dialogs are 18dp with
  pill actions; progress is a slim custom bar; type scale is Knowly's
  (page title slot `displayLarge` 36, section `headlineMedium` 22, card
  title `titleLarge` 18, body 15/25) — screens using `headlineMedium` as
  a page title now render at section size and should move to
  `KnowlyPageHeader` in the reskin slice.
- Dark `surfaceContainerHighest` is the documented state exception
  (`surfaceHover`); every other dark surface/container role equals the
  background. Do not use it as a static fill.
- Screenshot/Robolectric tests need new test dependencies
  (compose-ui-test / Roborazzi) — not added here (Gradle owned by the
  crash/deps slice). Unit tests cover tokens, contrast, motion policy,
  and icon vectors; the gallery is screenshot-ready once deps land.
