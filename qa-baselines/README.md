# Pixel-diff baselines

Baseline screenshots for `scripts/qa/pixel_diff.py`, compared in CI
against the emulator job's fresh `screenshots/` capture
(docs/QA-CONTROL-PROOF.md blocker 4). The CI step is **report-only**
(`continue-on-error`, no `--fail-on-diff`): it publishes
`screenshots/pixel-diff.{json,md}` to the job summary and artifact.
Do not turn it into a gate until the report has proven stable
across several runs; then tune threshold/tolerance from that data
before considering `--fail-on-diff`.

## Manifest integrity gate

Separate from the report-only pixel comparison, the committed
baseline set itself is gated by a fast standalone check (no
candidate dir, no emulator, no Pillow — suitable for the CI build
job):

```sh
python3 scripts/qa/pixel_diff.py qa-baselines/screenshots --verify-manifest
```

It exits nonzero, naming every problem found, when
`screenshots/manifest.json` is missing or unparseable, its
schema/generated-at/provenance/image-count fields are missing or
malformed, it lists zero frames, a listed frame is absent on
disk, a PNG is present that the manifest does not list (including
`*-unverified.png` diagnostics), a frame's sha256/bytes/dimensions
do not match its manifest record, or the recorded duplicate
groups do not match the byte-identical groups implied by the
per-frame hashes.

What this proves: **manifest integrity** — the committed frames
are exactly the set the manifest describes, so a hand-edited,
deleted, added, or stale frame (or a manifest left behind by a
partial refresh) fails fast instead of silently skewing every
later pixel report. What it does not prove: that the frames are
the right/current screenshots, that the provenance stamp is
truthful (frames and manifest regenerated together from a bad
capture would still pass — review refresh diffs), or that fresh
captures will match the baselines. Pixel stability is the
comparison's job and stays report-only as described above; this
gate never compares pixels.

## Variant-frame coverage ratchet

Manifest integrity alone cannot prove coverage: a refresh from a
crawl that stopped capturing a variant would re-stamp a consistent
manifest and pass, and the report-only comparison would never flag
frames absent from both sides. So the variant set is ratcheted by
name (sequence numbers ignored, `*-unverified.png` never counts):

```sh
python3 scripts/qa/check_variant_coverage.py qa-baselines/screenshots
```

It fails, naming the frame, if any ratcheted frame is missing —
currently dark 13 (More, More tiles, Home, Library, Print +
Print-preview paper-light proofs, Social gated, Reader, Create,
Notebooks, Exams, Exam Paper, Study Systems), Potato 9 (More,
More tiles, Home, Reader, Create, Notebooks, Exams, Exam Paper,
Study Systems), Filipino 9 (More, More-top, More tiles, Reader,
Create, Notebooks, Exams, Exam Paper, Study Systems), 200% font
10 (Home, More, More tiles, Library, Reader, Create, Notebooks,
Exams, Exam Paper, Study Systems) — and prints the light
surfaces still missing each variant as known gaps (dark 13,
Potato 17, Filipino 18, 200% 16 of 25 light surfaces; gaps are
informational, closing them needs new qa-crawl captures). Login
dark/Potato/Filipino/200% remain pending captures (report-only
until their PNGs are committed, then they must be promoted into
the ratchet in the same commit). When a refresh adds variant
frames, extend `REQUIRED_VARIANT_FRAMES` in the checker in the
same commit; never lower the ratchet to silence a dropped frame.

## Provenance of this baseline set

- Source: known-good CI screenshot artifact from commit `1c60e11`
  (CI run `52235835435`, all 11 jobs green), the `knowly-screenshots` artifact
  contents: 22 study-smoke frames (`00-`–`15-`,
  `.github/scripts/study-smoke.py`) plus 71 qa-crawl frames
  (`101-`–`171-`, `.github/scripts/qa-crawl.py`), 93 PNGs total.
  The baseline mirrors the whole candidate
  `screenshots/` directory, so no frame reports as perpetually
  `new-in-candidate`.
- Capture environment: CI API 26 emulator, Nexus 5X profile,
  1080×1920, 8-bit RGBA PNG via `adb screencap`. Baselines are only
  comparable against the same profile; a profile/resolution change
  requires a full baseline refresh.
- qa-crawl inventory for the source run: 71/71 screenshots
  non-blank, no failures, no `*-unverified.png` frames.
