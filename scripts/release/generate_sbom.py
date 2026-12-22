#!/usr/bin/env python3
"""Generate a CycloneDX SBOM + third-party notices for a Knowly release.

Input is the resolved release runtime dependency graph, taken from
`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`
(run it here, or pass a captured file with --deps-file). Project
modules (`project :core:model`) are Knowly's own code and are listed
separately, not as third-party components.

Licences are mapped by Maven group from the table below — every group
in the current graph is permissive (Apache-2.0 for AndroidX/Google/
JetBrains, MIT for JUnit is test-only and never in the release
graph). An unmapped group is emitted as NOASSERTION and, with
--fail-on-unknown (the release workflow passes it), fails the build
so a new dependency can never silently ship without a licence call.
Do not hand-edit the generated files; they drift (see NOTICE.md).

Usage:
  python3 scripts/release/generate_sbom.py \
      --version 0.1.0 --out-dir build/release-artifacts
"""

import argparse
import datetime
import json
import re
import subprocess
import sys
import uuid
from pathlib import Path

# Maven group -> (SPDX id, licence name). Verify against the artifact's
# POM when adding a group; this table is the licence call of record.
GROUP_LICENSES = {
    "androidx.activity": ("Apache-2.0", "Apache License 2.0"),
    "androidx.annotation": ("Apache-2.0", "Apache License 2.0"),
    "androidx.arch.core": ("Apache-2.0", "Apache License 2.0"),
    "androidx.autofill": ("Apache-2.0", "Apache License 2.0"),
    "androidx.collection": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose.animation": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose.foundation": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose.material": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose.material3": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose.runtime": ("Apache-2.0", "Apache License 2.0"),
    "androidx.compose.ui": ("Apache-2.0", "Apache License 2.0"),
    "androidx.concurrent": ("Apache-2.0", "Apache License 2.0"),
    "androidx.core": ("Apache-2.0", "Apache License 2.0"),
    "androidx.customview": ("Apache-2.0", "Apache License 2.0"),
    "androidx.datastore": ("Apache-2.0", "Apache License 2.0"),
    "androidx.emoji2": ("Apache-2.0", "Apache License 2.0"),
    "androidx.exifinterface": ("Apache-2.0", "Apache License 2.0"),
    "androidx.fragment": ("Apache-2.0", "Apache License 2.0"),
    "androidx.graphics": ("Apache-2.0", "Apache License 2.0"),
    "androidx.hilt": ("Apache-2.0", "Apache License 2.0"),
    "androidx.interpolator": ("Apache-2.0", "Apache License 2.0"),
    "androidx.lifecycle": ("Apache-2.0", "Apache License 2.0"),
    "androidx.loader": ("Apache-2.0", "Apache License 2.0"),
    "androidx.navigation3": ("Apache-2.0", "Apache License 2.0"),
    "androidx.navigationevent": ("Apache-2.0", "Apache License 2.0"),
    "androidx.profileinstaller": ("Apache-2.0", "Apache License 2.0"),
    "androidx.room": ("Apache-2.0", "Apache License 2.0"),
    "androidx.savedstate": ("Apache-2.0", "Apache License 2.0"),
    "androidx.sqlite": ("Apache-2.0", "Apache License 2.0"),
    "androidx.startup": ("Apache-2.0", "Apache License 2.0"),
    "androidx.tracing": ("Apache-2.0", "Apache License 2.0"),
    "androidx.viewpager": ("Apache-2.0", "Apache License 2.0"),
    "androidx.vectordrawable": ("Apache-2.0", "Apache License 2.0"),
    "androidx.versionedparcelable": ("Apache-2.0", "Apache License 2.0"),
    "androidx.window": ("Apache-2.0", "Apache License 2.0"),
    "com.google.auto.value": ("Apache-2.0", "Apache License 2.0"),
    "com.google.code.findbugs": ("Apache-2.0", "Apache License 2.0"),
    "com.google.dagger": ("Apache-2.0", "Apache License 2.0"),
    "com.google.errorprone": ("Apache-2.0", "Apache License 2.0"),
    "com.google.guava": ("Apache-2.0", "Apache License 2.0"),
    "com.google.j2objc": ("Apache-2.0", "Apache License 2.0"),
    "com.squareup.okio": ("Apache-2.0", "Apache License 2.0"),
    "jakarta.inject": ("Apache-2.0", "Apache License 2.0"),
    "javax.inject": ("Apache-2.0", "Apache License 2.0"),
    "org.jetbrains": ("Apache-2.0", "Apache License 2.0"),
    "org.jetbrains.kotlin": ("Apache-2.0", "Apache License 2.0"),
    "org.jetbrains.kotlinx": ("Apache-2.0", "Apache License 2.0"),
    "org.jspecify": ("Apache-2.0", "Apache License 2.0"),
}

# group:artifact:requested -> resolved (lines may carry "-> x.y.z",
# "(*)" for repeats, "(c)" for constraints, "FAILED" on error).
DEP_LINE = re.compile(
    r"([A-Za-z0-9_.\-]+):([A-Za-z0-9_.\-]+):([A-Za-z0-9_.\-+]+)"
    r"(?:\s+->\s+([A-Za-z0-9_.\-+]+))?"
)
PROJECT_LINE = re.compile(r"project\s+(:[A-Za-z0-9_:\-]+)")


