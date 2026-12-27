# Backend contract gaps — gate-removal probes (Track J, 2026-12-28)

Source of truth for every claim below: web repo `FrxdWasHere/knowly`
main `1f31f7c38a61d77efddc0474c0f286d1850130da`, read read-only via
the GitHub helper, plus the 2026-12-27 live anon probes. **No SQL in
this file has been run.** SQL blocks are written in leak-fix pack
style (diagnostics → migration → verification → rollback) for Fred
to run in the Supabase dashboard SQL editor, in order, sending the
diagnostics output back before any migration.

## 1. `prune_user_app_state_chunks` — signature was already exact

Verified true signature (web `src/lib/cloud-app-state.ts`
`reclaimObsoleteChunks` + `supabase/migrations/20261217110000_unlimited_sync_chunks.sql`):

```sql
prune_user_app_state_chunks(
  p_grace_seconds integer,
  p_expected_user uuid,
  p_expected_updated_at timestamptz default null
) returns integer
-- revoke all ... from public, anon;
-- grant execute ... to authenticated;
```

Android already sent exactly `p_grace_seconds` (900 routine = web's
15-minute `CHUNK_RECLAIM_GRACE_MS / 1000`, 0 on erase) and
`p_expected_user`, plus `p_expected_updated_at` on erase. The live
404 `PGRST202` from the probes is the expected **anon** view: anon
has no EXECUTE, so PostgREST hides the function from that role's
schema cache. It is not a parameter-name mismatch, and renaming
parameters would fix nothing.

What an **authenticated** 404 would mean instead: migration
`20261217110000` is not applied live, or the PostgREST schema cache
is stale. Diagnostics (read-only, Fred-run) to distinguish:

```sql
-- Q1: does the function exist, with what signature and grants?
select p.proname,
       pg_get_function_identity_arguments(p.oid) as args,
       p.proacl
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public'
  and p.proname = 'prune_user_app_state_chunks';
-- EXPECTED: 1 row, args =
--   'p_grace_seconds integer, p_expected_user uuid,
--    p_expected_updated_at timestamptz',
-- proacl grants EXECUTE to authenticated, not to anon/public.
-- 0 rows => migration 20261217110000 was never applied live;
-- apply it (web repo) rather than changing any client.
```

Android change shipped with this doc: routine prune now defers
**every** failure silently (web contract `if (!options.force)
return;`), not just 404; erase still returns unproven (`false`, no
row DELETE) on any non-2xx prune. Wire body pinned by
`core/sync/.../SyncPruneRpcTest` (4 tests).

## 2. Privacy toggles — no server columns under any name

Web check (2026-12-28): the generated `profiles` Row in
`src/integrations/supabase/types.ts` has exactly 24 columns
(`avatar_emoji, avatar_image, avatar_frame, banner, bio, created_at,
current_streak, daily_goal, display_name, focus_subjects,
grade_level, id, invite_code, is_verified, longest_streak,
nameplate, onboarding_complete, profile_effect, school,
study_reason, theme_color, total_xp, updated_at, username`) — none
privacy-shaped. Web privacy toggles are **per-device localStorage
only** (`src/lib/social/privacy-preferences.ts`, key
`knowly.privacy.v1`): 5 toggles (`showPresence, sendTyping,
sendReadReceipts, shareActivity, joinLeagues`), all defaulting
**true** to preserve prior behaviour.

Android has 7 toggles, all defaulting **false** (private by
default). That divergence is a product ruling, not a bug to
silently "fix" toward web defaults. Until server storage exists,
Android keeps the honest failure: `updatePrivacy` throws, the UI
surfaces it and keeps showing private defaults. Nothing pretends
to persist.

### SQL addition needed (Fred-run, not run)

Do **not** add the columns to `profiles`: profile rows are readable
by friends/pending counterparts/group co-members (web
`profiles.ts`), so privacy settings would leak to exactly the
people they gate. Use an owner-only table instead.

