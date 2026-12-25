#!/usr/bin/env python3
"""Gating-readiness evaluator for the report-only pixel-diff.

qa-baselines/README.md forbids turning the CI pixel comparison
into a gate (``pixel_diff.py --fail-on-diff``) until the report
"has proven stable across several runs". This tool makes that
judgement mechanical instead of eyeballing job summaries: feed it
the ``pixel-diff.json`` reports downloaded from several CI runs'
``knowly-screenshots`` artifacts and it decides, with named
blockers, whether flipping the gate on would have been green on
every one of those runs.

Ready means ALL of:

- at least ``--min-runs`` reports (default 5; one run can never
  prove stability, so values below 2 are rejected);
- every report was produced with identical threshold /
  channel-tolerance / ignore-top settings (mixed settings are
  incomparable data, not stability evidence);
- every report's baseline manifest verified ``ok`` (a drifted or
  absent manifest means the frames compared were not the
  committed set);
- the frame set is identical across reports (a frame vanishing
  from the report entirely is crawl/renumbering drift);
- no frame was ever ``missing-in-candidate``,
  ``new-in-candidate``, ``size-mismatch`` or ``error`` -- these
  are never excused, including for known-noisy frames;
- no frame was ever ``changed``, except frames explicitly
  declared with ``--known-noisy GLOB`` (the countdown / keyboard /
  focus frames listed in qa-baselines/README.md) whose diff ratio
  stayed at or below ``--known-noisy-max-ratio`` (default 0.02).
  The cap is the point: a known-noisy declaration excuses small
  expected motion, never a large visual change, so it cannot be
  used as a blanket allowlist to silence a regression.

Non-noisy frames whose worst diff ratio exceeds half the
threshold are reported as thin-headroom warnings (ready, but one
unlucky run from flaking the gate once it is on).

Exit codes: 0 = ready to gate, 1 = not ready (blockers named),
2 = invalid input (unreadable/malformed report, bad arguments).
This tool never edits baselines, thresholds or CI; flipping
``--fail-on-diff`` on remains a deliberate human commit once this
evaluator says ready on real CI reports.
"""

import argparse
import fnmatch
import json
import statistics
import sys
from pathlib import Path

SCHEMA = "knowly-pixel-diff-stability/1"
REPORT_SCHEMA = "knowly-pixel-diff/1"
STATUSES = ("identical", "ok", "changed", "missing-in-candidate",
            "new-in-candidate", "size-mismatch", "error")
# Statuses no known-noisy declaration can excuse.
HARD_BAD = ("missing-in-candidate", "new-in-candidate",
            "size-mismatch", "error")
DEFAULT_MIN_RUNS = 5
DEFAULT_NOISY_MAX_RATIO = 0.02


class ReportError(ValueError):
    pass


def load_report(path):
    """Load and shape-validate one pixel-diff.json report."""
    try:
        report = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise ReportError(f"{path}: unreadable report: {exc}") from exc
    if not isinstance(report, dict) \
            or report.get("schema") != REPORT_SCHEMA:
        raise ReportError(
            f"{path}: schema is not {REPORT_SCHEMA!r}")
    for field in ("threshold", "channel_tolerance",
                  "ignore_top_pixels"):
        value = report.get(field)
        if not isinstance(value, (int, float)) \
                or isinstance(value, bool):
            raise ReportError(f"{path}: {field} missing or "
                              f"not numeric: {value!r}")
    images = report.get("images")
    if not isinstance(images, list) or not images:
        raise ReportError(f"{path}: images missing or empty "
                          "(a report comparing zero frames is "
                          "not stability evidence)")
    seen = set()
    for img in images:
        if not isinstance(img, dict) \
                or not isinstance(img.get("name"), str) \
                or img.get("status") not in STATUSES:
            raise ReportError(f"{path}: malformed image entry: "
                              f"{img!r}")
        if img["name"] in seen:
            raise ReportError(f"{path}: duplicate frame "
                              f"{img['name']!r}")
        seen.add(img["name"])
        ratio = img.get("diff_ratio")
        if img["status"] in ("identical", "ok", "changed") and (
                not isinstance(ratio, (int, float))
                or isinstance(ratio, bool)
                or not 0.0 <= ratio <= 1.0):
            raise ReportError(
                f"{path}: {img['name']} status {img['status']} "
                f"with malformed diff_ratio {ratio!r}")
    report["_source"] = str(path)
    return report