def parse_graph(text):
    components = {}
    projects = set()
    failed = []
    for line in text.splitlines():
        if "FAILED" in line:
            failed.append(line.strip())
        for match in PROJECT_LINE.finditer(line):
            projects.add(match.group(1))
        for match in DEP_LINE.finditer(line):
            group, artifact, requested, resolved = match.groups()
            if group == "project":
                continue
            version = resolved or requested
            key = (group, artifact)
            # A constraint line can name an older version than the one
            # that wins resolution; keep the highest-seen is wrong in
            # general, so prefer a line that carries an explicit
            # "-> resolved" and otherwise the last one seen, matching
            # Gradle's own tree ordering (winner printed in full).
            if key not in components or resolved:
                components[key] = version
    return components, sorted(projects), failed


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True,
                        help="App versionName for the SBOM metadata")
    parser.add_argument("--out-dir", default="build/release-artifacts")
    parser.add_argument("--deps-file",
                        help="Captured :app:dependencies output; "
                             "default runs Gradle")
    parser.add_argument("--fail-on-unknown", action="store_true",
                        help="Exit 1 if any group has no licence mapping")
    args = parser.parse_args()

    if args.deps_file:
        graph_text = Path(args.deps_file).read_text(encoding="utf-8")
    else:
        result = subprocess.run(
            ["./gradlew", ":app:dependencies",
             "--configuration", "releaseRuntimeClasspath", "-q"],
            capture_output=True, text=True, timeout=900,
        )
        if result.returncode != 0:
            print(result.stdout[-4000:], file=sys.stderr)
            print(result.stderr[-4000:], file=sys.stderr)
            return 1
        graph_text = result.stdout

    components, projects, failed = parse_graph(graph_text)
    if failed:
        print("Unresolved dependencies in graph:", file=sys.stderr)
        for line in failed:
            print(f"  {line}", file=sys.stderr)
        return 1
    if not components:
        print("No third-party components parsed — wrong configuration?",
              file=sys.stderr)
        return 1

    unknown = sorted({g for g, _ in components
                      if g not in GROUP_LICENSES})
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    sbom_components = []
    for (group, artifact), version in sorted(components.items()):
        spdx, name = GROUP_LICENSES.get(
            group, ("NOASSERTION", "Unknown — licence call required"))
        sbom_components.append({
            "type": "library",
            "bom-ref": f"pkg:maven/{group}/{artifact}@{version}",
            "group": group,
            "name": artifact,
            "version": version,
            "purl": f"pkg:maven/{group}/{artifact}@{version}",
            "licenses": [{"license": {"id": spdx, "name": name}}]
            if spdx != "NOASSERTION" else
            [{"license": {"name": name}}],
        })

    sbom = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "serialNumber": f"urn:uuid:{uuid.uuid4()}",
        "version": 1,
        "metadata": {
            "timestamp": datetime.datetime.now(
                datetime.timezone.utc).isoformat(),
            "tools": [{"vendor": "Knowly", "name": "generate_sbom.py"}],
            "component": {
                "type": "application",
                "bom-ref": "pkg:generic/knowly-android@"
                           f"{args.version}",
                "name": "Knowly for Android",
                "version": args.version,
                "licenses": [{"license": {"id": "MIT"}}],
            },
        },
        "components": sbom_components,
    }
    sbom_path = out_dir / f"knowly-{args.version}-sbom.cdx.json"
    sbom_path.write_text(json.dumps(sbom, indent=2) + "\n",
                         encoding="utf-8")

    lines = [
        "# Third-party notices",
        "",
        f"Knowly for Android {args.version} — generated by "
        "`scripts/release/generate_sbom.py` from the resolved "
        "`releaseRuntimeClasspath` graph. Do not hand-edit; regenerate "
        "per release (docs/RELEASING.md). Knowly's own code is MIT "
        "(see LICENSE); brand/sample assets are carved out "
        "(see NOTICE.md).",
        "",
        "## Knowly modules in this build",
        "",
    ]
    lines += [f"- `{p}`" for p in projects] or ["- (none parsed)"]
    lines += ["", "## Third-party components", "",
              "| Component | Version | Licence |",
              "|---|---|---|"]
    for (group, artifact), version in sorted(components.items()):
        spdx, _ = GROUP_LICENSES.get(group, ("NOASSERTION", ""))
        lines.append(f"| `{group}:{artifact}` | {version} | {spdx} |")
    lines += [
        "",
        "Apache-2.0 components: Copyright The Android Open Source "
        "Project / Google / JetBrains s.r.o. and contributors, as "
        "applicable per artifact. Licensed under the Apache License, "
        "Version 2.0; you may obtain a copy at "
        "https://www.apache.org/licenses/LICENSE-2.0 . Unless required "
        "by applicable law, these components are distributed on an "
        "\"AS IS\" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND.",
        "",
    ]
    notices_path = out_dir / "THIRD-PARTY-NOTICES.md"
    notices_path.write_text("\n".join(lines), encoding="utf-8")

    print(f"SBOM: {sbom_path} ({len(sbom_components)} components, "
          f"{len(projects)} Knowly modules)")
    print(f"Notices: {notices_path}")
    if unknown:
        print("Groups with no licence mapping: "
              + ", ".join(unknown), file=sys.stderr)
        if args.fail_on_unknown:
            return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
