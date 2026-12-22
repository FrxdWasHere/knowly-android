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

Both values absent/blank compiles in as empty and login is
**fail-closed**: no transport is constructed, every auth
operation throws `GATE_CLOSED`, and zero network requests are
made. Exactly one value present is a misconfiguration and
fails Gradle configuration outright (all-or-nothing, naming
the missing piece — see `app/build.gradle.kts`); an invalid
pair that compiles in is rejected at runtime by `CloudConfig`
and the app boots local-only. The login page itself still
renders first (login-first entry): while gated it leads with
the local/demo start panel and an honest gated note, with the
account form disabled — "gated" never means a blank or absent
entry screen, and local/demo study needs no account.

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
activates the account flow. Codes are bound by PKCE (S256): GoTrue's
email redirect carries only `?code=` (signup/recover accept no client
`state` and echo none back), so the on-device pending verifier is the
binding — a code minted for another device's challenge fails exchange,
and a link with no pending flow on this device is rejected. Codes are
consumed exactly once, fragment tokens are rejected, server-error
links (`error_code=otp_expired`, query or fragment shape) are rejected
without burning the pending flow, and a rejected link never replaces
an existing session. The pending verifier persists encrypted
(AES-256-GCM, Android Keystore key) in `noBackupFilesDir` — saved
*before* the sign-up/resend/reset request, kept for 24 h to cover an
hours-later email click — so the round-trip survives process death.
Resent confirmation emails carry a fresh PKCE challenge + the same
redirect, so they return as codes instead of falling back to the Site
URL. Session tokens persist the same way (`session.bin`); backups
never carry them.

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
# SETTINGS: GET /auth/v1/settings -> HTTP 200
#   disable_signup=False mailer_autoconfirm=False
```

The probe GETs `/auth/v1/health` and `/auth/v1/settings` with only the
publishable key — no credentials, no session, no study data. Health
proves the endpoint answers; settings proves the gateway accepts the
key for this project (401 = wrong key/URL) and reports the two public
posture booleans that decide which flow a real sign-in exercises
(signup disabled? email autoconfirm on?). It never prints the key, the
project URL, or the response body. Without config it prints
`NOT CONFIGURED`, makes no request, and exits 2. CI runs it
non-blocking on every build (the Actions variables are the one place
the config exists), so each run log carries the anonymous proof. The
in-app `AccountAuthGateway.probeAuthEndpoint()` is the health half
only.

## Still unproven

- A real sign-in / sign-up / confirmation-email / reset round-trip
  with maintainer credentials on a device (redirects are confirmed
  allowlisted; the live flow itself has not been exercised yet). The
  anonymous probe above is the ceiling without credentials: it cannot
  prove email delivery, the redirect allowlist actually matching, or
  PKCE exchange against the live project.
- Shell reset/startup completion is wired but not device-proven:
  the login page requests the reset email ("Forgot your
  password?"), an accepted reset link opens the password-entry
  screen (`changePassword`; submit routes to the dashboard as an
  existing account, cancel signs the reset session out to login),
  and startup restores + `refreshIfNeeded`-proves the stored
  session for account/no-choice entries (revoked/corrupt routes
  back to login-first; offline keeps the session). None of this
  has run against the live project or on a device yet.
- Account deletion RPC (`delete_my_account`) existence/completeness.
- Everything data-shaped: RLS/grants, sync, social, realtime — still
  gated on the authorization harness.