def analyze(reports, min_runs=DEFAULT_MIN_RUNS, known_noisy=(),
            known_noisy_max_ratio=DEFAULT_NOISY_MAX_RATIO):
    """Judge gating readiness over loaded reports (load_report).

    Returns a JSON-serialisable dict; ``ready`` is True only when
    ``blockers`` is empty. Raises ValueError on nonsensical
    parameters (never on merely-unstable data -- that is a
    blocker, not an exception).
    """
    if min_runs < 2:
        raise ValueError("min_runs must be >= 2: a single run "
                         "cannot prove stability")
    if not 0.0 < known_noisy_max_ratio < 1.0:
        raise ValueError("known_noisy_max_ratio must be in (0, 1)")
    blockers = []
    warnings = []
    result = {"schema": SCHEMA, "ready": False, "runs": len(reports),
              "min_runs": min_runs, "blockers": blockers,
              "warnings": warnings, "frames": {}, "worst": []}
    if len(reports) < min_runs:
        blockers.append(
            f"only {len(reports)} report(s), need >= {min_runs} "
            "runs of stability evidence")
    if not reports:
        return result

    settings = {(r["threshold"], r["channel_tolerance"],
                 r["ignore_top_pixels"]) for r in reports}
    if len(settings) > 1:
        blockers.append(
            "reports used different comparison settings "
            f"(threshold, tolerance, ignore-top): "
            f"{sorted(settings)} -- incomparable, re-collect "
            "under one setting")
    threshold = reports[0]["threshold"]
    result["settings"] = {
        "threshold": threshold,
        "channel_tolerance": reports[0]["channel_tolerance"],
        "ignore_top_pixels": reports[0]["ignore_top_pixels"],
        "known_noisy": list(known_noisy),
        "known_noisy_max_ratio": known_noisy_max_ratio,
    }

    for report in reports:
        manifest = report.get("baseline_manifest") or {}
        if manifest.get("status") != "ok":
            blockers.append(
                f"{report['_source']}: baseline manifest "
                f"{manifest.get('status', 'absent')!r}, not 'ok' "
                "-- that run did not compare against the "
                "committed baseline set")

    frame_sets = [{img["name"] for img in r["images"]}
                  for r in reports]
    union = set().union(*frame_sets)
    for report, names in zip(reports, frame_sets):
        for name in sorted(union - names):
            blockers.append(
                f"{name}: absent from report {report['_source']} "
                "-- frame set drifted between runs (crawl step "
                "added/removed or renumbering)")

    frames = {}
    for name in sorted(union):
        entries = [img for r in reports for img in r["images"]
                   if img["name"] == name]
        ratios = [img["diff_ratio"] for img in entries
                  if img["status"] in ("identical", "ok", "changed")]
        statuses = {}
        for img in entries:
            statuses[img["status"]] = statuses.get(img["status"], 0) + 1
        noisy = any(fnmatch.fnmatch(name, pat)
                    for pat in known_noisy)
        frame = {
            "runs": len(entries),
            "statuses": statuses,
            "known_noisy": noisy,
            "max_diff_ratio": max(ratios) if ratios else None,
            "median_diff_ratio": (round(statistics.median(ratios), 6)
                                  if ratios else None),
        }
        frames[name] = frame
        for status in HARD_BAD:
            if statuses.get(status):
                blockers.append(
                    f"{name}: {status} in {statuses[status]} of "
                    f"{len(reports)} run(s) -- never excused, "
                    "known-noisy or not")
        if statuses.get("changed"):
            worst = frame["max_diff_ratio"]
            if noisy and worst <= known_noisy_max_ratio:
                warnings.append(
                    f"{name}: known-noisy, changed in "
                    f"{statuses['changed']} run(s), worst ratio "
                    f"{worst:.4%} within the "
                    f"{known_noisy_max_ratio:.4%} cap")
            elif noisy:
                blockers.append(
                    f"{name}: known-noisy but worst ratio "
                    f"{worst:.4%} exceeds the "
                    f"{known_noisy_max_ratio:.4%} cap -- too "
                    "large to excuse as expected motion")
            else:
                blockers.append(
                    f"{name}: changed in {statuses['changed']} of "
                    f"{len(reports)} run(s), worst ratio "
                    f"{worst:.4%} (threshold {threshold:.4%}) -- "
                    "declare it --known-noisy only if README "
                    "documents the motion, else it is a real "
                    "visual change or a baseline to refresh")
        elif not noisy and frame["max_diff_ratio"] is not None \
                and frame["max_diff_ratio"] > threshold / 2:
            warnings.append(
                f"{name}: thin headroom, worst ratio "
                f"{frame['max_diff_ratio']:.4%} is over half the "
                f"{threshold:.4%} threshold")
    result["frames"] = frames
    result["worst"] = [
        {"name": name, "max_diff_ratio": f["max_diff_ratio"],
         "known_noisy": f["known_noisy"]}
        for name, f in sorted(
            frames.items(),
            key=lambda kv: kv[1]["max_diff_ratio"] or 0.0,
            reverse=True)[:10]
        if f["max_diff_ratio"]]
    result["ready"] = not blockers
    return result


