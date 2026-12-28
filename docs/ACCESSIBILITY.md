# Accessibility, localisation, and Potato Mode — proof record

Target: WCAG 2.2 AA adapted to Android, English + Filipino, 48dp
minimum targets, usable at 200% font scale. This file records what is
proved, how, and what is still unverified — keep implemented / tested
/ unverified separate when updating it.

## Contrast (measured, regression-tested)

`TokensTest.statusPairsMeetWcagAa` computes WCAG contrast for every
text pair in Light, Dark, **and Paper** (papers always render light,
so Paper pairs are user-facing in both modes) and asserts ≥ 4.5:1,
plus ≥ 3:1 for the field boundary (`input`) and focus ring (`ring`)
against background and surface. Representative measured ratios:

| Pair | Ratio |
|---|---|
| Light foreground / background | 17.10 |
| Light muted / background | 7.30 |
| Light primary / white | 5.82 |
| Light accent / white | 5.16 |
| Dark foreground / background | 14.61 |
| Dark muted / background | 7.48 |
| Dark primary / background | 6.08 |
| Paper muted / white | 5.98 |
| Paper input / white | 4.83 (was 2.54 before 2026-12-20 fix) |

Decorative hairlines (`border`, 1.41:1 light / 1.78:1 dark) are not
the sole boundary of any control: fields and option rows use `input`
or a selected/focus state colour. Deck identity colours are fills and
icon tints paired with text labels, never text themselves (light sky
on white is 2.54:1 and must stay non-text). Disabled controls render
at 50% opacity, which WCAG exempts for inactive components.

## Focus visibility

Keyboard / D-pad input focus shows a 2dp ring in the palette `ring`
colour (`core/designsystem/FocusRing.kt`, `rememberKnowlyFocus`):
buttons, icon buttons, chips, switches, segmented control, bottom-bar
items (Home/Review/Library/Import/More), cards, option rows, and
text fields. This is input focus
only (`onFocusChanged`); touch and TalkBack accessibility focus do
not draw it, so titles never get the red box touch focus once caused.
Selection is never colour-only: marker icon, semibold text, and
semantics state (`selected` / `toggleableState`) all carry it.

## Targets and 200% font scale

- Control ladder floor is 48dp (`KnowlyControlSize.Small`); icon
  buttons and switches expose a 48dp target; nav items ≥ 56dp.
- Buttons use `heightIn(min = …)`, never a fixed height, so labels
  wrap and grow at 200% instead of clipping.
