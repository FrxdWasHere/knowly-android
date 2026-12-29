# Web parity pin

> Standing rule (2026-12-22, Fred): check `FrxdWasHere/knowly` at the
> start of every Android wave. Android parity targets **merged** web
> main; open PRs are tracked, never assumed merged.

## Current pin (re-checked 2026-12-24)

- Web main: `1f31f7c`, merged through PR #124 plus one direct
  commit ("Super cool Astra bugfixes yay"), no open PRs
  (delta `654b6e9`→`1f31f7c`, 54 files, audited 2026-12-24).
  - `1f31f7c` — **backported:** Prompt Forge question-completeness
    rules (complete question objects, optional fields completed
    when they apply, final count/field audit) in every Forge
    prompt. Already equivalent: classic print accent is the
    Knowly brand ink `#c1282e` and papers always render light;
    import error detail is selectable text. **Backported
    (2026-12-24 wave):** dashboard section grouping in Android
    terms — Today (due featured first, else Continue leads) /
    Progress / Tools reading order over Home's tiles, empty
    Library/Planning/Community omitted like web (no Home tile;
    schedule/SRS/readiness live in Review, social gated), no
    custom tile layout on phone; Home's Today tile with decks
    but nothing due/new now says caught up in Review's copy
    (demo variant included) instead of a bare zero plan line
    under a missing Start button (`homeTodayPlan`, JVM +
    instrumentation tested); seeded sample exams — one
    practice paper per demo deck (Android demo is 6 decks × 20
    since 2026-12-28 — Science/Math/English-Filipino plus AP,
    ValEd, and TLE ICT, all nine native types per deck, original
    content pinned by `DemoDecksAssetTest`; still not web's
    25 × 60; existing demo installs are topped up with the
    missing seed decks on launch (`seedMissingDemoDecks`,
    missing ids only, study state untouched), so they reach
    6 × 20 without a reset;
    sections/points/themes/favourites per web,
    flashcards out, duplicate prompts deduped) plus completed
    sittings graded with the real grader; import-issues Copy-all
    (web ERRORS/WARNINGS block, every issue, no truncation —
    Android already listed all issues); classic paper
    pure-white/no-pattern in paper mode (classic sheet
    `#ffffff` in preview/PDF/DOCX; Android print draws no page
    pattern and the warm `#fcf9f3` stays screen/app only).
    **Backported (gated):** chat all-authors left-aligned —
    Android had no thread view, so the gated thread surface now
    renders every author (mine included) as plain left-aligned
    text with run headers on author/day/>7-minute gaps and a
    "Message…" composer (send disabled while blank); social
    itself stays gated, no transport created.
  - #122 Phase 7 bug sweep — **backported (correctness first):**
    fail-closed grading for empty grid/practical/confidence/
    odd-one-out/two-tier questions (`ExamGrading.kt`); corrupt-
    state repair (progress/studyDays/conceptStats/bestAccuracy
    clamp, legacy `__nightowl` flags honoured, SRS ease clamped
    to [1.3, 3.0], Room progress read clamped); backup envelope
    versions other than 2 refused (raw-state legacy v1 still
    routes; preview counts/byteSize were already recomputed,
    never manifest-trusted); duplicate `levelFromXp` in
    feature/create now saturates like core. Already equivalent:
    deck grading fail-closed, exam import points/tolerance/
    rubric/checklist strictness, import/Keep-both merges carry
    notes, tags/notes/id-list repair. Deck-tools merge/split
    (pre-existing gap, not introduced by #117–#124) is now
    **built**: merge from Library multi-select, split from deck
    detail (by tag / by size), EN/FIL, Paper & Ink dialogs.
    Semantics per #122: notes first-wins, split partitions by
    position (duplicate ids kept; a duplicate landing in one
    piece is suffixed like import, since stored rows key on id),
    split size floored/clamped 1..200 (NaN → 1). Sources are
    replaced in one candidate-generation swap, so the pre-merge/
    split library is the recovery generation; preserved
    exam-grade questions and their card rows follow the same
    merge/split rule into the result decks. Crawl coverage is
    not feasible: the crawl runs the read-only demo profile,
    where merge/split are correctly hidden; instrumentation
    tests cover both dialogs instead.
  - #124 responsiveness/a11y — **backported:** Potato/reduced-
    motion stills imperative scrolling (More settings jump).
    Already equivalent: 48dp targets (chips both axes, switch,
    slider), 52dp answer rows, native dialog/sheet hardening.
    Web-only: keyboard crop, 24px target floor (Android floor
    is stricter), overlay focus/keyboard (#118).
  - #117/#123 primitives/perf — mostly web-only (bundle,
    Table/Segmented/Tooltip/Field web primitives; Android has
    Paper equivalents). **Backported:** the #117 sparkline as a
    design-system primitive (`KnowlySparkline`, hidden under 2
    points, real series only) wired to Home's real 7-day
    studyDays above the week bars (today coral, squared Index
    bars).
  - #121 Phases 4–6 polish — **audited surface by surface:**
    Card Browser/Question Bank chips already carry toggleable
    semantics at 48dp; **fixed** dead clear-search affordances
    (Question Bank, Notebooks — the
    X rendered but did nothing without a clear description),
    filtered no-match empty states now offer Clear filters
    instead of dead-ending, and Card Browser caches its derived
    card list per library instead of re-deriving on every
    flag/sort tap. Achievements **gained** the All/Unlocked/
    Locked filter, a Locked chip (not fade-only), and an
    empty-state Show-all recovery; its progressbar already
    existed. Focus is sitting-integrated on Android; its web
    controls are now built in sitting terms — block-length
    steppers on the preview (web bounds/defaults), Skip phase
    with web credit rules (skip work = short break, no round or
    work-time credit, no long break earned, same round retries),
    round chip, and the session chime toggle (660 Hz web beep,
    natural rollover only). No standalone timer/reset surface:
    the sitting is the timer, Finish early is the reset. Work
    credit still lands only on natural phase end. Bookmarks & Notes
    and Timetable, then known gaps, have since been **built**
    (web `/bookmarks`, `/timetable`): starred/notes hub with
    undo, and a week timetable with add/edit/delete, overlap
    guard, happening-now/next-up (minute-boundary clock tick,
    memoised day grouping) and deck links. Binder Labels (web
    `/labels`, route audit 2026-12-23) are also **built**:
    manager (create/edit/remove, six web colours, icon, preview,
    stuck-on counts), Library row chips + label filter,
    deck-detail picker; `state:labels` blob persistence with
    web `normalizeLabel` repair, delete peels decks/courses/
    modules/papers in one transaction. Course/module/paper
    picker+filter are now also **built**: reader-library label
    filter + course/module chips, pickers on course detail and
    the module reader, and a Past Papers shelf (web `/papers`)
    projected from the opaque `state:papers` blob with label
    filter + per-paper picker; manager counts include papers.
    Shared chips/picker/filter live in core:designsystem.
    Recording a sitting is now **built** too: log dialog with
    web `validateSittingInput` semantics (whole score in
    range, optional whole minutes/notes, half-up percentage,
    verdict badge), sitting history with per-sitting removal,
    paper deletion, and the shelf average — all rewriting
    only that paper's `sittings` (or dropping its record) in
    the opaque blob, total read from the snapshotted
    questions, corrupt shelves never clobbered.
    Reprinting and native saving are now **built** too:
    Reprint opens Print Studio on the paper's snapshot
    (web `/print?paper=<id>` — snapshotted questions in saved
    order, native nine-type and exam-grade alike, saved
    ExamOptions owning the session so shared print settings
    are not overwritten; any undecodable snapshotted question
    fails the reprint closed rather than printing a subset),
    and Print Studio's Save to paper shelf appends a
    PaperRecord snapshotting the deck/exam pool (exam-grade
    raw JSON at authored positions, deckIds kept) for decks
    and reprints alike. Web binary spacing maps to Android
    percent (compact 60 / roomy 105, save threshold 85).
    Palette/headerText have since gained Android print controls
    and render in preview/PDF/DOCX (all 15 web palettes layered
    over the doc theme where web allows them; header text as
    cover masthead + running header), round-tripping through
    saved-paper reprint/save. The papers gap is closed.
  - #119/#120 Index Edition look — **backported in Android
    terms, inside Fred's spacious redesign + bottom bar:**
    graph-paper ruling in the cached paper background (Potato
    still plain), mono uppercase index-tab eyebrows with coral
    tick (semantics keep original text), editorial thick ink
    rule under page titles, squared mono chips, mono-uppercase
    KPI labels, ruled blank-index-card empty states with ink
    icon tile, squared skeletons, and mono A/B/C/D key chips on
    study/reader/exam answer rows. Not ported: web density,
    flush sidebar, hover lifts (no hover; press-settle stays),
    and the 18dp card radius ruling stands. Paper-ink/print
    fixes in #119 are web CSS; Android papers already render
    light with document ink. Delta `58874a7`→`1278dce` audited 2026-12-23 —
  three direct commits, no new merged PRs:
  - `0a3c628` "More commits" + merge `c3dced5` — dashboard tile
    heights/Metro spans + exam-readiness dashboard tile, proper
    exam print academic layout + 1/2 question columns. **Audited:**
    Android Home is a single-column phone layout; tile
    resize/spans have no equivalent (not faked), but Home
    layout customization has since landed natively — six tiles
    plus Today/Progress/Tools sections, show/hide + reorder,
    device-local persistence, Customize sheet on Home/More; exam readiness already lives in Review
    (`ExamReadinessPlanner`). Exam print already offers the
    1/2-column control for every non-flashcard subdivision incl.
    exams (#114); the forced academic serif override is not
    ported — Android exam print keeps the chosen doc theme.
    Sample-JSON timestamp churn, Astryx font import, and SRS/
    social widget restyles are web-only.
  - `1278dce` "Antigrav first pass" — copy/empty-state polish.
    **Backported:** Review with no decks is its own state ("No
    decks yet" + Open Create & Forge action, EN/FIL, tested) and
    Library hides search chrome when there are no decks (a live
    query keeps the field). Already equivalent: streak
    pluralisation (`%d-day streak`), 0% progress bars (no minimum
    fill on Android), sign-out reachability (More). Web-only:
    nav-hint shortening, chat-push copy, sort-select widths,
    eyebrow renames.
  #114–#116 merged since the `7c39406` pin and are backported
  Android-side (commit `db4d8a1`):
  - #114 — two columns across flowing Print Studio
    subdivisions. **Backported:** level-1 headings, compact
    cover and exam header stay full-width while the flow below
    columns; DOCX exports a continuous two-column section after
    the full-width cover/title prefix; columns/cover controls
    hide in flashcard mode, where the N-up grid is the column
    layout (`PrintBackport114To116Test`).
  - #115 — flattened printer-safe PDF mode for
    spooler-crashing decks. **Backported:** vector vs flattened
    export-mode selector at 150/200/300 DPI, >60-page hint, one
    opaque JPEG per sheet with no fonts in the PDF,
    `-flattened` filename, honoured by share/save/system print
    (`FlattenedPdf.kt`, `PdfExportMode` in `PrintModels.kt`).
  - #116 — typable cards per page, answer-only backs
    at 6+. **Backported:** typable cards-per-page (commit on
    blur/Done, clamped to the sheet-area ceiling, 1 below A5)
    drives real N-up fronts/mirrored-backs sheet pairs in
    pagination; backs are answer-only at 6+ in
    preview/PDF/DOCX/system print (`FlashcardSheetLayout.kt`).
    All three settings persist; EN/FIL strings in parity.
- #111 `f17d111` — remove "Content clipped" banner from flashcard
  print. **Already equivalent, verified:** Android never had the
  banner; oversized flashcards split per line and flow across
  pages (`PrintOversizedFlowTest`), so nothing clips.
- #112 `93ba770` — vector PDF handles all edge cases, never
  refuses. **Backported in Android terms:** the pure-JVM PDF
  generator transliterates Greek/math/peso and LaTeX
  (`\frac`/`\sqrt`/Greek commands, currency `$` preserved),
  substitutes a visible counted `?` for scripts with no WinAnsi
  equivalent (web rasterizes those faces with device fonts —
  Android does **not** claim raster/embedded-font parity),
  fails loudly on invalid geometry, honours exact nominal paper
  mm/custom/orientation, prints every question payload field on
  flashcard fronts with canonical backs (answer + explanation,
  no duplication), renders an explanatory sheet instead of
  refusing an empty pool, caps unicode filenames, and is
  cancellable per sheet with a double-tap export guard +
  Cancel in the studio. Since then, images embed for real in
  preview/PDF/DOCX/flattened sheets (`PrintImageLoader.kt`,
  `PrintImages.kt`; `PrintImageEmbeddingTest`), including SVG
  rasterization, question-prompt images (`PrintSvg.kt`;
  `PrintSvgPromptImageTest`), TIFF decoding (`PrintTiff.kt`;
  `PrintTiffTest`), and option/answer figures embedded in
  pagination/PDF/DOCX (`PrintOptionAnswerImageTest`; a labelled
  placeholder remains only for an unprepared figure), and
  duplex/N-up imposition landed with #116 above. Device-font raster faces for scripts with no WinAnsi
  equivalent are now **built** (2026-12-24): vector PDF lines
  still substituted after transliteration rasterize with device
  fonts at 300 DPI (`PrintTextRasterizer`) and embed as
  transparent XObjects; other lines stay selectable vector text.
  Embedded math fonts are now **built in Android terms**
  (2026-12-24): instead of web's KaTeX TTFs, a subset of Noto
  Sans Math Regular 2.001 (OFL 1.1, Greek + math operators/
  symbols, `EmbeddedMathFont`) embeds as CIDFontType2 with
  ToUnicode only when a document prints those glyphs, so
  Greek/math lines are selectable vector text (LaTeX read as
  glyph text first) and plain decks embed no font. The subset is
  one weight, so bold/italic math is synthesized in the PDF
  (fill+stroke `Tr 2` at ~1/30em, oblique shear in the text
  matrix; `PrintMathFontTest`) rather than dropping to the
  regular face. The #112 embedded-font gap is closed; glyph
  shapes differ from KaTeX by design (Noto, matching Android
  device fonts).
- #113 `7c39406` — flashcard selection: random N or cards N..N.
  **Backported:** deck print gains a Flashcards subdivision
  (picker entry + studio mode chips); subset (all/due/missed/
  bookmarked) and question-type filters build the pool, then
  How many (all / random subset / card range) selects from it.
  Random draw is seed-stable and persisted with print settings
  (same FNV-1a + mulberry32 as web `seededShuffle`, pinned by a
  cross-platform test vector), Redraw mints a new seed with a
  live-region announcement; counts/positions clamp to the pool,
  backwards ranges read forwards, empty pool disables inputs
  with an honest hint, and preview/PDF/DOCX/system print all
  print the exact set on screen. Old settings load as All;
  corrupt fields fall back per field.
- Earlier merged waves (#94–#110) disposition, retained:

- Merged since the old `e12f1dc` (5.3.0) pin: #94 Proper Exams +
  20 exam-grade question types (29 total), #95 `paperFingerprint`
  attempt binding, #96 print shared base layer, #97 library
  multi-select + `knowly-selection-export`, #98 Prompt Forge shared
  brief + source picker, #99 6.0 compact density, #100 CI lint
  gate, then #101–#109:

  - #101 `6889d32` — P1 data integrity. **Backported:** Android had
    no erase at all; More → "Erase this device" now deletes every
    local copy of the local profile in one transaction — all
    generations incl. pinned restore points, structured content,
    proper exams, study-systems history/snapshots, recovery
    snapshots, staged import previews — then re-bootstraps an empty
    profile and leaves More so in-memory route state cannot
    resurrect it. Notebooks and device settings (theme/language/
    Potato/print base) are preserved, matching the web promise.
    Demo is never erasable; no cloud claim is made. Cross-tab
    autosave and IndexedDB/localStorage split-brain are web-only
    classes (single-device Room + DataStore); the Supabase schema
    snapshot/baseline still needs Fred's private dump — not faked.
  - #102 `a77a37e` — print geometry/clipping. **Backported:**
    single-owner geometry (`PrintOptions.geometry()`) and DOCX
    custom paper/margins already existed; the clipping class did
    not — oversized callouts, flashcards, table rows, word banks
    and matching rows now split per line and flow across pages,
    and a continued table repeats its header. Covered by
    `PrintOversizedFlowTest` (all text present, nothing placed past
    the content box).
  - #103 `d142d32` — Wave D perf/arch. **Audited, mostly web-only:**
    shell precache/context split have no Android equivalent; the
    tag explorer is already `LazyColumn`-virtualised (stronger than
    the web 100-item window); 6.0 density tokens were already
    ported. No code change claimed.
  - #104 `613faf7` — double-fire/stale state. **Backported:** the
    session/sitting reducers were already idempotent, but
    `StudySystemsController` transitions raced — they are now
    mutex-serialised (answer/skip/next/submit/commit/begin), so a
    double-tap applies against fresh state and snapshot saves
    cannot land out of order. Notebook open is generation-guarded
    (a slow load for a previous notebook never lands after a newer
    open; a stale save cannot touch the current notebook's state),
    and the study-systems route state is keyed by profile.
  - #105 `c2afba2` — Keep both must not undo a completed attempt
    transfer. Already implemented before it merged; no backport.
  - #106 `09f7edf` — second-pass audit. **Backported:** leaving the
    notebook editor mid-recording now cancels the recorder and
    drops the partial file (voice-note cleanup). Sliders already
    carry accessible names/values. Supabase baseline prep remains
    gated on Fred's dump/dashboard — not faked.
  - #107 `06fa98d` — signed-in straight to dashboard. **Already
    equivalent:** entry logic sends existing accounts straight to
    the dashboard and new/local/demo through onboarding first
    (Fred's ruling); no sync wait blocks it.
  - #108 `b735414` — print base/multi-select follow-ups. **Audited:**
    selection import already rejects empty/>100 explicitly with
    tests; the print settings codec already sanitises corrupt
    values per field and there is one shared store (no base-vs-
    studio clobber class); there is no exam-duplicate feature to
    carry provenance. DOM-specific fixes (duplicate tab stops,
    Escape ownership) have no Android equivalent.
  - #109 `be99874` — Phase 11 semantics. **Backported:** skips are
    blanks in quiz score/perfect/session accuracy; a skip is not
    study (no streak/study-day/night-owl/early-bird); display
    streaks decay (Home + stats); just-lapsed SRS graduation is
    Good 1d / Easy 2d; forecast spreads capped new cards per day
    over local-calendar buckets (cap 0 introduces none); fraction
    answers parse as values (`1/2` = 0.5); mastered un-masters on
    lapse; interval labels use the configured learning step.
    Already equivalent: zero-answered sessions, suspended cards
    excluded from deck-built exams, timed-out completion by
    question key. The web exam-readiness planner and amend-grade
    SRS restoration, absent when #109 landed, have since been
    built (see Android state below).


## Android state against this pin

Implemented (local/offline): bottom-bar shell with Import item (Fred 2026-12-23, replacing the sidebar),
login-first entry (login → onboarding for new/local, straight to
dashboard for existing), Proper Exams (29-type model/grading/import/
sitting, fingerprint-bound attempts, best-score revision rule,
backup carriage state v10, Keep both merge + engine resolution +
conflict UI behind fail-closed gates, Exam Print studio with all
35 doc themes on light paper, Forge Exam preset + course/module/
deck Forge Exam buttons, build-from-deck/course/module pooling
preserved exam-grade questions), exam-grade questions preserved
verbatim on backup round-trip AND sit-able: reader checkpoints
render them inline with immediate grading, deck detail opens an
ephemeral exam-grade practice paper. Library multi-select +
selection-export import, Prompt Forge shared brief + source
picker, print base settings, 6.0 compact density tokens (gutters 16/20/24, card 16/20, PageHeader 32/28),
notebooks/media/print (incl. flashcard subset/type/selection
#113, vector-PDF transliteration/cancellation #112, two-column
flow / flattened printer-safe PDF / typable cards-per-page with
N-up mirrored backs #114–#116, and real image embedding incl.
SVG rasterization, TIFF decoding, and question-prompt/
option/answer images), a Proper Exam
paper editor (new/edit papers, exam-grade payload editing for
all 29 types, move questions between sections),
study systems, EN/FIL, device erase (#101),
Phase 11 semantics (#109), exam-readiness planner (Review: exam
date + daily pace persisted device-locally, shared-budget verdict,
per-deck workload/ready-on/dragging concepts over deck + exam-grade
cards), amend-grade SRS restoration ("I was actually right" in study
feedback: session reducer + repository amend move SRS/history/
progress by the exact delta, lapse/ease/rep restored, never stacked,
idempotent replay), and a 29-type deck unification slice: preserved
exam-grade deck questions are first-class SRS cards — they count in
the planner, deck practice commits SRS/history/progress per question
(auto-graded on submit, self-marked on first self-mark, skips blank),
and their card rows survive like any deck card.

Not implemented / not proven — never faked:

- **Live Supabase sync/social**: account login is enabled in CI
  builds from 2026-12-24 — the public `SUPABASE_URL` /
  `SUPABASE_PUBLISHABLE_KEY` Actions variables are set on
  knowly-android (Fred supplied the public config and confirmed
  the `knowly://auth/*` redirects 2026-12-22), so checkpoint APKs
  compile the config in and the account form is live. Earlier
  checkpoint APKs (through 9ad03b4) were built before the variables
  existed and show login gated. Sync/social gates were REMOVED
  2026-12-27 per Fred's ruling: all 12 features live for signed-in
  account users, anon probes confirm RLS closed; authenticated
  proof still needs Fred's Infinix sign-in run, and sync
  push/pull wiring is not yet implemented ("Sync now" is a
  cloud-state check).
- **Live sync**: the Keep both merge, engine conflict resolution
  (merge → CAS push → apply, fail-closed without a merger) and the
  account-page conflict UI are implemented and unit/UI-tested with
  fakes; gates removed 2026-12-27, but live push/pull is not yet
  wired and authenticated sync/social proof awaits Fred's
  signed-in device run.
- **Full 29-type unification (remaining)**: the deck question model
  still models the original nine types natively (exam-grade lives
  in the preserved side channel) — the 29 types are first-class
  on exam papers, in sittings, and in SRS, but the deck wire
  model itself is not yet unified onto the 29-type payload.
  Editors now cover every container: exam papers (payload
  editing for all 29 types, move between sections), deck, module
  checkpoint, and lesson checkpoint pools
  add/edit/delete/reorder exam-grade questions (type + shared
  fields, structured payload preserved verbatim, strict-validated
  on save; checkpoint blocks can reference them and they sit
  inline), and assessment questions add/edit/delete/reorder
  exam-grade questions like other pools (20 exam-grade types;
  native nine authored in the regular pool), and assessments sit their pool
  directly — weighted marks, partial credit, post-submit self-mark
  for written items — as well as through build-from-course exams). Removed lessons/assessments
  clear their pools on course save; a recovered draft that never
  loaded a stored pool cannot clear it. Deck exam-grade questions
  join Daily Review queues/counts under the shared new-card cap,
  and checkpoint exam-grade answers commit SRS in both courses
  and modules (module SRS round-trips as the additive
  `moduleProgress.srs` backup field; web has no such field yet).
  The Question Bank now browses/searches/filters the preserved
  deck pool beside native cards (bookmark/pause by question id);
  Card Browser now spans the same pool: flag filters
  (bookmarked/paused/mastered/due/new/weak/leech) and sorts
  (authored/weakest/most-lapsed/due-soonest/hardest/recently
  seen) apply to native + exam-grade entries with `queryCards`
  semantics (`queryCardBrowser`), bookmark/pause by question id.
  Tag Explorer counts now span the same pool
  (`StudyLibrary.tagStats`): card/due/weak/mastered/paused counts
  include preserved exam-grade questions (state joined by question
  id; duplicate/native-collision/orphan refs never double-count;
  identity-only refs count under deck tags as in stats), so an
  exam-only tag surfaces and deck-tag totals agree with hub/stats.
  Tag and Weak Spots drills now queue the whole pool
  (`tagDrillEntries` / `conceptDrillEntries`): an exam-grade-only
  tag/concept drills; only a suspended-only or measured-only row
  stays listed but inert. Drill match trims both sides like the
  counts (" bio " drills as "bio", " Cells " as "Cells"). Leeches, Weak
  Spots and the Repair queue now rank the same pool together
  (`PoolEngines.kt`, native-engine semantics: suspended leeches
  listed/pausable, suspended excluded from weak/repair), and the
  Bookmarks & Notes hub lists bookmarked/noted exam-grade deck
  questions beside native ones. Cram/Arena/Focus queue selection
  and Learning Path derivation now span the same pool
  (`poolCramQueue`/`poolArenaQueue`/`poolFocusQueue` in
  `PoolEngines.kt`, `derivePoolLearningPath`): the modes preview
  their selected native + exam-grade queue before starting, path
  stages/counts include exam-grade concepts, a node drill grades
  the whole node, and Cram/Arena/Focus Start carries the whole
  selected queue exactly as shown (exam-grade-only queues start;
  no backfill past the selected queue).
  Exam assembly now spans the same pool (`poolAssembleExam`):
  the assembled paper stratifies native + exam-grade questions
  by difficulty band and type spread under the blueprint
  (suspended/deck/tag/type filters and difficulty weights apply
  pool-wide; a type-filtered blueprint matches by wire name),
  the paper previews before the timed sitting, and Start
  carries the whole paper exactly as shown (exam-grade-only
  papers start; no backfill past the paper).
  Reader checkpoint counts now span the same pool: course-detail
  lesson rows add the lesson's preserved exam-grade checkpoints
  (exam-grade-only lessons show a count), and course/module
  summary checkpoint counts add their live lesson/module/
  assessment pools (strict-parsed like sitting, deck pool
  skipped, pool edits re-emit the structured library).
  The drill sitting is now heterogeneous
  (`docs/HETEROGENEOUS-DRILL-SITTING.md`): Repair / Leeches /
  Weak Spots / Tag / Learning Path drills grade native +
  exam-grade in one queue — partial credit, self-mark phase,
  skip-no-SRS, snapshot restore, idempotent commit through both
  pools' existing paths. The Exam / Cram / Arena / Focus mode
  sittings are heterogeneous too (same engine, mode rules:
  drafts/flag/jump/deadline/submit + post-submit self-mark,
  bounded re-queue, lives/clock/score, pomodoro breaks; Exam and
  Cram move no SRS dates for either pool). No study surface
  grades a native subset of a pool-wide queue any more.
- Gradebook (web `/gradebook`) and Progress Report (web `/report`),
  the last two unbuilt local data routes in the 84-route audit
  (2026-12-29, wave 9 Track AI), are now **built** in Create →
  Goals & journal, with More Quick Access tiles: per-deck /
  per-course / per-subject grades, trend (recent-3 vs earlier),
  weakest concepts (min 3 attempts) and the plain-language drag
  summary mirror `gradebook.ts` formulas over recorded session
  summaries + stored assessment attempts (new read-only
  `sessionHistory` repository API; skips excluded from gradebook
  averages like web, stored session percentage counts them as
  blanks); the report gives 7/30/90/all-time range totals
  (sessions/answered/correct/XP/minutes/study-days), a by-deck
  table, and a shareable text summary instead of web print.
  Remaining local route gaps after this audit: seeded Mixed Mock
  (`/question-bank/mock` — Exam assembly covers unseeded draws),
  Format reference (`/format` — Forge prompts carry the schemas),
  and Shortcuts (`/shortcuts`, keyboard-only, web-only).
- Signed release keystore, Infinix physical-device verdict
  (lag/punch-hole), TalkBack/200%-text/printer/stylus proof,
  Filipino native-speaker review.

## Estimate

The 2026-12-22 estimate table is **superseded and removed**:
it predates the #114–#116 print backport, print image/SVG embedding, the exam
paper editor, and the shell instrumentation wave, and its
remainder list named N-up duplex imposition, which has since
landed. No replacement percentage is claimed here: a single
percent would hide exactly the split that matters
(implemented / tested / device-verified), and that split has
not been recounted feature by feature. What can be stated
exactly, recounted 2026-12-29 by counting `@Test` declarations
per module (method and table in
`docs/QA-WAVE3-CLICK-EVERY-BUTTON.md`): 1,706 JVM `@Test`s and
366 instrumentation `@Test`s across 8 androidTest modules
(the instrumentation total is the one
`scripts/qa/check_instrumentation_coverage.py` verifies).
Those counts say how much is test-covered, not how close to
web parity the app is. The unproven remainder is still mostly
live backend proof, physical-device proof, and final polish.

Recount 2026-12-29 (wave 9; weighting local 40 / UI 20 /
performance 15 / account-sync-social 15 / release 10, proven
discounted below implemented): **~87% to true full parity**
(weighted ~87, not 90) — local ~96, UI ~90, performance ~76
proven, account/sync/social ~79 at most (78 at wave 7; +1 at
most for wave 8 — chat media/drafts/forward/mentions/stickers/
voice and friends/activity depth (invite code, exact-match
add-friend, remove/cancel, feed filters/load-more/delete-own)
are implemented, wired in the shell, and
unit/instrumentation-tested but NOT live: chat-media storage
and friends/activity RPCs still need Fred's Supabase
migration, the GIF picker is deferred on a Tenor API key
(received GIFs render), and no authenticated device run has
proven any of it; the Track AF benchmark/baseline-profile
scaffold is code-side only and moves no proven performance
number until Fred's Infinix session), release ~74. Wave 9
holds the estimate at ~87% rather than raising it: gradebook +
progress report close the last two unbuilt local data routes
and streak races (under the Duels tab), the bulletin board,
and group admin deepen social, but the social surfaces are
not live-proven and gradebook/report still await device
proof, so proven parity does not move on implemented surface
alone. Earlier
~89–90 claims were generous; this recount supersedes them. 90 still needs Fred's Infinix sign-in/perf verdicts, his
Supabase SQL diagnostics → migration, and a signing keystore.