- Copied verbatim with the tool's own refresh path:
  `python3 scripts/qa/pixel_diff.py qa-baselines/screenshots <artifact-dir> --update-baseline --prune-stale --provenance source_commit=1c60e11 --provenance source_run=52235835435`
- `screenshots/manifest.json` is stamped for this set
  (source_commit=1c60e11, source_run=52235835435, per-frame
  sha256/dimensions, duplicate groups); every CI report verifies the committed frames against
  it (missing/extra/hash-mismatched frames report as manifest
  drift).

## Comparison settings (CI)

`--ignore-top-pixels 80` (status-bar clock), default
`--threshold 0.002` (0.2% of pixels may change) and default
`--channel-tolerance 8`. `*-unverified.png` frames are always
excluded by the tool.

## Gating readiness (when may `--fail-on-diff` turn on?)

Not yet — **3 of the required ≥5 candidate reports collected
against the current baseline** (refreshed 2026-12-28 from
`1c60e11`, run `52235835435`; its report against the previous
baseline is `reports/1c60e11-52235835435.*`: 69 ok /
24 changed — every changed frame reviewed and attributable to
the demo library growing 3×20 → 6×20 decks: Home/Library/
Review counts and deck rows, Study Systems sample-exam and
question-bank totals (120 cards), exam sitting dealt from the
new AP deck, Print deck list, and their dark/Potato/Filipino/
200% variants; no other surface moved). Reports
collected before that refresh do not count toward the 5. Reports are stored
verbatim (JSON + Markdown) under `qa-baselines/reports/` as
`<commit>-<run-id>.{json,md}`, taken from each run's
`knowly-screenshots` artifact. The baselines were refreshed
2026-12-26 from the first complete post-hardening crawl
(`90d8cd7`, run `51885188136`, 93 frames, 0 missing/new; its
report against the old baseline is
`reports/90d8cd7-51885188136.*`: 73 ok / 20 changed — the
deterministic Home diff, pinned More offsets, and the two
timing frames). Reports collected before that refresh do not
count toward the 5; the comparison stays report-only until
≥5 reports against this baseline judge READY.

| Report | CI | ok | changed | missing | new | Baseline manifest | Settings |
|---|---|---:|---:|---:|---:|---|---|
| `dbe1804-51841122239` | success (attempt 2) | 73 | 20 | 0 | 0 | `ok`, 93 images, provenance `12b9808` / `51833283721` | threshold 0.002, tolerance 8, ignore-top 80 |
| `df6eba8-51849958979` | success (11/11 jobs) | 73 | 20 | 0 | 0 | `ok`, 93 images, provenance `12b9808` / `51833283721` | threshold 0.002, tolerance 8, ignore-top 80 |
| `b510435-51893210646` | crawl job cancelled at 75m timeout after artifact upload; other 10 jobs success | 81 | 12 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `a6f408b-51904352590` | success (11/11 jobs) | 82 | 11 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `bd3711c-51913472489` | crawl job failure (unpinned Filipino More); other 10 jobs success | 80 | 13 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `a166148-51922931193` | crawl job failure (unpinned Study/Account tiles); other 10 jobs success | 81 | 12 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `c706d73-51934194562` | success (11/11 jobs) | 80 | 13 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `d4ebca8-51945530366` | crawl job failure (named-deck row not tappable, frame missing + renumbered); other 10 jobs success | 24 | 2 | 67 | 66 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `356ff65-52139996791` | success (11/11 jobs) | 81 | 12 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `7e67140-52153654222` | success (11/11 jobs, attempt 2; attempt 1 crawl pin miss) | 78 | 15 | 0 | 0 | `ok`, 93 images, provenance `90d8cd7` / `51885188136` | threshold 0.002, tolerance 8, ignore-top 80 |
| `2734dbd-52176008387` | crawl failure attempt 1 (unpinned Filipino More-tiles), cancelled at 90m timeout attempt 2; other 10 jobs success | 92 | 1 | 0 | 0 | `ok`, 93 images, provenance `7e67140` / `52153654222` | threshold 0.002, tolerance 8, ignore-top 80 |
| `1c60e11-52235835435` | success (11/11 jobs) | 69 | 24 | 0 | 0 | `ok`, 93 images, provenance `7e67140` / `52153654222` | threshold 0.002, tolerance 8, ignore-top 80 |
| `347b0a3-52286662970` | success (11/11 jobs, notebooks rerun after plugin-resolve flake) | 93 | 0 | 0 | 0 | `ok`, 93 images, provenance `1c60e11` / `52235835435` | threshold 0.002, tolerance 8, ignore-top 80 |
| `9150137-52328965778` | crawl failure (3 unpinned more-tiles pins); other 10 jobs success | 89 | 4 | 0 | 0 | `ok`, 93 images, provenance `1c60e11` / `52235835435` | threshold 0.002, tolerance 8, ignore-top 80 |
| `695f769-52391746670` | success (11/11 jobs, attempt 2; attempt 1 crawl pin miss) | 93 | 0 | 0 | 0 | `ok`, 93 images, provenance `1c60e11` / `52235835435` | threshold 0.002, tolerance 8, ignore-top 80 |

