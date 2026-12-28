# Performance

Fred reported the Wave 2 demo APK (68e19a0) felt **laggy** on his
Infinix Note 50 Pro. That is treated as a performance bug, not a
debug-build excuse. This file records what was changed, what evidence
exists, and what still needs the physical device.

## Changes (Wave 3 checkpoint)

- **Dot-grid paper texture** (`knowlyDotGrid`): was hundreds of
  `drawCircle` calls re-issued on every invalidation behind scrolling
  content. Now rasterised once per size/theme into a cached bitmap
  (`drawWithCache`) and blitted. Potato still skips it entirely.
- **Library emissions** (`RoomKnowlyRepository.observeLibrary`):
  Room re-emits on any table write; added `distinctUntilChanged()` so
  an equal `LibraryState` no longer recomposes the whole shell.
- **Notebook amplitude polling**: 100 ms → 200 ms state emissions
  while recording, and the raw peak list is folded back to bar
  resolution periodically instead of growing unbounded (the
  downsample is O(n) per tick).
- **Logo asset**: 512×512 (30 KB) → 256×256 (13.5 KB); largest
  rendered size is 56 dp, so 256 px still covers ~4.5x density.
- **Potato Mode** remains the real reduction path: no dot grid, no
  offset hard shadows, flat elevation, stilled motion (design-system
  `KnowlyMotion` policy, one path).
- **Profileable**: `<profileable android:shell="true"/>` so a
  release-profile build can be traced with Perfetto/simpleperf
  without shipping a debuggable APK.

- **Animation reads deferred to layer phase**: card/icon press scale,
  progress fill, skeleton pulse and spinner rotation now read their
  animated state inside `graphicsLayer {}` instead of composition, so
  a running animation no longer recomposes (or relayouts, for the
  progress fill) its host every frame. This matters most on screens
  with many cards.
- **Design-pass budget**: Home/Courses/More/Login/Onboarding art is
  static Canvas or one cached bitmap (`knowlyPaperBackground`,
  `knowlyDotGrid` via `drawWithCache`); no infinite animations, no
  full-screen bitmaps, Lazy lists keyed with contentTypes. Potato
  drops the paper pattern and dot grid entirely.

- **Editor validation regexes hoisted**: draft validation runs on
  every keystroke over the whole draft; whitespace/placeholder
  patterns were recompiled per question. Now compiled once.

- **Background rasters at half resolution**: the paper pattern and
  dot grid rasterised a full-screen ARGB bitmap (~10 MB at
  1080×2400, several surfaces can hold one). Both are soft shapes
  behind cards, so they now rasterise at 0.5× and scale up on blit —
  a quarter of the bitmap memory/bandwidth, visually identical.
  Potato still skips both.
- **Print preview pagination off the main thread**: option changes
  (slider drags, flashcard selection) used to re-paginate the whole
  document synchronously in composition. The first sheet set is
  still synchronous (no blank preview); later changes coalesce for
  60 ms and paginate on `Dispatchers.Default`, keeping the old
  sheets visible. Export regenerates from current options directly,
  so it can never print stale pages.
- **Clock ticks only when they can change something**: exam papers
  ticked `nowMs` every second even untimed/submitted, recomposing
  the whole paper; ticks now run only for a timed, unsubmitted
  sitting. The assessment countdown updates state only when the
  displayed second changes (was twice a second).

- **Lifecycle-aware flow collection**: UI flow collection
  (9 `collectAsStateWithLifecycle` call sites in 4 main-source
  files, recounted 2026-12-25, zero
  plain `collectAsState` in main sources) now uses
  `collectAsStateWithLifecycle`, so collection — and the
  recompositions it drives — stops while the app is below STARTED
  instead of running in the background. A CI gate
  (`scripts/qa/check_perf_patterns.py`, verified to fail on a planted
  violation) keeps the plain variant out of main sources.
- **Memoised list derivations**: Library sorted decks, search
  grouping, deck-id list and selection filter, and Reader
  All/Reading/Saved course/module filtering (previously re-run
  inside the LazyColumn DSL) are `remember`-keyed on their inputs,
  so search keystrokes and selection toggles no longer re-sort or
  re-filter the whole library per recomposition.

- **Flat list rows / gated shadow layers**: list-row cards
  (incl. `KnowlyDeckRow`) use a Flat variant, and card/surface
  shadow + press layers are gated instead of always composed —
  scrolling lists no longer pay per-row shadow/press cost.
- **Editor and library derivation costs**: editor pools are
  lazy with 300 ms validation debounce and a memoised Forge
  filter; library counts come from an aggregate
  `observeLibrary` projection (no payload loads for counts),
  marker checks use EXISTS, and library flows run
  `distinctUntilChanged` + `flowOn(Default)`.
