# Changelog

All notable changes to Knowly for Android are recorded here. Format follows
Keep a Changelog; versions follow the release ladder (0.1 Study, 0.2 Read,
0.3 Create, 0.4 Sync, 0.5 Social, 0.6 Notebooks/Media/Print, 1.0).

## [Unreleased]

### Added
- Streak races, bulletin board, group admin, gradebook +
  progress report (2026-12-29, wave 9): streak races land
  under Social's Duels tab; the bulletin board and group
  admin surfaces are wired in Social. Gradebook (web
  `/gradebook`) and Progress Report (web `/report`), the
  last two unbuilt local data routes in the 84-route audit,
  are built in Create → Goals & journal with More Quick
  Access tiles: per-deck / per-course / per-subject grades,
  trend, weakest concepts, and the plain-language drag
  summary over recorded session summaries + stored
  assessment attempts via the new read-only `sessionHistory`
  repository API; the report gives 7/30/90/all-time range
  totals, a by-deck table, and a shareable text summary
  instead of web print. EN/FIL. Implemented and tested, NOT
  live-proven: no authenticated device run has proven streak
  races, the bulletin board, or group admin yet, and the
  gradebook/report surfaces still await device proof.
  Parity recount holds at ~87% (not raised: gradebook/report
  close the last local data routes and the social surfaces
  deepen, but proven parity still waits on live backend and
  device evidence). Counts: JVM tests 1,706; 366
  instrumentation tests; 769 shipped-UI control call sites;
  453 testTag call sites; the ratchet names the 0
  unreferenced static testTags; 2,890 string entries per
  locale.
- Chat media, friends/activity depth, perf scaffold
  (2026-12-29, Tracks AD/AE/AF, wave 8): chat gains
  attachments (system picker, web byte caps enforced while
  copying, still-image re-encode stripping EXIF, private
  `chat-attachments` bucket markers, signed-URL open,
  capped thumbnails), device-local composer drafts,
  forward (attachment copied to the destination thread),
  @mention autocomplete, the built-in sticker pack, and
  voice notes (mic permission, 5-minute cap). The GIF
  picker is deferred: it needs a Tenor API key Android does
  not have configured — received GIFs still render and a
  picked .gif file sends. Friends/activity depth: my invite
  code (created on first ask), exact-match add-friend by
  username or invite code (no search, no email), outgoing
  cancel, friend remove, blocked section (unblock only when
  the block is mine), decline-cooldown gating, and the
  friends-only feed with local filters, load-more paging,
  and delete-own — all six callbacks plus invite-code and
  activity-paging state wired in the shell. Track AF
  (perf/release, code side only): `:benchmark`
  Macrobenchmark/Baseline Profile scaffold compiled in CI
  but never run there (generation/startup numbers are
  Fred's Infinix session; no profile generated, none
  faked), startup trace sections, R8 full-mode audit,
  `resourceConfigurations` en/fil shrink, and
  PluralsCandidate lint baselines as a ratchet (48 entries,
  other categories unbaselined) — see docs/PERFORMANCE.md.
  EN/FIL. Implemented and tested, NOT live: chat-media
  storage and friends/activity RPCs still need Fred's
  Supabase migration, and no authenticated device run has
  proven chat media, friends/activity, or startup yet.
  Counts: JVM tests 1,667; 358 instrumentation tests; 745
  shipped-UI control call sites; 414 testTag call sites;
  the ratchet names the 0 unreferenced static testTags;
  2,765 string entries per locale.
- Study rooms, chat depth, XP grants (2026-12-28, Tracks
  AA/AB/AC, wave 7): a data-layer XP grant API records
  finished live-room and duel-win XP as local sessions +
  lifetime-progress grants once-only, with duel/activity
  recording wired through the shell. Study rooms land under
  Social's Rooms tab (`StudyRoomRoute` wired from
  `SocialRoute`): browse-open hub, create, join-by-code,
  room detail with the shared focus timer, members/presence,
  host-away claim/handover, studying status, leave/close
  recap. Chat depth is wired in the shell (no hidden
  controls): quoted replies, reactions, edit, unsend,
  delete-for-me, pin, cross-thread search, group create +
  add-member, and thread mute, with reactions/search state
  refreshed from REST. EN/FIL. Implemented and tested, NOT
  live: chat-depth RPCs still need Fred's Supabase migration,
  and no authenticated device run has proven study-room
  join, chat depth, or XP recording yet. Counts: JVM tests
  1,644; 350 instrumentation tests; 725 shipped-UI control
  call sites; 369 testTag call sites; the ratchet names the
  0 unreferenced static testTags; 2,678 string entries per
  locale.
- Duels, league sync, share-create, public profile (2026-12-28,
  Tracks X/Y/Z, wave 6): duels create from an accepted friend +
  local deck snapshot and play the seeded snapshot solo —
  submit/decline/cancel/rematch and head-to-head stats included
  (duel XP/activity recording landed in wave 7, above). League weekly XP syncs from
  local history on load (max-wins) only when the per-device,
  per-account league privacy toggle is opted in — opted out, no
  XP leaves the device and the tab says so; privacy toggles now
  persist on-device (web localStorage parity, no server privacy
  columns). Finished live rooms record their XP award as a local
  quiz session once-only (guard + deterministic session id;
  the lifetime-progress XP grant API landed in wave 7, above).
  Share-create freezes a deck snapshot into a share link
  (anyone/restricted + invited emails, never/7/30-day expiry,
  copyable `knowly://share/<token>`). Tapping a friend/league/
  activity row opens their public profile immediately in a
  loading state, then the fresh row + published decks replace it
  (RLS-hidden profiles render the honest not-available state,
  other failures retry); remix copies a published deck through
  the shared-deck importer with attribution and fresh question
  ids. EN/FIL. Implemented and tested, NOT live: no
  authenticated device run has proven duels, league sync,
  share-create, profile, or remix yet, and live-room
  join-by-code remains unwired. Counts: JVM tests 1,614; 333
  instrumentation tests; 687 shipped-UI control call sites; 314
  testTag call sites; the ratchet names the 0 unreferenced
  static testTags; 2,569 string entries per locale.
- Live-room create + gameplay, share-token open (2026-12-28,
  Tracks U/V/W): hosting picks a local deck, saves its
  share-link snapshot (eligible questions only, scoped
  `live-room:<random>` resource, 7-day expiry; the
  `createShareLink` payload bug is fixed — `share_links.payload`
  is NOT NULL) and creates the room with its token. Gameplay is
  full: snapshot questions in room order, host start (≥2
  players)/advance/finish, leave with host migration, heartbeat,
  answer-once grading for all eight raceable types with the 30s
  window — table writes via guarded PATCH, no gameplay RPC.
  Finished-room XP award is NOT wired yet. Share links open from
  a pasted link/token or `knowly://share/<id>` deep link
  (manifest intent-filter, routed to Social, kept across login),
  preview via `read_shared_resource`, and import a shared deck
  through the staged deck importer over its payloadJson on the
  user's explicit tap; league standings are week-scoped with
  competition ranking. EN/FIL. Implemented and tested, NOT live:
  no authenticated device run has proven create, gameplay, or
  share opening yet, and join-by-code remains unwired. Counts:
  JVM tests 1,576; 299 instrumentation tests; 628 shipped-UI
  control call sites; 219 testTag call sites; the ratchet names
  the 0 unreferenced static testTags; 2,429 string entries per
  locale.
- Live-room surfaces (2026-12-28, Track R): list/detail under
  Social's Rooms tab (`LiveRoomRoute` wired from `SocialRoute`
  with the signed-in repository + realtime client; demo/
  signed-out render the honest unavailable state, zero network).
  REST list/detail/players, `room:<id>` private-channel presence
  + question broadcast with REST fallback, lobby code, leaderboard.
  Join-by-code is NOT called (`join_live_room_by_code`
  identity-check ordering unverified) and create stays honestly
  unavailable until a deck-snapshot path exists — both say so in
  the UI instead of rendering dead forms. EN/FIL (55 strings).
  Implemented and tested (14 JVM + 10 instrumentation), NOT live:
  no authenticated device run yet.
- Social notifications + badge (2026-12-28, Track S): REST
  unread-message / incoming-friend-request counts with a device
  last-seen watermark, summary card + tab suffixes + per-thread
  unread chips in Social, badge on the More tab and Social tile,
  refreshed by the shell chat-notifications/friendships realtime
  channels with REST fallback. EN/FIL. Implemented and tested,
  NOT live-proven. The preserved-blob drop is now also wired at
  startup (`StartupBlobDrop`: once per process, async on IO,
  refusal logged and retried next launch, never user-blocking);
  fallback/dual-write removal still waits for field runs.
- Demo library 6 × 20 (2026-12-28, Track T): AP, ValEd, and
  TLE ICT decks join Science/Math/English-Filipino, all nine
  native question types per deck, original content pinned by
  `DemoDecksAssetTest`; one sample-exam paper per demo deck as
  before. Existing demo installs are topped up with the missing
  seed decks on launch (missing ids only, one transaction,
  study state and existing decks untouched; `DemoSeedTopUpTest`)
  instead of keeping the original 3 until reset. Still not
  web's 25 × 60. Counts: JVM tests 1,544; 283 instrumentation
  tests; 604 shipped-UI control call sites; 177 testTag call
  sites; the ratchet names the 0 unreferenced static testTags;
  2,364 string entries per locale.
