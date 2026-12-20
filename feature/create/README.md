# :feature:create — Create / Forge slice (Wave 2)

Deck / module / course / cheat-sheet editors, Prompt Forge
(BYO-LLM), and goals / journal / achievements / stats. Bound
Edition design system, EN + FIL strings (`cr_` prefix), a11y
(headings, live regions, 48dp targets, icon+text errors).

## Integration needed (not done here by design)

1. `settings.gradle.kts`: add `include(":feature:create")`.
2. `:app` dependencies: `implementation(project(":feature:create"))`.
3. Navigation: add a route key (e.g. `CreateKey` in
   `:core:navigation`) and an entry in the shell that calls
   `CreateRoute(...)`. Decide where Create lives in the IA
   (bottom nav vs More/Library action) — the slice does not presume.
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

The repository has no create/update API, so editors persist through
the real import pipeline: draft → authored JSON → `previewImport`
→ confirm. Deck edits use `confirmImportReplacing` (same id, study
state preserved by question id). Module/course/cheat-sheet drafts
mint their id at creation and always emit it, so re-saves replace
the same row. Success UI only appears on a successful
`ImportOutcome`. Demo profile cannot save (disclosed in UI, and
the gateway refuses before preview).

Known authored-format limits, disclosed in the deck editor:
deck colour / labels / linked modules have no authored field and
do not survive an edit-save; `learningPath`/`lengthPreset` are
carried through opaquely via `exportDeck`. A repository
`updateDeck` API would remove this caveat.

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
instructions). `ForgeAnalyzer` extracts JSON from fences/prose,
detects kind (incl. whole-library backup), validates STRICT
(generator contract) and LENIENT (what import accepts) separately,
previews counts, then hands off to the repository staged
preview/confirm with same-title replace choice and
replace-library disclosure. Knowly never calls a model.

## Verification (2026-12-20, this slice)

Gradle could not run in the authoring session (daemon dispatch
failed repeatedly under parallel-build memory pressure, even in a
scratch copy with the module included), so verification was done
with the embedded Kotlin 2.5.0 compiler + serialization/compose
compiler plugins against the already-built core/data/designsystem
jars and local-maven AndroidX artifacts:

- Pure logic + unit tests compile; **45/45 JUnit tests pass**
  (validation, draft→authored JSON strict-import round-trips for
  all four kinds + all ten structured templates, Forge prompt
  contract, Forge return extraction/detection, stores, gateway
  save/replace/demo/invalid paths, productivity logic).
- Full UI sources compile against Compose 1.13.1 / Material3 /
  designsystem (R stub generated from the string table).
- androidTest sources compile (not run; needs a device/emulator).
- `aapt2 compile` passes on `res/` (412 EN + 412 FIL strings,
  format-arg parity checked).

First integration build should still run the real Gradle gates
above; treat any lint findings there as new information.
