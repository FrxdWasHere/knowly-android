# Web parity pin

> Standing rule (2026-12-22, Fred): check `FrxdWasHere/knowly` at the
> start of every Android wave. Android parity targets **merged** web
> main; open PRs are tracked, never assumed merged.

## Current pin (re-checked 2026-12-22, end of wave)

- Web main: `a77a37e292de254de381a4cbbda5073eeb6a55cd`. It moved
  during this wave from `285405b` (6.0.0, PR #100): #101, #104,
  #105 and #102 merged (in that order). This wave's Android work
  was built against `285405b`; the four merges below are the
  next wave's backport checklist, not silently assumed done.
- Merged since the old `e12f1dc` (5.3.0) pin: #94 Proper Exams +
  20 exam-grade question types (29 total), #95 `paperFingerprint`
  attempt binding, #96 print shared base layer, #97 library
  multi-select + `knowly-selection-export`, #98 Prompt Forge shared
  brief + source picker, #99 6.0 compact density, #100 CI lint
  gate, then:
  - #101 `6889d32` — P1 data integrity (erase resurrection,
    cross-tab autosave, storage split-brain, Supabase schema
    snapshot). Android: single-device Room store has no cross-tab
    class; erase-resurrection / split-brain equivalents and the
    schema snapshot need an explicit audit next wave.
  - #104 `613faf7` — Wave C functional (review double-fire,
    param-change stale state, click-through fixes). Android:
    re-check the sitting controller for the double-fire class and
    route-param stale state next wave.
  - #105 `c2afba2` — a later Keep both must not undo a completed
    attempt transfer. Android: already implemented in the Keep
    both merge before this merged; no backport needed.
  - #102 `a77a37e` — print single-owner exam geometry, DOCX
    custom paper/margins, course clipping. Android: custom paper
    + margins already exist in print options/DOCX; exam-geometry
    ownership and course-clipping equivalents need a diff audit
    next wave.
- Open, **not** in main — do not build against these until merged:
  - #103 `74197a6` — Wave D perf/arch (shell-only precache,
    context split, bounded tags, density remainder, DESIGN 6.0).
  - #106 `645b4d3` — 6.0 second-pass audit (Supabase baseline
    prep, slider label, voice-note cleanup).
  - #107 `ac7e277` — signed-in users go straight to dashboard.
  - #108 `3dc2bf1` — PR #96/#97 follow-ups (print base sync,
    multi-select a11y/data).
  - #109 `fe44123` — Phase 11 clause pass (skips are blanks,
    streaks decay, SRS semantics).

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
notebooks/media/print, study systems, EN/FIL.

Not implemented / not proven — never faked:

- **Live Supabase sync/social**: auth wiring is fail-closed. With no
  `SUPABASE_URL` / publishable key compiled in (the CI/default
  build), the account form stays gated and nothing is sent. Live
  proof needs Fred's config + dashboard/moderation gates.
- **Live sync**: the Keep both merge, engine conflict resolution
  (merge → CAS push → apply, fail-closed without a merger) and the
  account-page conflict UI are implemented and unit/UI-tested with
  fakes, but the shipped gate stays closed — no live Supabase
  sync/social proof until Fred's config/dashboard/moderation
  gates clear.
- **Full 29-type unification**: deck/course/checkpoint models,
  editors and SRS still model the original nine types natively;
  exam-grade questions sit through the Proper Exam input
  (checkpoint inline, deck practice paper, build pools), not yet
  as first-class deck cards with SRS/stats.
- **New web merges #101/#102/#104** (above): audit/backport is
  next-wave work; not claimed done in this wave.
- Signed release keystore, Infinix physical-device verdict
  (lag/punch-hole), TalkBack/200%-text/printer/stylus proof,
  Filipino native-speaker review.

## Estimate (2026-12-22)

Rough, split by what is actually proven — implemented ≠ tested ≠
device-verified:

| Area | Implemented | Tested (unit/CI emulator) | Unverified |
|---|---|---|---|
| Local/offline features | ~88% | ~78% | device/perf proof |
| UI/design parity | ~77% | ~62% | Fred phone verdict |
| Performance | ~65% | ~55% | Infinix frame proof |
| Account/sync/social | ~45% | ~30% | live Supabase proof |
| Release readiness | ~60% | ~55% | signing keystore |

Overall ~70% to true full parity. The remainder is mostly live
backend proof, device proof, full 29-type deck unification, and
final polish — not missing core screens.
