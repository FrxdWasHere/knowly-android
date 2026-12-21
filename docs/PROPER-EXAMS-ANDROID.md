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

## Still open (not faked)

1. **Backup/sync carriage**: exams + attempts are not yet in the
   backup envelope or cloud sync; a backup restore does not delete
   stored papers. Keep-both divergent-paper copying (web PR #95 sync
   behaviour, plus open PR #105's no-undo-transfer rule once merged)
   lands with sync carriage. What is done: the 32-hex fingerprint
   allowlist is enforced at every Android boundary (malformed stamps
   read/write as legacy-null, non-finite marks sanitise), and
   recording an unstamped attempt stamps it with the stored paper's
   fingerprint.
2. **Across-app types**: web made the 20 types work in decks, courses,
   checkpoints, quiz engine, editors and print. Android deck
   `QuestionType` is still the original nine; unifying `Question`
   onto the exam payload shape is a coordinated follow-up.
3. **Print/Forge presets**: Exam Print studio (35 themes, answer-key
   toggle) and Prompt Forge exam preset/buttons are not wired; theme
   ids round-trip through import/export. Build-from-deck/course/module
   (`buildExamFromQuestions`) exists but has no UI entry yet.

## Verification

Unit tests: `core/model` ExamTest, `core/contracts` ExamImportTest
(all-20-types paper, round-trip, rejection rules) + ExamDispatchTest
(dispatch vs cheat sheet, wrapper, stored re-read), `core/domain`
ExamGradingTest (web parity vectors), `feature/study-systems`
ExamSittingTest, `data/library` ProperExamMappingTest (entity/attempt
round-trip, additive migration), plus `ExamPaperQaTest` (Compose,
androidTest).
