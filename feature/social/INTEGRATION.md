# Wave 2 account / sync / social — integration contract

Modules added by this slice (nothing else was edited):

- `core/identity` — cloud gating (`NetworkPolicy`, `FeatureGates`,
  `CloudConfig`), PKCE + callback parsing, Keystore-backed encrypted
  session store, `AuthTransport` (fake + gated Supabase REST),
  `IdentityRepository`, authorization-harness catalogue
  (`AuthorizationHarness`, ANON/AUTH/SYNC/SHARE/SOCIAL/CHAT/RT/ROOM/
  COMP/PUSH/DEL/MOD/AND cases).
- `core/sync` — chunked CAS sync codec (formats 1/2/3, 512 KiB
  chunks, SHA-256, guards, Potato stripping), `SyncTransport`
  (fake + gated Supabase PostgREST), `SyncEngine` (resumable staged
  upload, conflict, ambiguous-flip, recovery-before-apply, proven
  erase).
- `feature/social` — social domain + `SocialTransport` (fake + gated
  Supabase REST), `SocialRepository`, Bound Edition UI
  (`SocialScreen`, `AccountScreen`, `AccountDeletionSection`,
  `SyncConflictScreen`, block/report dialogs, privacy section),
  EN/FIL strings (`strings_social.xml`, 133 keys each:
  132 strings + 1 plurals, recounted 2026-12-23).

## Gate posture (REMOVED 2026-12-27, owner ruling "Remove gates")

Sync/social/realtime/rooms/competition/share are LIVE against the
real Supabase backend for signed-in account users. They are no
longer held behind dashboard/moderation/schema or harness evidence.

1. Production wiring (`AccountAuthGateway.liveGates`) enables every
   `CloudFeature` when a valid public config is compiled in; without
   config there is no backend and everything stays closed.
2. Remaining checks are auth invariants, not gates: account
   (non-demo, non-local) profile + live session + valid config.
   Demo/local/signed-out record zero requests (unit-tested).
3. Live schema verified by anon probes 2026-12-27 (see
   `SupabaseSocialTransport` header): blocks live on
   `friendships.blocked_by`, reports are `chat_reports`, activity is
   `activity_events`, share token is the client-generated
   `share_links.share_token` (43-char base64url; the row id is a
   separate uuid, and `payload` is NOT NULL — corrected Track U
   2026-12-28 against web 1f31f7c `share-links.ts`, the earlier
   payload-less insert could never succeed live), room
   join RPC is `join_study_room_by_code(p_code, p_display_name,
   p_user_id)` and the server rejects joining as another user.
   Anon writes are RLS-denied on every table probed; anon reads
   return zero rows. `profiles` has no privacy columns, so privacy
   toggles fail honestly instead of pretending to save. Backend
   contract gaps from these probes (prune RPC signature, privacy
   storage SQL, chat dedupe, join-live-room identity ordering) are
   tracked in `docs/BACKEND-CONTRACT-GAPS.md` (Track J 2026-12-28,
   verified against web main 1f31f7c).
4. Realtime joining is implemented (Track N 2026-12-28):
   `RealtimeClient` speaks Phoenix vsn 1.0.0 over a hand-rolled
   RFC 6455 wss socket (`TlsWebSocket`, no new dependency), private
   channels only (`"private": true` hard-coded; descriptors ban
   `chat-presence:*`/global topics by type). Topics:
   `chat-thread:<id>` (postgres_changes + presence + typing),
   `room:<id>`, `study-room:<id>`, `chat-notifications:<uid>`,
   `friendships:incoming:<uid>`. Join rejection/timeout/disconnect
   — the expected state until Fred runs the `realtime.messages`
   policy migration — falls back to REST refresh (immediate + 30s
   poll) with presence/typing hidden, never faked; retries back
   off 5s→60s and never downgrade to a public channel. Web
   channels are still public incl. `chat-presence:global` until
   Fred merges `WEB-realtime-private-channels.patch` — flagged, not
   re-gated. Live join is unverified until the SQL + a signed-in
   device run.
5. `CloudConfig` rejects `sb_secret_` and service-role JWTs.

Fake transports remain the test default. Repositories accept
`allowFakeTransportWithoutEvidence = true` only for fakes.

