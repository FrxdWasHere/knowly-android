# Supabase account login (Android)

Optional account login against Supabase Auth. Local and demo study
never need an account and make zero network requests; signing in never
uploads, adopts, or merges a local/demo library (that decision belongs
to the sync flow, separately gated).

## Public client config (build time, fail-closed)

Only two values are compiled in, via `BuildConfig.SUPABASE_URL` and
`BuildConfig.SUPABASE_PUBLISHABLE_KEY`:

- the Supabase project URL (`https://<project>.supabase.co`), and
- the **publishable / anon key**. It ships in every client by design;
  authorization is enforced server-side (RLS). A **secret or
  service-role key must never be supplied** — `CloudConfig` rejects one
  at runtime and the app boots local-only. If one ever ships in a
  build, the fix is key rotation, not deletion.

Nothing is hardcoded or committed. `app/build.gradle.kts` reads, in
order:

1. Environment variables `SUPABASE_URL` / `SUPABASE_PUBLISHABLE_KEY`.
   CI and release workflows pass GitHub Actions **variables** (not
   secrets) of the same names — repo → Settings → Secrets and
   variables → Actions → Variables.
2. Gradle properties `knowly.supabaseUrl` /
   `knowly.supabasePublishableKey` (e.g. in `~/.gradle/gradle.properties`
   or `-P` flags — never in the repo's `gradle.properties`).

Absent, blank, half, or invalid config compiles in as empty/invalid and
login is **fail-closed**: no transport is constructed, no account UI
should render (`AccountAuthGateway.isConfigured == false`), every auth
operation throws `GATE_CLOSED`, and zero network requests are made.

## What opens, what stays gated

Supplying valid config opens **only** the `ACCOUNT` feature (sign-up,
sign-in, confirmation, password reset, refresh, sign-out). The gate
basis is recorded in `AccountAuthGateway.accountLoginGates`: the
maintainer confirmed the Supabase Auth redirect allowlist on
2026-12-22, and supplying the config at build time is the deliberate
enabling act. That is **not** authorization-harness evidence. Sync,
social, realtime, sharing, and every other data feature remain gated
until their own harness runs pass (see `feature/social/INTEGRATION.md`).

## Deep links

Supabase Auth redirect allowlist (confirmed 2026-12-22):

- `knowly://auth/callback` — email confirmation
- `knowly://auth/reset-password` — password reset

The manifest declares exact scheme/host/path intent filters on
`MainActivity` (`singleTop`). The shell forwards links:

```kotlin
// onCreate / onNewIntent
if (accountAuth.beginAccountFlow(currentProfileKind)) {
    lifecycleScope.launch { accountAuth.handleDeepLink(intent.dataString) }
}
```

Demo is refused by `beginAccountFlow`; a hostile link alone never
activates the account flow. Codes are bound by PKCE (S256) + random
state, consumed exactly once, fragment tokens are rejected, and a
rejected link never replaces an existing session. The pending
verifier/state persist encrypted (AES-256-GCM, Android Keystore key) in
`noBackupFilesDir`, so the email round-trip survives process death.
Session tokens persist the same way (`session.bin`); backups never
carry them.

## Network posture / privacy review

- `INTERNET` permission is declared for account login only. There is
  no `ACCESS_NETWORK_STATE`, no analytics/ads/tracking SDK, no AI call.
- Cleartext is refused (`usesCleartextTraffic=false` + network
  security config trusting **system CAs only**, debug and release).
- Requests go only to the configured Supabase project over HTTPS,
  only when the user explicitly uses the account flow (or a session
  refresh they initiated). Nothing probes or phones home at startup.
- Passwords pass to the Auth endpoint once over TLS and are never
  stored or logged. `CloudConfig`, `Session`, `PendingAuth`, and
  `HttpRequest` all redact secrets in `toString`.
- See `PRIVACY.md` for the user-facing statement.

## Anonymous proof (no credentials needed)

With config in the environment:

```sh
SUPABASE_URL=… SUPABASE_PUBLISHABLE_KEY=… python3 scripts/supabase-auth-probe.py
# REACHABLE: GET /auth/v1/health -> HTTP 200
```

The probe (and the in-app `AccountAuthGateway.probeAuthEndpoint()`)
GETs `/auth/v1/health` with only the publishable key — no credentials,
no session, no study data — and reports the HTTP status only. Without
config it prints `NOT CONFIGURED`, makes no request, and exits 2.

## Still unproven

- A real sign-in / sign-up / confirmation-email / reset round-trip
  with maintainer credentials on a device (redirects are confirmed
  allowlisted; the live flow itself has not been exercised yet).
- Account deletion RPC (`delete_my_account`) existence/completeness.
- Everything data-shaped: RLS/grants, sync, social, realtime — still
  gated on the authorization harness.
