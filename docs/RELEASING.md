# Releasing Knowly for Android

Distribution is a **signed universal APK via GitHub Releases** — no
Play Store, no app-store accounts, zero spending. One APK serves every
device (minSdk 26 / Android 8.0, all ABIs; the app ships no native
libraries of its own).

Nothing in this repo contains a signing key or password, and nothing
ever may. Keys live with the maintainer; CI receives them as GitHub
Actions secrets at release time only.

## Versioning

Single source of truth: `gradle.properties`.

```properties
knowly.versionCode=1
knowly.versionName=0.1.0-dev
```

- `versionCode` — monotonically increasing integer. Bump by 1 for
  every published APK, **including a withdrawn one** (Android refuses
  to install a lower-or-equal code over a higher one, so a reused code
  strands testers). Never decrease it.
- `versionName` — follows the release ladder (`0.1` Study, `0.2` Read,
  `0.3` Create, `0.4` Sync, `0.5` Social, `0.6` Notebooks/Media/Print,
  `1.0`), as `X.Y.Z` with an optional suffix: `-dev` is a development
  build and must never be tagged; `-rc.N` is a release candidate and
  may be tagged, publishing as a GitHub prerelease.
- Release tag is `v<versionName>` (e.g. `v0.1.0`).
  `scripts/release/verify_release_metadata.py` is the gate: ordinary
  CI validates the in-tree metadata on every push, and the release
  workflow runs it bound to the tag — tag/version disagreement, a
  `-dev` version, a non-positive/non-integer `versionCode`, or a
  missing `## [<version>]` CHANGELOG section all fail before any
  signing material is touched.
- Debug checkpoint APKs handed to testers between releases keep the
  in-tree `versionCode` (same-code reinstall is an in-place update,
  not a downgrade); the bump-by-1 rule applies to every *signed
  release* APK, including a withdrawn one.

## Signing

`app/build.gradle.kts` reads credentials from, in order:

1. Environment variables (CI): `KNOWLY_KEYSTORE_PATH`,
   `KNOWLY_KEYSTORE_PASSWORD`, `KNOWLY_KEY_ALIAS`,
   `KNOWLY_KEY_PASSWORD`.
2. A gitignored `keystore.properties` at the repo root (local builds):

   ```properties
   storeFile=/absolute/path/to/knowly-release.keystore
   storePassword=…
   keyAlias=knowly
   keyPassword=…
   ```

If **no** piece is present, `assembleRelease` still succeeds
**unsigned** so ordinary CI can prove R8 minification + resource
shrinking on every push, and the release workflow refuses to publish
an unsigned APK. A **partial** set (some pieces present, some missing
— e.g. one mistyped secret name) fails Gradle configuration
immediately, naming the missing pieces, instead of silently producing
an unsigned APK. The same all-or-nothing rule applies to the Supabase
public config (`SUPABASE_URL` + `SUPABASE_PUBLISHABLE_KEY`): both
absent is a local-only build, exactly one present fails configuration
rather than shipping a login-disabled build that looks configured.

Signing scheme: v2 + v3 + v4, v1 off (minSdk 26 makes JAR signing
unnecessary). Losing the keystore means existing installs cannot
upgrade in place — back it up offline, in two places, with the
passwords stored separately from the file. That custody is the
maintainer's; it is never committed, pasted in chat, or uploaded
anywhere except the GitHub Actions secret store.

### One-time maintainer setup (before the first signed release)

