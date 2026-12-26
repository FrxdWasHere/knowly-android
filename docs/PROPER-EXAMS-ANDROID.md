# Proper Exams on Android

Port of web Proper Exams (PR #94, merged; PR #95 paper-bound attempts).
Persistence, import dispatch, and shell routing were wired in the
2026-12-22 integration wave (see below).

## What exists

- **Model** (`core/model/.../Exam.kt`): `Exam`, `ExamSection`,
  `ExamQuestion` with all 29 question types (original nine + the twenty
  exam-grade types), stimulus table/chart, numeric, rubric, parts, grid,
  checklist, tier2, points, `ExamAttempt` with `paperFingerprint`.
  Fingerprint is byte-compatible with web `examPaperFingerprint`
  (canonical JSON + cyrb53; verified against a Node-computed vector).
  `examBestPercentage` counts only attempts for the current paper
  revision; legacy unstamped attempts keep counting (PR #95 rule).
- **Grading** (`core/domain/.../ExamGrading.kt`): port of web
  `gradeQuestionFraction`/`checkAnswer` + compound-answer codec.
  Partial credit (parts, cloze, matching, ordering, word-bank,
  diagram), Kendall ranking, confidence weighting, grid/multiple-select
  wrong-pick penalties, computation tolerance, sentence-correction diff
  rule, decimal-point-preserving normalizer. Self-marked types
  (short-response, essay, practical checklist, flashcard) never
  auto-pass. `gradeExam` binds the attempt to the paper fingerprint;
  `regradeExamAttempt` refuses a changed paper.
- **Import/export** (`core/contracts/.../ExamImport.kt`):
  `ExamImportParser` — strict allowlists, recursive null hunt, duplicate
  keys, per-type payload rules from web `schema.ts`, 50-section /
  2,000-question caps, `{exam: …}` unwrap, flat `questions[]` shorthand,
  fresh exam id on import, duplicate question ids regenerated, canonical
  answers re-derived. `ExamExport` emits the exact web wire shape with
  no JSON nulls. `ExamImportParser.looksLikeExam` distinguishes exam
  sections (`questions[]`) from cheat-sheet sections (`points[]`).
- **Sitting** (`feature/study-systems/.../ExamSitting.kt` +
  `ui/ExamPaperScreen.kt`): simulated paper — header, instructions,
  sections/stimulus, numbered items with marks, inputs for all 29 types,
  seeded answer shuffling (error-spotting/assertion order fixed), flag,
  timer with auto-submit, submit → partial-credit marking, answer key,
  rubric self-mark sliders, retake reshuffles, stale-review refusal.
  `buildExamFromQuestions` (deck/course/module pool → paper) and
  `buildSampleExam` (web sample) included. EN + FIL strings.

## Integration (wired 2026-12-22)

- **Import**: `ImportKind.EXAM` in strict/lenient dispatch — `{exam: …}`
  wrapper unwraps, `looksLikeExam` runs before the cheat-sheet
  `sections[]` branch, flat shorthand needs an exam marker. Forge
  detects/previews exams and imports through the same repository
  preview/confirm path. Import preview shows exam + question counts.
- **Persistence**: Room schema v6 (additive migration 5→6, no drops):
  `proper_exam` + `proper_exam_attempt`, profile-scoped ('LOCAL' |
  'DEMO') outside the generation swap, paper payload = exact web wire
  shape, attempts fingerprint-bound (repository refuses a fingerprint
  that does not match the stored paper; self-mark upserts by attempt
  id). Exam import applies inside the import transaction.
- **Shell routing**: Library → Proper Exams (`ExamsKey` list with
  attempts/best-score chips, delete for local, import entry) →
  `ExamPaperKey` sitting host with 1s tick, attempt persistence on
  submit and on self-mark, retake reshuffles. Demo is seeded with the
  sample paper once and can sit it; demo never imports/exports/deletes.
- **Export**: single-paper export in the exact web wire shape
  (`KnowlyRepository.exportExam`); local only.

## Carriage + presets (2026-12-22 wave)

- **Backup carriage**: `state.exams` / `state.examAttempts`
  (web AppState v10) are modelled fields. Backup export overlays
  the Room rows (state version 10, preserved-stamp side channel
  regenerated, stale `state:exams` blobs suppressed); restore
  replaces papers + attempts whole inside the restore transaction
  (absent/pre-v10 section = empty, whole-library semantics), with
  the pre-restore set captured in the external recovery snapshot so
  generation restore reverts papers too. Preview/outcome/export
  counts surface papers and attempts.
- **Sync Keep both**: `mergeKeepBothSnapshots` /
  `mergeKeepBothExams` (data/library backup) implement web
  `mergeConflictSnapshots` for decks + exams: unseen papers copy
  as-is, divergent same-id papers copy only when unseen attempts
  belong to their revision, each attempt placed by its paper
  stamp, and an earlier transfer is never undone (the web
  PR #105 rule, since merged; implemented Android-side because
  carriage lands with it). `SyncEngine.resolveConflict(KEEP_BOTH)` merges
  through an injected merger, pushes the merge bound to the
  fetched revision, and only then applies it locally (lost CAS /
  stale seen revision re-conflicts, local untouched; no merger =
  fail closed). The account page shows the conflict choices only
  when the sync gate is open; the shipped gate stays closed, so
  there is still no live Supabase proof and none is claimed.
- **Exam-grade questions across decks/courses**: deck and
  checkpoint/assessment questions of the 20 exam-grade types are
  preserved verbatim in the web
  `__knowlyPreservedExamQuestions` side channel on backup restore
  instead of dropped, and round-trip on export. They now sit:
  reader checkpoints render them inline (`ExamQuestionPractice`,
  same 29-type input/grading, partial credit, self-mark types
  reveal key/rubric and never auto-pass, checkpoint stat/SRS at
  fraction ≥ 0.5), deck detail opens an ephemeral exam-grade
  practice paper (graded in place, no paper/attempt saved), and
  build-from-deck/course/module pools include them. Unifying deck
  `QuestionType` onto the 29-type payload (editors, SRS/stats as
  first-class cards) remains the coordinated follow-up.
- **Exam Print**: Print studio `proper-exam` kind (picker + Exams
  list Print action): sections/stimulus/table/chart, marks,
  seeded option shuffling (error-spotting/assertion fixed),
  answer lines by type, separate answer-key page behind the
  existing toggle. All 35 doc themes render (studio picker,
  preview, PDF, DOCX) on light paper with dark ink — chalkboard/
  neon/terminal included; a paper's own theme applies unless the
  studio choice overrides it. Print picker groups exams under an
  Exams heading (duplicate Decks heading fixed).
- **Prompt Forge Exam preset**: Exam artifact kind with the strict
  29-type question schema; returned JSON detects/previews/imports
  through the existing exam path. Forge Exam buttons on Exams
  list rows and reader course/module screens open Forge prefilled
  (Exam kind, topic/subject, source preselected).
- **Exam paper editor** (`feature/create` `ExamPaperEditor.kt` +
  `ExamPaperMapping.kt`/`ExamPaperValidation.kt`): create/edit
  papers end-to-end from the Create hub — instructions, passing
  score, time limit, sections — with exam-grade payload editing
  for all 29 types and move-question-between-sections
  (`ExamSectionMove.kt`), saved through `repository.saveExam`,
  never the import pipeline.
- **Build from deck/course/module**: Exams list builds from a
  deck's active pool, a course (section per module: lesson
  checkpoints + quiz, final-exam section, deduped, capped) or a
  module (checkpoints), all source-stamped and pooling preserved
  exam-grade questions. Reader course/module Build exam saves the
  paper and opens the sitting.

## Still open (not faked)

1. Live Supabase sync/social proof (fail-closed; Fred dashboard /
   moderation gates). Merge, engine resolution and conflict UI
   exist behind the gate; live proof does not.
2. **Full 29-type unification (remaining)**: the deck wire model
   still models the original nine natively, with exam-grade
   questions in the preserved side channel. Everything around
   that model now treats all 29 as first-class: exam paper
   editor (payload editing, section moves), deck/module/lesson
   checkpoint and assessment editors, sitting/grading, SRS
   (deck practice, Daily Review, checkpoint commit), planner
   counts, and print. Unifying the deck model itself onto the
   29-type payload is the coordinated follow-up that remains.
3. Device proof: Infinix lag/punch-hole verdict, TalkBack,
   200% text, printer, stylus; Filipino native-speaker review;
   signed release keystore.

## Verification

Unit tests: `core/model` ExamTest, `core/contracts` ExamImportTest
(all-20-types paper, round-trip, rejection rules) + ExamDispatchTest
(dispatch vs cheat sheet, wrapper, stored re-read), `core/domain`
ExamGradingTest (web parity vectors), `feature/study-systems`
ExamSittingTest (incl. build-from-deck), `data/library`
ProperExamMappingTest + ProperExamCarriageTest (backup round-trip,
pre-v10 empty restore, preserved stamps/questions, Keep both
placement + no-undo, external snapshot), `feature/create` Forge
exam prompt test, `feature/print` ProperExamPrintTest +
PrintDocThemeTest (35 ids, light paper, PDF/DOCX theme flow),
`data/library` PreservedExamQuestionsTest, `core/sync`
SyncEngineTest Keep both merge/fail-closed/stale-revision,
reader BlockRendererTest exam-grade checkpoint, social
sync-gate/conflict UI tests, `feature/create` ExamPaperTest +
ExamSectionMoveTest (29-type payload editing, section moves),
plus `ExamPaperQaTest` (Compose, androidTest; 255 androidTest
tests total across 8 modules).
