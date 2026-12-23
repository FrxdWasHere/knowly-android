# :feature:create — Create / Forge slice (Wave 2)

Deck / module / course / cheat-sheet / Proper Exam paper editors,
Prompt Forge (BYO-LLM), and goals / journal / achievements /
stats. Bound
Edition design system, EN + FIL strings (`cr_` prefix), a11y
(headings, live regions, 48dp targets, icon+text errors).

## Integration (done — historical record below)

Wired: `:feature:create` is in `settings.gradle.kts`, `:app`
depends on it, and the shell routes `CreateKey` to
`CreateRoute(...)`. There is no bottom nav; navigation is the
sidebar (Import is its own sidebar item). The original
integration checklist is retained below as history.

## Integration needed (not done here by design)

1. `settings.gradle.kts`: add `include(":feature:create")`.
2. `:app` dependencies: `implementation(project(":feature:create"))`.
3. Navigation: add a route key (e.g. `CreateKey` in
   `:core:navigation`) and an entry in the shell that calls
   `CreateRoute(...)`. (Resolved: sidebar shell, no bottom nav.)
4. Composition root supplies app-private stores:

   ```kotlin
   CreateRoute(
       repository = repository,
       profile = profile,
       isDemo = isDemo,
       draftStore = FileDraftStore(File(filesDir, "create-drafts")),
       productivityStore = FileProductivityStore(
           File(filesDir, "productivity.json"),
       ),
       onBack = { pop() },
       onImported = { /* refresh library surfaces */ },
   )
   ```

5. CI: add `:feature:create:testDebugUnitTest`,
   `:feature:create:lintDebug` and
   `:feature:create:assembleDebugAndroidTest` to the gates
   (unit tests run under the existing `testDebugUnitTest` umbrella
   once the module is included).

## How saving works (no fake save)

New decks and module/course/cheat-sheet saves persist through the
real import pipeline: draft → authored JSON → `previewImport` →
confirm. Module/course/cheat-sheet drafts mint their id at
creation and always emit it, so re-saves replace the same row.

Deck **edits** use the repository `updateDeck` API instead: the
draft maps to a `DeckContentUpdate` carrying only editable fields
(title, subject, description, tags, STEM flags, questions), so
colour, labels, linked modules, favourite, learning path, length
preset, unknown payload fields, notes and all study state are
preserved from the stored deck by construction (the data layer
applies the update as a same-id replace through the import
applier, keeping the pre-edit generation as recovery and orphan
study rows for removed questions). The deck editor discloses this
preservation instead of the old authored-format loss warning.
Success UI only appears on a confirmed repository outcome
(`SaveResult.Saved` / `SaveResult.UpdatedDeck`). Demo profile
cannot save (disclosed in UI, and the gateway refuses before any
repository call).

## Block editing

All 17 block types edit through bespoke native forms: the 7 core
types in `ui/Editors.kt`, the 10 structured types (timeline,
worked-problem, comparison-table, flowchart, chart,
reading-passage, vocabulary, formula, mind-map, scenario) in
`ui/BlockForms.kt` over the typed `BlockContentDraft` model.
Validated templates (`structuredBlockTemplate`) remain only as
the form seed/reset and import fallback; authors never edit JSON.
Legacy autosaved drafts carrying `contentJson` are parsed into
the form model on open, and unknown/future block payloads are
preserved verbatim behind a disclosure, not a JSON textarea.
Form validation (`BlockContentValidation.kt`) mirrors the strict
import content rules per type, with strict-import warnings kept
as warnings.

## Exam paper editing

Proper Exam papers edit end-to-end from the hub (new paper, or
edit existing): paper instructions, passing score, time limit,
theme, colour, tags, favourite/archived, sections (title,
instructions, shared stimulus, reorder) and every question of
all 29 types with marks and its type-specific payload (options,
items, pairs, blanks/word bank, stimulus table/chart, numeric,
rubric, parts, assertion/reason, diagram, grid cells, checklist,
tier 2). The same payload form serves the 20 exam-grade
checkpoint pools in deck/module/course editors. Validation
(`ExamPaperValidation.kt`) mirrors the strict import payload
rules and runs through the editors' 300 ms validation debounce,
flushed on save. Saving upserts by paper id through
`repository.saveExam` (never the import pipeline, which would
mint a fresh id and orphan attempts); editing questions, answers
or marks changes the paper fingerprint, so earlier attempts stop
counting toward best score — disclosed in the editor. A recovered
pre-payload checkpoint draft overlays only the common fields it
could see, so it can never blank stored structure; unknown future
question fields survive edits verbatim.

