# Web parity pin

> Standing rule (2026-12-22, Fred): check `FrxdWasHere/knowly` at the
> start of every Android wave. Android parity targets **merged** web
> main; open PRs are tracked, never assumed merged.

## Current pin (re-checked 2026-12-22, this wave)

- Web main: `37df68062dea77462d72c0631ca2a16c897c2d2e`.
  No open PRs at re-check. #110 (exhaustive v6 click-through +
  clipboard rejection fix) opened and merged mid-wave; backported:
  Forge copy only claims "Copied" when the clipboard write actually
  succeeds, otherwise an honest copy-failed error (web `copyText`
  contract). The click-through inventory itself is web QA process,
  no Android code equivalent. #101–#109 are all merged; this wave
  audited each one for its Android equivalent and backported what
  applied (disposition below). Nothing was built against an open PR.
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
    question key. Not present on Android (not claimed): the web
    exam-readiness planner and amend-grade SRS restoration — there
    is no Android surface for either yet.

## Android state against this pin

Implemented (local/offline): sidebar shell with Import item,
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
picker, print base settings, 6.0 compact density tokens (sidebar
248/72, gutters 16/20/24, card 16/20, PageHeader 32/28),
notebooks/media/print, study systems, EN/FIL, device erase (#101),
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

- **Live Supabase sync/social**: auth wiring is fail-closed. With no
  `SUPABASE_URL` / publishable key compiled in (the CI/default
  build), the account form stays gated and nothing is sent. Live
  proof needs Fred's config + dashboard/moderation gates, and the
  schema baseline needs his private dump.
- **Live sync**: the Keep both merge, engine conflict resolution
  (merge → CAS push → apply, fail-closed without a merger) and the
  account-page conflict UI are implemented and unit/UI-tested with
  fakes, but the shipped gate stays closed — no live Supabase
  sync/social proof until Fred's config/dashboard/moderation
  gates clear.
- **Full 29-type unification (remaining)**: the deck question model
  still models the original nine types natively (exam-grade lives
  in the preserved side channel). Editors now cover every
  container: deck, module checkpoint, and lesson checkpoint pools
  add/edit/delete/reorder exam-grade questions (type + shared
  fields, structured payload preserved verbatim, strict-validated
  on save; checkpoint blocks can reference them and they sit
  inline), and preserved assessment questions are
  editable/deletable (new assessment exam-grade questions are not
  authored there, but assessments now sit their preserved pool
  directly — weighted marks, partial credit, post-submit self-mark
  for written items — as well as through build-from-course exams). Removed lessons/assessments
  clear their pools on course save; a recovered draft that never
  loaded a stored pool cannot clear it. Deck exam-grade questions
  join Daily Review queues/counts under the shared new-card cap,
  and checkpoint exam-grade answers commit SRS in both courses
  and modules (module SRS round-trips as the additive
  `moduleProgress.srs` backup field; web has no such field yet).
- Signed release keystore, Infinix physical-device verdict
  (lag/punch-hole), TalkBack/200%-text/printer/stylus proof,
  Filipino native-speaker review.

## Estimate (2026-12-22, after #101–#109 wave)

Rough, split by what is actually proven — implemented ≠ tested ≠
device-verified:

| Area | Implemented | Tested (unit/CI emulator) | Unverified |
|---|---|---|---|
| Local/offline features | ~90% | ~80% | device/perf proof |
| UI/design parity | ~78% | ~63% | Fred phone verdict |
| Performance | ~66% | ~56% | Infinix frame proof |
| Account/sync/social | ~45% | ~30% | live Supabase proof |
| Release readiness | ~60% | ~55% | signing keystore |

Overall ~78% to true full parity after the planner/amend/
unification + Daily Review/editor/checkpoint-SRS slices and the
course/module checkpoint exam-grade editors. The remainder is
mostly live backend proof, device proof, and final polish —
not missing core screens.