Report 3/5 against the current (`1c60e11`) baseline is
`695f769-52391746670` (collected verbatim; wave 8 social —
chat media and friends/activity depth are signed-in surfaces
the demo crawl does not render, and the Track AF benchmark
scaffold ships nothing to the app): 93 ok / 0 changed /
0 missing / 0 new on attempt 2, CI all 11 jobs green.
Attempt 1 of the same run failed the crawl on the known
more-tiles pin class (`Study` anchor delta=1px after 30
drags; its report was 92 ok / 1 changed, the unpinned
`117-more-tiles-study.png` at 2.03%); the failed-job rerun
pinned exactly and every frame matched. No wave-8 surface
moved, so no baseline refresh is needed or justified;
collect 2 more reports before any `--fail-on-diff` verdict.

Report 2/5 against the current (`1c60e11`) baseline is
`9150137-52328965778` (collected verbatim; wave 7 social —
study rooms/chat depth/XP are signed-in surfaces the demo
crawl does not render): 89 ok / 4 changed / 0 missing /
0 new. Every changed frame reviewed: the three more-tiles
frames (68.6-81.4%) are the unpinned scroll-offset class the
crawl itself flagged (`more-tiles-study/tools/account`
captured without an exact pin — that pin miss is also why
the crawl job failed; the other 10 jobs passed), and
`120-notebooks-light.png` (1.5%) is search-field focus
ring/cursor present in the baseline frame, absent in the
candidate. No wave-7 surface moved, so no baseline refresh
is needed or justified — refreshing would bake unpinned
offsets; collect 3 more reports before any
`--fail-on-diff` verdict.

Report 1/5 against the current (`1c60e11`) baseline is
`347b0a3-52286662970` (collected verbatim; wave 6 social —
duels/league/share-create/profile are signed-in surfaces the
demo crawl does not render): 93 ok / 0 changed / 0 missing /
0 new. Every frame identical or within threshold, so no
baseline refresh is needed or justified.

Report 1/5 against the previous refreshed baseline was
`b510435-51893210646` (collected verbatim): 81 ok /
12 changed / 0 missing / 0 new. The changed set is the
More/More-tiles scroll-offset class (2.3-12.3%, worst
`153-more-filipino.png`) plus `11-exam-sitting.png`
countdown timing (11.8%) — Home frames are now ok, so the
refresh held. More offsets still move run to run despite
pinning; that, not Home, is what blocks READY. The crawl
job was cancelled by its 75-minute timeout after the
screenshots artifact (with this report) uploaded, so the
report is complete but the job conclusion is cancelled;
the timeout is raised to 90 minutes so a finished crawl
is not masked as cancelled.

Report 2/5 against the refreshed baseline is
`a6f408b-51904352590` (collected verbatim; CI all 11 jobs
green): 82 ok / 11 changed / 0 missing / 0 new. The changed
set is the same More/More-tiles scroll-offset class
(3.6-12.3%, worst `153-more-filipino.png` again) plus
`11-exam-sitting.png` countdown timing (14.2%); Home frames
stay ok. This crawl still used the pre-hardening
`scroll_aligned` acceptance window; root-cause analysis
showed the 11 changed More frames are exactly the
`scroll_aligned` captures (every pin-to-top More frame ok),
because a +/-8/40/120px acceptance window cannot reproduce
a frame at a 0.2% threshold (a 1px shift is ~2.7-4.0%) and
in-band correction drags were eaten by touch slop. The
capture loop now pins to delta == 0 exactly (slop-learned,
fling-safe drags, proven-clamp rest only) and a missed pin
fails the crawl loudly. The first hardened crawl will
likely diff against this baseline (exact anchor vs wherever
the baseline landed); a reviewed baseline refresh from that
run is the expected next step, after which landings should
reproduce. Reports 3-5 still to collect; do not enable
`--fail-on-diff`.

