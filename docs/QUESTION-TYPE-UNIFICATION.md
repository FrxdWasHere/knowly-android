# QuestionType unification — assessment

Date: 2026-12-23. Base: `fa8d75d`.

## Current state

Two enums, deliberately split (see `Exam.kt` header):

- `QuestionType` (`core/model/.../QuestionType.kt`) — the 9 deck-native
  types. Recounted 2026-12-23 at `aedb31b`: standalone
  `QuestionType` (excluding `ExamQuestionType`) appears in 66
  Kotlin files (32 main, 27 unit-test, 7 androidTest) with 423
  `QuestionType.` mentions; dozens of exhaustive `when`s across
  study, library, reader, print, create.
- `ExamQuestionType` (`core/model/.../Exam.kt`) — all 29 types (9 native
  + 20 exam-grade), with label, `autoGraded`, `examGrade` metadata.
- Exam-grade items inside decks/modules/courses travel a preserved
  side-channel (preserved entries), already counted in deck detail,
  stats, achievements, Forge preview, search, print interleaving, and
  checkpoint pools (commits `6312c86`…`fa8d75d`).

## Verdict: do not widen `QuestionType` now

Widening to 29 entries breaks every exhaustive `when` at once and forces
each site to invent behaviour for types it cannot render or grade (essay
in a flashcard SRS queue, practical-task in cram mode…). That is a
multi-wave refactor touching study grading, SRS, print, editors, and
import — high regression risk for no user-visible gain today, since the
side-channel already preserves, counts, searches, and prints these
items. The cost is real; the benefit is only code tidiness.

## Safe step taken: `QuestionTypeRegistry`

`core/model/.../QuestionTypeRegistry.kt` — one lookup over all 29 wire
names giving native type (nullable), exam type, exam-grade/auto-graded/
self-marked flags, and EN/FIL labels. No existing call site changed.

Concrete gap it closes: label maps elsewhere (e.g. `StudyStrings`
EN/FIL `typeLabels`) cover only the 9 native types, so exam-grade wire
names fall back to raw strings like `diagram-labelling`. The registry
carries EN/FIL labels for all 29 (FIL parity enforced by test), ready
for those maps to delegate to.

Tests: `QuestionTypeRegistryTest` — 29 unique wires, 9 native / 20
exam-grade split, native↔exam bijection, unknown wire → null,
self-marked set equals `ExamQuestion.isSelfMarked` rule for every type,
EN/FIL labels non-blank for all 29.

## Deck-wire route slice (2026-12-24)

