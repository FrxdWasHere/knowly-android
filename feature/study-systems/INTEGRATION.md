# feature/study-systems — integration spec (Wave 2)

Status: **wired into the app** (`:feature:study-systems` is in
`settings.gradle.kts`, `:app` depends on it, routes exist in
`:core:navigation`). The text below is the original Wave 2
integration spec, retained as history — its "not wired yet"
framing and wiring checklist are superseded. Originally: module
code + tests complete in isolation, not wired into the app yet.
Nothing here is fake data: every surface runs on real decks/SRS/progress
through the existing `KnowlyRepository`. The one non-shipped piece is
`InMemoryStudySystemsStore` (tests/preview only), behind
`StudySystemsStore`, for persistence the data layer does not have yet.

## 1. Gradle (root owner, 1 line)

```kotlin
// settings.gradle.kts
include(":feature:study-systems")
```

The module's `build.gradle.kts` already mirrors `:feature:home`
(designsystem/model/domain/navigation/data:library + Compose +
coroutines + junit). No new versions, no new dependencies.

## 2. App wiring (app owner)

```kotlin
implementation(project(":feature:study-systems"))
```

- Construct `KnowlyStudySystemsRepository(knowlyRepository, store)` and
  `StudySystemsController(repository, profile)` per active profile;
  recreate on profile switch (demo isolation follows the repository).
- Routes needed in `:core:navigation` (navigation owner): one key per
  `StudySurface`, or a single `StudySystemsKey(surface: String)` plus
  `SittingKey`. Surfaces: EXAM, CRAM, ARENA, FOCUS, LEECHES,
  WEAK_SPOTS, TAGS, QUESTION_BANK, CARD_BROWSER, REPAIR,
  LEARNING_PATH, ACHIEVEMENTS, STATS. Screens are stateless
  composables in `ui/Screens.kt`; `SittingScreen` takes the
  controller's `SittingState` + intent callbacks.
- Timer: the host must tick ~1s while a sitting is visible and call
  `controller.tick(nowMs)` (exam auto-submit, Arena timeout, Focus
  phase rollover are all in the pure engine; the UI only supplies
  time). Also tick on `ON_RESUME` so a backgrounded exam deadline is
  honoured immediately.
- Language: pass `StudyStrings.forTag(resolvedLanguageTag)` using the
  shell's existing `resolveLanguageTag` result ("en"/"fil").
- On sitting completion call
  `controller.commitCompleted(todayKey, yesterdayKey, nowMs)` with the
  same local day keys the study flow already computes. It is guarded
  in-process and idempotent in the data layer (deterministic event
  ids `sessionId:deckId:questionId:first`).
- On entering the hub, call `controller.restoreSitting()`; if non-null
  and not complete, offer Resume (snapshot already re-joined against
  the live library; deleted cards are dropped).

## 3. Data layer: implement `StudySystemsStore` in Room (data owner)

New tables in the existing database (next schema version, migration
required; all rows profile-scoped, demo rows never exported):

```sql
CREATE TABLE study_sitting_snapshot (
  profile TEXT NOT NULL PRIMARY KEY,      -- 'LOCAL' | 'DEMO'
  snapshot TEXT NOT NULL,                 -- SittingState.encodeSnapshot(), v=1
  updatedAtMs INTEGER NOT NULL
);
CREATE TABLE exam_attempt (
  sessionId TEXT NOT NULL PRIMARY KEY,    -- idempotency key
  profile TEXT NOT NULL,
  deckIds TEXT NOT NULL,                  -- JSON array of deck ids
  total INTEGER NOT NULL, correct INTEGER NOT NULL,
  accuracyPercent REAL NOT NULL, passed INTEGER NOT NULL,
  durationMs INTEGER NOT NULL, finishedAtMs INTEGER NOT NULL
);
CREATE TABLE learning_path (
  profile TEXT NOT NULL, pathId TEXT NOT NULL,
  deckId TEXT NOT NULL, title TEXT NOT NULL,
  nodesJson TEXT NOT NULL,                -- [{id,title,cardKeys[]}]
  updatedAtMs INTEGER NOT NULL,
  PRIMARY KEY (profile, pathId)
);
CREATE TABLE achievement_unlock (
  profile TEXT NOT NULL, achievementId TEXT NOT NULL,
  unlockedAtMs INTEGER NOT NULL,
  PRIMARY KEY (profile, achievementId)     -- insert-or-ignore = idempotent
);
CREATE TABLE focus_block (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  profile TEXT NOT NULL, workMs INTEGER NOT NULL, finishedAtMs INTEGER NOT NULL
);
```

Semantics the implementation must keep (already encoded in the
in-memory store + tests): snapshot is single-row per profile and is
cleared on commit; exam attempts de-duplicate by `sessionId`;
achievement recording returns only newly inserted ids; paths are
repaired against the live library on load (`repairLearningPath`) —
node state/progress is derived, never trusted from storage.

Backup/export: exam attempts, paths, unlocks and focus blocks are
additive backup data (like `answerHistory`); snapshot is device-local
and must never be exported. Until backup carries them, a restore
loses only this history — decks/SRS/progress are unaffected.

## 4. Behaviour rulings baked into the engines

- Answers always shuffled via core `present()` (seeded per sitting);
  authored option order is never shown for MC/MS/ordering/matching/
  word-bank. True/false stays True-then-False (core rule).
- XP only from core `xpForAnswer`, first attempt per card per sitting,
  deterministic event ids; repeats/replays/re-submits earn nothing.
- SRS grading: Arena/Focus/Repair grade SRS; Exam and Cram never move
  SRS dates (web Cram rule; exam is a measurement, not a review).
- Leeches: web threshold (lapses ≥ 3), suspended included for
  un-pause. Weak: web `isWeak`. Weak spots: ≥3 attempts (web
  gradebook), joined with live weak/leech counts.
- Arena: web constants (30s/question, 3 lives, combo multiplier
  1 + min(combo,5)·0.25 on a 100-point base).
- Achievements: web ids (`first-deck`, `hundred`, … `combo-10`),
  evaluated from `Progress` + decks; EN/FIL titles in `StudyStrings`.
- Learning path is derived live (core model carries no path data);
  weakest measured concept first, node DONE only when mastered or
  mature-and-not-weak, sequential unlocking.

## 5. Verification

Unit tests (engines, sitting state machine, snapshot codec, path,
achievements/stats, controller commit/restore against a fake of the
existing repository contract) live in `src/test` — 26 tests, all
passing at delivery (dated Wave 2 record; recounted 2026-12-23
the module has 41 unit `@Test`s — a source count, not a new
pass claim). The Gradle daemon would not stay up in the
build cell during this slice ("Could not dispatch a message to the
daemon" on every invocation, including a scratch copy with the one
settings line added), so verification was done by compiling with
the Kotlin compiler directly against the already-built core/data/
designsystem jars and cached Compose AARs: domain + tests compiled
and ran green under JUnit, and `ui/` compiled green with the
Compose compiler plugin (Kotlin 2.5.0, JVM target 17). Once §1 lands,
the canonical check is:

```
./gradlew :feature:study-systems:testDebugUnitTest :feature:study-systems:assembleDebug
```

Not yet verified: on-device UI (no route wiring exists to launch),
TalkBack pass, Room store (does not exist yet — see §3).