Report 3/5 against the refreshed baseline is
`bd3711c-51913472489` (collected verbatim; first hardened
crawl): 80 ok / 13 changed / 0 missing / 0 new. Exact pins
landed (anchor top=170) for the English/dark/Potato/200%
More captures, so their diffs vs this baseline are the
expected exact-anchor-vs-baseline offset. But the Filipino
anchor `Wika ng system` did not pin (last delta 118px
after 18 drags), the crawl failed loudly as designed, and
`121-notebooks-create-dialog-light.png` changed 51.2% for
an unreviewed reason — so a baseline refresh from this
artifact is NOT justified. Fix the Filipino pin, review the
notebooks dialog frame, then refresh from a complete
hardened run and restart the count.

Report 4/5 against the refreshed baseline is
`a166148-51922931193` (collected verbatim from the
`knowly-screenshots` artifact, id `17904994571`): 81 ok /
12 changed / 0 missing / 0 new. The Filipino pin landed
(`153-more-filipino.png` changed 8.3% at the exact anchor
vs wherever the baseline landed; `154-more-filipino-top.png`
ok) and `121-notebooks-create-dialog-light.png` is ok
again, so both report-3/5 blockers cleared. But the
`Study` pin exhausted 18 drags at delta=-1px and
`Account and settings` at delta=+4px, so frames
`117-more-tiles-study.png` / `119-more-tiles-account.png`
were captured unpinned and the crawl job failed loudly;
the other 10 jobs succeeded. The remaining changed set is
the 11 exact-anchor More/More-tiles offsets vs this
baseline (2.9-9.0%) plus `11-exam-sitting.png` countdown
timing (11.4%). A baseline refresh from this artifact is
NOT justified while two frames are unpinned. Root cause:
effective slop varies with scroll position/content, so
approach and small correction drags eat different slop and
one estimate per direction limit-cycles (120 -> small
positive -> -1); the capture loop now learns slop per
(direction, regime), adds a repeat-landing integral bias,
and allows 30 drags. Refresh only from a complete run
with every pin landed, then restart the count against the
new baseline. Do not enable `--fail-on-diff`.

Report 5/5 against the refreshed baseline is
`c706d73-51934194562` (collected verbatim; CI all 11 jobs
green, so every pin landed including Study/Account): 80 ok /
13 changed / 0 missing / 0 new. Changed: 11 exact-anchor
More/More-tiles offsets vs this baseline (2.9-9.0%),
`11-exam-sitting.png` countdown timing (12.7%), and
`105-deck-detail-light.png` at 25.2% — reviewed: the crawl
tapped a different demo deck (Science 10 Essentials) than
the baseline run (English at Filipino), same layout, because
`tap_containing("Demo:")` takes whichever row comes first.
That is capture nondeterminism, not a regression, and a
baseline refresh from this artifact is NOT justified: it
would bake in an arbitrary deck choice. The crawl now taps
the baseline deck by full title; refresh only from the next
complete run if its changed set is exact-anchor More +
timing only, then restart the count against the new
baseline. Do not enable `--fail-on-diff`.


The next run, `d4ebca8-51945530366` (collected verbatim),
does NOT count and a refresh from it is NOT justified:
24 ok / 2 changed / 67 missing / 66 new. The named-deck
tap failed (`no demo deck row tappable in Library`), so
`105-deck-detail-light.png` is missing and every later
crawl frame renumbered by one — the missing/new pairs are
the same screens shifted, not 67 regressions. The two
changed frames are `07-study-check-feedback.png` (7.2%,
pre-exact-pin baseline offset) and `11-exam-sitting.png`
countdown timing (18.7%). The deck row is now hunted with
`tap_entry_label` (merged-desc prefix, gentle swipes,
below-fold nudge; `tap_containing` gained the same
below-fold branch). Refresh only from the next complete
run (0 missing/new) if its changed set is exact-anchor
More + timing only, then restart the count. Do not enable
`--fail-on-diff`.

