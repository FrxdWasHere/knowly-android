# QA / Control Proof — Status

Scoreboard for every interactive control in the app. The full inventory,
per-control status table, executable test plan, testTag catalog proposal,
and screenshot manifest live with the Android plan
(`knowly-android-plan/parity/CONTROL-QA-MATRIX.md`,
`QA-MATRIX-LIVE.md`, `TESTTAG-CATALOG-PROPOSAL.md`,
`SCREENSHOT-COMPARISON-MANIFEST.md`). This file is the in-repo summary;
keep the two in sync when status changes.

## Counts (updated 2026-12-25)

- Tracked rows: **92** (83 control IDs + 9 study question types) —
  this inventory predates the bottom-bar/login-first shell, the
  29-type exam surfaces, and the exam paper editor, and has not
  been recounted for them; treat it as a floor, not the current
  control total.
- Implemented in code: **92** of the tracked rows. Placeholder
  effect: **0** (More → Potato mode feeds KnowlyTheme's
  motion/flattening path, with system reduced-motion).
- UI-tested (tapped/typed in a Compose or instrumentation test):
  **235** androidTest `@Test`s in 23 files across 8 modules
  (`:app` + home/reader/create/study-systems/notebooks/print/
  social), counted by
  `scripts/qa/check_instrumentation_coverage.py`, which also
  gates that every androidTest module is compiled and run in CI
  and that no raw `.performClick()` remains outside a guarded
  `clickNode` helper (2026-12-23 sweep: last 41 raw sites routed
  through fail-fast + not-fully-visible semantics fallback;
  helper now in 19 files). Includes shell/bottom-bar navigation
  (`ShellNavigationTest`, `BottomBarTest`,
  `KnowlyShellComposeTest` composing the real shell, incl. a
  configured-gateway live login form), login-first entry,
  Check-answer for the nine deck question types on three
  surfaces, and exam-paper sitting; the 20 exam-grade types are
  covered through exam/checkpoint/practice surfaces, not the
  nine-type Check matrix. Plus the CI real-app QA crawl with
  dark/Potato/Filipino/200% screenshots. Live social/sync and
  system surfaces remain gated (see Wave 3 doc).
- JVM unit tests: 1,221 `@Test`s across 152 files under
  `src/test`, spanning all 16 modules (recounted 2026-12-25;
  per-module table in `docs/QA-WAVE3-CLICK-EVERY-BUTTON.md`).
  Instrumentation by module: `:app` 30, `:feature:home` 72,
  `:feature:reader` 24, `:feature:create` 14,
  `:feature:study-systems` 45, `:feature:social` 32,
  `:feature:notebooks` 10, `:feature:print` 8 (sum 235).
  These are source counts; a green CI run for the commit in
  question is the tested proof, and device proof stays
  separate (see blockers below).
- testTags: 126 `.testTag(` call sites in 16 main-source files
  across 6 modules (recounted 2026-12-25: `:app` 13,
  `:core:designsystem` 8, `:feature:home` 37, `:feature:reader`
  1, `:feature:social` 66, `:feature:print` 1), plus 22
  `fieldTestTag` literals. 117 distinct static tag literals sit
  at definition sites (incl. field/prefix params) and 79 of them
  are referenced directly by tag in androidTest; the rest are
  reached by semantics, are prefixes of referenced tags, or are
  unreferenced markers. Coverage is concentrated in
  `:feature:social` account/social/moderation screens,
  `:feature:home` hub/labels/papers/import, onboarding, and the
  bottom bar; most other suites still select by semantics.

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
- CI release-profile smoke (2026-12-25, first green run pending):
  the R8-minified `releaseProfile` APK (debug-signed, never
  published) is installed on the API 26 emulator, launched past
  loading, and driven through the demo review to feedback, with
  mapping-file / non-debuggable / `-r8profile` badging asserts.
  Before this, minified code was assembled in CI but never run.
- Perf-pattern gate bans plain `collectAsState`, uncapped
  `readBytes()`, and (2026-12-25) `runBlocking` / `Thread.sleep` /
  `GlobalScope` in main sources, with planted-violation tests
  (`scripts/qa/test_check_perf_patterns.py`) run before the gate.
- Bottom bar at 200% font scale is instrumentation-covered
  (`BottomBarTest.at200PercentFontScale_…`, 2026-12-25) after
  removing its 1.3x fontScale cap; CI proof pending first run.

## What proof does not exist yet (blockers)

1. Robolectric/UIAutomator still absent (Compose ui-test-junit4 +
   AndroidX Test are in and run on the CI emulator).
2. The real shell is composed end to end in
   `KnowlyShellComposeTest` (`KnowlyShell` is `internal` for it,
   over repository/settings fakes and fake/blank-config auth
   gateways). What remains unproven is the shell on a physical
   device and with live auth/sync behind it — not composition.
3. testTags exist mainly in Social/account, Home hub/labels/
   papers/import, onboarding, the bottom bar, and
   login/reset/Forge fields (exact count above); most suites
   still select by semantics.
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
