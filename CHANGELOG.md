# Changelog

All notable changes to Knowly for Android are recorded here. Format follows
Keep a Changelog; versions follow the release ladder (0.1 Study, 0.2 Read,
0.3 Create, 0.4 Sync, 0.5 Social, 0.6 Notebooks/Media/Print, 1.0).

## [Unreleased]

### Added
- Release readiness: versioning single-sourced in `gradle.properties`,
  secret-free signing config (environment / gitignored
  `keystore.properties`, unsigned fallback so CI proves R8), tag-driven
  release workflow with signature verification + checksums, CycloneDX
  SBOM / third-party-notices generator, and `docs/RELEASING.md`.
- Accessibility/i18n hardening: visible keyboard focus rings on icon
  buttons, switches, chips, segmented control, and nav items; Paper
  input-boundary contrast raised to WCAG non-text AA; plural resources
  for count strings; Filipino terminology normalized (Aklatan) and
  reviewed.

### Added
- Repository foundation: docs, licence + brand/sample carve-out, templates, CI.
- Gradle scaffold: pinned proven stack, version catalog, module skeleton
  (`:app`, `:core:model`, `:core:contracts`, `:core:domain`,
  `:core:designsystem`, `:core:navigation`, `:data:library`,
  `:feature:home`), minSdk 26, Paper & Ink Bound Edition home shell.
- Hashed fixture corpus (backup-v2 fixtures + golden vectors) shared with
  Knowly web, verified in CI.