`DeckWireRoute` (NATIVE / PRESERVED_EXAM_GRADE) +
`QuestionTypeRegistry.routeForWireName` is now the one
classification every deck-wire reader uses: strict import,
backup repair, and structured mapping route preserved
exam-grade entries through it instead of re-deriving
`ExamQuestionType.fromWireName(...).examGrade` per surface
(unknown wire names route nowhere — reject/repair, never
guess). The Print Studio flashcard type filter, previously
native-nine only (a set filter excluded the whole preserved
pool and no exam-grade type could be selected), now spans
all 29 wire types: `PrintOptions.flashcardTypeFilter` is an
`ExamQuestionType`, persisted as the same wire name (legacy
native saves load unchanged, exam-grade wire names now
round-trip, unknown still falls back to All), native pool
matching compares wire names, the preserved pool matches by
type, and the studio chips list the native nine (resource
labels) plus the twenty exam-grade types (registry EN/FIL
labels). Web re-check 2026-12-24: main still `654b6e9`
(merged through #124), no open PRs — nothing to backport.

## Migration path (when unification is worth it)

1. Point label/metadata lookups at the registry (StudyStrings,
   QuestionEditor, Forge) — behaviour-preserving. (Done:
   StudyStrings, QuestionEditor, ExamPaperScreen, and Print
   Studio chips delegate. Forge preview counts already spanned
   the preserved pool for deck/module/course — question count
   and per-type breakdown sum native + preserved, staged import
   preview likewise — but the breakdown labels were native-only,
   collapsing every exam-grade type to the generic "Question"
   line; `questionTypeLabel` now delegates exam-grade wires to
   the registry EN/FIL labels, native resource labels and the
   unknown-wire fallback unchanged. Web re-check 2026-12-24:
   main still `1f31f7c`, no open PRs.)
2. Introduce rendering/grading capability flags per surface in the
   registry (study, SRS, print, editor) instead of exhaustive `when`s.
   (Done: `QuestionSurface` + `QuestionTypeInfo.capabilities` /
   `supports` / `QuestionTypeRegistry.typesFor`. All 29 types
   flag deck study, exam sitting, print, exam-paper editor,
   Forge preview, and Forge exam prompt; the splits are the
   pool editors (native nine vs exam-grade twenty) and the
   Forge deck prompt (native nine). `EXAM_GRADE_TYPE_WIRES` now
   derives from the flags instead of a hand-kept list, same
   wires in the same registry order.)
3. Only then widen `QuestionType`, converting `when`s surface by
   surface behind those flags, with the preserved side-channel kept
   until import/export round-trip tests cover all 29 in decks.
   (Gate covered 2026-12-24: `AllTypesDeckRoundTripTest` builds one
   deck with all 29 types interleaved at authored positions and
   round-trips it through strict import → staging → strict deck
   export → re-import (same deck id, authored order/ids/types and
   structured payloads intact, position mirror never leaked) and
   through backup export → re-import (native rows plus preserved
   entries with ids/types/positions/payloads intact). Web re-check
   2026-12-24: main still `1f31f7c`, no open PRs.
   Step-3 surface conversion started 2026-12-24 (editor + Forge
   surfaces, behaviour-preserving): the native pool editor's type
   list, the paper editor's all-29 list, and both Forge prompt
   type unions (deck native-nine, exam all-29) now derive from
   the registry capability flags instead of hardcoded wire lists,
   with exact contents/order pinned by
   `UnificationStep3SurfaceTest`.
   Study/print surfaces converted 2026-12-25 (behaviour-
   preserving): StudyStrings EN/FIL native type-label maps
   (keys/order from DECK_STUDY flags + native route; EN
   sentence-case labels ride as overrides keyed by native type,
   FIL labels from the registry), Question Bank type-filter
   chips (native-route always, preserved-route when present),
   deck→exam type mapping and the preserved exam-grade pool
   filter in ExamSitting (EXAM_SITTING flag + preserved route,
   replacing `type.examGrade` re-derivation), Print Studio
   flashcard type-filter chips (PRINT flags split by route;
   native resource labels keyed by native type, exam-grade
   registry labels), and the persisted print type-filter parse
   (PRINT capability gate). Contents/labels/order pinned by
   `UnificationStep3StudySurfaceTest` and
   `PrintTypeFilterSurfaceTest`. Reader audited the same day:
   it has no type list/label surface — checkpoint labels already
   span the preserved pool, and what remains is per-type
   rendering/grading `when`s (QuestionView, ReaderLogic), which
   stay exhaustive until the enum itself widens; same for the
   study/print rendering `when`s (QuestionInput, ExamPaperScreen,
   PrintDocumentBuilders). Remaining surfaces convert the same
   way before the enum itself widens; widening remains a
   deliberate multi-wave refactor, not started.)

Deck-wire step 2026-12-25: `DeckQuestion` (core:model) is the
unified 29-type domain accessor over native `Question` +
preserved `ExamQuestion` (identity pass-through for preserved,
never coerced), and `DeckWirePool` is the single deck-wire pool
serializer for deck + structured export (authored-position
interleave, mirror strip, id-collision suffix avoiding native
and preserved ids — fixing a structured-export duplicate-id
bug). Storage split and `QuestionType` widening remain.

Pool-merge step 2026-12-25: `mergeAuthoredPool` /
`deckQuestionPool` (core:model) is the one authored-order merge
for split pools (positioned interleave, legacy append, clamped,
duplicate positions keep input order); deck-wire export's
`interleaveByAuthoredPosition` now delegates to it instead of
carrying its own copy. Storage split and `QuestionType`
widening remain the deliberate later steps.

Question-Bank step 2026-12-25: the bank / Card Browser cluster
(`feature/study-systems/.../QuestionBank.kt`) no longer carries
per-pool copies of entry construction, per-card state join, or
search-haystack building. Both halves build one row through
`DeckQuestion` (wire type, difficulty, prompt, concept, tags off
the shared shape; SRS/bookmark/suspend/mastered/note join by
question id from the deck, identical for both pools), and
`QuestionBankEntry.deckQuestion` exposes the unified accessor
with `examGrade` derived from its route. Behaviour preserved:
deck-grouped native-then-preserved order, de-duplication and
native-id collision rules, and each pool's exact haystack field
set (native option/item text stays unsearchable; preserved
structured payloads stay searchable — the payload tail is gated
on the preserved route). A native-typed preserved ref now drops
here exactly as it drops from `deckQuestionPool` (the
side-channel only ever carries exam-grade types; import routes
by wire name), instead of being listed as a coerced bank row.
Routing the native half through the accessor also exposed a
latent `DeckQuestion` bug: nullable shared fields
(explanation / incorrectExplanation / concept / hint / tutor)
used `native?.x ?: preserved!!.x`, so a native question with a
null field fell through into the absent preserved half and
crashed; they now branch on which half is present, pinned by
`DeckQuestionTest.nullNullableFieldsReadAsNullOnBothHalves`.
Storage split and `QuestionType` widening remain the deliberate
later steps.

Print-merge step 2026-12-25: Print Studio's builders carried the
last private copy of the authored-pool interleave, and it had
drifted — duplicate authored positions inserted at the same index
and printed in reverse pool order, while export
(`mergeAuthoredPool`) keeps pool order. `interleaveAuthored` in
`PrintDocumentBuilders` now delegates to `mergeAuthoredPool`
(deck, assessment, module/course and deck-as-exam print all flow
through it), pinned by
`DeckExamGradePrintTest.duplicateAuthoredPositionsKeepPoolOrder`.
Storage split and `QuestionType` widening remain.

Deck-questions read-seam step 2026-12-25: `KnowlyRepository
.deckQuestions(profile, deckId)` is the one read for a deck's
unified pool (null = no such deck, empty = existing empty deck,
authored-order `DeckQuestion` list otherwise). Room reads the
generation pointer, deck row, native question rows, and the
preserved blob in a single transaction (`readDeckSnapshot`,
shared with `deck()`; the blob parse stays after the
transaction, cached by blob text) and assembles via
`assembleDeckQuestions` (this deck's `deck`-container entries
only, `deckQuestionPool` interleave) — replacing the hand-composed
`deck()` + `preservedExamQuestions()` pair whose two reads could
skew across a concurrent import/editor save. The interface
default composes those reads for test doubles; Room overrides.
`observeDeck` moved from a four-flow `combine` (transient mixed
emissions when questions and blob change together) to the
`observeLibrary` pattern: table invalidation
(decks/questions/srs_cards/opaque_blobs) + one-transaction
snapshot + `distinctUntilChanged`. `preservedExamQuestions` /
`preservedExamQuestionsInContainers` now read pointer + blob in
one transaction too. Callers still composing the pair by hand
(exam-from-deck, hub, study-systems load, create draft, print)
can migrate to the seam where they need only the pool; those
needing deck metadata/card state/raw preserved JSON keep their
reads until a wider snapshot seam is worth it. Storage split
(P3 shadow rows) and `QuestionType` widening remain.

Wider/batch seam step 2026-12-25: `deckPool()` (deck + card
state + unified pool + verbatim raw preserved entries, one
snapshot) and `deckPools()` (batch form; Room reads deck rows,
native questions, card rows, and the preserved blob in one
transaction with generation-wide DAO reads, blob parsed once)
close the remaining hand-composed deck-pool reads. Editor
draft, Forge deck source, print deck/save-to-shelf, and
exam-from-deck use the wider seam; mastered-deck count,
bookmarks hub, and study-systems library load use the batch
seam. Storage split (P3 shadow rows) and `QuestionType`
widening remain the deliberate later steps.

Storage-split step (P3 shadow rows) 2026-12-26: DB v6→v7 adds
`preserved_exam_question_shadows`, one derived row per entry of
the preserved blob (`state:__knowlyPreservedExamQuestions`),
generation-scoped, keyed by (generation_id, entry_index) with
container kind/id, question id, wire type, authored position,
and the raw entry JSON verbatim. The mirror is as-stored, not
normalized: malformed, duplicate-id, and blank-id entries keep
rows with null identity fields, so rows == blob entries exactly
and raw JSON in entry-index order reassembles the blob array.
The blob remains authoritative — no read path changed. Sync
lives at the one blob-write seam, the DAOs: `SettingsDao
.upsertOpaqueBlobs`/`deleteOpaqueBlob` (import apply, backup
restore, editor save, deck tools all flow through these),
`GenerationDao.copyOpaqueBlobs` (derives from the copied blob,
so a pre-v7 source generation self-heals in the candidate) /
`deleteOpaqueBlobs` (prune), and `EraseDao.deleteOpaqueBlobs`
(+ residual count) rewrite/clear shadows in the same
transaction. Migration is create-table-only; pre-v7 generations
gain rows lazily on their next preserved-blob write or
generation copy (v3 lazy-promotion shape), so an untouched
pre-v7 generation has a blob with no shadow rows until then —
harmless while reads use the blob, but the read-flip slice must
backfill (or derive-on-read) before trusting rows for such
generations. Parity pinned by `PreservedShadowRowsTest`
(derivation, import-merge/editor-save/restore transforms,
additive migration statements); the DAO transaction wiring
itself is Room-side and covered by CI compile/instrumentation,
not host tests. `QuestionType` widening remains the deliberate
later step; flipping reads to shadow rows and dropping the
blob is the step after that, once backfill is proven.

Backfill-on-read prep 2026-12-26: preserved-blob reads through
`RoomKnowlyRepository` (`readPreservedBlobJson` /
`ensurePreservedShadowsBackfilled`, covering library/deck/batch
snapshots, review queue, search, readiness, structured-library
observe + read, export input, preserved entries, and the
`preservedExamQuestions` seam) now prove or repair shadow parity
before returning the blob: `SettingsDao
.preservedBlobJsonBackfillingShadows` reads blob + rows in one
transaction and rewrites rows from the blob when
`preservedShadowRewrite` finds them missing or stale (exact
parity via `preservedShadowsInParity` — same-count drift and
identity-column drift count, stale rows beside a gone/empty
blob clear). The blob stays authoritative: returned text is the
blob as stored, never reassembled from rows, a backfill failure
never fails the read (parity stays unproven, next read retries),
and a single-slot (generation, blob) proven cache keeps the
steady state at one blob read. Write-path blob reads (editor
save, amend-answer orphan guard, flag write) and ImportApplier
candidate reads deliberately skip backfill — the DAO write seam
already syncs rows there, and a repair failure must never poison
a write transaction. Remaining gap for the flip slice: a
generation never read or written since v7 still has no rows, so
the flip must still backfill (or derive-on-read) before trusting
rows for such generations; every generation actually read since
v7 is now proven. Parity/rewrite decision pinned by
`PreservedShadowRowsTest`; DAO transaction wiring is Room-side,
covered by CI compile/instrumentation, not host tests.

Backfill-all-generations prep 2026-12-26: the remaining gap
above now has a seam, deliberately not yet wired into startup
or any read path and flipping no read —
`SettingsDao.backfillPreservedShadowsForAllGenerations` runs
the pure `preservedShadowBackfillPlan` over one snapshot
(generations table ∪ preserved blobs ∪ shadow rows, so
never-read pre-v7 generations, orphan blobs/rows with no
generations-table entry, and stale rows beside a gone blob
are all checked; no-blob/no-row generations count as checked)
and applies every rewrite in that single transaction.
Blob-authoritative (blob never written), idempotent (parity
everywhere writes nothing), and failure propagates with full
rollback — unlike backfill-on-read, a failed sweep must never
look like proof; it returns a `PreservedShadowBackfillReport`
(checked / rewritten / rows written) only on success.
Generations created after a sweep are born in parity through
the blob write/copy seams, so one successful sweep plus those
seams is the flip slice's proof; the flip must still call the
sweep (and handle its failure) before trusting rows, or
derive-on-read. Cost is a one-shot gate, not a hot path: the
sweep loads every preserved blob and shadow row at once,
bounded by retained generations. Plan coverage/idempotence/
blob-authority pinned by `PreservedShadowRowsTest`; the DAO
transaction wiring itself is Room-side, covered by CI
compile/instrumentation, not host tests. `QuestionType`
widening and the read flip + blob drop remain the deliberate
later steps.

Read-flip step 2026-12-26: preserved reads through
`RoomKnowlyRepository` (`readPreservedBlobJson` /
`flippedPreservedBlobJson`, covering library/deck/batch
snapshots, review queue, search, readiness, structured-library
observe + read, export input, preserved entries, and the
`preservedExamQuestions` seam) now return JSON reassembled
from shadow rows — but only under proof. In one transaction
`SettingsDao.preservedBlobJsonBackfillingShadows` reads blob +
rows, repairs rows from the blob when missing/stale (the
backfill-on-read decision), re-reads the stored rows after any
repair, and `preservedBlobJsonFromShadowRows` reassembles
`raw_entry_json` in entry-index order only when the rows are
in exact parity with an array blob (generation, indices,
identity columns, raw JSON). Any remaining mismatch — stale,
missing, extra, or identity-drifted rows — and any
null/blank/corrupt/non-array blob returns the blob text
exactly as stored (absent stays absent, corrupt is never
sanitized into `[]`; an actual empty array flips to `[]`),
and a transaction failure falls back to the blob text the
repository already holds, so the flip never fails a read and
never loses data. Entry-for-entry the reassembled array
equals the blob array (malformed, duplicate-id, and blank-id
entries round-trip); only text formatting compacts. Honest
limits: the blob is still dual-written and NOT dropped — it
remains the fallback authority every read proves rows
against, so each read now pays blob + rows + parity
derivation (the proven-parity cache is gone; a cached proof
would have returned unflipped blob text), and the
all-generations sweep stays unwired as the future blob-drop
gate. Write-path blob reads (editor save, amend-answer orphan
guard, flag write) and ImportApplier candidate reads still
read the blob directly, as before. Reassembly/flip decision
pinned by `PreservedShadowRowsTest`; DAO transaction wiring
is Room-side, covered by CI compile/instrumentation, not host
tests. `QuestionType` widening and the blob drop remain the
deliberate later steps.

Blob-drop gate step 2026-12-26: audit first, decision (b) —
land the gate, do NOT drop the blob. Audit of every
preserved-blob reader/writer at `594839a`: flipped reads
(library/deck/batch snapshots, review queue, search,
readiness, structured observe + read, export input,
preserved entries/`preservedExamQuestions`) prove/repair
parity and fall back to blob text on any mismatch; direct
blob readers remain on write paths (editor save via
`replacePreservedEntries`, exam-grade commit orphan guard,
flag write, ImportApplier per-container merge reads,
deck-tools merge/split staging input and whole-blob
replacement); writers all flow through the DAO seam
(`SettingsDao.upsertOpaqueBlobs`/`deleteOpaqueBlob` —
import apply, backup restore, editor save, deck tools),
generation copy derives shadows from the copied blob,
prune/erase delete blob + rows together; backup export
emits the blob under the web
`state.__knowlyPreservedExamQuestions` key (absent stays
absent, empty array stays `[]`), backup restore/KeepBoth
merge carry that state key (sync carriage is state-level,
no separate preserved-blob sync path in `data/library`);
structured containers (lesson/module/assessment) share the
same blob and flip as deck containers do; flow invalidation
still keys on `opaque_blobs` (library/deck/exam-grade-ids
invalidation tables, structured `observeOpaqueBlob`), not
the shadow table. Decisive blocker: a present
blank/corrupt/non-array blob derives zero shadow rows, so
it is in exact parity with zero rows while the blob text is
the only copy — and such blobs are deliberately preserved
(backup restore keeps a non-array value opaquely, editor
save refuses to overwrite a corrupt blob, import merge
keeps it verbatim). Dropping now would silently empty
those pools; parity is necessary, not sufficient. Also
unproven for a drop: absent-vs-empty-array presence,
export synthesis from rows (else preserved questions vanish
from backups restored into web/older clients — DB downgrade
already fails to open with no downgrade migration, so the
wire format is the downgrade surface), row-wise generation
copy, shadow-table invalidation, and the direct write-path
readers above. Never-read generations are covered by the
all-generations sweep; malformed/duplicate/blank-id entries
inside an array blob mirror as rows and round-trip.

Gate landed: `verifyPreservedBlobDropGate`
(`backup/PreservedBlobDropGate.kt`) is the pure, total,
idempotent verification over generations ∪ blobs ∪ rows —
exact parity per generation/container plus fail-closed
`UNREPRESENTABLE_BLOB` blockers, with every missing/stale/
corrupt/extra/duplicate/wrong-generation/identity-drifted
row named by generation, entry index, and container;
empty-array presence and orphan generations are surfaced,
not silently passed over, and report details carry no blob
or question content. `SettingsDao.runPreservedBlobDropGate`
is the wired seam: one transaction snapshots blobs, runs
the all-generations sweep, re-reads, verifies rows against
the pre-sweep blob snapshot, and fails if the blob moved
under it. It drops nothing, never writes the blob, returns
named blockers on failure (derived-row repairs may stand),
and propagates database failures with full rollback.
Deliberately not wired into startup/read/export (one-shot
cost, repairs are writes, and a failed gate must not block
the backup safety copy); it is the documented pre-drop
proof. A Room migration runs before any DAO exists, so the
eventual drop must be a runtime data step after an
additive schema change (or gated in the prior version),
re-verifying in the delete transaction — never an unproven
migration. Remaining before an actual drop: quarantine or
exempt unrepresentable blobs per generation, preserve or
prove-equivalent absent-vs-empty presence, synthesize the
backup state key from rows, rewire the direct write-path
readers and deck-tools staging to rows, copy shadows
row-wise, move invalidation to the shadow table, and only
then delete blob rows + dual-write behind a passing gate.
Gate behaviour pinned by `PreservedBlobDropGateTest`
(pass everywhere; missing/stale/corrupt/drifted/extra rows
fail naming their container; unrepresentable blobs fail at
zero-row parity; sweep-then-verify passes and is
idempotent; failure leaves the blob untouched). DAO wiring
is Room-side, covered by CI compile/instrumentation, not
host tests. `QuestionType` widening remains separate.

Backup-synthesis step 2026-12-26: one owed drop item landed,
absent-blob only — the blob is still dual-written and NOT
dropped. `preservedBackupExportBlobJson` (pure, total) is
the export decision: a present blob always wins verbatim
(array, empty `[]`, blank, corrupt, and non-array alike,
whatever the rows say), an absent blob with no rows stays
absent (absent-vs-empty presence preserved, not synthesized
away), and an absent blob with a self-consistent row set
synthesizes the `state.__knowlyPreservedExamQuestions`
value by reassembly — proven by re-deriving shadow rows
from the reassembled array and requiring exact parity, so
corrupt raw JSON, duplicate/gapped/negative indices,
wrong-generation rows, identity drift, and non-canonical
raw text all synthesize nothing (export keeps today's
absent shape; rows are left for the gate to name). The
synthesized text flows through the same export
normalization as a stored blob (identity normalization,
envelope position kept, position mirror stripped), so the
wire shape and backup compat are unchanged, malformed/
duplicate/blank-id entries included. Deliberately NO
synthesis for a present unrepresentable blob: it is the
only copy of whatever it carries, rows beside it are stale
by derivation (the write seam clears them when such a blob
is written), and synthesizing would replace the preserved
opaque value in the backup with a possibly resurrected
pool — the gate still fails closed there, and
quarantine/repair of those generations remains owed.
Wiring: `readBackupExportInput` flips a present blob as
before, but for an absent blob reads shadow rows and
synthesizes WITHOUT running the flip — the flip's repair
clears rows beside an absent blob, which would destroy
the only copy in the act of backing it up — and a row-read
failure fails the export (null) rather than emitting a
backup silently missing the pool, since there is no blob
text to fall back to. Pinned by
`PreservedBackupSynthesisTest` (synthesis entry-for-entry,
present/unrepresentable/empty wins, invalid row sets
synthesize nothing, synthesized key exports normalized and
re-parses, absent stays absent, unrepresentable export
unchanged); Room wiring is CI compile/instrumentation,
not host tests. Remaining before an actual drop:
quarantine or exempt unrepresentable blobs, preserve or
prove-equivalent absent-vs-empty presence, rewire direct
write-path readers and deck-tools staging to rows, copy
shadows row-wise, move invalidation to the shadow table,
then delete blob rows + dual-write behind a passing gate.

Quarantine step 2026-12-26: the decisive blob-drop
blocker above is landed — the blob is still dual-written
and NOT dropped. DB v7→v8 adds `preserved_blob_quarantine`
(create-table only), one verbatim copy per generation
whose present preserved blob is blank, corrupt, or not a
JSON array (`PreservedBlobQuarantineReason` BLANK /
CORRUPT / NON_ARRAY, same parser as shadow derivation, so
unrepresentable is exactly "present but derives zero
rows"). Invariant while the blob exists: a quarantine row
exists exactly for a present unrepresentable blob and
holds its text byte-for-byte (exact string equality,
blank whitespace included) plus the derived reason;
representable (empty array included) and absent blobs
have no row and behave exactly as before. Sync lives at
the same DAO seams as shadow rows, in the same
transactions: `SettingsDao.upsertOpaqueBlobs` /
`deleteOpaqueBlob` (explicit delete clears quarantine
with the pool), `GenerationDao.copyOpaqueBlobs` (derived
from the copied blob, so a pre-v8 source self-heals;
an absent-blob source quarantine is carried row-wise,
re-stamped, since it may be the only copy) /
`deleteOpaqueBlobs` (prune), and `EraseDao
.deleteOpaqueBlobs` (+ residual count). Repair covers
generations the write seam has not touched since v8:
backfill-on-read (`preservedBlobJsonBackfillingShadows`)
repairs quarantine from a present blob in the read
transaction, and the all-generations sweep plans
quarantine rewrites alongside shadow rewrites (checked
set now unions quarantine rows too; report counts
quarantine rewrites). The one state sync never rewrites
is an absent blob beside a quarantine row: unreachable
through the write seams, it is either a missed seam or
the future post-drop only-copy state, and clearing it
could destroy the text quarantine exists to keep.
Backup compat is preserved by construction: the
quarantine is a local table, never an opaque blob, so
export still emits a present blob verbatim under the web
`state.__knowlyPreservedExamQuestions` key and absent
stays absent; nothing about representable/absent reads,
exports, or counts changes. Gate: `verifyPreservedBlob
DropGate` takes the quarantine snapshot (DAO seam re-reads
it after the sweep) and an unrepresentable blob now
passes only with an exact quarantine copy proven beside
it, named in `quarantinedGenerationIds`; missing, stale,
mis-stamped, or wrong-reason copies block as
`UNREPRESENTABLE_BLOB` exactly as before, a stale copy
beside a representable blob or a self-inconsistent copy
beside an absent blob blocks as `STALE_QUARANTINE`
(superseded text must not resurrect, a corrupt copy must
not be trusted), and a self-consistent absent-blob copy
is surfaced as quarantined, not blocked. Extra/stale
shadow rows beside a quarantined blob still block on
their own. Pinned by `PreservedBlobQuarantineTest`
(classification, verbatim copy, sync/sweep decisions and
idempotence, gate pass/block matrix, copy carry,
additive migration) plus the updated gate sweep test;
DAO transaction wiring is Room-side, covered by CI
compile/instrumentation, not host tests. Remaining
before an actual drop: read/export of the quarantine
when the blob is absent and absent-vs-empty presence
landed in the steps below; still owed: rewire direct write-path
readers and deck-tools staging to rows, copy shadows
row-wise, move invalidation to the shadow table, then
delete blob rows + dual-write behind a passing gate —
deleting blob rows only, never quarantine rows.

Absent-vs-empty presence step 2026-12-26: audit first —
absent blob vs present empty array `[]` (any formatting)
behave as follows today. Equivalent (proof: both parse
to the empty pool, pinned in `PreservedBlobPresenceTest`):
every pool read (`parsePreservedExamQuestions` and all
its callers — library/deck/batch snapshots, deck pool
assembly, review queue, search hits, readiness,
exam-grade ids, structured checkpoint counts, Forge/
preview/export question counts, deck/structured export
pools), shadow derivation (zero rows), quarantine
derivation (no row), gate checked entries/containers
(zero/none), and the direct write-path readers (editor
save, exam-grade commit orphan guard, flag write — all
see an empty pool; a corrupt blob is the distinct case
they refuse/keep, not `[]`). Already collapsing, so no
presence to preserve through them: editor clear
(`replacePreservedEntries`) and deck-tools merge/split
rewrite always land a present blob (`[]` when the pool
empties), import merge (`mergePreservedEntries`) lands
`[]` for absent + empty staged, strict deck/structured
import stages no preserved blob for an empty pool (the
candidate copy carries the prior generation's presence
unchanged), and KeepBoth removes the state key when the
merged pool is empty whether mine carried `[]` or no key.
Observable and would be lost by a blob drop (both states
derive zero rows + no quarantine): backup export emits
`state.__knowlyPreservedExamQuestions: []` vs no key
(ExportMapping emits the key iff the blob is present;
synthesis preserved absent-with-no-rows as absent),
backup restore preserves it back (BackupParser keeps a
present `[]` in repaired state and ImportMapping stages
a `[]` blob for it, none for absent; a non-array value
stages verbatim — quarantine's case), the flipped raw
read returns `[]` vs null (callers parse it, but
export-input and deck-tools staging carry the raw text),
generation copy/prune/erase and flow invalidation key on
the blob row's existence (`observeOpaqueBlob` emits the
row vs null; counts/distinct-suppression downstream are
equal, so this is carriage, not behaviour), and the gate
surfaces empty-blob generations by name. Sync carriage
is state-level, so it inherits the export distinction
and nothing else.

Preservation landed, blob still dual-written and NOT
dropped: DB v8→v9 adds `preserved_blob_presence`
(create-table only), one marker row per generation whose
present blob is an empty array — the only state rows +
quarantine cannot hold (non-empty presence is the rows,
unrepresentable presence is the quarantine). Invariant
while the blob exists: marker iff present empty array;
representable/absent behaviour, counts, and backup wire
shape are unchanged (local-only table, never an opaque
blob). Sync at the same DAO seams as shadows/quarantine
in the same transactions: `SettingsDao
.upsertOpaqueBlobs`/`deleteOpaqueBlob` (explicit delete
clears marker with pool), `GenerationDao.copyOpaqueBlobs`
(derived from the copied blob, so a pre-v9 source
self-heals; an absent-blob source marker is carried
row-wise, re-stamped, since it may be the only `[]`
proof) / `deleteOpaqueBlobs` (prune), and `EraseDao
.deleteOpaqueBlobs` (+ residual count). Repair covers
generations the write seam has not touched since v9:
backfill-on-read (`preservedBlobJsonBackfillingShadows`)
repairs the marker from a present blob in the read
transaction, and the all-generations sweep plans marker
rewrites alongside shadow/quarantine rewrites (checked
set unions marker rows too; report counts marker
rewrites). The one state sync never rewrites is an
absent blob beside a marker: unreachable through the
write seams, it is either a missed seam or the future
post-drop present-but-empty state, and clearing it
could lose the distinction the marker exists to keep.
Recovery is wired, not just recorded: the flipped read
returns `[]` for absent + marker + no rows/quarantine,
and backup export synthesizes `[]` from the marker in
that state (`preservedBackupExportBlobJson`, read in
`readBackupExportInput` beside rows/quarantine; a
marker-read failure fails the export like a row-read
failure) — quarantine text and non-empty rows both win
over a conflicting marker, exactly as without it. Gate:
`verifyPreservedBlobDropGate` takes the marker snapshot
(DAO seam re-reads it after the sweep); a present empty
array passes only with an exactly-stamped marker proven
beside it, named in `emptyBlobGenerationIds`, and blocks
as `EMPTY_PRESENCE_NOT_RECORDED` without one; a marker
beside a present non-empty/unrepresentable blob, or
beside an absent blob whose rows/quarantine claim a
different pool, blocks as `STALE_PRESENCE` (superseded
presence must not resurrect as `[]`); an absent-blob
marker with no rows/quarantine is surfaced as
present-but-empty, not blocked. Pinned by
`PreservedBlobPresenceTest` (classification, sync/sweep
decisions and idempotence, gate pass/block matrix,
flip/export recovery and precedence, copy carry,
absent≡empty pool/count equivalence, additive
migration) plus updated gate/quarantine tests; DAO
transaction wiring is Room-side, covered by CI
compile/instrumentation, not host tests. Remaining
before an actual drop: rewire direct write-path readers
and deck-tools staging to rows, copy shadows row-wise,
move invalidation to the shadow table, then delete blob
rows + dual-write behind a passing gate — deleting blob
rows only, never quarantine or presence rows.

Row-wise shadow copy step 2026-12-26: generation copy
(`GenerationDao.copyOpaqueBlobs`, the only shadow-copy
seam) no longer derives shadow rows from the copied blob
when the source rows are proven — the blob is still
copied and dual-written, NOT dropped. Audit at
`8747fa1`: flipped reads and deck-tools staging input
(`loadDeckToolsSources` via `readPreservedBlobJson`)
already read through the flip; direct blob readers
remain the write paths — editor save
(`replacePreservedExamQuestions` →
`replacePreservedEntries`, refuses a corrupt blob),
exam-grade commit orphan guard and card-flag write
(membership parse of the stored blob), and ImportApplier
per-container merge reads (candidate copy and
profile-state insert, both `mergePreservedEntries` over
the stored blob) — plus deck-tools staging's whole-blob
rewrite/replacement (`DeckToolsStaging.rewritePreserved
Blob` → `replacePreservedBlobJson`) and flow
invalidation keyed on `opaque_blobs` /
`observeOpaqueBlob`. Landed: pure
`preservedShadowRowsForCopy` — source rows in exact
parity with the copied blob copy row-wise, re-stamped,
in entry-index order (malformed/duplicate-id/blank-id
entries included); missing/stale/drifted/foreign rows
beside a present blob still derive from the copied blob,
so a pre-v7 source self-heals and stale rows beside an
empty or unrepresentable blob never resurrect (zero
rows; presence/quarantine halves unchanged); a
self-consistent row set beside an absent blob is now
carried row-wise as the pool's only copy, exactly like
an absent-blob quarantine row or presence marker
(previously derivation from an absent blob dropped it,
losing the export-synthesis pool on copy), while a
self-inconsistent set (corrupt/non-canonical raw JSON,
gapped/duplicate/negative indices, wrong generation,
identity drift — the export-synthesis proof) copies as
zero rows. DAO reads source rows before any target
write, beside quarantine/marker. Pinned by
`PreservedShadowCopyTest` (parity copy + fixed point,
pre-v7/stale/drifted/foreign derivation, empty/
unrepresentable zero rows, absent carry + export
synthesis, absent rejection matrix, present-blob copy
always lands in parity); DAO wiring is Room-side,
covered by CI compile/instrumentation, not host tests.
Remaining before an actual drop: rewire the direct
write-path readers above and deck-tools staging's
whole-blob rewrite to rows, move invalidation to the
shadow table, then delete blob rows + dual-write behind
a passing gate — deleting blob rows only, never
quarantine or presence rows.

Write-path rewiring step 2026-12-26: the direct write-path
blob readers and deck-tools whole-blob rewrite are rewired
to shadow rows, and flow invalidation moved to the pool
tables — the blob is still dual-written, NOT dropped.
Landed: pure three-valued write resolution
(`PreservedPoolState`: Absent / Present text / Untrusted
with reason) over rows + quarantine + marker with the
present blob as fallback authority, and a pure whole-pool
write plan (rows/quarantine/marker derivation); DAO seams
`preservedPoolStateForWrite` (repair-then-resolve in one
transaction, failure propagates — no blob-text fallback
for writers) and `replacePreservedPool` (plan + dual-write
blob row atomically; generic opaque upserts delegate for
the preserved key). Editor save, exam-grade commit orphan
guard, and card-flag write resolve membership/base from
rows instead of the blob column (untrusted = refuse / not
known); both ImportApplier per-container merges resolve
their base the same way and leave an untrusted pool
exactly as stored instead of clobbering its only copies;
deck-tools staging takes the resolved pool state, refuses
untrusted or corrupt/non-array pools (previously a corrupt
pool was silently replaced whole, destroying other
containers' entries), keeps malformed non-object entries
verbatim, and leaves an absent pool absent (null plan)
instead of inventing `[]`. Absent-blob semantics unified:
backfill-on-read and the sweep no longer clear rows beside
an absent blob (they may be the only copy — previously any
flipped read destroyed a rows-only pool), the flipped read
reassembles a self-consistent rows-only pool exactly as
export synthesizes it, and the drop gate passes such
generations as surfaced shadow-only while still naming
self-inconsistent sets row by row. Invalidation:
observeLibrary / observeDeck / observeDeckExamGradeIds /
observeStructuredLibrary track
`preserved_exam_question_shadows` +
`preserved_blob_quarantine` + `preserved_blob_presence`
instead of `opaque_blobs` / `observeOpaqueBlob` (deleted);
every pool write rewrites its carrier table, and other
opaque blobs feed none of those states. Pinned by
`PreservedShadowRowsTest` (resolution matrix, untrusted
fail-closed, rows-only editor/import transforms, write
plan), `PreservedBlobDropGateTest` (shadow-only pass,
inconsistent block), `PreservedBlobPresenceTest` (rows win
over marker), and `DeckToolsStagingTest` (refusal,
absent-stays-absent, malformed kept); DAO/Room wiring is
CI compile/instrumentation, not host tests. Remaining
before an actual drop: delete the preserved blob rows +
dual-write behind a passing gate as a runtime data step
that re-verifies in its transaction (never a migration;
deleting blob rows only, never quarantine/presence/rows),
then remove the blob fallback reads (flipped-read pre-read,
export present-blob branch) and the gate's blob snapshot.

Runtime drop step 2026-12-28: the blob-row delete landed
behind the gate; fallback/dual-write removal deliberately
deferred one slice. Landed: pure `preservedBlobDropPlan`
(all generations or none — one inconsistent generation
refuses the drop for every generation) +
`PreservedBlobDropResult`, and DAO
`dropPreservedBlobsIfGatePasses` — one transaction that
sweeps, verifies, re-reads and re-verifies immediately
before deleting, deletes preserved blob rows ONLY (never
shadow/quarantine/presence rows), then re-verifies the
absent-blob state before commit (post-drop failure or a
deleted-count mismatch throws and rolls everything back).
No preserved blob rows = cheap no-op, so a wiring slice
can call it every launch. No schema change or version
bump (still v9): the drop deletes data rows from
`opaque_blobs`, which other keys still use, and a Room
migration could not run the gate anyway. Why fallback
removal waits: removing the fallback reads, the gate's
blob snapshot, and the `replacePreservedPool` dual-write
in the same release as the first drop would leave a
gate-refused database (absent-blob row/quarantine/marker
conflicts the sweep cannot repair) with no fallback in
the very build that discovered the refusal; keeping the
dual-write meanwhile makes the drop re-runnable and
reversible by ordinary writes, and dropped generations
already read/export from their proven copies. Pinned by
`PreservedBlobDropTest` (blob-rows-only delete with
post-drop shadow-only/quarantined/empty surfacing,
never-read sweep-then-drop, whole-drop refusal on one
inconsistent generation and on a presence conflict,
idempotent second drop); DAO/Room wiring is CI
compile/instrumentation, not host tests. Startup wiring
landed the same day (Track S): `StartupBlobDrop` launches
the gated drop once per process from `Application.onCreate`,
async on IO, refusal/failure logged (counts/kinds only) and
never user-blocking, retrying next launch; fallback +
dual-write removal after the drop has run in the field is
the remaining slice.
