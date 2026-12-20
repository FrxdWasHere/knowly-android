# QA / Control Proof — Status

Scoreboard for every interactive control in the app. The full inventory,
per-control status table, executable test plan, testTag catalog proposal,
and screenshot manifest live with the Android plan
(`knowly-android-plan/parity/CONTROL-QA-MATRIX.md`,
`QA-MATRIX-LIVE.md`, `TESTTAG-CATALOG-PROPOSAL.md`,
`SCREENSHOT-COMPARISON-MANIFEST.md`). This file is the in-repo summary;
keep the two in sync when status changes.

## Counts (2026-12-20)

- Tracked rows: **92** (83 control IDs + 9 study question types).
- Implemented in code: **92**. Placeholder effect: **0**
  (More → Potato mode now feeds KnowlyTheme's motion/flattening path,
  with system reduced-motion, wired in the shell 2026-12-20).
- Logic-tested by JVM unit tests: **36**. UI-tested (tapped/typed in a
  Compose or instrumentation test): study Check-answer for all nine
  question types (StudySessionScreenTest, runs on the CI API-26
  emulator). Unverified at UI level: the rest.
- JVM unit tests: 230 + 30 new `*QaTest` files (navigation keys, shell
  decisions, language resolution, library presentation boundaries,
  import confirm-gate truth table).

## What proof exists today

- Pure-logic JVM tests under the UI (`testDebugUnitTest`).
- CI API-26 emulator smoke: install, launch past loading, drive the
  demo Daily Review to feedback (.github/scripts/study-smoke.py), then
  run the study instrumentation tests; no FATAL in logcat.

## What proof does not exist yet (blockers)

1. Compose ui-test-junit4 + AndroidX Test dependencies landed
   2026-12-20 (feature/home androidTest); Robolectric/UIAutomator
   still absent.
2. `KnowlyShell` is `private`; shell tests need it `internal` or
   activity-level Hilt test bindings.
3. Zero `testTag`s; repeated labels (Back, Dismiss, Check, dynamic
   rows) are not uniquely selectable. Catalog proposal is ready.
4. Screenshot comparison has a manifest but no harness/baselines.

## Rules

- Semantics-first selectors; testTags only where semantics are ambiguous.
- No `Thread.sleep` in tests — semantics `waitUntil` only.
- A control is "UI-tested" only when a test actually taps/types and
  asserts the result. Logic tests do not count.
- Do not write tests that pin placeholder behaviour (Potato mode) as
  correct; fix or relabel first.
