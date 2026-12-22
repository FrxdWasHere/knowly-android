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
  stamp, and an earlier transfer is never undone (the rule in
  still-open web PR #105, implemented Android-side because carriage
  lands with it). Live Supabase sync remains fail-closed: no fake
  live proof, and the merge is not yet wired to a live conflict UI.
- **Exam-grade questions across decks/courses**: deck and
  checkpoint/assessment questions of the 20 exam-grade types are
  preserved verbatim in the web
  `__knowlyPreservedExamQuestions` side channel on backup restore
  instead of dropped, and round-trip on export. They do not sit in
  deck study / checkpoint UI yet — unifying deck `QuestionType`
  onto the 29-type payload remains the coordinated follow-up.
- **Exam Print**: Print studio `proper-exam` kind (picker + Exams
  list Print action): sections/stimulus/table/chart, marks,
  seeded option shuffling (error-spotting/assertion fixed),
  answer lines by type, separate answer-key page behind the
  existing toggle. Doc-theme (35) rendering is not wired; papers
  render in the light print palette and theme ids still
  round-trip through import/export.
- **Prompt Forge Exam preset**: Exam artifact kind with the strict
  29-type question schema; returned JSON detects/previews/imports
  through the existing exam path. Exams list links to Forge.
- **Build from deck**: Exams list builds a 20-question paper from a
  deck's active pool (`buildExamFromDeck`, source-stamped).
  Course/module build entries are not wired yet.

## Still open (not faked)

1. Live Supabase sync/social proof (fail-closed; Fred dashboard /
   moderation gates) and a live conflict-resolution UI over the
   Keep both merge.
2. **Across-app types in study UI**: deck/course/checkpoint
   sitting, quiz engine and editors still model the original nine;
   exam-grade questions are preserved, not yet sit-able there.
3. Exam Print doc themes (35), Forge course/module Exam buttons,
   build-from-course/module entries.

## Verification

Unit tests: `core/model` ExamTest, `core/contracts` ExamImportTest
(all-20-types paper, round-trip, rejection rules) + ExamDispatchTest
(dispatch vs cheat sheet, wrapper, stored re-read), `core/domain`
ExamGradingTest (web parity vectors), `feature/study-systems`
ExamSittingTest (incl. build-from-deck), `data/library`
ProperExamMappingTest + ProperExamCarriageTest (backup round-trip,
pre-v10 empty restore, preserved stamps/questions, Keep both
placement + no-undo, external snapshot), `feature/create` Forge
exam prompt test, `feature/print` ProperExamPrintTest, plus
`ExamPaperQaTest` (Compose, androidTest).
