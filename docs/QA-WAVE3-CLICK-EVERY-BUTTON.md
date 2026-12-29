# Wave 3 QA — Click Every Button + Screenshot Parity

Status: **implemented and wired into CI** (counts recounted
2026-12-29; see the recount below).
The suites and crawl below were authored 2026-12-20; since then
the CI API 26 emulator job runs all eight modules'
`connectedDebugAndroidTest` tasks (`:app` plus the seven
features) plus the crawl, behind an instrumentation-coverage
gate (`scripts/qa/check_instrumentation_coverage.py`: 366
`@Test`s at the 2026-12-29 recount, every androidTest module
compiled and run). The matrix below is the Wave 3 record with
per-suite counts updated at that recount; newer coverage
(bottom-bar shell navigation — the sidebar was removed
2026-12-23 — login-first entry, exam paper editor) lives in
`:app` and feature suites named in
`docs/QA-CONTROL-PROOF.md`. Do not claim device/screenshot
proof for a given commit until that job is green for it and its
`knowly-screenshots` artifact is inspected.

## Method

Two layers, kept honest about what each proves:

1. **Compose instrumentation** (`feature/*/src/androidTest`) — the
   deterministic per-control proof: every reachable destination,
   control, dialog, form and back path is tapped/typed with fixture
   state and fake callbacks, asserting the effect. System surfaces
   (file pickers, share sheet, print framework, microphone) are
   asserted present and left gated, never launched.
2. **CI real-app crawl** (`.github/scripts/qa-crawl.py`, after
   `study-smoke.py`) — drives the real demo app through every
   destination, enumerates every clickable UIAutomator node into
   `screenshots/qa-inventory.json` (denylisted destructive/system/
   profile-changing controls recorded as gated with reasons),
   captures labelled PNGs in light/dark/Potato/Filipino/200% font
   variants, fails on missing/blank frames (stdlib PNG variance
   check), and writes `screenshots/qa-index.md` contact sheet.

## Coverage matrix

| Area | Instrumentation | Crawl/screenshots |
|---|---|---|
| Home/Review/Library | `HomeQaTest` (21): start review, caught-up Today tile, deck rows, all 7 feature entries, exit demo, search clear/error-retry/question hit | home/review/library light, dark, Potato, 200% |
| Deck detail | study, favourite, print, suspend, note dialog cancel/save, export review cancel/confirm, back, loading/error-retry/not-found, demo gates | deck-detail light |
| More | all theme + language choices, exit demo, import/export entry, feature entries (existing: Potato switch, About sheet) | more light/dark/Potato/Filipino/200% |
| Import/Export | demo gate + back; local idle, prepare-backup review, save/share present-gated | import-export demo gate |
| Study chrome | hint reveal, bookmark, suspend, skip, leave dialog stay/confirm, summary Done (existing: all 9 Check types correct+wrong, review grading, persist failure) | smoke: question + feedback |
| Reader | `ReaderQaTest` (22): library tabs/search, course favourite/export/delete-cancel/linked deck, lesson checkpoint/bookmark/notes/complete/prev-next, module, cheat-sheet filter/export/delete, assessment start/nav/submit/retake/leave, all 9 checkpoint Check types, block-choice | reader + cheat-sheets light |
| Create | `CreateQaTest` (11): hub entries + back, deck/module/course/cheat-sheet/exam-paper editors, all 9 deck question-type chips (exam-grade payload editing for all 29 types is unit-tested in `ExamPaperTest`/`ExamSectionMoveTest`), Forge artifact/language/difficulty/type/switch/form/copy + gated share/pick/paste, goals + journal CRUD dialogs | create hub, each editor, Forge light |
| Study Systems | `StudySystemsQaTest` (43): all 13 hub surfaces, empty state, leeches/weak-spots/tags/question-bank search+chips/card-browser chips/repair/learning-path/achievements/stats, sitting Check all 9 types, exam draft/flag/jump/submit/results/review, focus break, arena | hub + every surface, Stats + Question bank light |
| Notebooks | `NotebooksQaTest` (11): library search, create dialog all 8 templates + colour, row favourite/rename/duplicate/export/delete, editor all tools/eraser modes/shape kinds/colours/slider/undo-redo/pages/sections/element dialogs, back | library + create dialog light |
| Print | `PrintQaTest` (7): every paper size incl. CUSTOM, orientation/columns/font/typeface/margins, spacing slider, style/footer/numbering/option-case, answer lines, all 5 switches both ways, preview paging/back; Print/Save/Share gated (share failure path exercised) | print light + dark (paper-light proof) |
| Social/Account (gated) | `SocialQaTest` (13) + `SocialScreensTest` (21) + `LoginScreensTest` (15, login-first entry): gated/demo honesty, open-gate fixture only — every tab, friend accept/decline/block dialog/report dialog (8 reasons + details), chat row, room join form, duels/leagues/activity, all 7 privacy switches, sign-out ×2, sync-conflict all 3 choices. **No live backend proof; gate stays closed in app.** | account + social gated light/dark |