The next complete run, `356ff65-52139996791` (collected
verbatim; CI all 11 jobs green): 81 ok / 12 changed /
0 missing / 0 new. Changed: the 11 More/More-tiles frames
plus `11-exam-sitting.png` at 8.84%. The exam frame was
reviewed pixel-by-pixel against the baseline before any
refresh: zero changed pixels above y=737 or below y=1445 --
chrome, header, pinned offset, Submit bar, and even the
countdown (`Time left 29:28` in both) are identical; the
whole diff is the question card. Baseline Question 1 is the
Science short-answer lightning question, candidate Question
1 is the Science word-bank water question. Cause: the
sitting seed is wall-clock (`Wave2Screens` EXAM branch mints
`System.currentTimeMillis()` per surface visit) and exam
assembly shuffles selection and order from it, so Question 1
is a fresh draw from the 60-question demo pool every run.
This frame has changed in every collected report
(2.29-18.7%); it is capture-content nondeterminism, not a
UI change (gate removal and editor-perf commits do not touch
exam-sitting rendering, and every other exam frame in this
run is 0.0%). No crawl settle/pin can fix a seed, and
rejection-sampling the baseline question would take ~60
sittings in expectation; the smoke now logs the dealt
question (`exam_sitting_note`) so future reports diagnose
themselves from the CI log. A deterministic frame needs an
app-side seed pin (e.g. fixed seed for the DEMO profile);
until then this frame stays above the 2% known-noisy cap and
blocks READY honestly -- do not raise the cap or mask the
card. For refresh purposes this run's changed set is
More + this documented timing/shuffle frame on a complete
run; refreshing bakes in whichever question was dealt, and
the frame will change again next run regardless.

The 11 More frames of that run were then reviewed
side-by-side against the baseline (2026-12-28): no copy
changed in any of them -- the account tile still reads
"Local-first; cloud gated" in both, so gate removal did
not touch More tile copy. The diffs are (a) the known
exact-anchor scroll offset (candidate card edges a
uniform 3-8px above the baseline, identical spacing)
and (b) tile container-tint rotation on the tiles frames
(worst `119-more-tiles-account.png` 35.18%: Import/Account
washes swapped). Cause of (b): `tintIndex` was seeded
from `tile.titleRes`, and aapt renumbers resource ids
whenever strings change, so tints churn across builds
with no UI change. That is unintended, so a baseline
refresh from the `356ff65` artifact is NOT justified --
it would bake in churned tints the next build rotates
again. The seed is now route + icon name
(`QuickTile.stableTintIndex`, uniqueness pinned by
`QuickAccessTintSeedTest`). Refresh only from the next
complete green run if its changed set is More
(offset + tint-fix) plus the exam frame; note the demo
sitting seed is now pinned app-side, so that run's
`11-exam-sitting.png` changes once more against this
baseline (dealt question becomes the pinned one) and is
stable thereafter. Then restart the >=5 count against
the new baseline. Do not enable `--fail-on-diff`.

Both reports cover the same 93 frames with no
`size-mismatch`/`error` frames, and the **same 20 frames are
`changed` in both runs** (Home frames at a stable 0.4723%;
`07-study-check-feedback.png`, `11-exam-sitting.png`, and the
More / More-tiles variants — worst
`154-more-filipino-top.png` 46.7208%, `144-more-potato.png`
43.5508%, `153-more-filipino.png` 39.3006% — with several
ratios differing substantially between the two runs).
Running the evaluator below over these 2 reports (with the
three `--known-noisy` declarations shown) exits 1, **NOT
ready**: only 2 reports where ≥5 are required, and every one
of the 20 changed frames blocks — including
`11-exam-sitting.png`, whose worst ratio (14.5100%) exceeds
the 2% known-noisy cap. Collecting 3 more reports alone
therefore cannot produce a READY verdict; the changed set
must first be resolved (a reviewed baseline refresh, or
documented known-noisy declarations for frames within the
cap — most of these are far above it). Until then, do not
enable `--fail-on-diff`.

### Root cause of the 20 changed frames (2026-12-26 analysis)

The 20 split into two classes, by whether the ratio moved
between the two reports:

