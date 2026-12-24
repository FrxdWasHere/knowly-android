# Heterogeneous drill sitting — design

Date: 2026-12-24. Web re-check first (Fred's standing rule):
`FrxdWasHere/knowly` main still `654b6e9` (merged through PR #124),
no open PRs — nothing to backport this wave.

## Problem

Every queue/selection surface now spans the whole deck pool
(native nine types + preserved exam-grade twenty types): hub/stats
counts, Question Bank, Card Browser, Tag Explorer, Leeches, Weak
Spots, Repair, Cram/Arena/Focus previews, Learning Path, exam
assembly. But the drill sitting itself (`SittingState`, queue of
native `StudyCard`) grades native cards only, so:

- Repair / Leeches Start carries the native subset, hides when the
  queue is exam-grade-only;
- Weak Spots / Tag rows that are exam-grade-only are inert;
- Learning Path nodes that are exam-grade-only are inert.

The learner sees the exam-grade card counted, ranked and previewed,
then cannot drill it where it surfaced. It only sits through deck
practice / Daily Review papers.

## Decision: a drill engine over `QuestionBankEntry`, not a widened `QuestionType`

`docs/QUESTION-TYPE-UNIFICATION.md` already ruled against widening
`QuestionType` to 29 (every exhaustive `when` breaks at once).
`QuestionBankEntry` is already the heterogeneous unit: exactly one
of `nativeCard` / `examQuestion`, SRS/flags joined by question id,
stable cross-deck key. The drill sitting queues entries.

Scope: the **drill** surfaces — Repair queue, Leeches, Weak
Spots (concept), Tag Explorer, Learning Path node (REPAIR
semantics: immediate feedback, SRS graded) — and, since the
follow-up slice, the Exam / Cram / Arena / Focus mode sittings
over the same engine and grading/commit core (mode rules below).

## Semantics (no new rules invented)

- **Grading.** Native: core `grade()` (binary). Exam-grade: core
  `gradeExamQuestionFraction()` — partial credit per part, exactly
  as Proper Exam papers and deck practice grade it.
- **Correct / SRS threshold.** Mirrors deck practice commit:
  auto-graded counts correct only at full marks (fraction ≥ 0.999,
  the paper `item.correct` rule); self-marked counts correct at
  ≥ half marks. SRS grade is GOOD/AGAIN from that verdict, so a
  partly-correct structured answer still schedules as a miss while
  the feedback shows the earned fraction honestly.
- **Self-marked types** (essay, short-response, practical-task,
  … per `ExamQuestion.isSelfMarked`) never auto-pass: Check moves
  to a SELF_MARK phase showing answer key + rubric, learner picks
  Got it / Partly / Missed it (1 / 0.5 / 0), same as
  `ExamQuestionPractice`.
- **Skip** = blank, no SRS, no XP (web #109), from ANSWERING.
- **XP.** Native: `xpForAnswer` with the running combo, as the
  native sitting. Exam-grade: `xpForAnswer(correct, difficulty,
  combo = 0)` because `commitExamGradeAnswer` in the data layer
  recomputes XP that way — the drill must promise exactly what the
  commit awards, never combo XP it cannot pay. Combo still counts
  consecutive correct across both pools for display/best-combo.
- **Idempotency.** First-attempt event id
  `sessionId:deckId:questionId:first`, same shape as the native
  sitting; commit is replay-safe in the data layer for both pools
  (`commitAnswer` / `commitExamGradeAnswer` key on event id).
  Double-tap / replayed event ids are no-ops in the engine.
- **Suspended** entries never enter a drill queue (leeches list
  suspended, drill excludes them — unchanged rule).
- **Snapshot / restore.** Identity + progress only, never question
  bodies; restore re-joins against the live pool entries, dropped
  cards re-base the index. Stored under a `drill` prefix in the
  existing snapshot slot, so an interrupted native sitting and an
  interrupted drill can never be mistaken for each other; starting
  either replaces the other (one sitting at a time, as today).
  A SELF_MARK phase restores with its pending given answer.
- **Commit.** On completion, each first attempt commits through
  its pool's existing path, then `finishSession` (REVIEW) with the
  heterogeneous totals. Demo profile: data layer already refuses
  exam-grade commits and native demo commits behave as today.

## UI

One question in focus, Paper & Ink, spacious layout like the
native sitting: eyebrow (deck · type · difficulty), prompt, hint
on demand, input, pinned Check/Skip bar, feedback card (live
region), Next. Native input is the existing nine-type
`QuestionInput` over core `present()` (seeded shuffle, never
authored order); exam-grade input is the existing 29-type
`ExamQuestionInput` over a single-question `ExamSittingState`
presentation (seeded shuffles, same as deck practice). Results
show correct/total, accuracy (full-marks correct over total),
XP, and a per-question review list with fraction for partials.

EN/FIL: `StudyStrings` + `ExamPracticeStrings`/`ExamPaperStrings`
catalogues, no new resource strings.

## Mode sittings (follow-up slice, 2026-12-24)

- **Exam:** drafts (native codec / exam given) recorded on
  change, flag + jump/prev/next, deadline auto-submits,
  unanswered = skipped, submit grades in paper order then parks
  self-marked exam-grade items for honest marking (never
  auto-pass). No SRS movement for either pool.
- **Cram:** immediate feedback, misses re-queue bounded at 3
  presentations; repeats are history-only (no XP/SRS/combo),
  totals count distinct entries. No SRS movement.
- **Arena:** 30s per-question clock (timeout = miss + lost
  life, self-mark phase pauses the clock), 3 lives, combo score
  as the native sitting. SRS graded.
- **Focus:** pomodoro work/break over the due-first pool queue;
  answering blocked on break, resume early, work total recorded.
  SRS graded.
- Commit follows the mode: session mode, exam-attempt record,
  focus block; `commitExamGradeAnswer(scheduleSrs=false)` records
  Exam/Cram exam-grade history/XP without moving SRS dates.
  Snapshot v2 (mode/drafts/flags/re-queues); v1 drills restore.

## Not in this slice

- Deck wire model unification (side channel stays).
- Live Supabase, signed release, Infinix verdict — unchanged gates.
