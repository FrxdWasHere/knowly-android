# Web parity pin

> Standing rule (2026-12-22, Fred): check `FrxdWasHere/knowly` at the
> start of every Android wave. Android parity targets **merged** web
> main; open PRs are tracked, never assumed merged.

## Current pin (checked 2026-12-22)

- Web main: `285405b4b8186925cf914729a30560439e72cfe3` (Knowly 6.0.0,
  PR #100). Unchanged since the previous audit.
- Merged since the old `e12f1dc` (5.3.0) pin: #94 Proper Exams +
  20 exam-grade question types (29 total), #95 `paperFingerprint`
  attempt binding, #96 print shared base layer, #97 library
  multi-select + `knowly-selection-export`, #98 Prompt Forge shared
  brief + source picker, #99 6.0 compact density, #100 CI lint gate.
- Open, **not** in main — do not build against these until merged:
  - #101 `1cee6cc` — P1 data integrity (erase resurrection, cross-tab
    autosave, storage split-brain, Supabase schema snapshot).
    Mergeable/unstable, base `50521b5`.
  - #102 `8979fdc` — print geometry/DOCX/clipping. **Dirty/conflicting**
    against main, base `50521b5`; needs rebase first.
  - #103 `9633049` — Wave D perf/arch (shell-only precache, context
    split, bounded tags, density remainder, DESIGN 6.0).
    Mergeable/unstable, base `285405b`.
  - #104 `ad21662` — Wave C functional (review double-fire,
    param-change stale state, click-through fixes). Mergeable/clean,
    base `285405b`. Android note: the review double-fire class is
    worth re-checking in the Android sitting controller when this
    merges; not ported pre-merge.
  - #105 `b97d6c1` — PR #95 architecture residue: a later Keep both
    must not undo a completed attempt transfer. Mergeable/clean,
    base `285405b`. Android note: keep-both divergent-paper copying
    lands with sync carriage; this rule is part of that spec.

## Android state against this pin

Implemented (local/offline): sidebar shell with Import item,
login-first entry (login → onboarding for new/local, straight to
dashboard for existing), Proper Exams (29-type model/grading/import/
sitting, fingerprint-bound attempts, best-score revision rule),
library multi-select + selection-export import, Prompt Forge shared
brief + source picker, print base settings, 6.0 compact density
tokens (sidebar 248/72, gutters 16/20/24, card 16/20, PageHeader
32/28), notebooks/media/print, study systems, EN/FIL.

Not implemented / not proven — never faked:

- **Live Supabase sync/social**: auth wiring is fail-closed. With no
  `SUPABASE_URL` / publishable key compiled in (the CI/default
  build), the account form stays gated and nothing is sent. Live
  proof needs Fred's config + dashboard/moderation gates.
- **Backup/sync carriage of exams + attempts**, including keep-both
  divergent-paper copying by fingerprint (web #95, plus #105's
  no-undo-transfer rule once merged). A backup restore does not
  delete stored papers.
- **20 exam types across the app**: decks/courses/checkpoints still
  model the original nine question types on Android.
- Exam Print studio + Forge exam preset UI; build-from-deck entry.
- Signed release keystore, Infinix physical-device verdict
  (lag/punch-hole), TalkBack/200%-text/printer/stylus proof,
  Filipino native-speaker review.

## Estimate (2026-12-22)

Rough, split by what is actually proven — implemented ≠ tested ≠
device-verified:

| Area | Implemented | Tested (unit/CI emulator) | Unverified |
|---|---|---|---|
| Local/offline features | ~85% | ~75% | device/perf proof |
| UI/design parity | ~75% | ~60% | Fred phone verdict |
| Performance | ~65% | ~55% | Infinix frame proof |
| Account/sync/social | ~40% | ~25% | live Supabase proof |
| Release readiness | ~60% | ~55% | signing keystore |

Overall ~68% to true full parity. The remainder is mostly live
backend, device proof, backup/sync carriage, and final polish —
not missing core screens.