```sql
-- STEP 1 DIAGNOSTICS (read-only). Send output back before step 2.
select table_name, column_name
from information_schema.columns
where table_schema = 'public'
  and (table_name = 'user_privacy_settings'
       or column_name ilike '%privacy%'
       or column_name ilike '%visible%');
-- EXPECTED today: 0 rows. STOP if anything returns — names differ
-- live from what the clients imply; adjust before migrating.
```

```sql
-- STEP 2 MIGRATION. Run only after step 1 returns 0 rows.
begin;
create table public.user_privacy_settings (
  user_id uuid primary key references auth.users (id) on delete cascade,
  profile_public boolean not null default false,
  activity_visible_to_friends boolean not null default false,
  presence_visible boolean not null default false,
  typing_indicators boolean not null default false,
  read_receipts boolean not null default false,
  league_visible boolean not null default false,
  notification_previews boolean not null default false,
  updated_at timestamptz not null default now()
);
alter table public.user_privacy_settings enable row level security;
create policy "own privacy settings read"
  on public.user_privacy_settings for select to authenticated
  using ((select auth.uid()) = user_id);
create policy "own privacy settings insert"
  on public.user_privacy_settings for insert to authenticated
  with check ((select auth.uid()) = user_id);
create policy "own privacy settings update"
  on public.user_privacy_settings for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);
create policy "own privacy settings delete"
  on public.user_privacy_settings for delete to authenticated
  using ((select auth.uid()) = user_id);
revoke all on public.user_privacy_settings from public, anon;
grant select, insert, update, delete
  on public.user_privacy_settings to authenticated;
commit;
-- EXPECTED: "Success. No rows returned".
```

```sql
-- STEP 3 VERIFICATION (read-only).
select policyname, cmd, roles from pg_policies
where schemaname = 'public' and tablename = 'user_privacy_settings'
order by policyname;
-- EXPECTED: exactly the 4 policies above, roles = {authenticated}.
-- Manual: as user A, upsert own row (works); select user B's row
-- (0 rows); anon select (permission denied / 0 rows).
```

```sql
-- STEP 4 ROLLBACK (only if step 2/3 went wrong).
drop table if exists public.user_privacy_settings;
```

After verification, Android wiring is one method:
`SupabaseSocialTransport.updatePrivacy` becomes an upsert
(`POST /rest/v1/user_privacy_settings?on_conflict=user_id`,
`Prefer: resolution=merge-duplicates,return=minimal`) and a new
read path hydrates the toggles. **Storage alone does not enforce
anything**: presence/typing/receipts are client broadcasts (each
client must honour its own toggles, like web), and league/activity
writes need server-side checks before `league_visible` /
`activity_visible_to_friends` mean anything against a direct-API
caller. Enforcement is a separate, larger change — do not claim
the toggles "work" from the table landing.

## 3. Chat duplicate-send — no server dedupe; client guard shipped

Web check: `chat_messages` Row has exactly 14 columns (`body,
created_at, id, sender_id, thread_id, reply_to_message_id,
edited_at, deleted_for, kind, attachment_url, attachment_meta,
forwarded_from, pinned_at, pinned_by`). `client_mutation_id`
appears **0 times** in the whole web repo; the web send path
(`src/lib/social/chat.ts` `sendMessage`) inserts
`{thread_id, sender_id, body}` (+ optional reply/kind/attachment
fields) with no idempotency key. A retried insert stores twice.

Shipped client-side guard (process-local, honestly not
exactly-once):

- `SocialRepository.sendMessage` coalesces **concurrent** identical
  sends (double-tap / UI retry while in flight) into one transport
  call; after a send settles, the same text sends again normally.
  An outbox retry can pass its original `clientMutationId` back in.
- `SupabaseSocialTransport.sendMessage` remembers the last 128
  mutation ids: a settled id returns the cached message without
  re-POSTing; an outcome-unknown id (response lost) reconciles
  against the thread (own identical message at/after attempt
  start, 5 s skew) before re-POSTing; a definite HTTP refusal
  clears the id for a plain retry.