## Drafts, goals, journal

`DraftStore` / `ProductivityStore` are slice-defined ports with
real file-backed implementations (atomic temp+rename). Autosave is
debounced 700 ms; recovered drafts are listed on the hub and win
over the stored copy when editing the same artifact. Daily goal
(web `settings.dailyGoal`, default 20) and journal entries (web
`AppState.journal`) have no data-layer home yet: **integration
should move both into `:data:library`** so backup/restore carries
them; until then they persist on-device only, which the UI states.

Achievements/stats are computed live from repository `Progress`
(web gamification ids/thresholds). Persisting newly unlocked
achievement ids needs a repository write that does not exist yet;
evaluation is display-only (stored ∪ live-earned).

## Prompt Forge

`ForgePromptBuilder` embeds the exact strict-import contract
(null hunt, whyCorrect scope + whyWrong coverage, highlightedText
as a verbatim-substring list, cheat-sheet caps, MC answer-position
spread, checkpoint resolution) for all four artifact kinds, EN/FIL
content, optional source material (fenced as data, not
instructions), and a source picker (#98): up to 5 existing decks /
modules / courses / cheat sheets (via `CreateGateway.forgeSources` /
`loadForgeSource`) plus notebooks (via the composition root's
`ForgeNotebookSources` port, wired in `MainActivity` over the
file-backed notebook store) can be picked, searched and filtered;
their extracted text (capped per source, truncation disclosed,
image/data URLs excluded) is embedded fenced in the prompt, and a
picked source that fails to load blocks the build instead of being
silently dropped. `ForgeAnalyzer` extracts JSON from fences/prose,
detects kind (incl. whole-library backup), validates STRICT
(generator contract) and LENIENT (what import accepts) separately,
previews counts, then hands off to the repository staged
preview/confirm with same-title replace choice and
replace-library disclosure. Knowly never calls a model.

## Verification (2026-12-20, Wave 3 editor/data completion)

Gradle still cannot run in this environment (single-use daemon
connection reset under parallel-build memory pressure; wrapper
distribution download also blocked), so verification used the
embedded Kotlin 2.5.0 compiler + serialization/compose plugins
against local-maven AndroidX artifacts, as before:

- `:data:library` main sources compile; unit tests **83/83 pass**
  (incl. 11 new deck-update preservation tests; one parallel
  slice's `BackupSectionsRoundTripTest` was excluded from the
  manual compile — smart-cast errors in that file, not this
  slice's code — and still needs a Gradle run).
- `:feature:create` logic compiles; unit tests **62/62 pass**
  (all-17-block native-form round-trip through strict import,
  template seed/re-emit, stored-block → typed-form mapping,
  legacy `contentJson` migration, per-type form validation,
  deck draft → `DeckContentUpdate` mapping, gateway
  update/demo/failure paths).
- Full create UI sources (incl. `ui/BlockForms.kt`) compile
  against Compose 1.13.1 / Material3 / designsystem with an R
  stub generated from the string table; androidTest sources
  compile (not run; needs a device/emulator).
- `aapt2 compile` passes on `res/`; EN/FIL string parity checked
  (492 + 492, format-arg parity exact).

Current source counts (recounted 2026-12-23; counts only, not a
pass claim — the dated record above stands as written):
`:feature:create` strings are 600 EN + 600 FIL keys, unit
`@Test`s are 114 in `:feature:create` and 140 in
`:data:library`. App-wide totals live in
`docs/QA-CONTROL-PROOF.md`.

Not verified: Room runtime behaviour of `updateDeck` on device
(designed over the existing import applier's generation swap +
SRS/orphan merge; needs instrumentation), TalkBack traversal of
the new forms, and Gradle lint/test gates. First integration
build should run `:data:library:testDebugUnitTest`,
`:feature:create:testDebugUnitTest`, both `lintDebug` tasks and
`:feature:create:assembleDebugAndroidTest`.