- Bottom-bar labels no longer cap font scale at 1.3x (fixed
  2026-12-25; it was the only `fontScale` cap in the tree, on the
  app's only navigation chrome). Labels scale with the system
  setting, wrap to two lines, and the bar grows taller.
  `BottomBarTest.at200PercentFontScale_…` drives the bar at
  fontScale 2.0 (labels displayed, items ≥ 48dp, still selects);
  it runs in the CI instrumentation matrix — implemented, CI
  proof pending its first green run.
- The one `maxLines = 1` header title (notebook editor) now allows
  two lines. Home card/row text (deck grid, light rows, explore
  entries) caps at two lines at normal text via the shared
  `homeCardLineCap`, lifting past 1.3x font scale, and capped text
  ellipsizes rather than clipping mid-glyph (the deck-grid card
  and quick-action label previously clipped with no truncation
  cue; fixed 2026-12-26). Remaining truncation risk is long user
  content in single-line rows, which TalkBack still reads in full
  via semantics.
- Unverified: a full 200% + Filipino screenshot pass on every screen
  on a real device. QA instrumentation covers selected surfaces
  (e.g. notebooks dark/Potato/200% compose test); that is not a
  whole-app visual proof.
- Track Q (2026-12-28) added merged-semantics audits (every
  composed clickable node labelled + 48dp on both axes) and
  Filipino/200% primary-action smokes (unclipped, still fires) for
  the bottom bar (`BottomBarTest`), Home hero (`HomeQaTest`), Study
  Check (`StudySessionScreenTest`), social tabs/privacy switches
  (`SocialScreensTest`), and Focus skip/chime/length steppers
  (`FocusControlsA11yTest`, EN + FIL merged-semantics clicks; the
  chime toggle now announces `toggleableState`, previously
  label-only). Implemented; CI instrumentation proof pending its
  first green run, and physical TalkBack traversal on a device
  remains Fred/device proof — semantics assertions are the contract
  TalkBack reads, not a substitute for hearing it.

## Localisation (EN / FIL)

- 2,683 strings + 82 plurals = 2,765 entries per locale (2,763
  unique keys; two module overrides; recounted 2026-12-29 across
  30 `strings*.xml` files per
  locale, EN and FIL in exact parity; the systematic audit
  below was 2026-12-20 at 1,318 strings, a dated record);
  key parity and format-placeholder parity are exact, and lint
  `MissingTranslation` is a release gate (`lintRelease` in the
  release workflow, `checkReleaseBuilds` in `app/build.gradle.kts`).
- Count strings that can be 1 use `<plurals>` (one/other) in both
  locales: due badge, library results, search results, notebook
  pages, reader lessons/checkpoints/blocks, room members, the
  create/Forge counts (`cr_count_*`, converted 2026-12-24 — "1
  question", never "1 questions"), and ten single-count lines
  converted the same day (exam attempts, onboarding minutes,
  Home weekly answers, Review due/new/total, retained-orphan
  import impact, readiness cards-a-day/workload, reader
  assessment intro — "1 attempt", "1 card", "1 answer"). Counts
  that can never be 1 (readiness offsets 3/7/14/30, >60-page
  print hint, fixed 100-page notebook truncation) stay plain.
  Filipino
  nouns do not inflect for number, so FIL one/other share a form —
  the category is explicit so a future locale cannot inherit the
  English plural by accident. Multi-count sentences are
  restructured the same way (2026-12-24): each count renders
  through its own `<plurals>` fragment (`home_count_cards`,
  `cr_count_questions`, `reader_count_sections`, …) and the
  sentence template takes the fragments as `%s`, so "1 card",
  "1 of 1 new card", and "1 mark" all read correctly; verb
  agreement rides the fragment or is removed ("1 of 5 questions
  unanswered…"). Six dead count strings with no call site were
  deleted instead of converted. Plain strings remain only where
  the count can never be 1 (readiness offsets, >60-page hint,
  100-page truncation, source cap 5, prompt-length note) or the
  number is a label/index, not a counted noun.
- Filipino review (2026-12-20): terminology normalized to the UI
  label **Aklatan** (body copy previously mixed in "library", 59
  occurrences), English plural -s removed after counts/`mga`
  (deck/card/course/module/section/point/block/lesson/checkpoint),
  verb aspect fixed (`Mababasa`), untranslated labels translated
  (`Punan ang patlang`, `Mga sistema ng pag-aaral`, checkpoint
  questions → `mga tanong sa checkpoint`). Loanwords that Filipino
  students actually use (deck, card, checkpoint, cheat sheet, sync,
  device) are kept deliberately — this is Taglish UI copy, not
  formal Filipino. A native-speaker read-through of the full corpus
  is still outstanding; the audit was systematic (parity,
  placeholders, terminology, pluralisation, untranslated strings),
  not a line-by-line literary review of the full corpus.

## Potato Mode proof

Potato is real, device-local, and central — not a placebo toggle:

- Setting persists in device settings (`DeviceSettingsStore`) and is
  wired in the shell into `KnowlyTheme(potato = …)` alongside system
  reduced-motion (`MainActivity`).
- One policy object (`KnowlyMotionPolicy` in `Tokens.kt`) drives
  every effect: durations collapse to 0, press scale to 1f, skeleton
  pulse off, dot-grid texture off, elevation flattened to the
  hairline, button offset shadow removed. The loading spinner keeps
  spinning in Potato (a frozen spinner reads as a hung app) but
  stills under an explicit reduced-motion request.
- Unit proof: `TokensTest.potatoAndReducedMotionPolicy`.
- Device-local guarantee: Potato is stripped from backups on import
  (`BackupParser`, fixture F-12, `BackupFixtureTest`) and from sync
  payloads (`SyncCodec` device-local keys), so it can never travel
  to another device or leak into an export.
- Unverified: frame-time / jank measurement on a low-end device.
  The Infinix Note 50 Pro test device is mid-range; Potato's benefit
  on a true low-end (API 26-class) phone is reasoned from the policy
  (no animation, no shadow, no texture), not measured.
