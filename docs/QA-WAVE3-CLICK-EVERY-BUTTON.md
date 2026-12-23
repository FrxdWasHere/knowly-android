# Wave 3 QA — Click Every Button + Screenshot Parity

Status: **implemented and wired into CI** (updated 2026-12-23).
The suites and crawl below were authored 2026-12-20; since then
the CI API 26 emulator job runs all eight modules'
`connectedDebugAndroidTest` tasks (`:app` plus the seven
features) plus the crawl, behind an instrumentation-coverage
gate (`scripts/qa/check_instrumentation_coverage.py`: 184
`@Test`s, every androidTest module compiled and run). The
matrix below is the Wave 3 record with current per-suite counts;
newer coverage (shell/sidebar navigation, login-first entry,
exam paper editor) lives in `:app` and feature suites named in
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
| Home/Review/Library | `HomeQaTest` (16): start review, deck rows, all 7 feature entries, exit demo, search clear/error-retry/question hit | home/review/library light, dark, Potato, 200% |
| Deck detail | study, favourite, print, suspend, note dialog cancel/save, export review cancel/confirm, back, loading/error-retry/not-found, demo gates | deck-detail light |
| More | all theme + language choices, exit demo, import/export entry, feature entries (existing: Potato switch, About sheet) | more light/dark/Potato/Filipino/200% |
| Import/Export | demo gate + back; local idle, prepare-backup review, save/share present-gated | import-export demo gate |
| Study chrome | hint reveal, bookmark, suspend, skip, leave dialog stay/confirm, summary Done (existing: all 9 Check types correct+wrong, review grading, persist failure) | smoke: question + feedback |
| Reader | `ReaderQaTest` (18): library tabs/search, course favourite/export/delete-cancel/linked deck, lesson checkpoint/bookmark/notes/complete/prev-next, module, cheat-sheet filter/export/delete, assessment start/nav/submit/retake/leave, all 9 checkpoint Check types, block-choice | reader + cheat-sheets light |
| Create | `CreateQaTest` (9): hub entries + back, deck/module/course/cheat-sheet/exam-paper editors, all 9 deck question-type chips (exam-grade payload editing for all 29 types is unit-tested in `ExamPaperTest`/`ExamSectionMoveTest`), Forge artifact/language/difficulty/type/switch/form/copy + gated share/pick/paste, goals + journal CRUD dialogs | create hub, each editor, Forge light |
| Study Systems | `StudySystemsQaTest` (31): all 13 hub surfaces, empty state, leeches/weak-spots/tags/question-bank search+chips/card-browser chips/repair/learning-path/achievements/stats, sitting Check all 9 types, exam draft/flag/jump/submit/results/review, focus break, arena | hub + every surface, Stats + Question bank light |
| Notebooks | `NotebooksQaTest` (8): library search, create dialog all 8 templates + colour, row favourite/rename/duplicate/export/delete, editor all tools/eraser modes/shape kinds/colours/slider/undo-redo/pages/sections/element dialogs, back | library + create dialog light |
| Print | `PrintQaTest` (5): every paper size incl. CUSTOM, orientation/columns/font/typeface/margins, spacing slider, style/footer/numbering/option-case, answer lines, all 5 switches both ways, preview paging/back; Print/Save/Share gated (share failure path exercised) | print light + dark (paper-light proof) |
| Social/Account (gated) | `SocialQaTest` (9) + `SocialScreensTest` (8) + `LoginScreensTest` (14, login-first entry): gated/demo honesty, open-gate fixture only — every tab, friend accept/decline/block dialog/report dialog (8 reasons + details), chat row, room join form, duels/leagues/activity, all 7 privacy switches, sign-out ×2, sync-conflict all 3 choices. **No live backend proof; gate stays closed in app.** | account + social gated light/dark |

New tests in Wave 3: **89** (StudySystems 31, Reader 18, Home 13,
Create 8, Notebooks 8, Social 7, Print 4), for 137 across 7
feature modules at the time. Current total (recounted
2026-12-23): **184** `@Test`s in 18 files across 8 modules
including `:app` (`ShellNavigationTest` 8, `SidebarTest` 3,
`OnboardingScreensTest` 3), with Home/Create/Print/Social
suites grown as shown above. The matrix rows plus `:app`
account for 132; the remaining 52 are `StudySessionScreenTest`
28, `ReskinScreensTest` 14, `CreateRouteTest` 4,
`BlockRendererTest` 3, `CountdownTickRecompositionTest` 2, and
`ExamPaperQaTest` 1 (132 + 52 = 184). Notebooks/Print gained test-only
Compose ui-test dependencies in Wave 3; later waves added
testTags where semantics were ambiguous (sidebar, login).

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
findings do not repeat. Remaining defects found while writing tests:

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
- Shell (`KnowlyShell` private): sidebar/navigation behaviour is
  instrumented (`ShellNavigationTest`, `SidebarTest`); composing
  the shell itself still is not.
- Import preview/confirm/replace dialogs: need staged-preview seam or
  real file flow; idle/demo/prepare-backup covered, preview states
  remain crawl/unit territory.
- Filipino translation quality: strings exist; native review pending.
- Per-commit proof still comes from the CI emulator job and its
  screenshots artifact — see status line. A green job for an
  older commit proves nothing about a newer tree.