Residual risk, stated plainly: process death between server commit
and response, or a retry from another device, can still duplicate.
Only the server column closes that:

```sql
-- STEP 1 DIAGNOSTICS (read-only).
select column_name from information_schema.columns
where table_schema = 'public' and table_name = 'chat_messages'
  and column_name = 'client_mutation_id';
-- EXPECTED today: 0 rows. STOP if it returns — already added.

-- STEP 2 MIGRATION (after step 1 = 0 rows).
begin;
alter table public.chat_messages
  add column client_mutation_id uuid;
create unique index chat_messages_sender_mutation_uidx
  on public.chat_messages (sender_id, client_mutation_id)
  where client_mutation_id is not null;
commit;
-- Partial index: legacy/web rows stay NULL and never collide.
-- Web must start sending the id too, or web retries still dupe.

-- STEP 3 VERIFICATION: insert same (sender_id, client_mutation_id)
-- twice as one user => second insert fails 23505. Different
-- sender, same mutation id => succeeds. NULL id twice => succeeds.

-- STEP 4 ROLLBACK.
drop index if exists public.chat_messages_sender_mutation_uidx;
alter table public.chat_messages drop column if exists client_mutation_id;
```

Client follow-up once verified: send `client_mutation_id` in the
insert and treat 23505 as "already sent — fetch and return the
existing row", replacing the reconciliation heuristic.

## 4. `join_live_room_by_code` identity-check ordering — document only

Signature from web types: `join_live_room_by_code(p_code text,
p_user_id uuid, p_display_name text)` returning the room row; web
`src/lib/social/rooms.ts` passes `p_user_id: auth.userId`. Android
does not call this RPC yet (join-by-code is study rooms only).

Flag: the identity check (`auth.uid()` is not null and
`p_user_id = auth.uid()`) must be the **first** thing the function
does, before any room lookup. If room existence/status is checked
first, a mismatched or anon caller gets an error oracle — distinct
"room not found" vs "already started" vs identity errors leak
whether a guessed 6-char code exists and its state, to callers who
have proven no identity at all. The function body is **not in the
web repo** (private manual migration; the baseline scaffold only
mentions it), so ordering cannot be verified from source — the
probe behaviour is the evidence, and the fix is server-side.

Fred SQL-pack candidate (diagnostics first, do not run blind):

```sql
-- STEP 1 DIAGNOSTICS (read-only): read the live body + grants.
select pg_get_functiondef(p.oid) as definition, p.proacl
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public'
  and p.proname = 'join_live_room_by_code';
-- Send the definition back. Check, in order:
--   1. Is EXECUTE revoked from anon/public?
--   2. Is the auth.uid()/p_user_id check before the room SELECT?
--   3. Do not-found / already-started / identity errors differ in
--      a way an unauthenticated caller can distinguish?
-- Same three questions for join_study_room_by_code.
```

```sql
-- STEP 2 MIGRATION sketch (write only after seeing step 1 output;
-- body must be the live body with ONLY the ordering changed):
--   begin
--     if auth.uid() is null or p_user_id is distinct from auth.uid() then
--       raise exception 'cannot join a room as another user';
--     end if;
--     -- ... existing room lookup / status / insert, unchanged ...
--   end;
-- plus: revoke all on function
--   public.join_live_room_by_code(text, uuid, text) from public, anon;
--       grant execute on function
--   public.join_live_room_by_code(text, uuid, text) to authenticated;
-- (adjust arg types to the live signature from step 1)
```

Verification after any fix: anon call with a real code and with a
fake code return the **same** identity error; authenticated call
with someone else's `p_user_id` returns the identity error for
both real and fake codes; legitimate join still works. Until
then, Android must not wire live-room join-by-code, and must keep
sending only its own session id (as the study-room path does).
