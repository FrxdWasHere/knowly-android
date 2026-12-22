#!/usr/bin/env python3
"""Verify Knowly Android release metadata before anything is published.

Single source of truth is gradle.properties (knowly.versionCode /
knowly.versionName, docs/RELEASING.md). This gate catches the mistakes
a tag push cannot undo:

- versionCode not a positive integer (Android upgrade ordering);
- versionName not semver-ish (X.Y.Z with optional -dev / -rc.N);
- a release tag that disagrees with versionName, or a -dev version
  being tagged as a release (-rc.N is a prerelease and allowed);
- CHANGELOG.md missing the `## [<version>]` section for a release
  (or the Unreleased section on a dev build).

Usage:
  # Ordinary CI: validate the in-tree (usually -dev) metadata.
  python3 scripts/release/verify_release_metadata.py
  # Release workflow: also bind the tag.
  python3 scripts/release/verify_release_metadata.py --tag v0.6.0

Exit 0 = publishable metadata; exit 1 prints every problem found.
"""

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
VERSION_RE = re.compile(r"^\d+\.\d+\.\d+(?:-(?:dev|rc\.\d+))?$")


def read_properties(path: Path) -> dict:
    props = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", help="release tag, e.g. v0.6.0")
    parser.add_argument(
        "--root",
        type=Path,
        default=ROOT,
        help="repo root (default: script's repo)",
    )
    args = parser.parse_args()
    problems = []

    props = read_properties(args.root / "gradle.properties")
    version = props.get("knowly.versionName", "")
    code = props.get("knowly.versionCode", "")

    if not code.isdigit() or int(code) <= 0:
        problems.append(
            f"knowly.versionCode={code!r} is not a positive integer; "
            "it must increase monotonically for every published APK"
        )
    if not VERSION_RE.match(version):
        problems.append(
            f"knowly.versionName={version!r} is not X.Y.Z with an "
            "optional -dev / -rc.N suffix"
        )

    changelog = (args.root / "CHANGELOG.md").read_text(encoding="utf-8")
    if args.tag:
        if args.tag != f"v{version}":
            problems.append(
                f"tag {args.tag} does not match "
                f"knowly.versionName={version} (expected v{version})"
            )
        if version.endswith("-dev"):
            problems.append(
                f"refusing to release a -dev version ({version}); "
                "set the release versionName first (docs/RELEASING.md)"
            )
        if f"## [{version}]" not in changelog:
            problems.append(
                f"CHANGELOG.md has no '## [{version}]' section; move "
                "the Unreleased entries under it before tagging"
            )
    elif "## [Unreleased]" not in changelog:
        problems.append("CHANGELOG.md has no '## [Unreleased]' section")

    if problems:
        for problem in problems:
            print(f"::error::{problem}" if args.tag else f"error: {problem}")
        return 1
    kind = "release" if args.tag else "dev"
    print(f"release metadata OK ({kind}): versionName={version} versionCode={code}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
