# Knowly for Android

Native Android Knowly: turn your own study material into active recall and
measurable progress — offline first, no account required to study (the
login page comes first; local/demo choices there need no account), no AI
inside the app, no ads, no analytics, no subscriptions.

> Status: **pre-release development** (web parity pin `1f31f7c`,
> merged through PR #124 plus one direct commit, no open PRs;
> see `docs/WEB-PARITY.md`).
> The offline study loop (import → library → study → Review/SRS →
> export), bottom-bar shell with its own Import item, login-first entry
> (new/local/demo → onboarding, existing account → dashboard),
> reader, create/Forge, study systems, notebooks, Proper Exams with
> all 29 question types (exam paper editor included), and print
> (two-column flow, flattened printer-safe PDF, typable
> cards-per-page N-up flashcards, real image/SVG embedding) are
> built, with 1,544 JVM unit `@Test`s in 184 files across all 16
> modules and 283 instrumentation `@Test`s in 26 files across
> 8 modules wired into CI (lint, R8 release assemble, and the
> API 26 emulator job). Source counts recounted 2026-12-28;
> per-commit proof is that commit's green CI run, not this
> line. Account login is wired fail-closed behind
> build-time Supabase public config (docs/SUPABASE-AUTH.md);
> sync/social surfaces are live-wired since 2026-12-27
> (gates removed) but not live-proven until authenticated
> device evidence exists. Nothing here is a signed release yet; see
> `docs/RELEASING.md`.

## Principles

- **Local-first.** Install, import, study, review, back up, and export work
  without an account or a network connection.
- **Native, no WebView shell.** Kotlin + Jetpack Compose + Material 3,
  single Activity, minimum Android 8.0 / API 26.
- **No AI inside Knowly.** Prompt Forge creates prompts for
  an external LLM you choose and validates returned JSON locally.
- **Paper & Ink, Bound Edition.** Warm paper or night canvas, hairlines,
  one coral accent, cards 18dp, dark surfaces match the background exactly
  (never a grey box), papers always render light. Dynamic colour is off.
- **English + Filipino** UI from 0.1, WCAG 2.2 AA adapted to Android,
  48dp minimum targets.
- **Answers shuffle everywhere** presentation requires it; stored authored
  order is never overwritten by a shuffled presentation.

## Release ladder

Phase 0 Prove → **0.1 Study** (offline deck study) → 0.2 Read (structured
content) → 0.3 Create (editors, Prompt Forge) → 0.4 Sync (optional account)
→ 0.5 Social → 0.6 Notebooks/Media/Print → 1.0 only if earlier
releases prove value and maintainability. Each release is independently
useful; no placeholder tabs or dead buttons. The ladder is release
sequencing, not feature absence: in this pre-release tree the Read,
Create, Notebooks, and Print surfaces are already built ahead of
their ladder rungs, while Sync/Social live paths stay gated behind
live-backend evidence.

## Building

Requirements: JDK 17, Android SDK platform 37.2, build-tools 36.0.0.

```sh
./gradlew :app:assembleDebug
./gradlew testDebugUnitTest test
./gradlew lintDebug
```

Versions live only in `gradle/libs.versions.toml`. The pinned stack
(Gradle 9.8.1, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00,
Navigation 3 1.2.2, Hilt 2.61, Room 2.8.5, DataStore 1.3.0) was proven to
build together in Phase 0; bump Gradle/AGP/Kotlin together only when
Kotlin's compatibility table covers the new pair, and re-prove the build.

Distribution is a signed universal APK via GitHub Releases (no Play Store
requirement). Signing keys are custodied by the maintainer and never
committed; `docs/RELEASING.md` is the release runbook (versioning in
`gradle.properties`, signing via environment/`keystore.properties`, SBOM
+ third-party notices generated per release).

## Layout

See `docs/ARCHITECTURE.md` for the module tree and dependency rules, and
`fixtures/README.md` for the shared web/Android fixture corpus.

## Contributing / support / security

- `CONTRIBUTING.md` — workflow (maintainer merges; one vertical slice per PR)
- `SUPPORT.md` — where to get help
- `PRIVACY.md` — privacy posture (local-first, no tracking)
- `SECURITY.md` — how to report vulnerabilities
- `LICENSE` — MIT for code; brand/sample assets are carved out (see `NOTICE.md`)

Knowly web is a separate project; this is the native Android app. Backup-v2
and deck JSON compatibility with web is a hard contract, guarded by the
fixture corpus in `fixtures/`.
