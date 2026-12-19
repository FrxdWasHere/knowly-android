# Architecture

Knowly Android is a native Kotlin + Jetpack Compose + Material 3 app,
single Activity, offline-first, minSdk 26 (Android 8.0), target/compile
SDK 37 (compile minor level 2, required by Compose 1.13). Dynamic colour
is off; Paper & Ink Bound Edition tokens own the identity.

## Modules that exist now (S-02)

| Module | Kind | Purpose |
|---|---|---|
| `:app` | Android app | Composition root: Application, single Activity, NavDisplay wiring |
| `:core:model` | Pure Kotlin | Domain types/IDs/enums; stdlib only, zero Android |
| `:core:contracts` | Pure Kotlin | Wire schemas + validation reports; zero Android |
| `:core:domain` | Pure Kotlin | Grading/shuffle/SRS/session rules; zero Android |
| `:core:designsystem` | Android library | Paper & Ink tokens, theme, paper surface |
| `:core:navigation` | Android library | Typed route keys (Navigation 3) |
| `:data:library` | Pure Kotlin | Library repository interfaces (implementations land with import/data PRs) |
| `:feature:home` | Android library | Home destination shell |

## Modules created by later 0.1 PRs (23-module ceiling)

`:core:database` (Room), `:core:datastore`, `:core:files`, `:core:platform`,
`:core:testing`, `:data:profile`, `:data:learning`, `:feature:onboarding`,
`:feature:library`, `:feature:study`, `:feature:review`, `:feature:more`,
`:feature:settings`, `:benchmark`, `:baselineprofile`. A module is created
by the PR that first needs it — no empty architecture. Deliberately absent
in 0.1: any network/account/social/notebook/Forge/print module. Their
absence is a feature (demo zero-network is partly proved by there being no
network module to construct).

## Dependency rules (CI-enforced as the build grows)

```text
:app            → features, :data:*, :core:navigation, :core:designsystem
feature:*       → :core:designsystem, :core:navigation, :core:model,
                  :core:domain, data:* repository interfaces
data:*          → :core:model, :core:contracts, :core:domain
                  (+ :core:database/:core:datastore/:core:files when they exist)
:core:designsystem → Compose/Material only; no data, no navigation, no logic
:core:domain    → :core:model, :core:contracts; stdlib + serialization; zero Android
:core:contracts → :core:model; stdlib + serialization; zero Android
:core:model     → stdlib only; zero Android
```

Forbidden: `feature:* → feature:*`; anything → `:app`; UI/ViewModels →
DAOs/DataStore/file paths/`Context` directly; version literals outside
`gradle/libs.versions.toml`; any network type in 0.1.

## Stack (pinned, proven to build together in Phase 0)

JDK 17 · Gradle 9.8.1 · AGP 9.5.3 (built-in Kotlin; no
`org.jetbrains.kotlin.android` plugin) · Kotlin 2.5.0 · Compose BOM
2026.12.00 (ui 1.13.1, material3 1.5.0) · Navigation 3 1.2.2 · Hilt 2.61 ·
Room 2.8.5 · DataStore 1.3.0 · coroutines 1.11.0 · serialization 1.13.0.
WorkManager is **out of 0.1** (its permissions conflict with the
offline/no-account promise). Universal APK; platform FTS4 shadow-text
search when search lands. Bump Gradle/AGP/Kotlin together only when
Kotlin's compatibility table covers the pair, re-proving the build.

## Contracts

Backup-v2/deck compatibility with Knowly web is guarded by `fixtures/`
(hashed corpus + golden vectors). Strict structured import and tolerant
backup restore are separate regimes. Potato Mode is device-local: stripped
on export, ignored on import. Manifest counts are recomputed, byteSize is
true, the parser is total (typed errors, never throws), shuffling is
seeded (mulberry32), grading is binary parity with web.