- **Deterministic (5 Home frames).** `01-home.png`,
  `01-home-final.png`, `101-home-light.png`,
  `102-bottom-bar-light.png` changed by exactly 0.4723% in both
  runs (`133-home-dark.png` 0.4749%, `146-home-potato.png`
  0.4724%). Identical ratios across independent runs are a real,
  fixed UI difference from the `12b9808` baseline (the Home
  ellipsis / caught-up era changes), not capture noise. These
  justify a reviewed baseline refresh — but only from a
  post-hardening artifact (below); refreshing from the
  `dbe1804`/`df6eba8` artifacts would bake the second class's
  arbitrary scroll offsets into the baseline.
- **Capture-offset nondeterminism (13 More frames +
  `07-study-check-feedback.png` + `11-exam-sitting.png`).**
  Ratios swing widely run to run (e.g. `119-more-tiles-account`
  2.19% -> 10.52%, `07` 1.38% -> 17.78%, `11` 4.65% -> 14.51%),
  while `115-more-light.png` — the one More frame captured
  after a scroll-to-top reset — stayed ok (0% / 0.0138%). The
  changed frames were captured wherever a scroll-hunt stopped:
  variant More frames right after the Dark/Potato/Filipino chip
  tap, `154-more-filipino-top` when the search label merely
  composed in the dump (LazyColumn keeps off-viewport items
  composed), tile frames inside a +/-40px alignment band with
  swipe momentum possibly still moving, `07` after a conditional
  swipe-up, `11` after a variable-count Submit hunt. The
  baseline frames themselves show it (clipped headers, mid-list
  cards). Hardened in the capture scripts, not by threshold or
  known-noisy declarations: `scroll_to_top_until(pin_top=True)`
  swipes until the visible signature stops moving (true top),
  `scroll_aligned` requires settled bounds within 8px (bounded
  micro-corrections, settled in-band rest accepted), variant
  More frames align to their Theme/Potato/language heading
  before capture, and study-smoke pins `07`'s feedback card to
  a fixed offset and captures `11` from the pinned top. What
  hardening cannot remove: `11`'s live countdown digits (and
  any question-order seed variance) and the More search field's
  focus ring/cursor — if those still exceed the 2% known-noisy
  cap after hardening, they block READY honestly; do not raise
  the cap.

Resolution sequence: land the capture hardening, collect the
next report(s) from hardened runs, review the Home diff in
that artifact, refresh baselines from it (provenance updated
in the same commit), then collect >=5 reports against the new
baseline for the READY verdict. Done through the refresh on
2026-12-26 (`90d8cd7` artifact; Home diff confined to the
Continue-grid rows, More frames at their pinned offsets).
The reports above predate the refresh, so they do not count
toward the 5; collection against the new baseline starts
with the next crawl.

First hardened report (2026-12-26, `74b3765-51865735580`,
collected verbatim under `reports/`): 68 ok / 20 changed /
5 missing / 3 new, manifest ok. The Home frames changed at
the same deterministic 0.4723% a third time, confirming the
reviewed-refresh justification. But the crawl step itself
FAILED: at 200% the Create & Forge and Notebooks Library
entries were not found/tappable (entry hunt only scrolls
down; preserved Library scroll at 200% leaves entries above
the viewport), so create/notebooks 200% frames are missing
and later 200% frames renumbered. More/More-tiles frames
still changed 9-49% against the pre-hardening baseline --
one hardened run cannot distinguish a new pinned offset
(expected, refreshable) from remaining nondeterminism.
Baseline refresh is therefore NOT justified from this
incomplete artifact. Next: fix the 200% entry hunt
(needle-driven scroll-to-top for variant roots), collect a
complete hardened report, then refresh from that artifact
if the changed set is Home + pinned-offset More + timing
frames only.

Second hardened report (2026-12-26, `2470c11-51874109086`,
collected verbatim): 68 ok / 20 changed / 5 missing / 3 new,
manifest ok, crawl FAILED again -- create/notebooks 200%
entries still not found despite the root-top pin (reader and
exams, either side of them in the same list, captured). The
exact-text hunt misses merged-semantics entry rows
(desc="$title. $body") at 200%; the hunt now matches the
merged-desc prefix with gentle third-screen swipes and one
retry from a re-pinned top (`tap_entry_label`). Baseline
refresh still NOT justified: incomplete, renumbered frame
set. Home changed at the same deterministic 0.4723% a fourth
time; More frames still 10-49% vs the pre-hardening baseline.