## Wiring (done — historical checklist below)

`:core:identity`, `:core:sync`, and `:feature:social` are in
`settings.gradle.kts` and depended on by `:app`; login-first
entry is wired with ACCOUNT login fail-closed behind build-time
config (docs/SUPABASE-AUTH.md), while sync/social data features
stay gated as described above.

## Wiring the integrator must do (not done here, by design)

1. `settings.gradle.kts`: add
   `include(":core:identity")`, `include(":core:sync")`,
   `include(":feature:social")`.
2. `app/build.gradle.kts`: depend on the three modules; construct
   repositories with `FeatureGates.closed()` and `config = null`
   until gate evidence exists (account/social UI then renders the
   honest gated state, demo shows the demo banner).
3. Session store file must live in `Context.noBackupFilesDir`
   (`FileSessionStore(File(noBackupFilesDir, "session.bin"), codec)`
   with `AndroidKeystoreSessionKeyProvider`). Backup rules already
   exclude everything; keep tokens/PKCE excluded if ever loosened.
4. Profile kind mapping: demo profile → `ProfileKind.DEMO`, local
   library → `LOCAL`, account library → `ACCOUNT`. Demo must never
   hold a session; exit-demo clears demo generations only.
5. Account switch: stop sync/realtime, clear account-scoped caches,
   then `IdentityRepository.switchAccount(...)` (generation counter
   discards stale completions).
6. Sync snapshot source/sink: the engine takes/produces the whole-
   library JSON string; the data layer owns serialising Room state
   (device-local fields are stripped by the engine, but the data
   layer should not emit Potato/demo fields in the first place) and
   applying a pulled snapshot transactionally after the recovery
   snapshot the engine saves.

## Historical: the 0.4 gate change (superseded 2026-12-27)

ACCOUNT login shipped ahead of the data features (2026-12-22, B3
redirect allowlist confirmed): `INTERNET` + Network Security Config
(cleartext off, system trust anchors only), publishable key + project
URL injected via CI variables (missing/half config boots local-only),
and `knowly://auth/callback` + `knowly://auth/reset-password` deep
links with route allowlist + PKCE/state binding. See
docs/SUPABASE-AUTH.md.

Still required before any data feature opens:

- Record `GateEvidence` per feature from the harness report
  (`HarnessReport.evidenceFor(...)` refuses partial/failing runs).
- Verified HTTPS App Links (`assetlinks.json`) as the primary route
  once a domain exists; the custom scheme remains the fallback.
- Social (0.5) additionally needs B2 realtime sequence and B5
  moderation ownership + MOD drill; unstaffed = no public social.

## Honest limits

- Supabase transport code follows the documented REST/PostgREST
  contract and the web inventory; live RLS/grants/RPC bodies, auth
  config, storage flags, and deletion completeness are unproven
  until the harness runs against throwaway accounts. Nothing here
  claims live behaviour.
- Chat dedupe is client-side only (in-flight coalescing +
  mutation-id cache/reconciliation, Track J); until the backend
  honours `client_mutation_id` (CHAT-24, SQL in
  `docs/BACKEND-CONTRACT-GAPS.md` §3), residual duplicate risk
  must be stated in copy.
- Duel/league scores are client-computed: UI labels duels casual;
  never gate rewards/access on them.
- Sync is not end-to-end encrypted; account UI copy says so.
- Filipino strings are a first pass, unreviewed by a native speaker.

## Live-room create (Track U, 2026-12-28)

Hosting is enabled: `LiveRoomRoute` takes the host's local decks,
the create form is a deck picker (raceable-question counts,
5/10/15/20, count clamped to the eligible pool), and
`SocialRepository.hostLiveRoom` prepares the snapshot exactly as
web `live-snapshot.ts` — eligible-only ShareSnapshot v1 payload in
`share_links.payload`, scoped `live-room:<random>` resource id
(never the deck id), anyone-with-token visibility, 7-day expiry —
then creates the room with the token as `deck_snapshot_id`.
Snapshot-stage and room-stage failures surface separately; a
flashcard-only deck is refused before any network call.
Join-by-code remains unwired (unverified RPC ordering, §4 of
`docs/BACKEND-CONTRACT-GAPS.md`). Live create is unverified until
a signed-in device run against the real backend.