- Private-channel realtime client (2026-12-28): `RealtimeClient`
  speaks Phoenix vsn 1.0.0 over a hand-rolled RFC 6455 wss socket
  (`RealtimeSocket`/`TlsWebSocket`, no new dependency), private
  channels only — `"private": true` is hard-coded, descriptors ban
  `chat-presence:*`/global topics by type, and there is never a
  public-channel downgrade. `SocialRealtime` wires chat
  presence/typing + message changes, room updates, notifications,
  and incoming-friendship events into `SocialRoute`, with
  present/typing lines (`chat_present`/`chat_typing`, EN/FIL).
  Join rejection/timeout/disconnect — the expected state until
  Fred runs the `realtime.messages` policy migration in the
  Supabase dashboard — falls back to REST refresh (immediate +
  30s poll) with presence/typing cleared and hidden, never faked;
  retries back off 5s→60s. Implemented and unit-tested (11 JVM
  tests), NOT live: live join still needs Fred's SQL diagnostics
  → migration, the web `private: true` PR + `chat-presence` topic
  alignment, and a signed-in device run. Counts: JVM tests 1,509;
  272 instrumentation tests; 584 shipped-UI control call sites;
  147 testTag call sites; the ratchet names the 0 unreferenced
  static testTags; 2,305 string entries per locale.
- Preserved-blob runtime drop behind its gate (2026-12-28):
  `PreservedBlobDropGate` + DAO support can drop preserved blobs
  at runtime once the gate opens; the fallback/dual-write path is
  kept and startup is not wired to the drop yet, so shipped
  behaviour is unchanged until the gate is deliberately opened.
  `PreservedBlobDropTest` (5 JVM tests).
- Sync conflict per-side counts (2026-12-28): the conflict
  surface now shows this-device vs cloud library counts (decks,
  cards, courses, modules, exams, sessions, notebooks, notebook
  pages) above Keep mine / Use cloud / Keep both, EN + FIL
  (`sync_conflict_counts_mine`/`sync_conflict_counts_theirs`),
  threaded from `SyncCoordinator`'s conflict outcome through the
  shell; counts clear with the conflict. Instrumentation-covered
  (`syncConflictRendersPerSideCounts`).
- Accessibility instrumentation (2026-12-28): 12 new
  instrumentation tests — Focus skip/chime TalkBack semantics
  EN/FIL at 200% (`FocusControlsA11yTest`; the chime toggle now
  announces `toggleableState`), home hero, study Check, social,
  and bottom-bar semantics audits (labelled ≥48dp targets,
  Filipino at 200%). Physical TalkBack traversal on a device
  remains Fred/device proof.
- Sync push/pull wired (2026-12-28): explicit "Sync now"
  now runs the real snapshot transfer (`SyncCoordinator`
  over `CloudSnapshotCodec`/`SyncMerge`/
  `PersistentSyncStores` in `:core:sync`, contract in
  docs/SYNC-CONTRACT.md). The cloud row holds the web
  cloud-snapshot shape, never the backup-v2 envelope --
  the codec refuses the wrong shape in both directions.
  A recovery copy of the local library is saved before
  any transfer; a both-changed conflict overwrites
  nothing and offers Keep mine / Use cloud / Keep both.
  Implemented and unit-tested, NOT live-proven: the
  authenticated Android -> web -> Android round-trip
  still needs Fred's signed-in device run. Counts: JVM
  tests 1,493; 258 instrumentation tests; 584 shipped-UI
  control call sites; 143 testTag call sites; the
  ratchet names the 0 unreferenced static testTags;
  2,301 string entries per locale.
- Backend contract hardening (2026-12-28): chunk-prune
  failures now defer instead of failing the sync
  (`SyncPruneRpcTest`), and chat sends carry a dedupe
  guard against double-posting on retry. Remaining
  backend gaps and Fred-run diagnostics SQL (nothing
  run) are recorded in docs/BACKEND-CONTRACT-GAPS.md.
- Editor/notebook performance (2026-12-28): editor rows
  use stable draft identities (`StableDrafts`) so typing
  recomposes only the edited row, and notebook pan/zoom
  moves to a `graphicsLayer` transform instead of
  relayout. Device frame effect unverified.
- Demo sitting seed pinned (2026-12-28): exam sitting,
  exam paper, and study surfaces in the demo profile
  deal from a fixed seed instead of wall-clock, so the
  dealt Question 1 is deterministic (`SittingSeedTest`);
  the `11-exam-sitting.png` pixel frame changes once
  against the current baseline and is stable after.
- Pixel report `356ff65-52139996791` collected and the
  11 changed More frames reviewed (2026-12-28): no copy
  changed; diffs are exact-anchor scroll offset plus
  tile-tint rotation from aapt resource-id churn
  (`tintIndex` was seeded from `titleRes`). Tint seed is
  now route + icon name; baseline refresh withheld from
  that artifact and taken from the next complete green
  run instead (`7e67140`, run `52153654222` attempt 2,
  78 ok / 15 changed vs the old baseline: 14 More +
  the one-time seed-pin exam frame; >=5 report count
  restarts against the refreshed baseline;
  qa-baselines/README.md).
- Sync/social gates removed, live backend (2026-12-27):
  per Fred's ruling "Remove gates", the dashboard/
  moderation/schema/harness-evidence gates no longer hold
  sync, social, realtime, rooms, competition, or share
  closed. `AccountAuthGateway.liveGates` enables all 12
  `CloudFeature`s when a valid public config is compiled
  in; the remaining checks are auth invariants (account
  profile + live session + valid config — demo/local/
  signed-out still record zero requests). `SocialRoute`
  loads real friends/chat/rooms/duels/league/activity
  with explicit loading/error/retry states. "Sync now"
  is a cloud-state check, NOT push/pull — snapshot
  push/pull wiring is not yet implemented and the copy
  does not claim otherwise. Schema drift found by anon
  probes fixed in the transports (blocks on
  `friendships.blocked_by`, reports `chat_reports`,
  activity `activity_events`, share token = `share_links`
  row id, room join RPC signature); anon writes are
  RLS-denied and anon reads return zero rows on every
  table probed, so no server change was needed to go
  live. Authenticated end-to-end proof still needs a
  real signed-in device run. Counts: JVM tests 1,447;
  258 instrumentation tests; 584 shipped-UI control
  call sites; 143 testTag call sites; the ratchet names
  the 0 unreferenced static testTags; 2,294 string
  entries per locale.
- Editor validation/encode off the main thread
  (2026-12-27): quiet-period draft validation computes
  on `Dispatchers.Default` (generation-guarded; save
  flush still synchronous and always wins) and the
  shared autosave encodes the draft envelope on Default
  before the IO store write, for all five editors.
  Device frame effect unverified (see
  docs/PERFORMANCE.md).
- QA crawl demo-banner occlusion fix (2026-12-27):
  `clear_bottom` in qa-crawl.py/study-smoke.py matched
  the shell demo strip by prefix and mistook the
  in-content demo banner (identical title, top of list)
  for shell furniture, collapsing the tappable region
  and flinging the named deck row away during the hunt.
  The strip is now matched exactly (EN/FIL labels, lower
  half only); deck-row hunt also accepts the title as a
  middle segment of the merged row description.
- Preserved-pool write-path rewiring (2026-12-26): every
  preserved exam-grade pool writer/reader that still
  consulted the stored blob directly — editor save,
  exam-grade orphan guard, card-flag write, import
  per-container merges, deck-tools merge/split rewrite,
  readiness items — now resolves the pool through one
  fail-closed state decision over shadow rows, quarantine,
  and presence marker (`PreservedPoolState`) and writes
  through one seam (`SettingsDao.replacePreservedPool`);
  Room observation moved from `opaque_blobs` to the three
  pool tables. Absent-blob rows are never cleared by a
  read/sweep and reassemble as the pool's only copy;
  deck-tools refuses a corrupt/non-array/untrusted pool
  instead of silently replacing it, keeps malformed
  entries, and leaves an absent pool absent. Blob still
  dual-written, NOT dropped — the drop itself stays a
  runtime data step behind the passing gate. JVM tests
  1,440; 256 instrumentation.
- PrintInlineCodeTest, row-wise shadow copy, exact-pin
  study smoke (2026-12-26): dedicated 23-test inline-code
  suite exposed and fixed exam stimulus-table spans
  flattening to document face and DOCX quote colour on
  mono runs. Generation copy now copies preserved shadow
  rows row-wise when in exact parity (absent-blob
  self-consistent rows carried as the pool's only copy;
  blob still dual-written, NOT dropped). Study-smoke
  `align_containing` exact-pins like the QA crawl, failing
  loudly on a missed pin. JVM tests 1,432; 256
  instrumentation.
- Quarantine read/export, absent-vs-empty presence,
  print inline code mono (2026-12-26): preserved reads
  and backup export now find a self-consistent
  quarantine verbatim when the blob is absent (present
  blob always wins; stale quarantine fails closed, no
  row synthesis beside an untrusted row). DB v9 adds
  `preserved_blob_presence`, one marker per present
  empty-array blob — the only state rows + quarantine
  cannot hold — synced/repaired like quarantine, with
  flipped-read and export recovery of `[]` when the
  blob is absent and gate blockers
  `EMPTY_PRESENCE_NOT_RECORDED` / `STALE_PRESENCE`.
  Blob still dual-written, NOT dropped. Print inline
  code spans now carry run identity through pagination
  and print mono (Courier PDF, Consolas DOCX, monospace
  flattened/preview), verbatim. JVM tests 1,402; 256 instrumentation.
- Pixel report 4/5, Study/Account pin fix, print quote
  style (2026-12-26): `a166148-51922931193` collected
  verbatim (81 ok / 12 changed / 0 missing / 0 new;
  Filipino pin landed, notebooks dialog ok; Study and
  Account pins missed by a position-dependent slop limit
  cycle — crawl now separates slop per direction/regime
  with integral bias, exact-pin requirement unchanged;
  baseline refresh NOT justified until all pins land).
  Print structured-quote children now italic/muted like
  the reader. Counts: 1,384 JVM + 256 instrumentation.