New tests in Wave 3: **89** (StudySystems 31, Reader 18, Home 13,
Create 8, Notebooks 8, Social 7, Print 4), for 137 across 7
feature modules at the time. That paragraph is the Wave 3 record;
the 184-`@Test` total quoted here until 2026-12-25 (and its
`SidebarTest`, deleted with the sidebar) is superseded by the
recount below.

## Recount (2026-12-29)

Method: count `@Test\b` occurrences in `*.kt` under each module's
`src/test` (JVM) and `src/androidTest` (instrumentation) — the
same count `scripts/qa/check_instrumentation_coverage.py`
reports for instrumentation (366). No `.java` test sources exist.
Counts are of test methods declared, not of tests passed: proof
for a commit still comes from CI running them (see status line).

| Module | JVM `@Test` | Instrumentation `@Test` |
|---|---:|---:|
| `:app` | 64 | 32 |
| `:core:model` | 31 | — |
| `:core:contracts` | 107 | — |
| `:core:domain` | 110 | — |
| `:core:designsystem` | 54 | — |
| `:core:navigation` | 8 | — |
| `:core:identity` | 64 | — |
| `:core:sync` | 47 | — |
| `:data:library` | 314 | — |
| `:feature:home` | 122 | 87 |
| `:feature:reader` | 51 | 26 |
| `:feature:create` | 150 | 15 |
| `:feature:study-systems` | 97 | 51 |
| `:feature:social` | 192 | 136 |
| `:feature:notebooks` | 59 | 11 |
| `:feature:print` | 236 | 8 |
| `:benchmark` | 0 | — |
| **Total** | **1,706** | **366** |

Instrumentation lives in 34 files across 8 modules. `:app`'s 32
are `ShellNavigationTest` 8, `KnowlyShellComposeTest` 10 (the real
shell composed end to end: five tabs, login-first, signed-out,
upgrade/existing-account entry, demo strip + import gate, load
failures with retry, and a configured-gateway live login form —
create-account through the shell to onboarding over a fake
transport), `OnboardingScreensTest` 5,
`BottomBarTest` 5 (including 200% font scale), and
`ToggleSemanticsTest` 4. Notebooks/Print gained test-only Compose
ui-test dependencies in Wave 3; later waves added testTags where
semantics were ambiguous (bottom bar, login, onboarding).

Same recount, strings and test tags (final, after all wave
slices landed): Android resources hold 2,806 `<string>` + 84
`<plurals>` = 2,890 entries per locale across 8 modules
(`:app` 157, `:core:designsystem` 7, `:feature:home` 770,
`:feature:reader` 224, `:feature:create` 768,
`:feature:social` 700 `:feature:notebooks` 126,
`:feature:print` 138), with EN/FIL key+type parity exact in
every module and no duplicate keys. That excludes
`:feature:study-systems`' hardcoded EN/FIL catalogue
(`StudyStrings` and friends, compile-checked parity by
construction). `testTag(` call sites in `src/main`: 453
(`:app` 13, `:core:designsystem` 8, `:feature:home` 47,
`:feature:reader` 1, `:feature:social` 383 `:feature:print` 1).

## Question Check matrix (nine deck types × three surfaces)

The nine rows are the original deck types. The 20 exam-grade
types (29 total) sit and grade through Proper Exam papers,
reader checkpoints, deck exam-grade practice, and assessment
sittings, covered by exam/checkpoint suites — they are not
rows in this matrix and this matrix must not be read as
"only nine types exist".

| Type | Home study | Reader checkpoint | Study sitting |
|---|---|---|---|
| Multiple choice | correct+wrong | hint, correct, try-again, wrong | correct path |
| Multiple select | correct+partial-wrong | ✓ | ✓ |
| True/false | correct+wrong | ✓ | ✓ |
| Fill blank | correct+wrong | ✓ | ✓ |
| Short answer | correct+wrong | ✓ | ✓ |
| Flashcard | got/missed + review grades | show/knew | got/missed |
| Matching | correct+wrong | ✓ | ✓ |
| Ordering | untouched-wrong + moved-correct | move-up | ✓ |
| Word bank | correct+wrong | fill/clear/fill | fill + undo |

Plus: exam draft/flag/jump/submit (Study Systems), assessment
submit/retake (Reader), block-choice Check (Reader).

## Screenshot manifest (crawl, `screenshots/` artifact)

Light: home, review, library, deck-detail, reader, reader-cheat-sheets,
create, create-forge, study-systems, study-stats, study-question-bank,
more, notebooks, notebooks-create-dialog, print, import-export-demo-gate,
account-gated, social-gated (plus smoke 01–15 incl. study question/
feedback, exam sitting).
Dark: more, home, library, print (paper stays light), social-gated.
Potato: more, home. Filipino: more (×2). 200% font: home, more, library.
Instrumentation additionally captures dark+Potato+200% (and Filipino for
Study Systems) compositions per feature and asserts non-blank.
Pending variant frames (declared in
`scripts/qa/check_variant_coverage.py`, report-only until a CI
crawl commits their PNGs, then promotion into the ratchet is
forced): reader, create, study-systems, notebooks, exams,
exam-paper and login in each of dark / Potato / Filipino /
200% (28 frames; ratchet would rise dark 7 → 14, Potato 3 → 10,
Filipino 3 → 10, 200% 4 → 11). Each surface already has a
separate single-variant androidTest capture (Filipino included
for Study Systems and the exam paper via their strings
catalogues; Filipino for the string-resource surfaces and the
exams list still needs crawl navigation in Filipino).