def render(result):
    lines = [
        "## Pixel-diff gating readiness",
        "",
        f"{result['runs']} report(s), need >= {result['min_runs']}.",
    ]
    if "settings" in result:
        s = result["settings"]
        lines.append(
            f"Settings: threshold {s['threshold']:.4%}, channel "
            f"tolerance {s['channel_tolerance']}, ignore-top "
            f"{s['ignore_top_pixels']}px, known-noisy "
            f"{s['known_noisy'] or 'none'} capped at "
            f"{s['known_noisy_max_ratio']:.4%}.")
    if result["worst"]:
        lines += ["", "Worst frames by max diff ratio:", ""]
        for w in result["worst"]:
            lines.append(
                f"- {w['name']}: {w['max_diff_ratio']:.4%}"
                + (" (known-noisy)" if w["known_noisy"] else ""))
    if result["warnings"]:
        lines += ["", "Warnings:", ""]
        lines += [f"- {w}" for w in result["warnings"]]
    if result["blockers"]:
        lines += ["", "Blockers -- NOT ready to gate:", ""]
        lines += [f"- {b}" for b in result["blockers"]]
    else:
        lines += ["", "READY: --fail-on-diff would have been green "
                      "on every supplied run. Flipping the CI "
                      "gate on is still a deliberate commit."]
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Decide from several pixel-diff.json reports "
                    "whether the comparison is stable enough to "
                    "gate CI with --fail-on-diff.")
    parser.add_argument("reports", nargs="+",
                        help="pixel-diff.json files from separate "
                             "CI runs' knowly-screenshots artifacts")
    parser.add_argument("--min-runs", type=int,
                        default=DEFAULT_MIN_RUNS,
                        help="reports required (default "
                             f"{DEFAULT_MIN_RUNS}, minimum 2)")
    parser.add_argument("--known-noisy", action="append",
                        default=[], metavar="GLOB",
                        help="frame glob with documented expected "
                             "motion (repeatable); excuses only "
                             "'changed' at or below the cap")
    parser.add_argument("--known-noisy-max-ratio", type=float,
                        default=DEFAULT_NOISY_MAX_RATIO,
                        help="max diff ratio a known-noisy frame "
                             f"may reach (default "
                             f"{DEFAULT_NOISY_MAX_RATIO})")
    parser.add_argument("--json", action="store_true",
                        help="print the result as JSON")
    args = parser.parse_args(argv)
    try:
        reports = [load_report(p) for p in args.reports]
        result = analyze(reports, min_runs=args.min_runs,
                         known_noisy=tuple(args.known_noisy),
                         known_noisy_max_ratio=
                         args.known_noisy_max_ratio)
    except (ReportError, ValueError) as exc:
        print(f"::error::pixel-diff-stability: {exc}",
              file=sys.stderr)
        return 2
    if args.json:
        print(json.dumps(result, indent=2, sort_keys=True))
    else:
        print(render(result), end="")
    return 0 if result["ready"] else 1


if __name__ == "__main__":
    sys.exit(main())