- **Pool analytics/queues skip search haystacks; library cards
  derived once**: Leeches/Weak Spots/Repair, the Cram/Arena/Focus
  queue previews and Learning Path derivation derive whole-pool
  entries with
  `includeSearchHaystack = false` (no per-card join + lowercase +
  regex normalisation for surfaces that never search), weak-spot
  counting is a single counter pass instead of group-by lists, and
  `StudyLibrary.cards` is a lazy per-instance derivation instead
  of a getter re-joining every deck on each access (shell +
  controller read it several times per surface).
- **Notebook picker streams are capped while reading**: bundle
  import and image import were the last picker paths doing
  `readBytes()` whole-file first, with the `BundleLimits` caps
  (64 MB bundle / 25 MB media) checked only after allocation — a
  multi-gigabyte pick OOMed before it could be refused. Both now
  stream through `readBytesCapped` (the zip-entry reader delegates
  to it too), matching import/Forge/reader/print. The perf-pattern
  gate now also fails CI on any new uncapped `readBytes()` in main
  sources outside the length-checked/app-owned allowlist.
- **Reader image blocks decode to display size and cache**: image
  blocks decoded the full-size original (a 4000×3000 photo is a
  ~48 MB bitmap for a sub-1,600 px slot), the content/file path
  `readBytes()`-ed unbounded before its size check, and LazyColumn
  disposal meant every scroll-back re-downloaded and re-decoded
  behind a skeleton flash. Now every source is read under the 8 MB
  cap while streaming (data URIs rejected by encoded length before
  decoding), decoding is bounds-first sampled to a 1,600 px longest
  edge, and decoded bitmaps sit in a byte-budget LRU (heap/16,
  clamped 8–32 MB) so scroll-back renders on the first frame.
  Comparison-table inline parsing and the Home continue-rail sort
  are likewise `remember`-keyed instead of per-recomposition.

- **Print word-wrap is linear**: `wrapText` re-measured the whole
  candidate line per word and shrinking prefixes per hard-split
  character — quadratic in paragraph/long-word length, paid on
  every preview re-pagination (option slider ticks). For
  `ApproxTextMeasurer` the running em width now accumulates
  character by character in the same summation order, so line
  breaks are bit-identical (pinned by a reference-implementation
  equivalence test); the whitespace regex compile per paragraph
  is gone too. The old hard-split also looped forever when one
  glyph exceeded the bound (narrow table cell) — now one glyph
  per line. Custom measurers keep the measured algorithm.

- **Perf-pattern gate hardened** (2026-12-25):
  `scripts/qa/check_perf_patterns.py` now also bans `runBlocking`,
  `Thread.sleep`, and `GlobalScope` in main sources (zero
  occurrences when added; structured scopes + `delay()` are the
  house pattern), and gained planted-violation regression tests
  (`scripts/qa/test_check_perf_patterns.py`, 13 cases, run in CI
  before the gate) so a broken gate cannot silently pass.
- **Release-profile build type** (2026-12-25): `releaseProfile`
  is release-identical (R8, resource shrinking, non-debuggable,
  profileable) except debug-signed with a `-r8profile` version
  suffix, so the minified build can be installed and profiled
  without signing secrets — on the CI emulator and on Fred's
  Infinix. Profiling a debug build measures the wrong thing;
  this is the build to trace with Perfetto/simpleperf.

- **Editor quiet-period work off the main thread** (2026-12-27):
  all five editors (deck/module/course/cheat-sheet/exam-paper)
  revalidated the whole draft on Main 300 ms after typing stopped
  (`ValidationDebouncer.validateAfterQuietPeriod` called
  `validateNow` inline) and JSON-encoded the whole draft envelope
  on Main 700 ms after typing stopped (`draft.toEnvelope(...)` in
  the autosave `LaunchedEffect`; only the store write was on IO).
  For a course draft that is lessons + blocks + checkpoints walked
  twice in the same typing pause, competing with the next
  keystroke/scroll. Quiet-period validation now computes on
  `Dispatchers.Default` (generation-guarded so a save-path
  `validateNow` flush always wins over an in-flight stale result;
  initial validation and the save flush stay synchronous), and the
  shared `EditorSession.autosaveDraft` encodes the envelope on
  Default before the IO store write. Unit-tested
  (`ValidationDebounceTest`: dispatcher thread + flush-wins race);
  device frame effect unverified.

## Evidence

- CI emulator job resets `gfxinfo` before the QA crawl and dumps
  `dumpsys gfxinfo … framestats` into the screenshots artifact
  (`screenshots/gfxinfo-framestats.txt`), printing total/janky frames
  and percentile frame times for the crawl. Emulator numbers are a
  regression smoke signal only — they do **not** prove device feel.