## Visual / parity defects — FIXED in Wave 3 integration (screenshot confirmation pending CI artifact)

All eleven defects below were fixed during integration (localized
labels EN/FIL, focus Resume wired through engine/controller,
Show-hint reveal, Unblock control, Previous/Next descriptions,
flag chip text instead of the ⚑ glyph); instrumentation tests were
updated to the new labels. Item 12 remains screenshot-verification
only.

Compared against the web audit (`knowly-android-plan/parity/
UI-PARITY-AUDIT.md`, `SCREENSHOT-COMPARISON-MANIFEST.md`) and current
tokens: Bound Edition palette, dark surfaces, paper-always-light and
brand blocks are already in `Tokens.kt`, so the pre-reskin audit
findings do not repeat. Defects found while writing tests (all eleven fixed; SS-D3 residual — raw wire answers in sitting/drill/Reader feedback+review — fixed 2026-12-25 with localized display answers):

1. **SS-D1** Study Systems hard-coded English KPI labels `"Level"`,
   `"XP"`, `"Streak"` (`Screens.kt:119,459-462`) — Filipino UI mixes
   English.
2. **SS-D2** Focus break surface has no Resume control although
   `StudyStrings.resume` exists EN/FIL (`StudyStrings.kt:34,78,123`);
   only Finish early.
3. **SS-D3** Study sitting true/false renders lowercase wire values
   `true`/`false` (QuestionInput), unlike Home/Reader localized
   True/False.
4. **SS-D4** Word-bank undo button labelled `strings.previous`
   ("Previous", `QuestionInput.kt:217`) — reads as navigation.
5. **SS-D5** Developer labels as learner copy: Question Bank type
   chips use wire names (`multiple-choice`), Card Browser flag/sort
   chips lowercase enum names (`most_lapsed`, `due_soonest`),
   Learning Path eyebrow lowercase state enum, sitting eyebrow raw
   type+difficulty wire names.
6. **SS-D6** Sitting hint always visible; no Show-hint reveal
   (Home/Reader reveal on demand) — parity inconsistency.
7. **SS-D7** Exam jump chip appends `" ⚑"` glyph; Achievements hub
   card body reuses `strings.stats` and Stats card body
   `strings.accuracy` (mismatched placeholder copy).
8. **NB-D1** Notebook page prev/next content descriptions name the
   target page (`Page 1 of N`) instead of Previous/Next — TalkBack
   action ambiguous. Stroke-width slider description hard-coded
   English `"Stroke width"` (`NotebookScreens.kt:687`).
9. **PR-D1** Print spacing slider description hard-coded English
   (`PrintStudioScreen.kt:368`); answer-lines slider has no
   description; preview prev/next descriptions name first/last page;
   paper chips uppercased wire names incl. `CUSTOM`.
10. **RD-D1** Reader assessment leave-confirm button labelled
    `"Back"`, identical to scaffold back description.
11. **SO-D1** Blocked friend row renders no Unblock control although
    the string exists; blocked state is a dead end in UI.
12. **General** Horizontal chip rows (notebook tools/templates,
    create editors) at 200% text and Filipino expansion need the CI
    screenshots to confirm no clipping/undiscoverable overflow;
    notebook row initial is white text on arbitrary colour (contrast
    to verify in frames).

## Gated / unverified (honest list)

- Live social/sync/account: gated by backend authorization/moderation
  + Fred-only Supabase items. Open-gate tests are fixture-only.
- System pickers/share/print/microphone/clipboard: present-asserted,
  not launched (in-app failure paths exercised where possible).
- Shell: bottom-bar navigation is instrumented
  (`ShellNavigationTest`, `BottomBarTest`) and the real
  `KnowlyShell` is composed end to end in
  `KnowlyShellComposeTest` over fakes; what remains unproven is
  the shell on a physical device (Infinix verdict) and with live
  auth/sync behind it.
- Import preview/confirm/replace dialogs: staged-preview seam
  built in `:feature:home` (internal-only, production passes
  null; demo/busy/picker/restored-state guards, once-only per
  ViewModel) with 5 unit + 6 instrumentation tests covering
  ack gating, replace/keep-both, blocked cancel, leave dialog
  and demo refusal without launching the system picker. The
  real picker file flow itself remains present-asserted.
- Filipino translation quality: strings exist; native review pending.
- Per-commit proof still comes from the CI emulator job and its
  screenshots artifact — see status line. A green job for an
  older commit proves nothing about a newer tree.
