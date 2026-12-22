# QA / Control Proof — Status

Scoreboard for every interactive control in the app. The full inventory,
per-control status table, executable test plan, testTag catalog proposal,
and screenshot manifest live with the Android plan
(`knowly-android-plan/parity/CONTROL-QA-MATRIX.md`,
`QA-MATRIX-LIVE.md`, `TESTTAG-CATALOG-PROPOSAL.md`,
`SCREENSHOT-COMPARISON-MANIFEST.md`). This file is the in-repo summary;
keep the two in sync when status changes.

## Counts (updated 2026-12-23)

- Tracked rows: **92** (83 control IDs + 9 study question types) —
  this inventory predates the sidebar/login-first shell, the
  29-type exam surfaces, and the exam paper editor, and has not
  been recounted for them; treat it as a floor, not the current
  control total.
- Implemented in code: **92** of the tracked rows. Placeholder
  effect: **0** (More → Potato mode feeds KnowlyTheme's
  motion/flattening path, with system reduced-motion).
- UI-tested (tapped/typed in a Compose or instrumentation test):
  **182** androidTest `@Test`s across 8 modules (`:app` +
  home/reader/create/study-systems/notebooks/print/social),
  counted by `scripts/qa/check_instrumentation_coverage.py`,
  which also gates that every androidTest module is compiled
  and run in CI. Includes shell/sidebar navigation
  (`ShellNavigationTest`, `SidebarTest`), login-first entry,
  Check-answer for the nine deck question types on three
  surfaces, and exam-paper sitting; the 20 exam-grade types are
  covered through exam/checkpoint/practice surfaces, not the
  nine-type Check matrix. Plus the CI real-app QA crawl with
  dark/Potato/Filipino/200% screenshots. Live social/sync and
  system surfaces remain gated (see Wave 3 doc).
- JVM unit tests: 854 `@Test`s across 97 files under `src/test`
  (recounted 2026-12-23; includes navigation keys, shell
  decisions, print backport/image/SVG/TIFF/option-answer-image,
  and exam-editor suites).

## What proof exists today

- Pure-logic JVM tests under the UI (`testDebugUnitTest`).
- CI API-26 emulator smoke: install, launch past loading, drive the
  demo Daily Review to feedback (.github/scripts/study-smoke.py),
  run the Wave 3 QA crawl (.github/scripts/qa-crawl.py: every
  destination, clickable inventory, variant screenshots), then run
  all eight modules' connectedDebugAndroidTest tasks (`:app` plus
  the seven features); no FATAL in logcat; screenshots +
  qa-inventory.json + qa-index.md uploaded. The
  instrumentation-coverage gate fails CI if a module gains
  androidTest sources without being wired into both the compile
  step and the emulator job.

## What proof does not exist yet (blockers)

1. Robolectric/UIAutomator still absent (Compose ui-test-junit4 +
   AndroidX Test are in and run on the CI emulator).
2. `KnowlyShell` is still `private` in `MainActivity.kt`; shell
   coverage comes from `ShellNavigationTest`/`SidebarTest`
   compositions and the real-app crawl, not from composing the
   shell itself.
3. testTags exist in Social, the sidebar, and login fields; most
   suites still select by semantics.
   Repeated labels (Back, Dismiss, Check, dynamic rows) are handled
   by nth-clickable/scroll helpers. Catalog proposal is ready.
4. Screenshot capture harness landed (qa-crawl.py, non-blank gate,
   contact sheet); pixel-diff baselines still absent.

## Rules

- Semantics-first selectors; testTags only where semantics are ambiguous.
- No `Thread.sleep` in tests — semantics `waitUntil` only.
- A control is "UI-tested" only when a test actually taps/types and
  asserts the result. Logic tests do not count.
- Do not write tests that pin placeholder behaviour (Potato mode) as
  correct; fix or relabel first.