Collect `screenshots/pixel-diff.json` from the
`knowly-screenshots` artifact of at least 1 more CI run
(≥5 total; same threshold/tolerance/ignore-top settings,
baseline manifest `ok` in each), then judge them mechanically:

```sh
python3 scripts/qa/pixel_diff_stability.py run1.json run2.json \
    run3.json run4.json run5.json \
    --known-noisy '*-exam-paper-*.png' \
    --known-noisy '11-exam-sitting.png' \
    --known-noisy '121-notebooks-create-dialog-light.png'
```

Exit 0 means `--fail-on-diff` would have been green on every
supplied run; exit 1 names the blockers (any changed frame not
declared known-noisy, any missing/new/size-mismatch/error frame
— never excused, a drifted/absent baseline manifest, mixed
comparison settings, or a frame set that drifted between runs).
A known-noisy declaration excuses only `changed` at or below
`--known-noisy-max-ratio` (default 0.02); above the cap it still
blocks, so the declaration cannot become a blanket allowlist —
raising the cap to silence a frame is lowering the bar and
needs the same review as a baseline refresh. Declare only
frames whose motion is documented under "Known noisy frames"
below (More focus-ring / scroll-settle frames are deliberately
not pre-declared: add them only if the collected reports show
them changing, with the observed worst ratio recorded here).
Non-noisy frames over half the threshold are thin-headroom
warnings. Even on a READY verdict, flipping the CI step to
`--fail-on-diff` (and dropping `continue-on-error`) is a
separate deliberate commit; the evaluator never edits CI,
baselines, or thresholds. Note the gate itself now also fails
on `new-in-candidate` frames and on a zero-frame comparison,
so a renumbered crawl or an empty candidate dir cannot pass it
vacuously.

## Known noisy frames (expected small diffs, not regressions)

- Status-bar clock on every frame — cropped by `--ignore-top-pixels 80`.
- Exam-paper frames (`107-exam-paper-light.png`,
  `142-exam-paper-dark.png`, `151-exam-paper-potato.png`,
  `160-exam-paper-filipino.png`, `170-exam-paper-200pct.png`) —
  live countdown (e.g. "19:55 left" on the light frame).
- `11-exam-sitting.png` — dealt Question 1 redrawn per run
  (wall-clock sitting seed; see the `356ff65` report above),
  plus the live countdown as a minor term. Changed in every
  collected report, 2.29-18.7% -- above the 2% known-noisy
  cap, so declaring it known-noisy does not excuse it; it
  blocks READY until the seed is pinned app-side.
- `121-notebooks-create-dialog-light.png` — soft keyboard up over
  the dialog, including the IME "Suggest contact names?" banner;
  keyboard state/banner may vary between runs.
- `115-more-light.png` (and More variants) — search field keeps
  focus (red focus ring, no keyboard); focus state may vary.
- `01-home-final.png` / `101-home-light.png` /
  `102-bottom-bar-light.png` are byte-identical in the source run
  (same Home frame captured by the smoke and twice by the crawl
  by design), as are `00-login-after-demo-tap.png` /
  `00-onboarding-intro.png`.
- Scroll-settle frames (More tiles, 200% font variants) may land a
  few pixels apart between runs.
- Filenames carry sequence numbers: adding/removing a crawl or
  smoke step renumbers later frames, which shows up as
  missing+new pairs until baselines are refreshed.

## Refreshing

From a known-good run's `knowly-screenshots` artifact:

```sh
python3 scripts/qa/pixel_diff.py qa-baselines/screenshots <artifact-dir> \
    --update-baseline --prune-stale \
    --provenance source_commit=<sha> --provenance source_run=<run-id>
```

`--prune-stale` asserts the artifact is the complete frame set and
deletes baseline PNGs absent from it — without it, frames from a
renumbered crawl linger and report `missing-in-candidate` forever.
The refresh also stamps `screenshots/manifest.json` (provenance,
per-frame sha256/bytes/dimensions, byte-identical duplicate
groups); commit it with the frames. Then update the provenance
above (commit, date, frame counts) in the same commit. Review the
pixel-diff report from the run the artifact came from before
refreshing — never refresh to silence an unexplained visual
change, and never hand-edit a baseline frame (the manifest hash
check will flag it as drift).
