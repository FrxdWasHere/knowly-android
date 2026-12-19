# Contributing to Knowly for Android

Thanks for helping. Knowly is maintained by one student developer, so the
workflow is deliberately strict about scope and evidence.

## Ground rules

- **Maintainer merges.** Contributors (including AI agents working for the
  maintainer) open pull requests; the maintainer reviews and merges. No
  direct pushes to `main`.
- **One vertical slice or one contract change per PR.** No phase-sized
  mega-PRs. Only one PR may change a shared contract at a time.
- **Silence means out.** Features not in the current release scope (see
  README's release ladder) are not added opportunistically. No placeholder
  tabs, dead buttons, or "coming soon" surfaces.
- **Local-first is non-negotiable.** No analytics, ads, tracking SDKs, or AI
  calls inside the app. Adding any network type/endpoint/SDK is a ruling,
  not a refactor.
- **Licence:** contributions are accepted under the MIT licence for code.
  Do not contribute brand/sample content, or code you do not have the right
  to license under MIT.

## Every PR states

Goal, scope, non-scope, acceptance criteria, tests actually run,
screenshots for visual changes (light/dark, large text where relevant),
data-migration and accessibility impact, and implemented / tested /
unverified **separately**. Emulator success is never physical-device proof;
mocks never prove sync.

## Code conventions

- Versions only in `gradle/libs.versions.toml`; SDK levels only in module
  build files per `docs/ARCHITECTURE.md`.
- Module dependency rules in `docs/ARCHITECTURE.md` are enforced in CI:
  features never depend on features; `:core:model`, `:core:contracts`, and
  `:core:domain` have zero Android imports.
- Design tokens only from `:core:designsystem`; no hard-coded hex/dp in
  feature code. Dark containers match the background exactly; papers always
  render light. 48dp minimum targets.
- English and Filipino strings for every user-visible string.
- Fixture changes are contract changes: `fixtures/` hashes are verified in
  CI, and neither web nor Android may "fix" a fixture to make an
  implementation pass.
- Answers shuffle at presentation; never overwrite authored order.
  Explanations reference option content, never option position.

## Checks

```sh
./gradlew :app:assembleDebug testDebugUnitTest test lintDebug
```

CodeRabbit and specialist review findings are fixed or shown
non-reproducing before merge; a skipped or rate-limited review is never
reported as clean.