1. Generate the keystore locally (never in this repo):

   ```sh
   keytool -genkeypair -v \
     -keystore ~/knowly-release.keystore \
     -alias knowly -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Record the certificate fingerprint for release notes / users who
   verify downloads:

   ```sh
   keytool -list -v -keystore ~/knowly-release.keystore -alias knowly
   ```

3. Add GitHub Actions secrets (repo → Settings → Secrets and
   variables → Actions):
   - `KNOWLY_KEYSTORE_BASE64` — `base64 -w0 ~/knowly-release.keystore`
   - `KNOWLY_KEYSTORE_PASSWORD`
   - `KNOWLY_KEY_ALIAS`
   - `KNOWLY_KEY_PASSWORD`
4. Enable secret scanning + push protection on the repo, and branch
   protection on `main`.

## R8 / minification

Release builds run R8 (`isMinifyEnabled`) + resource shrinking.
`app/proguard-rules.pro` is deliberately near-empty: Room, Hilt,
Compose, Navigation 3, DataStore, and kotlinx.serialization ship
consumer rules, and the app uses no reflection by class name. Add a
keep rule only with evidence from a release build (a crash or missing
class that reproduces in `assembleRelease` but not debug), and note
the evidence in the commit.

**Archive `app/build/outputs/mapping/release/mapping.txt` for every
published release** (the release workflow uploads it as a workflow
artifact and attaches it to the GitHub Release). Without it, an
obfuscated crash report from a tester cannot be retraced.

Before tagging, smoke-test the *release* APK, not just debug: R8-only
failures (missing serializer, Room schema, Hilt binding) do not show
up in debug builds. Since 2026-12-25 CI covers the minified code on
every push: the `releaseProfile` build type is release-identical
(minify, resource shrinking, same proguard files, non-debuggable)
except debug-signed with a `-r8profile` version suffix, and the
`release-profile-api26` job installs it on the API 26 emulator,
launches past loading, drives the demo review to feedback, and
asserts the R8 mapping file exists and the APK is not debuggable.
That proves R8 runtime behaviour without any signing secret; it
proves nothing about the signed artifact itself, so the signed
release APK still gets installed and launched by hand (or on the
Infinix test device) before publish. `releaseProfile` is never
published and cannot upgrade a signed install.

## SBOM and third-party notices

Generated per release from the resolved dependency graph plus the
declared bundled assets — never hand-edited (they drift; see
`NOTICE.md`):

```sh
python3 scripts/release/generate_sbom.py \
  --version "$(grep knowly.versionName gradle.properties | cut -d= -f2)" \
  --out-dir build/release-artifacts \
  --fail-on-unknown
```

This writes a CycloneDX 1.5 SBOM (`knowly-<version>-sbom.cdx.json`)
and `THIRD-PARTY-NOTICES.md`. `--fail-on-unknown` fails the release
if a new dependency group has no licence mapping in the script — add
the group to `GROUP_LICENSES` only after checking the artifact's POM.
Bundled assets outside Maven (the OFL-1.1 Space Grotesk / DM Sans /
JetBrains Mono fonts and the vendored Lucide ISC icons) are declared
in the script's `BUNDLED_COMPONENTS`, validated against the tree on
every run, and included in both files with their full licence texts
copied verbatim from the shipped `assets/licenses/` files; an
undeclared font or licence file also fails `--fail-on-unknown`.
Both files are attached to the GitHub Release.

## Release checklist

1. `main` is green in CI (build, unit tests, lint, `assembleRelease`,
   perf-pattern + instrumentation-coverage + release-metadata +
   SBOM licence gates, and the API 26 emulator job running all
   eight modules' `connectedDebugAndroidTest` tasks plus the QA
   crawl — 184 instrumentation `@Test`s in source; the
   coverage gate prints the exact count in CI).
2. Bump `knowly.versionCode` (+1) and set `knowly.versionName` to the
   release version (drop `-dev`) in `gradle.properties`.
3. Update `CHANGELOG.md`: move Unreleased entries under
   `## [<version>] - <date>`.
4. Accessibility/i18n gate: EN/FIL string parity holds, lint
   `MissingTranslation` clean, TalkBack + 200% font scale + Filipino
   pass on the changed screens, Potato Mode still flattens/stills.
5. Commit, tag `v<version>`, push the tag. The release workflow
   (`.github/workflows/release.yml`) then:
   - verifies tag ↔ versionName ↔ CHANGELOG section
     (`verify_release_metadata.py --tag`) and the fixture corpus
     hashes (`fixtures/verify_manifest.py`),
   - runs unit tests + lint (`lintRelease`),
   - builds the signed release APK from the Actions secrets,
   - verifies the signature with `apksigner` (certificate report
     attached to the release) and the APK badging itself
     (applicationId, versionCode/Name, minSdk 26) with `aapt2`,
   - generates the SBOM + notices (fail-on-unknown),
   - writes `SHA256SUMS.txt` over every attached artifact,
   - creates the GitHub Release (prerelease for `-rc.N`) with APK,
     checksums, SBOM, notices, `mapping.txt`, and the certificate
     report attached.
6. Install the published APK on a real device (upgrade over the
   previous release if one exists — this proves versionCode and
   signing continuity), launch, open Library + one study session.
7. Bump `versionName` back to the next `-dev` version on `main` so
   development builds are never mistaken for the release.

## What a release must never contain

- A keystore, password, token, or `keystore.properties` (gitignored;
  secret scanning is the backstop, not the plan).
- The demo profile exported as user data, or any real user backup.
- An unsigned or debug-signed APK presented as a release. Debug APKs
  from CI artifacts are for testing only and cannot upgrade a signed
  install.
- Placeholder screens or dead buttons (release-ladder rule).
