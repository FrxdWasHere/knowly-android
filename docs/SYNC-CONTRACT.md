# Sync push/pull contract (Track H, 2026-12-28)

Researched against web `FrxdWasHere/knowly` main `1f31f7c`
(`src/lib/cloud-app-state.ts`, `src/store/cloud-sync.tsx`,
`src/lib/sync-conflict.ts`, `src/lib/backup-v2.ts`,
`src/lib/cloud-local-content.ts`, `src/lib/defaults.ts`,
migration `20261217110000_unlimited_sync_chunks.sql`) and the
Android staging tree at checkpoint `356ff65`.

## The format (why the backup blob must never be pushed)

- `user_app_state.payload` holds a **cloud snapshot**: the raw
  AppState object spread at top level (`version` = STATE_VERSION
  10, `decks`, `courses`, `modules`, `cheatSheets`, `exams`,
  `examAttempts`, `settings`, `progress`, `history`, … plus unknown
  top-level fields), with `restorePoints`, `modulePrintPages`
  (web CloudLocalContent) and `notes` (`{notebooks, pages}`) merged
  in as extra top-level keys.
- It is **not** the backup-v2 envelope
  (`{kind:"knowly-backup",version:2,state,notes,localContent,…}`).
  Web `asSnapshot` accepts any plain object and version 2 is not
  newer than STATE_VERSION, so an envelope in the cloud row reads
  as a mostly-empty library that web would then upload over the
  real copy. `CloudSnapshotCodec` is the only bridge between the
  two shapes and refuses the wrong shape in both directions;
  `SyncGuards` also refuses an envelope push
  (`GuardViolation.BACKUP_ENVELOPE`) and a future state version.
- Android-only envelope sections (`answerHistory`, `studySystems`,
  `avatar`, `wallpaper`, unknown envelope fields) ride inside the
  snapshot under `__knowlyAndroidBackupSections`, an unknown
  top-level key. Web `normalizeState` spreads unknown top-level
  fields through and `captureSnapshot` re-uploads them, so they
  survive a web round-trip (same trick web uses for
  `__knowlyPreservedExamQuestions`). Web-origin snapshots without
  the key preserve the local Android sections on pull instead of
  wiping them; a present key with an absent field means the section
  was cleared on Android and the deletion propagates.
- Device-local stripping is web-exact: only `settings.potatoMode`
  and restore points' `data.settings.potatoMode`. (The previous
  recursive key strip deleted user content containing e.g.
  `deviceId` keys and desynced the baseline hash.)

## Transport (already present, verified against web)

Format 1 plain (≤10 MiB), format 2 array-wrapped chunk manifest
(`["__knowly_sync",{__knowly_sync:2,storage:"chunks",generation,
chunkCount,compressedBytes,rawBytes,sha256}]`, 512 KiB gzip chunks
base64 in `user_app_state_chunks`, batch 4), format 3 inline.
256 MiB raw ceiling both sides, SHA-256 over raw JSON, CAS flip on
`updated_at`, chunks before manifest, ambiguous flip keeps the
generation, prune RPC with 900 s grace. Android always writes
format 2 (even small libraries): current web reads it regardless
of size, and legacy clients refuse the array wrapper instead of
mistaking it for an empty library. Fetch now also validates the
`format_version` column against the payload shape (1/2/3) and the
snapshot shape/version before anything is applied.

## Coordinator decision table (explicit Sync now only)

No background sync. Every run: policy/fetch check first (demo,
local-only, signed-out and unreadable/future remotes refuse before
the local library is exported), then export local backup, convert,
persist a **recovery copy** (file store in no-backup dir, atomic
write; save failure aborts the sync), then decide from the
persisted last-synced baseline (remote revision + canonical hash;
key order and number form are canonicalised so a web round-trip
does not fake a change):

| Situation | Action |
|---|---|
| No cloud copy | Push (create) |
| Local hash == cloud hash | Already current, baseline refreshed |
| No baseline, local effectively empty | Pull (fresh device adopts cloud) |
| No baseline, both non-empty, different | Conflict — never guess |
| Only local changed | Push CAS-bound; suspicious shrink (items/questions < half of cloud, or bytes < quarter) becomes a conflict |
| Only remote changed | Pull; remote effectively empty vs non-empty local becomes a conflict (erase must be accepted explicitly) |
| Both changed | Conflict |

Conflict choices (existing account-page UI): Keep mine (CAS-bound
push, not blind force-overwrite), Use cloud (recovery copy first,
then staged backup import replace), Keep both (merge, push merged
CAS-bound, then apply locally; lost CAS leaves local untouched).
Resolution re-fetches and refuses if the remote revision moved
since the conflict was shown.

Keep-both merge mirrors web `mergeConflictSnapshots`: mine is the
base (courses/history/settings/notes/restore points not merged),
their remote-only decks copied in with fresh ids + " (from other
device)" titles, preserved exam-grade questions restored/remapped
for copied and legacy-pruned shared decks, remote-only exams and
unseen attempts preserved. Deviation, stated plainly: web
fingerprints shared exams over the normalised model to place
attempts by paper revision; from raw JSON that hash cannot be
reproduced safely, so a shared exam whose JSON differs and carries
unseen attempts is copied and those attempts move to the copy.
That can duplicate an exam after a cosmetic edit where web would
not; it never drops anything web keeps.

## Seams and ownership

`core/sync` owns conversion, merge, stores, coordinator. The shell
(`MainActivity`) supplies export/apply over the existing repository
API (`exportBackup(LOCAL)`, `previewImport` + `confirmImport` with
kind/replacesLibrary/error checks) — no `data/library` changes were
needed. `AccountAuthGateway` vends the coordinator with persistent
recovery/baseline stores under `noBackupFilesDir/sync` (in-memory
only in tests).

## Unverified

- No live Supabase push/pull was run from this track (no signed-in
  device session here); transport behaviour is unit-tested against
  `FakeSyncTransport` and the wire shapes are pinned to web
  `1f31f7c`. First live proof still needs Fred's signed-in device:
  sync Android → check web sees the library → edit on web → sync
  Android pulls it.
- Repository apply of a converted cloud backup (preview/confirm
  replace) is exercised only through the coordinator's fake apply
  seam in unit tests, not against Room.
- Conflict UI copy is the pre-existing account-page copy; counts
  per side are computed by the coordinator but not yet rendered.