- CI `release-profile-api26` job (2026-12-25) installs the R8
  `releaseProfile` APK on the API 26 emulator, launches past
  loading, drives the demo review to feedback, and uploads
  minified-build framestats. Until its first green run this is
  implemented, not yet CI-proven; even green, it proves R8
  runtime correctness on an emulator, not Infinix frame feel.
- Macrobenchmark/Baseline Profile scaffold landed 2026-12-28
  (Track AF, see below): the `:benchmark` harness compiles in CI,
  but no profile has been generated and no startup numbers exist
  yet. Generating a real baseline profile needs a physical device,
  which CI's API 26 emulator is not. Adding an empty/hand-written
  profile would be fake evidence, so none is shipped; the only
  profile in the APK today is the merged library profile
  (Compose/AndroidX, `assets/dexopt/baseline.prof`, ~11 KB).

## Still unverified (needs Fred's Infinix, no factory reset)

- Release-profile APK frame times / jank on the Note 50 Pro
  (Helio G100, XOS 15), scrolling Home/Library/Reader and study.
- Whether the lag was frame jank, startup, or input latency — the
  changes above target the first; `am start -W` in CI covers cold
  start on emulator only.
- Baseline Profile generation + Macrobenchmark startup/scroll runs
  once the device is available for a profiling session (runbook
  below). Until then startup is unmeasured on device and the
  profileinstaller dependency installs only the library profile.

## Track AF: perf/release proof, code side (2026-12-28)

Everything in this section is code-side proof only. No device was
run, no profile was generated, and no signing keystore was touched.

### Baseline Profile + Macrobenchmark scaffold

- New `:benchmark` test-only module (benchmark 1.5.0,
  `com.android.test` + `androidx.baselineprofile` plugins):
  `BaselineProfileGenerator` (startup journey: launch, settle past
  loading, one content-agnostic scroll) and `StartupBenchmark`
  (cold/warm startup, `CompilationMode.None` vs
  `Partial(BaselineProfileMode.UseIfAvailable)` A/B, startup +
  frame timing metrics). Journeys need no account, no network, and
  no user data, so generation works on a fresh install.
- The target variant is the existing `releaseProfile` build
  (release-identical, debug-signed, profileable). The harness
  module's matching variant is `benchmarkReleaseProfile`; CI
  compiles/packages it (`:benchmark:assembleBenchmarkReleaseProfile`)
  and never runs it. `skipBenchmarksOnEmulator` is on so an
  accidental emulator run skips instead of recording fake numbers.
- App side: `androidx.profileinstaller` 1.4.0 (already the
  transitive version; installs the merged library profile today and
  a generated app profile later, API 28+, no-op on 26–27),
  `baselineProfile(project(":benchmark"))`, and consumer config
  with `automaticGenerationDuringBuild = false` (CI release builds
  must never try to generate on an emulator), `saveInSrc = true`,
  `mergeIntoMain = true`.
- Startup trace sections (`StartupTrace.kt`, platform
  `android.os.Trace`, zero dependency, no-op when not tracing):
  `knowly:Application.onCreate` (wraps Hilt graph creation),
  `knowly:MainActivity.onCreate`, `knowly:MainActivity.setContent`.
  Rename them only together with this doc. There is deliberately
  no `reportFullyDrawn()` yet: the shell owns "past loading"
  knowledge, and calling it after `setContent` would lie to
  Macrobenchmark's time-to-full-display.