- Preserved-blob quarantine (2026-12-26): DB v8 adds
  `preserved_blob_quarantine` (additive, create-table
  only) — a verbatim local copy of every present blank/
  corrupt/non-array preserved exam-grade blob, the blobs
  shadow rows derive zero rows for and whose text is the
  only copy a future blob drop could lose. Synced in the
  same transactions as shadow rows at every blob write/
  delete/copy/prune/erase seam and repaired by
  backfill-on-read and the all-generations sweep;
  representable and absent blobs have no quarantine row
  and behave exactly as before, the blob is still
  dual-written and NOT dropped, and backup export is
  unchanged (quarantine is local-only, never an opaque
  blob). The blob-drop gate now passes an unrepresentable
  blob only with an exact quarantine copy proven beside
  it (named in the report), blocks missing/stale/
  mis-stamped copies as before, and blocks stale or
  self-inconsistent quarantine as `STALE_QUARANTINE`.
  Remaining before any drop: read/export quarantine when
  the blob is absent, plus the blockers in
  docs/QUESTION-TYPE-UNIFICATION.md.
- Backup synthesis from shadow rows, print remaining
  parity, Filipino pin fix (2026-12-26): pixel report 3/5
  collected (`bd3711c-51913472489`, first hardened crawl:
  80 ok / 13 changed / 0 missing / 0 new; exact More pins
  landed, Filipino anchor missed by a per-direction slop
  limit cycle — now fixed with per-direction estimates;
  baseline refresh NOT justified from that artifact).
  Backup export synthesizes the preserved state key from
  shadow rows only when the blob is absent and rows prove
  exact parity; present blobs always win verbatim, blob
  not dropped. Print: display-math blocks, structured
  quotes, ordered-list renumbering, mono PDF face for
  fenced code. Counts: 1,384 JVM + 256 instrumentation.
- More-frame capture pinning, deck-wire blob-drop gate,
  print markdown block parity (2026-12-26): pixel report
  2/5 against the refreshed baseline collected verbatim
  (`a6f408b-51904352590`, CI 11/11 green: 82 ok / 11
  changed / 0 missing / 0 new; changed = More/More-tiles
  scroll offsets + exam-sitting countdown). Root cause: the
  changed More frames are exactly the `scroll_aligned`
  captures, whose +/-8/40/120px acceptance window cannot
  reproduce a frame at a 0.2% threshold and whose in-band
  correction drags were eaten by touch slop; the crawl now
  pins to delta == 0 exactly (slop-learned, fling-safe
  drags, proven-clamp rest only) and a missed pin fails the
  crawl loudly instead of silently feeding the report. A
  reviewed baseline refresh from the first hardened crawl
  is the expected next step; reports 3-5 still to collect,
  comparison stays report-only. Deck-wire: blob-drop gate
  landed, blob NOT dropped — a present blank/corrupt/
  non-array blob derives zero shadow rows, so parity alone
  would pass while the blob text is the only copy;
  `runPreservedBlobDropGate` sweeps all generations and
  verifies exact parity plus fail-closed unrepresentable-
  blob blockers, naming every blocking container, dropping
  nothing (documented pre-drop proof seam; remaining
  blockers in docs/QUESTION-TYPE-UNIFICATION.md). Print:
  fenced code blocks now parse verbatim like Reader
  (previously code lines were reinterpreted as markdown),
  heading/quote/list/rule markers match Reader, strong/
  strikethrough may contain single markers, DOCX joins
  multi-line text with breaks. JVM tests 1,384; 256
  instrumentation tests. Honest recount unchanged
  ~84-85% (proof/correctness, not new surface; ceiling
  ~88-89% without sync/social gate).
- Draft-store collision fix (2026-12-26): Create autosave
  draft files were named by 32-bit `hashCode()`, so colliding
  draft ids (`deck:Aa` / `deck:BB`) silently overwrote and
  deleted each other's drafts. Files are now SHA-256-named;
  legacy hash-named drafts stay loadable (id-guarded), migrate
  on the owner's next save, and are never touched by the
  colliding sibling; list dedupes across both names.
  Filipino/dark/Potato login now also composes through the
  real shell in instrumentation (composition proof only;
  login variant baseline PNGs remain pending — login is
  unreachable in the demo crawl).
- Deck-wire read flip (2026-12-26): preserved exam-grade
  reads now return JSON reassembled from
  `preserved_exam_question_shadows` rows in entry-index order,
  but only after parity with the blob is proven or repaired
  in the same transaction (exact parity: generation, indices,
  identity columns, raw entry JSON). Any mismatch or failure
  falls back to the blob text exactly as stored — absent
  stays absent, corrupt is never sanitized into `[]` — so no
  read fails and no data is lost; malformed/duplicate/blank-id
  entries round-trip entry-for-entry (text formatting
  compacts). The blob is still dual-written and NOT dropped;
  it remains the fallback authority, and each preserved read
  now pays blob + rows + parity derivation (proven-parity
  cache removed). JVM tests 1,328; 256 instrumentation tests.
  Honest recount unchanged ~84-85% (storage read flip, not
  new surface; ceiling ~88-89% without sync/social gate).
- Print markdown leniency (2026-12-26): print tables now
  parse like Reader (no outer pipes required, short/colon
  separators, escaped `\|` in cells, rows padded to header
  width) and print inline stripping honours backslash
  escapes (`\*`, `\[`, `\\` print literally; LaTeX
  commands untouched; markup inside code/math spans prints
  literally). Pixel baselines refreshed from the first
  complete post-hardening crawl (90d8cd7, run 51885188136,
  93 frames; report 73 ok/20 changed vs old baseline);
  >=5-report collection restarts against the new baseline,
  comparison stays report-only. JVM tests 1,318; 255
  instrumentation tests. Honest recount unchanged ~84-85%.
- Correctness wave (2026-12-26): duplicate-id minting in
  backup restore / import staging / deck split now reserves
  authored ids up front, so a duplicate can no longer steal a
  later authored id (`[d, d, d-2]` -> `[d, d-3, d-2]`, refs
  stay attached); Reader markdown tables share one width per
  column (header/body aligned, divider spans table width);
  print underscore emphasis is word-boundary aware, so
  snake_case, LaTeX subscripts and `___` fill-in blanks print
  literally instead of being eaten. JVM tests 1,303; 255
  instrumentation tests. Honest recount unchanged ~84-85%.
- Data-integrity hardening (2026-12-26): notebook media ids
  fail closed (authored `media:a/b` no longer binds to a
  sibling `a_b.*` file on canvas/export); timetable decode
  suffixes duplicate slot ids so edit/delete/overlap checks
  hit one slot; exam fraction grading is NaN-safe (NaN
  confidence defaults, NaN self-marks earn 0, public fraction
  clamped 0-1). JVM tests 1,293; 254 instrumentation tests.
  Honest recount unchanged ~84-85%.
- Deck-wire flip prep + print link parsing + crawl fix
  (2026-12-26): all-generations shadow backfill sweep seam
  (blob authoritative, idempotent, failure rolls back; not
  wired into startup/reads, flip slice calls it as proof
  gate); print markdown image/link parsing now balanced-
  paren/angle/title aware like Reader (legacy fallback
  preserved); QA crawl variant roots scroll needle-driven
  to top so 200% Create/Notebooks entries are reachable
  (CI 51865735580 crawl failed there; hardened pixel report
  68 ok/20 changed/5 missing/3 new collected, baseline
  refresh NOT justified from incomplete artifact). JVM
  tests 1,293; 254 instrumentation tests. Honest recount
  unchanged ~84-85% (proof/correctness, not new surface;
  ceiling ~88-89% without sync/social gate).
- P3 shadow-row backfill-on-read prep (2026-12-26): preserved-
  blob reads through the repository now prove or repair
  `preserved_exam_question_shadows` parity in one transaction
  (exact parity check; missing/stale rows rewritten from the
  blob, stale rows beside a gone/empty blob cleared), so
  pre-v7 generations gain correct rows on first read instead
  of only on next write/copy. The blob remains authoritative
  and no read result changes; a failed repair never fails the
  read and retries on the next one. JVM tests 1,274; 254
  instrumentation tests. Honest recount unchanged ~84-85%
  (storage-split prep, not new surface; ceiling ~88-89%
  without sync/social gate).
- P3 storage-split shadow rows (2026-12-26): DB v6→v7 adds
  `preserved_exam_question_shadows` (create table only) — one
  derived row per preserved exam-grade blob entry
  (generation, entry index, container kind/id, question id,
  wire type, authored position, raw entry JSON), rewritten in
  the same transaction as every preserved-blob write at the
  DAO seam (upsert/delete/copy/prune/erase). The blob remains
  authoritative; no read path or user behaviour changes.
  Pre-v7 generations gain rows on next preserved-blob write
  or generation copy. Parity + migration host tests added
  (CI proof pending).
- Home empty-Today caught-up state (2026-12-26): with decks
  but nothing due or new, Home's Today tile now says caught
  up in Review's copy (demo variant included) instead of a
  bare "0 due · 0 new" plan line under a missing Start
  button. JVM tests 1,268; 254 instrumentation tests.
  Honest recount unchanged ~84-85% (empty-state polish, not
  new surface; ceiling ~88-89% without sync/social gate).
- Notebook store id-collision fix (2026-12-26): authored
  notebook ids kept verbatim by backup restore no longer
  collide on disk — ids outside short `[A-Za-z0-9_-]` (path
  separators, overlong) map to a bounded hashed filename
  instead of the many-to-one `_` sanitisation that let
  `a/b` and `a_b` overwrite each other during restore;
  pre-fix files still load and migrate on save, and a
  legacy file is never read or deleted as its sibling.
  JVM tests 1,259; 253 instrumentation tests. Honest
  recount unchanged ~84-85% (correctness, not new
  surface; ceiling ~88-89% without sync/social gate).
