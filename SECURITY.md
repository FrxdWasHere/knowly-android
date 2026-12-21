# Security policy

## Reporting a vulnerability

Please report security issues privately first: open a GitHub security
advisory on this repository (Security → Advisories → Report a vulnerability)
rather than a public issue. Include the app version, Android version,
device, and reproduction steps. Do not include other people's study data,
backups, or credentials in a report.

## Supported versions

Only the latest GitHub Release is supported. There is no forced-update or
store rollback mechanism; a rollback is a new release, and backup-v2 export
is the data-rollback path in every release.

## Security posture (0.1)

- Local-first: local/demo study is network-isolated by construction.
  The INTERNET permission exists only for optional Supabase account
  login (docs/SUPABASE-AUTH.md): fail-closed without the public client
  config compiled in, HTTPS-only with system trust anchors, PKCE +
  state-bound deep links, Keystore-encrypted session storage, and no
  secret/service-role key ever in the client (rejected at runtime).
- Imported files are hostile until proven otherwise: bounded, sniffed,
  strictly validated, previewed, and applied transactionally. A failed
  import leaves the existing library byte-intact.
- The backup parser is total: typed errors with paths, never uncaught
  exceptions on damaged files.
- No analytics/ads/tracking SDKs. No AI calls or model API keys.
- Signing keys are custodied by the maintainer with encrypted backups; the
  signing-certificate fingerprint and APK checksums are published with each
  release.

Sync/social releases (0.4+) ship only after anonymous + two-account
authorization tests, moderation, privacy, and account-deletion gates pass.