Gated device session runbook (Fred's Infinix, no factory reset):

1. Install the `releaseProfile` APK and the benchmark harness:
   `./gradlew :app:installReleaseProfile :benchmark:installBenchmarkReleaseProfile`
2. Generate the profile:
   `./gradlew :app:generateBaselineProfile`
   This writes `app/src/main/generated/baselineProfiles/`; review
   and commit it like source, then rebuild release and confirm
   `assets/dexopt/baseline.prof` grew.
3. A/B the startup benchmark (`StartupBenchmark` cold tests,
   None vs BaselineProfile) on the same device/build and record
   median time-to-initial-display here. Only that delta proves
   the profile helps; generation alone proves nothing.

### R8 full-mode audit

AGP 9.5.3 defaults to R8 full mode; nothing opts out (no
`android.enableR8.fullMode=false`, no `-dontoptimize` /
`-dontshrink` / `-dontobfuscate` in any rules file). Clean
`assembleRelease` (unsigned, no keystore): single `classes.dex`,
6,386 mapped classes, no `missing_rules.txt`, and
`configuration.txt` contains only AGP's default optimize rules
plus library consumer rules (the six bare `-keep` rules are AGP's
licensing-service keeps). Full-mode assumptions were re-verified
by grep: no `Class.forName` / `kotlin.reflect`, no
`ServiceLoader`, no JNI-by-name in app code. Audit note lives in
`app/proguard-rules.pro`; add keep rules only with release-build
evidence, never broad keeps to silence a warning.

### APK size analysis + shrink

Unsigned release APK after this track: **4,090,956 bytes**
(single universal APK, sideloaded; no Play splits).

| Part | Compressed | Notes |
| --- | ---: | --- |
| `classes.dex` | 3,184,880 | 78% of the APK; R8-minified, one dex |
| `resources.arsc` | 372,236 | stored uncompressed by design |
| `res/` (fonts, logo) | 276,117 | 12 bundled TTF weights + logo |
| `lib/` (4 ABIs) | 65,680 | graphics-path + datastore counter only |
| `assets/` | 37,866 | demo decks 16,858 + licences + library profile |
| `META-INF/` + `kotlin/` | 42,983 | licence texts, kotlin builtins |

Shrink applied: `resourceConfigurations += ["en", "fil"]` in
`app/build.gradle.kts`. The app ships exactly English + Filipino;
without this AAPT packaged every locale the library dependencies
carry into `resources.arsc`. Verified in the built APK:
`aapt2 dump configurations` lists only default, `fil`, `night`,
`v27`, `anydpi`, `nodpi`. A device in any other locale already
fell back to default resources, so this is size-only. Adding a
locale means adding it there and in every module in one change.

Deliberately not shrunk:

- **Native libs**: 65,680 bytes across all four ABIs. ABI splits
  would save ~45 KB and add a wrong-APK install failure mode to a
  sideloaded app. `useLegacyPackaging = false` is now explicit
  (stored, page-aligned, mmap'd; no extraction copy).
- **Demo asset** (`assets/demo-decks.json`, 94,042 raw /
  16,858 compressed): minifying or gzipping it would save ~2 KB
  compressed at the cost of a reviewable source file and a
  decompression path. Not worth it; revisit only if the demo set
  grows by an order of magnitude.
- **Fonts** (~276 KB compressed, the largest non-dex item):
  4 weights × 3 families are all referenced by the design system.
  Dropping weights is a visual-design decision, not a perf one;
  variable-font conversion is a design-system change with
  rendering risk on the Infinix. Flagged, not done.
- `DebugProbesKt.bin` (774 bytes, coroutines) and
  `kotlin/kotlin.kotlin_builtins` (5,610) ride along via library
  consumer rules; excluding them by packaging rules risks runtime
  behaviour for ~6 KB. Left alone.

### Lint warnings: top-category burn-down

Fresh `lintDebug` over the 11 Android library modules: 84
warnings, 0 errors. (`:app:lintDebug` separately: 16 warnings,
8 hints, 0 errors, zero PluralsCandidate — the app module already
uses `<plurals>` where counts are shown. Social was excluded from
the first pass while that track's WIP broke resource merging.) Top category:
**PluralsCandidate, 48 of 84** (`:feature:create` 31,
`:feature:home` 13, `:feature:print` 3, `:feature:notebooks` 1).
Next were UseKtx (11) and ModifierParameter (10).

Classification of the 48: most are false positives or invariant
forms lint cannot distinguish — ordinal locator labels
("Branch %1$d label", "Choice %1$d outcome"), adjective counts
("%1$d due · %2$d new"), "%1$d of %2$d correct", percent/per-page.
A minority are real plural bugs ("In %1$d days", "%1$d pages",
"%1$d sources", "%1$d characters", blanks/cells counts) that need
`<plurals>` + `pluralStringResource` conversions with Filipino
quantity forms in their owning feature modules.

Burn-down mechanism (gradle-side, this track's ownership): each
affected module now has a `lint-baseline.xml` pruned to
PluralsCandidate only (48 entries total), wired from the root
build file for any module that has one. Every other warning
category stays visible and unbaselined. The baseline is a ratchet:
a new PluralsCandidate warning is not in it and reports normally;
converting a baselined string to `<plurals>` deletes its entry in
the same change. Do not regenerate baselines wholesale without
re-pruning and reviewing the diff. The real conversions remain
feature-owner follow-up; the baseline makes the debt explicit and
stops it growing silently. Verified by re-running `lintDebug` on
the four modules: home 18→5 warnings (13 filtered), create 37→6
(31 filtered), notebooks 7→6 (1 filtered), print 13→10
(3 filtered); all 48 PluralsCandidate warnings filtered, every
other category still reported.
