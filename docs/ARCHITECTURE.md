# Architecture

Knowly Android is a native Kotlin + Jetpack Compose + Material 3 app,
single Activity, offline-first, minSdk 26 (Android 8.0), target/compile
SDK 37 (compile minor level 2, required by Compose 1.13). Dynamic colour
is off; Paper & Ink Bound Edition tokens own the identity.

## Modules that exist now (16, per `settings.gradle.kts`)

| Module | Kind | Purpose |
|---|---|---|
| `:app` | Android app | Composition root: Application, single Activity, bottom-bar shell + NavDisplay wiring, login-first entry |
| `:core:model` | Pure Kotlin | Domain types/IDs/enums incl. the 9-type deck `QuestionType`, the 29-type `ExamQuestionType` (9 native + 20 exam-grade), and the 17-type course/module `BlockType` (7 core + 10 structured); stdlib only, zero Android |
| `:core:contracts` | Pure Kotlin | Wire schemas + validation reports; zero Android |
| `:core:domain` | Pure Kotlin | Grading/shuffle/SRS/session rules; zero Android |
| `:core:designsystem` | Android library | Paper & Ink tokens, theme, paper surface, `KnowlyBottomBar` |
| `:core:navigation` | Android library | Typed route keys (Navigation 3) |
| `:core:identity` | Android library | Cloud gating, PKCE, encrypted session store, auth transport (fail-closed) |
| `:core:sync` | Android library | Chunked CAS sync codec + engine (gated; no live proof) |
| `:data:library` | Android library | Room/DataStore-backed library repository, import/export, backup |
| `:feature:home` | Android library | Home/Review/Library/study destinations |
| `:feature:reader` | Android library | Courses/modules/lessons, checkpoints, assessments |
| `:feature:create` | Android library | Deck/module/course/cheat-sheet/exam-paper editors, Prompt Forge |
| `:feature:study-systems` | Android library | Sittings, Proper Exam paper, stats, planner surfaces |
| `:feature:social` | Android library | Account/login + social surfaces (live paths gated) |
| `:feature:notebooks` | Android library | Notebooks/media |
| `:feature:print` | Android library | Print studio, PDF/DOCX/flattened export, image/SVG embedding |

Navigation is a Paper & Ink bottom bar on the five tab roots
(Home/Review/Library/Import/More, Import its own item;
`ShellLogic.kt`). Fred ruled 2026-12-23 to go back to the bottom
bar — the sidebar did not play nice.
A module is created by the PR that first needs it — no empty
architecture. The old S-02 plan (separate `:core:database`,
`:feature:library`, `:benchmark`, … modules, and no
network/account/social/notebook/Forge/print module in 0.1) did
not survive contact with the build: Room/DataStore live in
`:data:library`, and the account/social/notebook/Forge/print
surfaces are built in this pre-release tree, with live
sync/social paths fail-closed behind gates rather than absent.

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

Forbidden: anything → `:app`; UI/ViewModels →
DAOs/DataStore/file paths/`Context` directly; version literals outside
`gradle/libs.versions.toml`. `feature:* → feature:*` is avoided with
one existing exception: `:feature:reader` depends on
`:feature:study-systems` (exam-grade checkpoint practice).
Network types exist only behind the fail-closed account/sync/
social gates (`:core:identity`, `:core:sync`, `:feature:social`);
local/demo study makes zero network requests.

## Stack (pinned, proven to build together in Phase 0)

JDK 17 · Gradle 9.8.1 · AGP 9.5.3 (built-in Kotlin; no
`org.jetbrains.kotlin.android` plugin) · Kotlin 2.5.0 · Compose BOM
2026.12.00 (ui 1.13.1, material3 1.5.0) · Navigation 3 1.2.2 · Hilt 2.61 ·
Room 2.8.5 · DataStore 1.3.0 · coroutines 1.11.0 · serialization 1.13.0.
WorkManager is **not used** (its permissions conflict with the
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
