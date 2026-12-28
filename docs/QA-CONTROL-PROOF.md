# QA / Control Proof — Status

Scoreboard for every interactive control in the app. The full inventory,
per-control status table, executable test plan, testTag catalog proposal,
and screenshot manifest live with the Android plan
(`knowly-android-plan/parity/CONTROL-QA-MATRIX.md`,
`QA-MATRIX-LIVE.md`, `TESTTAG-CATALOG-PROPOSAL.md`,
`SCREENSHOT-COMPARISON-MANIFEST.md`). This file is the in-repo summary;
keep the two in sync when status changes.

## Counts (updated 2026-12-28)

- Tracked rows: **92** (83 control IDs + 9 study question types) in
  the plan-side matrix — that hand-kept inventory predates the
  bottom-bar/login-first shell, the 29-type exam surfaces, and the
  exam paper editor. It is superseded as a control total by the
  static recount below; keep it only as the per-control status
  table for the rows it covers.
- Static control recount (2026-12-28,
  `scripts/qa/control_inventory.py`, planted-fixture tests in
  `scripts/qa/test_control_inventory.py`): **687 interactive-control
  call sites** in shipped UI modules (`:app` + the seven
  `:feature:*`) = 652 design-system primitives (KnowlyChip 235,
  KnowlyButton 159, KnowlySecondaryButton 72,
  KnowlyPrimaryButton 58, KnowlyTextField 53, KnowlyOptionRow 29,
  KnowlyIconButton 22, KnowlySwitch 6, KnowlySearchField 6,
  KnowlySlider 5, KnowlySegmented 7) + 0 direct Material controls
  + 13 modifier clickables (`.clickable` 7, `.selectable` 4,
  `.toggleable` 2) + 22 `KnowlyCard(onClick = …)` of 129 cards.
  Per module: `:feature:home` 160, `:feature:study-systems` 122,
  `:feature:reader` 64, `:feature:print` 61, `:feature:create` 57,
  `:feature:social` 151, `:feature:notebooks` 46, `:app` 26.
  Excluded from the headline: 47 composite containers
  (KnowlyConfirmDialog 18, KnowlyDialog 13, LabelChipsRow 6,
  LabelPickerDialog 4, LabelFilterRow 3, KnowlySheet 2,
  KnowlyBottomBar 1 — each renders a variable number of controls,
  e.g. the bottom bar's five tabs) and all 49
  `:core:designsystem` sites (implementation/delegation plus the
  not-shipped Gallery component sheet; counting them would
  double-count the same controls). Cross-checks (overlapping,
  never added): 583 `onClick =`, 208 `onValueChange =`,
  25 `onCheckedChange =`, 176 `.semantics` blocks, 13 `Role.*`
  in shipped modules. Method limits, honestly: this counts call
  sites in `src/main`, not rendered controls and not UI-tested
  controls — one site in a loop/list renders many controls (chip
  rows per label/type, option rows per answer), a site behind a
  condition may render none, and a feature-local wrapper is
  counted once in its body, not per call site (visible in
  `:feature:create`, where 88 `onClick =` handler sites pass
  through editor wrappers vs 57 headline sites). Question types
  are not control sites: 9 deck types (`QuestionType`) + 20
  exam-grade = 29 (`ExamQuestionType`), each rendering its own
  input controls through the sites above.
- Implemented in code: **92** of the tracked rows. Placeholder
  effect: **0** (More → Potato mode feeds KnowlyTheme's
  motion/flattening path, with system reduced-motion). The 687
  static sites above are implemented-by-construction (they are
  the code), which says nothing about whether each one works —
  that proof is the UI-tested count below and the CI crawl.
- UI-tested (tapped/typed in a Compose or instrumentation test):
  **333** androidTest `@Test`s in 30 files across 8 modules
  (`:app` + home/reader/create/study-systems/notebooks/print/
  social), counted by
  `scripts/qa/check_instrumentation_coverage.py`, which also
  gates that every androidTest module is compiled and run in CI
  and that no raw `.performClick()` remains outside a guarded
  `clickNode` helper (2026-12-23 sweep: last 41 raw sites routed
  through fail-fast + not-fully-visible semantics fallback;
  helper now in 20 files). Includes shell/bottom-bar navigation
  (`ShellNavigationTest`, `BottomBarTest`,
  `KnowlyShellComposeTest` composing the real shell, incl. a
  configured-gateway live login form), login-first entry,
  Check-answer for the nine deck question types on three
  surfaces, and exam-paper sitting; the 20 exam-grade types are
  covered through exam/checkpoint/practice surfaces, not the
  nine-type Check matrix. Plus the CI real-app QA crawl with
  dark/Potato/Filipino/200% screenshots. Live social/sync went live 2026-12-27 (gates removed;
  authenticated device proof pending — see Wave 3 doc).
- JVM unit tests: 1,614 `@Test`s across 191 files under
  `src/test`, spanning all 16 modules (recounted 2026-12-28;
  per-module table in `docs/QA-WAVE3-CLICK-EVERY-BUTTON.md`).
  Instrumentation by module: `:app` 32, `:feature:home` 87,
  `:feature:reader` 26, `:feature:create` 15,
  `:feature:study-systems` 51, `:feature:social` 103,
  `:feature:notebooks` 11, `:feature:print` 8 (sum 333).
  These are source counts; a green CI run for the commit in
  question is the tested proof, and device proof stays
  separate (see blockers below).
- testTags: 314 `.testTag(` call sites across 6 modules
  (recounted 2026-12-28 by `scripts/qa/control_inventory.py`:
  `:app` 13, `:core:designsystem` 8, `:feature:home` 47,
  `:feature:reader` 1, `:feature:social` 244, `:feature:print` 1;
  259 static literals, 48 string templates, 7 non-literal
  expressions), plus 25 `fieldTestTag` literals (24 static + 1
  template). 274 distinct static definition literals (250
  `.testTag` + 24 `fieldTestTag`, no overlap). androidTest
  references tags by literal at 540 sites / 328 distinct values,
  274 of which match a definition literal; the other 54 are
  template-expanded instance tags (e.g. `chat_message_m1` from a
  `"chat_message_$id"` site) or non-literal definition sites.
  (Reference counting covers every selector form — `onNodeWithTag`,
  `hasTestTag`, and the `clickTag`/`typeInto`/… helpers; the
  earlier 132-site figure counted `onNodeWithTag` only.) The
  remaining 0 defined static tags are never selected by literal
  (every static marker is selected by at least one test);
  `control_inventory.py` now names them and CI ratchets the count
  at 0 (`--max-unreferenced=0`) so any new dead marker fails CI
  instead of accumulating. Coverage is
  concentrated in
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
   contact sheet). Pixel-diff tooling landed 2026-12-25
   (`scripts/qa/pixel_diff.py` + `test_pixel_diff.py`, run in CI;
   Pillow fast path with a stdlib PNG-decoder fallback, per-image
   changed-pixel ratio vs threshold, JSON/Markdown report,
   `--ignore-top-pixels` for the status-bar clock,
   `--update-baseline` to refresh baselines from a known-good crawl
   artifact; refresh stamps a provenance manifest
   (`manifest.json`: source commit/run, per-frame sha256, duplicate
   groups) that every compare verifies, and `--prune-stale` deletes
   frames a renumbered crawl left behind instead of letting them
   report missing forever; the committed set's manifest is
   stamped source_commit=1c60e11 and verified every compare). The
   emulator job runs the pixel comparison report-only
   (`continue-on-error`, summary + artifact) and the comparison
   is deliberately not a gate; manifest integrity is a gate —
   the build job runs
   `pixel_diff.py qa-baselines/screenshots --verify-manifest`
   (no emulator/Pillow), failing on any missing/extra/tampered
   baseline frame or stale manifest. Doc counts are gated the
   same way: `scripts/qa/check_doc_counts.py` recounts tests,
   testTags, strings, and control sites from source and fails
   when a doc claim in its registry drifts (199 claims). Baselines refreshed 2026-12-28:
   `qa-baselines/screenshots/` holds the 93 PNGs from the known-good
   `1c60e11` CI crawl (run 52235835435; 69 ok / 24 changed vs the
   previous baseline, every changed frame reviewed as the demo
   3×20 → 6×20 deck growth) (provenance + known noisy frames in
   `qa-baselines/README.md`), so CI now publishes a real per-image
   diff report every run. Remaining proof: watch the report across several runs
   for clock/animation/renumbering noise (crawl filenames carry a
   sequence number, so crawl-step changes renumber later frames),
   tune threshold/tolerance from that data, and only then consider
   `--fail-on-diff` as a gate. Variant coverage is ratcheted by
   `scripts/qa/check_variant_coverage.py` over the committed
   frame names (dark 13, Potato 9, Filipino 9, 200% 10). Reader,
   Create, Study Systems, Notebooks, Exams (list + paper) and
   Login now have separate single-variant androidTest captures
   (dark-only / Potato-only / 200%-only, plus Filipino-only for
   Study Systems and the exam paper, which take strings
   catalogues; the string-resource surfaces get Filipino from
   the crawl's language switch), and 24 of their 28 baseline frames
   (all but Login) were produced by the `12b9808` crawl and
   promoted into the ratchet with that refresh. Login's 4
   frames remain declared pending in that checker: report-only
   until a crawl can reach it, then the gate fails until each
   landed frame is promoted in the same commit (eventual dark
   14, Potato 10, Filipino 10, 200% 11).

## Rules

- Semantics-first selectors; testTags only where semantics are ambiguous.
- No `Thread.sleep` in tests — semantics `waitUntil` only.
- A control is "UI-tested" only when a test actually taps/types and
  asserts the result. Logic tests do not count.
- Do not write tests that pin placeholder behaviour (Potato mode) as
  correct; fix or relabel first.