- Pixel baselines refreshed + variant ratchet promoted +
  Home truncation fix (2026-12-26, web re-check: main still
  `1f31f7c`, no open PRs): baselines now hold the 93 PNGs
  from the known-good `12b9808` CI crawl (run 51833283721,
  manifest-stamped, stale renumbered frames pruned); the 24
  reader/create/notebooks/exams/exam-paper/study-systems
  variant frames are promoted into the coverage ratchet
  (dark 13, Potato 9, Filipino 9, 200% 10; Login's 4 frames
  remain pending). Home Continue-grid deck title/meta and
  quick-action labels now ellipsize at their 2-line cap
  instead of clipping mid-glyph, via one shared
  `homeCardLineCap` rule (200% still wraps in full). JVM
  tests 1,254; 253 instrumentation tests. Honest recount
  unchanged ~84-85% (proof/a11y, not new surface; ceiling
  ~88-89% without sync/social gate).
- Crawl variant extension + reader link parsing
  (2026-12-25, web re-check: main still `1f31f7c`, no open
  PRs): the QA crawl now captures reader/create/notebooks/
  exams/exam-paper/study-systems in dark, Potato, Filipino
  and 200% variants (24 of the 28 pending variant frames;
  login stays androidTest-only, unreachable in the demo
  crawl without a gated sign-out), with Filipino navigation
  by shipped FIL labels and no system-back at FIL roots.
  Frames join the pixel baselines + ratchet on the next
  baseline refresh. Reader Markdown links/images with
  balanced parentheses in the URL (Wikipedia form), angle-
  bracket destinations, titles, and nested-bracket labels
  now parse whole instead of truncating at the first `)`.
  JVM tests 1,254; 253 instrumentation tests. Honest
  recount unchanged ~84-85% (proof/correctness, not new
  surface; ceiling ~88-89% without sync/social gate).
- Deck-detail live exam-grade ids + variant captures + print
  bold/italic math (2026-12-25, web re-check: main still
  `1f31f7c`, no open PRs): deck detail now collects a live
  `observeDeckExamGradeIds` seam (Room invalidation on
  decks/opaque_blobs, one transaction, cached parse) instead
  of a one-shot load, so edits while detail is open refresh
  counts/practice and Retry refreshes ids too. Six new
  androidTest variant captures (Reader/Create/Study/
  Notebooks/Exam paper/Login, dark/Potato/200% separately,
  Filipino where fixture-safe) with 28 pending baseline
  frames declared report-only until a crawl refresh lands
  them, then the ratchet promotes them (dark 7->14, Potato
  3->10, Filipino 3->10, 200% 4->11). Print PDF bold/italic
  math now synthesizes weight/oblique (2 Tr stroke, sheared
  matrix) instead of printing regular beside bold Latin.
  JVM tests 1,251; 253 instrumentation tests. Honest
  recount unchanged ~84-85% (correctness/proof, not new
  surface; ceiling ~88-89% without sync/social gate).
- Deck-pool assembly unification + variant-frame ratchet +
  exam-paper TalkBack fix (2026-12-25, web re-check: main
  still `1f31f7c`, no open PRs): all three `DeckPoolSnapshot`
  builders now delegate to one pure `assembleDeckPool`, so
  `preserved` is exactly the preserved half of `questions`
  by construction (P3 shadow-read parity pin; production
  behaviour unchanged). CI gains a variant-frame coverage
  ratchet (dark 7 / Potato 3 / Filipino 3 / 200% 4 frames
  must persist in the pixel baselines). Exam-paper status
  split so TalkBack announces answered-count changes but
  not the per-second countdown. JVM tests 1,246; 247
  instrumentation tests. Honest recount unchanged
  ~84-85% (proof/a11y/data-integrity, not new surface).
- Control-tag burn-down + pixel manifest gate + doc count
  checker (2026-12-25, web re-check: main still `1f31f7c`, no
  open PRs): every static testTag is now selected by a real
  instrumentation assertion — control inventory names the 0
  unreferenced static testTags (was 36) and the CI ratchet is
  `--max-unreferenced=0`; 136 testTag call sites, 582
  shipped-UI control call sites, 2,282 string entries per
  locale. Pixel baselines gained a manifest-integrity gate
  (`pixel_diff.py qa-baselines/screenshots --verify-manifest`
  in the CI build job; comparison stays report-only).
  `scripts/qa/check_doc_counts.py` recounts tests/testTags/
  strings/control sites from source and gates 199 registered
  doc claims in CI — it immediately caught five stale counts
  (README JVM tests/files, two QA-WAVE3 table cells,
  PROPER-EXAMS instrumentation), all fixed. JVM tests 1,245;
  247 instrumentation tests. Honest recount unchanged
  ~84-85% (proof infrastructure, not new parity surface).
- Wider/batch deck-pool seam (2026-12-25, web re-check: main
  still `1f31f7c`, no open PRs): `deckPool()` returns deck +
  card state + unified pool + verbatim raw preserved entries
  from one snapshot, and `deckPools()` is its batch form
  (Room: one transaction, generation-wide reads, preserved
  blob parsed once). Editor draft, Forge deck source, print
  deck/save-to-shelf, and exam-from-deck migrated to the
  wider seam; mastered-deck count, bookmarks hub, and
  study-systems library load migrated to the batch seam —
  no caller composes `deck()` + `preservedExamQuestions()`
  for deck pools any more. JVM tests 1,245; honest recount
  unchanged ~84-85% (data-integrity/perf, not new surface).
- DeckQuestions callers migrated + control-inventory ratchet
  (2026-12-25, web re-check: main still `1f31f7c`, no open
  PRs): deck exam build, deck-detail exam-grade ids, deck
  print entries, and Forge deck source now read the pool
  through the single-snapshot `deckQuestions()` seam.
  Callers needing verbatim preserved `rawJson` (deck editor
  draft, print save-to-shelf) and the all-decks mastered
  count stay on `preservedExamQuestions` — documented in
  code; they need a wider/batch seam. Control inventory now
  counts every androidTest tag-selector form, names the 36
  unreferenced static testTags, and CI ratchets that count
  (`--max-unreferenced=36`, only ever lowers). JVM tests
  1,243; honest recount unchanged ~84-85%.
- Deck-questions read seam + pixel baseline manifest (2026-12-25,
  web re-check: main still `1f31f7c`, no open PRs):
  `KnowlyRepository.deckQuestions` reads native + preserved pools
  from one Room transaction snapshot (observeDeck likewise
  invalidation+snapshot, no transient mixed emit); pixel-diff
  refresh now stamps/verifies `qa-baselines/screenshots/manifest.json`
  (provenance + per-frame sha256) and `--prune-stale` removes
  renumbered-crawl leftovers. JVM tests 1,239; honest recount
  unchanged ~84–85% (proof/data-integrity, not new surface).
- Print authored-pool merge unified (2026-12-25): print builders
  held the last private copy of the native+preserved interleave
  and reversed duplicate authored positions vs export; they now
  delegate to core:model `mergeAuthoredPool`, pinned by a new
  duplicate-position print test (JVM tests 1,236; QA docs
  resynced).
- Pixel baselines committed (2026-12-25): `qa-baselines/screenshots/`
  holds the 69 PNGs from the known-good `e32c32d` CI crawl, with
  provenance/noisy-frame notes in `qa-baselines/README.md`; CI
  pixel-diff now reports real per-image diffs, still report-only
  (not a gate) until stable across several runs.
- Pixel/control/deck P2 gaps (2026-12-25, web re-check: main
  still `1f31f7c`, no open PRs): pixel-diff tooling
  (`scripts/qa/pixel_diff.py`, report-only CI step, baselines
  not yet committed — not a gate); static control inventory
  recount (`scripts/qa/control_inventory.py`: 582 shipped-UI
  control call sites, method limits documented, not UI-tested
  proof); Question Bank/Card Browser routed through the unified
  `DeckQuestion` accessor, fixing a latent NPE on native
  questions with null nullable fields. QA counts: 1,235 JVM +
  241 instrumentation tests. Honest recount unchanged at
  ~84–85% (proof infrastructure, not new parity surface);
  90 still needs the Infinix verdicts, sync/social gates, and
  signing keystore.
- Widening guard + pixel label fixes (2026-12-25):
  `QuestionTypeRegistry.nativeFromWireName` is now the only
  native-pool wire lookup in main code (exam-grade wires route
  to the preserved channel even after a future `QuestionType`
  widening); segmented and bottom-bar labels ellipsize on one
  line instead of breaking mid-word in Filipino / at 200%.
  QA counts resynced: 1,231 JVM + 241 instrumentation tests,
  136 testTag call sites.
- Deck-pool merge unification + honest recount (2026-12-25):
  `mergeAuthoredPool`/`deckQuestionPool` in core:model is the
  one authored-order merge for split native+preserved pools;
  deck-wire export delegates to it. Login copy no longer says
  accounts are switched off (sign-in is live in CI APKs).
  Parity recount ~84–85% (local ~96 / UI ~90 / performance
  ~76 proven / account-sync-social ~60 / release ~74),
  superseding generous same-day ~89–90 claims; 90 needs the
  Infinix verdicts, sync/social gates, and signing keystore.
- Parity hardening wave (2026-12-25, web re-check: main still
  `1f31f7c`, no open PRs): Create validation/save/gateway messages
  localized EN/FIL below the UI chrome; Notebooks/Print
  accessibility, 200%-text and contrast fixes; Home/Reader
  recomposition fixes (timetable clock leaf-isolated, memoised
  derivations, TalkBack countdown no longer announces every
  second); data-integrity adversarial coverage and fixes
  (duplicate/blank id minting never steals an authored id,
  Keep-both copy ids never collide, corrupt-state repair
  saturates instead of wrapping, backup preview counts deduped);
  shell/onboarding instrumentation extended. Exact recount:
  1,231 JVM + 241 instrumentation `@Test`s, 2,282 string entries
  per locale with EN/FIL parity exact. Live sync/social, Infinix
  device verdict, signed release and Filipino native review
  remain unverified/gated — not claimed by this wave.
- Real-shell instrumentation: `KnowlyShellComposeTest` composes
  the actual shell (login-first entry, local onboarding, all
  five bottom-bar tabs, sign-out return, settings/library load
  failure + retry), closing the QA doc's shell-composing gap.
  Web re-check 2026-12-25: main still `1f31f7c`, no open PRs.
