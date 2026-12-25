# Pixel-diff baselines

Baseline screenshots for `scripts/qa/pixel_diff.py`, compared in CI
against the emulator job's fresh `screenshots/` capture
(docs/QA-CONTROL-PROOF.md blocker 4). The CI step is **report-only**
(`continue-on-error`, no `--fail-on-diff`): it publishes
`screenshots/pixel-diff.{json,md}` to the job summary and artifact.
Do not turn it into a gate until the report has proven stable
across several runs; then tune threshold/tolerance from that data
before considering `--fail-on-diff`.

## Provenance of this baseline set

- Source: known-good CI screenshot artifact from commit `e32c32d`
  (2026-12-25), the `knowly-screenshots` artifact contents:
  22 study-smoke frames (`00-`–`15-`, `.github/scripts/study-smoke.py`)
  plus 47 qa-crawl frames (`101-`–`147-`, `.github/scripts/qa-crawl.py`),
  69 PNGs total. The baseline mirrors the whole candidate
  `screenshots/` directory, so no frame reports as perpetually
  `new-in-candidate`.
- Capture environment: CI API 26 emulator, Nexus 5X profile,
  1080×1920, 8-bit RGBA PNG via `adb screencap`. Baselines are only
  comparable against the same profile; a profile/resolution change
  requires a full baseline refresh.
- qa-crawl inventory for the source run: 47/47 screenshots
  non-blank, no failures, no `*-unverified.png` frames.
- Copied verbatim with the tool's own refresh path:
  `python3 scripts/qa/pixel_diff.py qa-baselines/screenshots <artifact-dir> --update-baseline`
- `screenshots/manifest.json` is stamped for this set
  (source_commit=e32c32d, per-frame sha256/dimensions, duplicate
  groups); every CI report verifies the committed frames against
  it (missing/extra/hash-mismatched frames report as manifest
  drift).

## Comparison settings (CI)

`--ignore-top-pixels 80` (status-bar clock), default
`--threshold 0.002` (0.2% of pixels may change) and default
`--channel-tolerance 8`. `*-unverified.png` frames are always
excluded by the tool.

## Known noisy frames (expected small diffs, not regressions)

- Status-bar clock on every frame — cropped by `--ignore-top-pixels 80`.
- `107-exam-paper-light.png` — live countdown ("19:55 left").
- `11-exam-sitting.png` — live countdown ("Time left 29:56").
- `121-notebooks-create-dialog-light.png` — soft keyboard up over
  the dialog, including the IME "Suggest contact names?" banner;
  keyboard state/banner may vary between runs.
- `115-more-light.png` (and More variants) — search field keeps
  focus (red focus ring, no keyboard); focus state may vary.
- `101-home-light.png` / `102-bottom-bar-light.png` are byte-identical
  in the source run (same Home frame captured twice by design).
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
