#!/usr/bin/env python3
"""Variant-frame coverage ratchet for the pixel-diff baselines.

The manifest gate (pixel_diff.py --verify-manifest) proves the
committed frames are exactly the set manifest.json describes. It
cannot prove the set still *covers* anything: a baseline refresh
from a crawl that silently stopped capturing the dark / Potato /
Filipino / 200%-font variants would re-stamp a perfectly
consistent manifest and pass, and the report-only pixel comparison
would never flag the missing variants (absent from both sides).

This gate closes that hole with a ratchet over frame *names* in
qa-baselines/screenshots (sequence numbers ignored, so a crawl
renumbering does not trip it):

- every frame in REQUIRED_VARIANT_FRAMES must be present -- the
  exact variant set captured today (dark 7, Potato 3, Filipino 3,
  200% 4). Adding variant frames is welcome: extend the ratchet
  in the same commit so the new coverage cannot silently regress.
  Never remove an entry to silence a failure; a dropped frame
  means the crawl stopped proving that surface in that variant.
- ``*-unverified.png`` diagnostics never satisfy coverage (they
  mean the variant check could not be verified on capture).
- surfaces covered in light but missing from a variant are
  printed as known gaps (informational, not a failure): closing
  them needs new qa-crawl captures, and each new frame then joins
  the ratchet above.

Names only -- no PNG decoding, no Pillow, no emulator -- so it
runs in the CI build job beside the manifest gate.
"""

import argparse
import json
import re
import sys
from pathlib import Path

# Variant tokens in qa-crawl frame names, in classification
# priority order. Dark wins over light so the paper-light proof
# frames (print-dark-paper-light) count as dark, not light.
VARIANTS = ("dark", "potato", "filipino", "200pct", "light")
RATCHET_VARIANTS = ("dark", "potato", "filipino", "200pct")

# The variant frames the baseline set must always contain, by
# name without the crawl sequence number. Ratchet: only ever add.
REQUIRED_VARIANT_FRAMES = {
    "dark": (
        "more-dark",
        "more-tiles-dark",
        "home-dark",
        "library-dark",
        "print-dark-paper-light",
        "print-preview-dark-paper-light",
        "social-gated-dark",
    ),
    "potato": (
        "more-potato",
        "more-tiles-potato",
        "home-potato",
    ),
    "filipino": (
        "more-filipino",
        "more-filipino-top",
        "more-tiles-filipino",
    ),
    "200pct": (
        "home-200pct",
        "more-200pct",
        "more-tiles-200pct",
        "library-200pct",
    ),
}

_SEQUENCE_PREFIX = re.compile(r"^\d+-")


def frame_stem(name):
    """Frame name without directory, .png, or sequence number."""
    stem = Path(name).name
    if stem.lower().endswith(".png"):
        stem = stem[:-4]
    return _SEQUENCE_PREFIX.sub("", stem)


def classify(stem):
    """Variant of a frame stem: dark/potato/filipino/200pct/light,
    or "default" for unsuffixed study-smoke frames."""
    tokens = stem.split("-")
    for variant in VARIANTS:
        if variant in tokens:
            return variant
    return "default"


def surface(stem):
    """Surface a frame shows, variant suffix stripped, so light
    and variant frames of one screen compare equal. Special
    cases: the dark paper-light proofs are the print surfaces;
    more-filipino-top is the More surface scrolled to its top."""
    if stem.endswith("-dark-paper-light"):
        return stem[: -len("-dark-paper-light")]
    if stem == "more-filipino-top":
        return "more"
    tokens = [t for t in stem.split("-") if t not in VARIANTS]
    return "-".join(tokens)


def check_variant_coverage(baseline_dir):
    """Return {"status": "ok"|"fail", "errors": [...], "counts":
    {variant: n}, "gaps": {variant: [surface, ...]}}."""
    baseline_dir = Path(baseline_dir)
    errors = []
    result = {"status": "fail", "baseline_dir": str(baseline_dir),
              "errors": errors, "counts": {}, "gaps": {}}
    if not baseline_dir.is_dir():
        errors.append(f"baseline dir {baseline_dir} does not exist")
        return result
    stems = []
    unverified = []
    for path in sorted(baseline_dir.rglob("*.png")):
        stem = frame_stem(path.name)
        if stem.endswith("-unverified"):
            unverified.append(stem)
        else:
            stems.append(stem)
    if unverified:
        result["unverified"] = unverified
    if not stems:
        errors.append(f"no baseline frames under {baseline_dir}")
        return result

    present = set(stems)
    counts = {}
    surfaces = {}
    for stem in stems:
        variant = classify(stem)
        counts[variant] = counts.get(variant, 0) + 1
        surfaces.setdefault(variant, set()).add(surface(stem))
    result["counts"] = {v: counts.get(v, 0)
                        for v in VARIANTS + ("default",)}

    for variant in RATCHET_VARIANTS:
        for required in REQUIRED_VARIANT_FRAMES[variant]:
            if required not in present:
                errors.append(
                    f"missing {variant} variant frame: {required}.png "
                    "(sequence number ignored; if the crawl renamed "
                    "or dropped it, restore the capture -- do not "
                    "lower the ratchet in check_variant_coverage.py)")
        # A required name present but classified as another
        # variant would mean the naming convention drifted.
        for required in REQUIRED_VARIANT_FRAMES[variant]:
            if required in present and classify(required) != variant:
                errors.append(
                    f"{required}.png classifies as "
                    f"{classify(required)}, not {variant}")

    light_surfaces = surfaces.get("light", set())
    for variant in RATCHET_VARIANTS:
        result["gaps"][variant] = sorted(
            light_surfaces - surfaces.get(variant, set()))

    if not errors:
        result["status"] = "ok"
    return result


def render(result):
    lines = [f"variant coverage: {result['baseline_dir']}"]
    counts = result["counts"]
    if counts:
        lines.append("  frames by variant: " + ", ".join(
            f"{v}={counts[v]}" for v in VARIANTS + ("default",)))
    for variant in RATCHET_VARIANTS:
        required = len(REQUIRED_VARIANT_FRAMES[variant])
        lines.append(f"  {variant}: {counts.get(variant, 0)} frame(s), "
                     f"ratchet requires {required}")
        gaps = result["gaps"].get(variant, [])
        if gaps:
            lines.append(f"    light surfaces with no {variant} "
                         f"frame yet ({len(gaps)}): "
                         + ", ".join(gaps))
    if result.get("unverified"):
        lines.append("  unverified diagnostics (never count as "
                     "coverage): " + ", ".join(result["unverified"]))
    if result["status"] == "ok":
        lines.append("variant coverage OK: every ratcheted "
                     "dark/Potato/Filipino/200% frame is present")
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("baseline_dir", nargs="?",
                        default="qa-baselines/screenshots",
                        help="baseline screenshot dir "
                             "(default qa-baselines/screenshots)")
    parser.add_argument("--json", action="store_true",
                        help="print the result as JSON")
    args = parser.parse_args(argv)
    result = check_variant_coverage(args.baseline_dir)
    if args.json:
        print(json.dumps(result, indent=2, sort_keys=True))
    else:
        print(render(result))
    for error in result["errors"]:
        print(f"::error::variant-coverage: {error}", file=sys.stderr)
    return 0 if result["status"] == "ok" else 1


if __name__ == "__main__":
    sys.exit(main())