- Live-login shell proof (2026-12-25 QA audit): the real shell
  composed with a configured auth gateway over a fake transport
  shows a live login form (no gated banner, CTA enables on valid
  input) and create-account routes to onboarding — the
  configured-config path no shell test covered before. Stale
  test/string counts in README, RELEASING, QA-CONTROL-PROOF,
  ACCESSIBILITY, PERFORMANCE and PROPER-EXAMS docs recounted.
- Home tile layout: reorder/show-hide six Home tiles and the
  Today/Progress/Tools sections as units, device-local
  persistence, Customize sheet on Home/More (web
  dashboard-layout parity, EN/FIL).
- Deck wire unification step: unified 29-type `DeckQuestion`
  domain accessor + single deck-wire pool serializer for deck
  and structured export (fixes a structured-export duplicate-id
  collision); storage split and enum widening remain.
- Print palette/header completion: DOCX running header part
  (cover suppression, palette rule), callout/heading palette,
  flattened/preview document-theme typeface.
- Focus chime playback hardening (exactly-once AudioTrack
  release) + PCM tests; skip/chime already shipped.
- Live-proof diagnostics: Account screen now shows boolean-only
  cloud config/gate state and a read-only "Run live proof"
  action (Auth health, server session proof, owner-scoped sync
  read, anonymous sync-table denial; stranger step skipped
  in-app, unseeded empty reads inconclusive, never evidence,
  sync/social gates unchanged).
- Release-profile proof: CI now assembles the R8-minified
  releaseProfile build, verifies mapping/badging/signature,
  and launches + study-smokes it on API 26 with framestats;
  bottom-bar labels no longer cap font scale (200% test added);
  perf gate also bans runBlocking/Thread.sleep/GlobalScope.
- QuestionType unification step 3, study/print surfaces:
  StudyStrings EN/FIL native type-label maps, Question Bank
  type-filter chips, the deck→exam type mapping and preserved
  exam-grade pool filter, Print Studio flashcard type-filter
  chips (native resource labels + exam-grade registry labels),
  and the persisted print type-filter parse now derive from the
  registry capability flags / deck-wire route instead of
  hardcoded native-nine/wire lists — exact contents, labels, and
  order unchanged, pinned by `UnificationStep3StudySurfaceTest`
  and `PrintTypeFilterSurfaceTest`. Reader has no type list/label
  surface to convert (its per-type rendering/grading `when`s stay
  until the enum widens). Web re-check 2026-12-25: main still
  `1f31f7c`, no open PRs.
- QuestionType unification step 3, first surfaces: editor type
  lists (native pool editor, exam-grade pool editor, paper
  editor all-29) and both Forge prompt type unions now derive
  from the registry capability flags instead of hardcoded wire
  lists — exact contents and order unchanged, pinned by
  `UnificationStep3SurfaceTest`. Web re-check 2026-12-24: main
  still `1f31f7c`, no open PRs.
