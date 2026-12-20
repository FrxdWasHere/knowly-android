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
  EN/FIL strings (`strings_social.xml`, 92 keys each).

## Gate posture (fail-closed, audit §6)

Every live path is off by default and unconstructable:

1. No `INTERNET` permission, no Supabase SDK dependency, no account
   UI wired into the app by this slice.
2. `FeatureGates.closed()` is the only default. A feature opens only
   with flag + recorded `GateEvidence` (harness run id, environment,
   timestamp) + valid public `CloudConfig` + account profile +
   session. Demo/local/signed-out always deny, before any transport
   call (zero requests, unit-tested).
3. Supabase transports throw `GateClosedException` on construction
   while gated; `createOrNull(...)` returns null so wiring can simply
   omit the UI.
4. `CloudConfig` rejects `sb_secret_` and service-role JWTs. No
   service-role key exists anywhere in this slice.
5. Realtime is private-only by type (`RealtimeChannel` rejects public
   channels and any global/legacy presence topic). Joining is not
   implemented: it needs the REALTIME gate, server-side
   `realtime.messages` policies (blocker B2), and the supabase-kt
   spike decision.

Fake transports are the debug/test default. Repositories accept
`allowFakeTransportWithoutEvidence = true` only for fakes; never set
it with a live transport.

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

## The 0.4 gate change (separate, reviewed as a security change)

Only when Fred's blockers close (B1 dashboard evidence, B3 redirect
allowlist + domain, B4 rulings) and the harness passes:

- Add `INTERNET` + Network Security Config (cleartext off, system
  trust store, no user CA in release) in the same change as network
  wiring.
- Inject publishable key + project URL via CI variables Fred enters
  (SY-03); missing/half config boots local-only.
- Record `GateEvidence` per feature from the harness report
  (`HarnessReport.evidenceFor(...)` refuses partial/failing runs).
- Deep links: verified HTTPS App Links primary
  (`assetlinks.json`), `knowly://auth/callback` +
  `knowly://auth/reset-password` fallback, exported components with
  route allowlist + hostile-intent tests (AND-03).
- Social (0.5) additionally needs B2 realtime sequence and B5
  moderation ownership + MOD drill; unstaffed = no public social.

## Honest limits

- Supabase transport code follows the documented REST/PostgREST
  contract and the web inventory; live RLS/grants/RPC bodies, auth
  config, storage flags, and deletion completeness are unproven
  until the harness runs against throwaway accounts. Nothing here
  claims live behaviour.
- Chat outbox dedupe sends a client mutation id; until the backend
  honours it (CHAT-24), duplicate risk must be stated in copy.
- Duel/league scores are client-computed: UI labels duels casual;
  never gate rewards/access on them.
- Sync is not end-to-end encrypted; account UI copy says so.
- Filipino strings are a first pass, unreviewed by a native speaker.