- Print embedded math font (web #112): vector PDF Greek/math lines
  now print real glyphs (π, ≤, √, ∫, ∑, arrows) as selectable
  vector text in an embedded subset of Noto Sans Math Regular
  2.001 (OFL 1.1, ~17 KB compressed, embedded only when a document
  uses those glyphs; plain decks embed no font), instead of
  transliterating to `pi` / `<=` / `sqrt`. LaTeX reads as glyph
  text first (`\frac{a}{b}` -> `(a)/(b)`, `\alpha` -> α, currency
  `$5` preserved); ToUnicode keeps math copyable. Scripts beyond
  the subset (CJK, emoji) still device-rasterize per line, now
  drawing the readable glyph text rather than raw LaTeX. A missing
  font resource falls back to the old transliteration. Web
  re-check 2026-12-24: main still `1f31f7c`, no open PRs.
- Print device-font raster faces (web #112): vector PDF lines the
  WinAnsi core fonts cannot carry (CJK, emoji, other scripts) are
  now rasterized with device fonts at 300 DPI and embedded as
  transparent image XObjects, instead of printing as `?`. Only
  flagged lines rasterize; everything else stays selectable vector
  text, and transliterated Greek/math/peso lines are untouched.
  Flattened mode already rasterized whole sheets. Web re-check
  2026-12-24: main still `1f31f7c`, no open PRs.
- Live account login enabled in CI checkpoint APKs: the public
  Supabase Actions variables are set, so builds compile the config
  in and the sign-in form is live (sync/social stay gated).
- All-29-types deck round-trip coverage (unification step-3 gate):
  `AllTypesDeckRoundTripTest` interleaves the nine native and
  twenty exam-grade types in one deck and round-trips it through
  strict import, staging, strict deck export and re-import, plus
  backup export and re-import — authored order, ids, types,
  positions, and structured payloads intact, internal position
  mirror never leaked. Web re-check 2026-12-24: main still
  `1f31f7c`, no open PRs.

### Fixed
- Deck detail exam-grade counts/practice no longer go stale:
  the preserved exam-grade ids were loaded once when detail
  opened while the deck itself was observed live, so an
  edit/replace landing under an open detail (and Retry) left
  the counts and exam-grade practice entry on the old pool.
  New live `observeDeckExamGradeIds` repository seam (Room
  tracks the deck row + preserved-questions blob in one
  transaction, cached parse, equal sets suppressed — a
  preserved-only edit whose Deck value stays equal still
  re-emits); deck detail collects it keyed on Retry too.
- Notebook initial contrast + chip wrapping: the row initial ink
  now follows the stored colour (black/white, WCAG AA >=4.5:1 on
  any colour; white was 2.0-3.5:1 on every NOTE_COLORS entry),
  `KnowlyChip` labels cap/wrap instead of running past a 360dp
  viewport at 200% text in scroll rows, and notebook
  action/template/page rows flow instead of hiding chips.
- Weak Spots / Repair / Learning Path concept stats join by
  trimmed concept: padded authored keys (" Cells ") merge with
  "Cells" instead of silently reading as unmeasured.
- Reader checkpoint counts span the preserved pool: course-detail
  lesson rows counted only native checkpoints (an exam-grade-only
  lesson showed no count at all), and course/module summary
  checkpoint counts (Reader library + Create existing rows)
  likewise excluded the lesson/module/assessment exam-grade
  pools they sit. Lesson rows now add the lesson pool (one
  multi-container blob read with the assessment counts, deck pool
  never strict-parsed), summaries add their live lesson/module/
  assessment pools with the same strict parse as sitting
  (malformed/native entries never inflate), the structured-
  library flow re-emits on preserved-pool edits, and unchanged
  blobs reuse cached counts instead of re-parsing. Web re-check
  2026-12-24: main still `1f31f7c`, no open PRs.
- Backup preview card count spans the preserved pool: web
  `countCards` counts every `deck.questions` entry, exam-grade
  included, but Android extracts those to the preserved side
  channel before recomputing preview counts — so a valid web
  backup with exam-grade deck questions previewed undercounted
  and falsely flagged `MANIFEST_MISMATCH`. Recomputed `cards`
  now adds the extracted deck pool back; blob-only preserved
  entries (module/course containers, Android-exported deck pools
  already in the side channel) stay uncounted, matching the
  manifest Android writes on export. Web re-check 2026-12-24:
  main still `1f31f7c`, no open PRs.
- Print word-wrap is linear and can no longer hang on a narrow
  column: `wrapText` re-measured the whole candidate line for
  every word and shrinking prefixes for every hard-split
  character (quadratic in paragraph and long-word length, paid
  on every print-preview re-pagination), and its hard-split
  loop never terminated when a single glyph was wider than the
  bound — reachable from a narrow table cell. For
  `ApproxTextMeasurer` (the only shipped measurer, exactly
  additive per character) the running width now accumulates
  character by character in the same order the candidate was
  summed, so every line break is identical; a reference-
  implementation test pins that equivalence across widths,
  sizes, bold/serif, tabs/control whitespace, NBSP, unicode and
  long words, and the single-glyph-wider-than-bound case now
  emits one glyph per line. Custom measurers keep the measured
  algorithm. Web re-check 2026-12-24: main still `1f31f7c`, no
  open PRs.
- Forge source material spans the preserved pool: picking a
  deck/module/course as a Prompt Forge source extracted only
  native questions, so exam-grade questions never grounded the
  prompt (an exam-grade-only deck produced a source with no
  questions at all, despite its picker count). Deck and
  quiz/final-exam pools now list native + preserved in one
  numbering; module/lesson checkpoints referencing preserved
  questions resolve inline, unreferenced preserved entries are
  listed rather than dropped, and exam-grade payloads render
  text-only (stimulus/table/chart, parts, rubric/checklist,
  numeric answer; diagram data URLs disclosed, never embedded).
  Web re-check 2026-12-24: main still `1f31f7c`, no open PRs.
- Forge preview type breakdown labels span the preserved pool:
  the counts already summed native + exam-grade questions, but
  every exam-grade type rendered as the generic "Question"
  label, so a mixed deck previewed as e.g. "Multiple choice 1 ·
  Question 1" with the exam-grade types indistinguishable.
  Exam-grade wires now take their registry EN/FIL labels
  (Computation / Pagkukuwenta, Diagram Labelling, …); native
  resource labels and the unknown-wire fallback are unchanged.
  Web re-check 2026-12-24: main still `1f31f7c`, no open PRs.

### Added
- Gated chat thread view, all authors left-aligned (web
  `1f31f7c`): Android had a thread list but no message surface,
  so opening a thread behind the social gate now shows plain
  left-aligned text for every author — mine included, no
  right-aligned bubble — with author/time run headers on author
  change, local day change, or a gap over seven minutes, a
  "Message…" composer (send disabled while blank, trimmed on
  send), and a back-to-conversations control. Social stays
  gated: no transport, no live proof claimed. EN/FIL +8 strings
  each (2,031 strings + 68 plurals = 2,099 per locale, parity
  exact). Web re-check 2026-12-24: main still `1f31f7c`, no
  open PRs.

### Fixed
- Multi-count sentences pluralise every count: sentences like
  "%1$d cards across %2$d decks" were plain strings, so a count
  of one read "1 cards" / "1 decks" / "1 marks". Each count now
  renders through its own `<plurals>` fragment (module-prefixed
  `home_count_*` / `cr_count_*` / `reader_count_*` /
  `exams_count_*` / `pr_count_cards`, EN one/other, FIL shared
  form) and the template takes fragments as `%s` — deck meta,
  library counts, import/export/backup dialogs, Forge impact
  and source lines, exam meta/marks, reader sections/points/
  assessment/chart/submit/score lines, readiness workload,
  print "Printing N of M cards", and the capped-new-cards line
  in Home and Review. Import acknowledgement warnings/repairs
  and answer-history events became real plurals with verb
  agreement; study-systems' hardcoded catalogue gained
  one-forms for its card/lives counts; six dead count strings
  with no call site were deleted. Recounted: 2,023 strings + 68 plurals = 2,091
  entries per locale, EN/FIL key+type parity exact. Web
  re-check 2026-12-24: main still `1f31f7c`, no open PRs.
- Classic print paper is pure white (web `1f31f7c`
  documentThemeStyle paper mode: paperPage `#ffffff`, pattern
  none; warm `#fcf9f3` is screen-only). Android print is always
  paper mode and draws no page pattern, so the classic doc
  theme's sheet is now `#ffffff` in preview/PDF/DOCX/flattened
  alike, ink/accent unchanged; the app background keeps the
  warm Paper & Ink tone. Unit tests pin the white sheet and
  the PDF page fill. Web re-check 2026-12-24: main still
  `1f31f7c`, no open PRs.

### Added
- Dashboard sections, import Copy-all, seeded demo exams (web
  `1f31f7c` queued items; web re-check 2026-12-24: main still
  `1f31f7c`, no open PRs): Home groups into Today / Progress /
  Tools with due featured first in Today (Continue leads when
  nothing is due; empty Library/Planning/Community omitted, no
  faked tiles); import preview gains Copy all — every error and
  warning on the clipboard as web's ERRORS/WARNINGS block with a
  polite confirmation; demo profile seeds one practice exam per
  demo deck (3 decks, sectioned A/B/C with web points/themes)
  plus completed sittings, upgrading existing demo installs that
  only had the sample paper. EN/FIL. Unit tests cover section
  order, the copy block, and seeded papers/attempts.

### Added
- Bounded fail-closed reads for the last unbounded local files:
  create drafts (128 MiB) and productivity/journal (64 MiB) in
  feature/create Stores, the productivity backup export (same
  64 MiB, fails the export like a damaged file), and print
  settings (1 MiB). Oversized files are refused by length/capped
  stream instead of being materialised whole. Prompt Forge now
  carries web `1f31f7c` question-completeness rules (complete
  question objects, optional fields completed when they apply,
  final count/field audit) in every prompt.
- Print palettes + header text (web EXAM_PALETTES /
  ExamOptions.headerText): all 15 web palettes layered over the
  doc theme (accent/wash/border swap, theme paper/ink stay light),
  offered only where web THEME_PALETTES allows them and ignored
  when incompatible; palette picker + header-text field in Print
  Studio (EN/FIL), persisted in shared print settings, rendered
  as cover masthead + running header in preview/PDF/DOCX, and
  round-tripped through saved-paper reprint/save (palette and
  headerText previously preserved-not-rendered). Web re-check
  2026-12-24: main moved `654b6e9` -> `1f31f7c` (one direct
  commit, 54 files, no open PRs); classic palette accent rule
  backported with this.
- Focus gets the web timer controls (focus.tsx): block-length
  steppers on the Focus preview (focus 5–120, short break 1–30,
  long break 5–60, rounds to long break 2–8; defaults 25/5/15/4),
  Skip phase in the sitting, a round chip, and the chime toggle
  (session state, default on, like web). Skipping a work block
  goes to a short break with no round or work-time credit and no
  long break earned — the same round retries after the break;
  skipping a break starts work. The chime is the web beep (660 Hz
  sine, 0.18 peak, 0.7 s decay) and sounds only when the timer
  itself rolls a phase over, never on Skip/Resume/restore.
  Completed-round count and chosen lengths now survive snapshots
  in both engines (native snapshot lengths previously reverted
  to 25/5/15/4 on restore). EN/FIL. Web re-check 2026-12-24:
  main still `654b6e9`, no open PRs.

### Fixed
- Identity reads are bounded and fail closed: the session file
  (64 KiB cap), pending-auth file (16 KiB cap) and every cloud
  HTTP response body (16 MiB cap, checked against Content-Length
  and while streaming) are refused the moment they exceed the
  cap instead of being allocated whole first — an oversized
  session reads as corrupt (clean re-auth), oversized pending
  auth is cleared as absent, and an oversized response throws
  `HttpResponseTooLargeException` (an `IOException`, so no
  partial body is ever parsed). Clear/wipe no longer allocates
  by a corrupt file's length. Sync chunk download pages shrink
  200 → 16 rows so a full page (~11.2 MB base64) fits the
  response cap; the 10 MiB inline/plain ceiling already did.
  Web re-check 2026-12-24: main still `654b6e9`, no open PRs.
- Print studio no longer shows two Back controls: the hosted
  route rendered its picker-consistent Back pill above the
  studio's own back arrow (564f525 print-preview frames, visible
  `['Back', 'Back', …]`). The host bar is now the sole Back
  affordance; the studio arrow remains for standalone hosts.
  The QA crawl's print-preview visit now requires exactly one
  Back control before capturing proof (30 crawl tests). Web
  re-check 2026-12-24: main still `654b6e9`, no open PRs.
- Print preview text renders at its placed size: the preview
  Canvas passed `fontSizePt * scale` as sp, which Compose
  multiplies by density × fontScale, so preview text rendered
  roughly density× too large and re-wrapped over following lines
  (cover title over its rule/subtitle in the CI 51493540601
  print-preview frames, light and dark). Font size now divides
  density and fontScale back out — rendered px equals placed pt
  × scale, matching pagination/PDF, and paper no longer grows
  with system font scale. Unit tests pin the conversion across
  densities/font scales. The crawl's print-preview proof also
  drops its below-fold page-counter requirement: the preview
  description ("Print preview, page 1 of 4…") already carries
  the count and composed in both visits. Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.
- QA crawl print-preview visit retries and reports evidence:
  CI 51486886385 failed both light and dark visits with "print
  preview paper never composed" and no visible-text evidence to
  tell a missed deck tap from a studio load failure (build, unit
  tests, lint and all eight instrumentation jobs were green).
  The visit now re-taps once while the picker body is still
  composed, allows a longer compose budget for document build +
  pagination on API 26, and on final failure records the visible
  texts plus an unverified frame. Fake-device tests cover the
  missed-first-tap recovery and the evidence-carrying failure
  (29 crawl tests). Web re-check 2026-12-24: main still
  `654b6e9`, no open PRs.
- Notebook bundle and image imports cap their picker streams
  while reading: both did `readBytes()` whole-file first, so the
  `BundleLimits` caps (64 MB bundle / 25 MB media) only ran after
  the pick was fully allocated and a huge file OOMed before it
  could be refused. They now stream through `readBytesCapped`
  (zip entries delegate to it too), like every other picker in
  the app; an over-cap pick fails with the existing import-failed
  message. Unit tests pin at/under-cap reads and refusal of an
  endless stream without draining it; the perf-pattern gate now
  fails CI on new uncapped `readBytes()` in main sources outside
  the length-checked/app-owned allowlist. Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.
- QA crawl print proof now opens the paper: the crawl only
  screenshotted the Print picker, so the dark
  `print-dark-paper-light` frame proved the picker in dark theme,
  not light paper. The crawl now taps the demo deck row in both
  light and dark visits, requires the preview description
  ("Print preview, page 1 of N. Light paper with dark ink.") and
  page counter, inventories the studio (Print/Share/Save gated,
  never tapped), captures `print-preview-light` /
  `print-preview-dark-paper-light`, and backs to the picker.
  Web re-check 2026-12-24: main still `654b6e9`, no open PRs.

### Added
- Heterogeneous Exam / Cram / Arena / Focus sittings: the four
  mode sittings now grade the whole previewed pool (native
  nine-type + preserved exam-grade twenty-type) instead of its
  native subset, and an exam-grade-only queue starts instead of
  hiding Start. Mode rules run over the drill engine: Exam
  drafts/flag/jump/deadline auto-submit with self-marked items
  parked for honest marking after submit, Cram bounded miss
  re-queue (repeats history-only), Arena 30s clock/lives/combo
  score, Focus pomodoro breaks. Exam and Cram never move SRS
  dates for either pool (`commitExamGradeAnswer` gained a
  `scheduleSrs` flag mirroring the native null-grade commit);
  Arena/Focus/Repair grade SRS as before. Session summary,
  exam-attempt record and focus-block record follow the mode.
  Snapshot v2 keeps mode/drafts/flags/re-queues (v1 drills still
  restore). Unit + instrumentation tests. Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.
- Heterogeneous drill sitting: Repair queue, Leeches, Weak
  Spots, Tag Explorer and Learning Path node drills now grade
  native nine-type and preserved exam-grade twenty-type
  questions in one queue instead of carrying the native subset
  (exam-grade-only rows/nodes were inert/hidden). Native answers
  grade through core `grade()`, exam-grade through
  `gradeExamQuestionFraction()` with partial credit shown;
  self-marked types park in a self-mark phase against the answer
  key/rubric and never auto-pass; skip schedules nothing.
  Correct-for-SRS mirrors deck practice (full marks auto, half
  marks self-marked); exam-grade XP is combo-0, exactly what
  `commitExamGradeAnswer` pays. Snapshot restore re-joins the
  live pool (self-mark pending answer included), commit is
  idempotent by first-attempt event id through both pools'
  existing paths plus one REVIEW session summary. Design:
  `docs/HETEROGENEOUS-DRILL-SITTING.md`. Unit + instrumentation
  tests. Web re-check 2026-12-24:
  main still `654b6e9`, no open PRs.

### Fixed
- Home QA exam-readiness assertion follows the plurals change:
  the fixture plan is 1 card/day, so it now pins the one-form
  "1 card a day" (and the deck workload other-form "2 cards to
  cover") instead of the old always-plural "cards a day" text
  that failed CI home instrumentation at `068c118`. Sibling audit
  of the other nine converted lines found no other test or crawl
  assertion on the old plural text. Web re-check 2026-12-24:
  main still `654b6e9`, no open PRs.
- Ten more single-count strings are real `<plurals>` now, so a
  count of one no longer reads "1 attempts" / "1 cards" / "1
  answers": exam attempts, onboarding minutes-a-day, Home weekly
  answers (body + sparkline description), Review due/new/total
  lines, retained-orphan import impact, exam-readiness cards-a-day
  and per-deck workload, and the reader assessment intro. EN gains
  one/other forms (verb agreement included where the sentence has
  one); FIL one/other share a form (Filipino nouns do not
  inflect). Every call site uses `pluralStringResource`; counts
  that can never be 1 (readiness day offsets 3/7/14/30, the
  >60-page print hint, the fixed 100-page notebook truncation)
  stay plain strings, as do multi-count sentences. Recounted:
  2,021 strings + 39 plurals = 2,060 entries per locale, EN/FIL
  key+type parity exact. Web re-check 2026-12-24: main still
  `654b6e9`, no open PRs.
- Tag Explorer and Weak Spots drill routing closes the exam-grade
  pool gap: counts span native + exam-grade, but the drill grades
  native cards only, so a row with no native non-suspended match
  (exam-grade-only, suspended-only, or measured-only concept) is
  now listed with its real counts and inert instead of tappable
  into an empty sitting. Drill matching trims both sides like
  the counts/grouping — a card tagged " bio " drills under "bio"
  and a " Cells " concept drills under "Cells" (tag match stays
  case-insensitive; concept match stays case-sensitive, matching
  weak-spot row identity). Unit + instrumentation tests. QA
  crawl: scroll-to-top is needle-driven with longer, column-varied
  drags, a no-progress early exit, and keyboard/launcher guards
  (CI 51456908821 more-filipino-top stopped one swipe short at
  "Gumawa at magbasa"); fake-device regression tests. Web
  re-check 2026-12-24: main still `654b6e9`, no open PRs.

### Added
- Cram, Arena, Focus and Learning Path cover the exam-grade pool,
  matching hub/stats counts and the other study surfaces: Cram /
  Arena / Focus now preview their selected queue (native +
  preserved twenty-type deck questions, same ordering, seeded
  shuffles and suspended handling as the native engines) before
  starting, and Learning Path stages derive from the whole pool —
  an exam-grade-only concept gets its stage, node totals/done/weak
  counts span both pools, and the hub card carries the pool count.
  The sitting/drill still grades native cards only — exam-grade
  items sit through deck practice / Daily Review papers — so Start
  carries the previewed queue's native subset exactly as shown and
  hides (path nodes stay listed but inert) when a queue/node is
  exam-grade-only, never starting an empty sitting and never
  backfilling past the selected queue. Perf: queue/path derivation
  uses haystack-free pool entries. Unit + instrumentation tests.
  Web re-check 2026-12-24: main still `654b6e9`, no open PRs.

### Fixed
- Leeches, Weak Spots, Repair queue and the Bookmarks & Notes hub
  cover the exam-grade pool, matching hub/stats counts and
  Question Bank/Card Browser/Tag Explorer: preserved twenty-type
  deck questions rank beside native cards as leeches (pausable),
  count toward concept weak/leech totals, join the repair queue
  with the same reasons/priority, and surface in the hub when
  bookmarked or noted (self-marked rows show rubric/correct
  options instead of a blank answer). Drill sittings still grade
  native cards only — exam-grade items sit through deck practice /
  Daily Review papers, and a drill button hides rather than
  starting an empty sitting when the queue/concept/tag is
  exam-grade-only. Perf: analytics derive pool entries without
  search haystacks, weak-spot counting is a single counter pass,
  and `StudyLibrary.cards` is derived once per library instead of
  on every access. Unit + instrumentation tests. Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.

### Fixed
- Tag Explorer counts cover the exam-grade pool, matching the
  hub/stats counts and Question Bank/Card Browser: card, due,
  weak, mastered and paused counts per tag now include preserved
  twenty-type deck questions (SRS/flags joined by question id;
  duplicate, native-collision and orphan refs never double-count;
  identity-only refs count under their deck tags, as in stats), so
  exam-only tags surface instead of being hidden and deck-tag
  totals agree with the hub. Tag drills still queue native cards
  only. Unit + instrumentation tests. Web re-check 2026-12-24:
  main still `654b6e9`, no open PRs.

### Added
- Card Browser covers the exam-grade pool, matching Question Bank
  and the hub count: preserved twenty-type deck questions are
  listed beside native cards, flag-filterable (bookmarked / paused
  / mastered / due / new / weak / leech) and sortable (authored /
  weakest / most lapsed / due soonest / hardest / recently seen)
  with the same semantics native cards had, bookmark/pause joining
  by question id. Unit + instrumentation tests. Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.

### Added
- Question Bank covers the exam-grade pool: preserved twenty-type
  deck questions are listed beside native cards (grouped by deck,
  authored-position order), searchable by prompt, answer,
  explanation, concept, tags, note and structured payload
  (stimulus/options/parts/rubric/grid/tier-2), filterable by each
  exam-grade type present in the library (native nine chips
  unchanged), with bookmark/pause joining by question id like
  native cards. Hub/stats counts already included the pool; the
  bank now matches them.
  Unit + instrumentation tests. Web re-check 2026-12-24: main
  still `654b6e9`, no open PRs.

### Fixed
- Create/Forge count strings are real `<plurals>` now (the
  editor-owned follow-up recorded in `docs/ACCESSIBILITY.md`):
  all ten `cr_count_*` keys (blocks, cheat sheets, courses,
  decks, lessons, modules, pages, points, questions, sections)
  carry one/other forms in EN and FIL, so a single-item Forge
  preview/staged import/source reads "1 question", never
  "1 questions". FIL one/other share a form (Filipino nouns do
  not inflect). Key count unchanged in total (2,031 strings +
  29 plurals = 2,060 entries per locale, recounted). Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.

### Added
- Past Papers reprint + native save (web `/papers` +
  `/print?paper=<id>`): Reprint opens Print Studio on the
  paper's snapshot exactly as saved (native + exam-grade
  questions in saved order, saved ExamOptions owning the
  session; an undecodable snapshotted question fails closed,
  never a silent subset), and Print Studio gains Save to
  paper shelf for deck/exam papers and reprints, appending a
  PaperRecord with the question snapshot (exam-grade raw JSON
  at authored positions) to the opaque `state:papers` blob.
  Demo/corrupt/empty-pool saves write nothing. EN/FIL, codec
  unit tests, shelf + studio instrumentation. Web re-check
  2026-12-24: main still `654b6e9`, no open PRs.
- Past Papers sittings (web `/papers`): log a sitting against
  the answer key (web validation — whole score within the
  paper's question count, optional whole minutes and notes,
  half-up percentage with verdict), expandable sitting
  history with per-sitting removal, paper deletion behind a
  confirm, and the shelf average across every logged
  sitting. Writes rewrite only that paper's `sittings` in
  the opaque `state:papers` blob (total read from the
  snapshotted questions, never the caller); a corrupt shelf
  is never clobbered.
  EN/FIL, domain + codec unit tests, shelf instrumentation;
  the QA crawl still visits the (empty, read-only) demo
  shelf, where log/delete are correctly hidden. Web
  re-check 2026-12-24: main still `654b6e9`, no open PRs.
- Course/module/paper binder labels + Past Papers shelf (web
  `/papers`): label filter and chips on the reader library
  (courses + modules), label pickers on course detail and the
  module reader, and a past-paper shelf projected from the
  opaque `state:papers` blob (title, date, questions, sittings,
  best score) with its own label filter and picker. Manager
  stuck-on counts now include papers. The shared
  chips/picker/filter moved to core:designsystem so decks,
  courses, modules and papers behave identically. Papers are
  never remodelled — a label toggle rewrites only that paper's
  `labelIds`, preserving every other field for web round-trip;
  reprinting a paper / recording a sitting natively is not
  built yet and is not faked. EN/FIL, codec unit tests,
  reader + shelf instrumentation, QA crawl visit. Web
  re-check 2026-12-23: main still `654b6e9`, no open PRs.
- Binder Labels (web `/labels`): manager with create/edit/remove
  (name, optional icon, six web colours, preview, stuck-on
  counts), label chips on Library deck rows, a Library label
  filter, and the deck-detail label picker. Labels persist in
  the `state:labels` blob web backups already round-trip;
  removing a label peels it off decks, courses, modules and
  papers in one transaction (web `deleteLabel`). EN/FIL,
  unit + instrumentation tests, QA crawl visit. Web re-check
  2026-12-23: main still `654b6e9`, no open PRs.
- Bookmarks & Notes hub and Timetable surfaces (web
  `/bookmarks`, `/timetable`), closing the last named web-page
  named gaps at the time: starred/notes tabs with undo, week timetable with
  add/edit/delete, overlap guard and happening-now/next-up.
  Perf/correctness: the timetable clock advances on minute
  boundaries instead of freezing at first composition, and
  day grouping / weekly hours are memoised per slot list.
  Web re-check 2026-12-23: main still `654b6e9` merged
  through #124, no open PRs — nothing new to backport.
- Web #121 polish audit fixes: achievements All/Unlocked/Locked
  filter with Locked chip and empty-state recovery; dead
  clear-search X fixed in Question Bank and Notebooks; filtered Card Browser / Question
  Bank empty states offer Clear filters. Perf: Card Browser
  caches its derived card list per library.
- Deck merge/split (web deck-tools parity, closing the recorded
  gap): merge two or more decks from Library multi-select, split
  a deck by tag or size from deck detail. Questions dedupe
  first-wins, SRS keeps the more advanced card, flags union,
  notes merge first-wins, split partitions by position with
  floored/clamped size (NaN → 1); preserved exam-grade questions
  and card rows follow their cards. Sources are replaced in one
  transactional swap with the pre-merge/split library kept as
  the recovery generation. EN/FIL strings, unit + instrumentation
  tests.
- Web #117–#124 backport (web main `654b6e9`, no open PRs):
  fail-closed grading for empty structured exam questions,
  corrupt-state repair (progress/concept/SRS-ease clamps,
  legacy night-owl flags), unsupported backup envelope
  versions refused, XP level saturation in Create, and
  Potato/reduced-motion stilling imperative scroll.
  Index Edition (#119/#120) ported in Android terms inside the
  spacious redesign: graph-paper background, index-tab
  eyebrows, ink page-title rule, squared mono chips/KPI
  labels/skeletons, ruled empty states, A/B/C/D answer keys,
  and the #117 sparkline on Home's real 7-day series.
  (Deck-tools merge/split, then a known gap, has since been
  built — see above and `docs/WEB-PARITY.md`.)
- Raw `performClick` sweep: last 41 androidTest sites outside a
  guarded `clickNode` helper routed through it (5s fail-fast on a
  missing node + semantics-action fallback for not-fully-visible
  nodes, all 17 androidTest files); the instrumentation-coverage
  gate now fails CI if a raw site returns. Web re-check: main
  still `1278dce`, #117/#118 still open, #119–#124 on watchlist.
- Web delta `58874a7`→`1278dce` audited (no new merged PRs;
  #117/#118 open on watchlist): Review no-decks state with
  Create action and Library search hidden when empty
  backported; dashboard tile resize and academic exam-print
  override audited as no-equivalent/theme-conflicting (see
  `docs/WEB-PARITY.md`).
- Web #114–#116 backported (web main `58874a7`, merged through
  #116, no open PRs): two-column Print Studio flow (full-width
  headings/cover/exam header, continuous two-column DOCX
  section), flattened printer-safe PDF mode (150/200/300 DPI,
  one opaque JPEG per sheet, no fonts), and typable
  cards-per-page driving N-up flashcard fronts/mirrored backs
  with answer-only backs at 6+. Print images now embed for
  real in preview/PDF/DOCX/flattened sheets, including SVG
  rasterization and question-prompt images.
- Proper Exam paper editor: create/edit papers end-to-end,
  exam-grade payload editing for all 29 question types, and
  move questions between sections.
- Shell/sidebar navigation instrumentation; 184 androidTest
  tests across 8 modules (incl. `:app`), wired into CI behind
  the instrumentation-coverage gate.
- Performance: flat list-row cards (incl. deck rows) with gated
  shadow/press layers, lazy editor pools with debounced
  validation, aggregate library observation without payload
  loads for counts, EXISTS marker checks and Default-dispatcher
  library flows.
- Release notices now cover bundled assets outside Maven: the
  generated SBOM and `THIRD-PARTY-NOTICES.md` include the OFL-1.1
  Space Grotesk / DM Sans / JetBrains Mono fonts and the vendored
  Lucide icons (ISC, MIT for Feather-derived portions) with full
  licence texts copied from the shipped `assets/licenses/` files.
  The declaration is validated against the tree on every run; an
  undeclared font/licence file fails the CI SBOM gate.
- Performance: Reader image blocks decode sampled to a 1,600 px
  longest edge (was full-size, ~48 MB for a camera photo) under a
  streaming 8 MB cap on every source, with a byte-budget LRU cache
  so scroll-back no longer re-downloads/re-decodes behind a
  skeleton; comparison-table parsing and the Home continue-rail
  sort are memoised.
- Performance: UI flows collect lifecycle-aware
  (`collectAsStateWithLifecycle`, CI-gated against regression) and
  Library/Reader list sorting/filtering is memoised instead of
  re-running per recomposition.
- Web #113 flashcard selection: deck print gains a Flashcards
  subdivision with subset (all/due/missed/bookmarked) and
  question-type filters, then How many — all, random N under a
  persisted seed (Redraw mints a new draw), or card range N..N.
  Selection applies after the filters, clamps to the pool, and
  preview/PDF/DOCX/system print print the exact set on screen.
  Flashcard fronts carry the shuffled payload (options/items/
  matching/word bank); backs carry answer + explanation once.
- Web #112 vector-PDF edge cases in Android terms: Greek/math/
  peso/LaTeX transliteration (currency preserved), visible
  counted `?` for scripts with no WinAnsi equivalent, invalid
  geometry fails loudly, empty pools print an explanation
  instead of refusing, PDF render is cancellable per sheet and
  studio export has a double-tap guard with Cancel. Web #111:
  no clipped-content banner exists — oversized cards flow
  across pages. Print preview pagination now coalesces option
  changes and paginates off the main thread.
- Release-metadata gate (`scripts/release/verify_release_metadata.py`)
  in CI and bound to the tag in the release workflow; release APK
  badging verified against gradle.properties, checksums over every
  artifact, signing-certificate report attached, `-rc.N` publishes
  as a prerelease.
- Performance: paper/dot-grid background rasters at half resolution
  (quarter bitmap memory), exam/assessment clock ticks only when
  timed and the displayed second changes.
- Assessment exam-grade direct sitting: a course quiz/final exam now
  sits its preserved exam-grade pool directly after the regular
  questions (all 20 exam-grade types through the Proper Exam input),
  weighted by item points with partial credit; short-response/essay
  items self-mark against the answer key/rubric after submit before
  the result is saved once (earned/possible marks, not just counts).
  Course-detail assessment counts include the exam-grade pool, and an
  exam-grade-only assessment is sit-able.
- Course/module checkpoint exam-grade editors: module and lesson
  checkpoint pools edit/add/delete/reorder the 20 exam-grade types
  (checkpoint blocks can point at them; they sit inline with SRS),
  preserved assessment questions are editable/deletable, removed
  lessons/assessments clear their pools, and a recovered draft that
  never loaded a stored pool cannot clear it. CI now runs the SBOM
  licence gate on every push, not only at release-tag time.
- Daily Review now includes exam-grade deck questions: due/new
  counts, the shared new-card cap, and the sitting (exam-grade
  paper first, SRS committed per deck) cover all 29 types.
- Deck editor edits exam-grade questions (type + shared fields;
  structured payloads preserved verbatim, validated on save).
- Module checkpoint answers commit SRS (exam-grade included),
  round-tripping as additive `moduleProgress.srs` in backups.
- Fixed exam-grade deck practice crediting SRS by shuffled
  position instead of question identity.
- Exam-readiness planner on Review (web Feature 128): exam date and
  daily pace persist on-device; shared-budget ready-on verdict with
  per-deck workload and dragging concepts, counting exam-grade cards.
- "I was actually right" amend (web Feature 125): correcting a miss
  restores its SRS card (lapse/ease/rep undone) instead of stacking a
  second grade; history and progress move by the exact delta.
- Exam-grade deck questions are first-class SRS cards: deck practice
  commits scheduling/history/progress per question.
- Print doc themes: all 35 web themes render in the print studio
  picker, preview, PDF and DOCX on light paper; print picker
  groups exams under their own heading.
- Build-from-course/module Proper Exams (sectioned, deduped,
  source-stamped) and Forge Exam buttons on Exams rows and reader
  course/module screens, opening Forge prefilled.
- Exam-grade questions sit: reader checkpoints render preserved
  exam-grade questions inline with grading; deck detail opens an
  ephemeral exam-grade practice paper.
- Sync Keep both: engine merges and CAS-pushes the merge before
  applying locally (fail-closed without a merger); account-page
  conflict UI behind fail-closed gates. No live sync claimed.

### Changed
- Web parity re-pinned to knowly main `58874a7` (#111–#116
  merged and backported, no open PRs; see
  `docs/WEB-PARITY.md`).
- 6.0 compact density tokens (web PR #99): gutters 16/20/24, card
  padding 16/20, PageHeader 32/28, tighter section/dialog spacing.
- Login CTA shadow no longer clips at the sheet edge; login hero is
  one brand mark; exam Flag chip stays pinned inside its card.
- Exam attempts: fingerprint allowlist at every boundary, unstamped
  attempts stamped on record; presentation shuffles memoised so the
  timer tick does not reshuffle visible questions.

- Release readiness: versioning single-sourced in `gradle.properties`,
  secret-free signing config (environment / gitignored
  `keystore.properties`, unsigned fallback so CI proves R8), tag-driven
  release workflow with signature verification + checksums, CycloneDX
  SBOM / third-party-notices generator, and `docs/RELEASING.md`.
- Accessibility/i18n hardening: visible keyboard focus rings on icon
  buttons, switches, chips, segmented control, and nav items; Paper
  input-boundary contrast raised to WCAG non-text AA; plural resources
  for count strings; Filipino terminology normalized (Aklatan) and
  reviewed.

- Repository foundation: docs, licence + brand/sample carve-out, templates, CI.
- Gradle scaffold: pinned proven stack, version catalog, module skeleton
  (`:app`, `:core:model`, `:core:contracts`, `:core:domain`,
  `:core:designsystem`, `:core:navigation`, `:data:library`,
  `:feature:home`), minSdk 26, Paper & Ink Bound Edition home shell.
- Hashed fixture corpus (backup-v2 fixtures + golden vectors) shared with
  Knowly web, verified in CI.
