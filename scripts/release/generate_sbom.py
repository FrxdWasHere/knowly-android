#!/usr/bin/env python3
"""Generate a CycloneDX SBOM + third-party notices for a Knowly release.

Maven input is the resolved release runtime dependency graph, taken
from `./gradlew :app:dependencies --configuration
releaseRuntimeClasspath` (run it here, or pass a captured file with
--deps-file). Project modules (`project :core:model`) are Knowly's
own code and are listed separately, not as third-party components.

Bundled assets never appear in that graph, so they are declared in
BUNDLED_COMPONENTS below: the OFL-1.1 font families shipped as
res/font/*.ttf and the vendored Lucide icons (ISC, with MIT for the
Feather-derived portions). The declaration is validated against the
tree on every run — every declared file must exist, the shipped
licence text must carry the expected licence markers and copyright,
and any font file or assets/licenses/*.txt found in the tree but
not declared is reported like an unmapped Maven group. The full
licence texts are copied verbatim from the asset files that ship in
the APK into THIRD-PARTY-NOTICES.md, so the notices attached to a
release can never drift from what the APK itself carries.

Licences are mapped by Maven group from the table below — every group
in the current graph is permissive (Apache-2.0 for AndroidX/Google/
JetBrains, MIT for JUnit is test-only and never in the release
graph). An unmapped group (or undeclared bundled asset) is emitted
as NOASSERTION / omitted and, with --fail-on-unknown (the release
workflow passes it), fails the build so a new dependency or bundled
asset can never silently ship without a licence call. A declared
bundled component whose files are missing or whose licence text no
longer matches its declaration always fails. Do not hand-edit the
generated files; they drift (see NOTICE.md).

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

_DESIGN = "core/designsystem/src/main"
_ICONS_KT = (f"{_DESIGN}/kotlin/io/github/frxdwashere/knowly/"
             "core/designsystem/Icons.kt")


def _font_family(name, slug):
    return {
        "name": name,
        # No upstream version is recorded for the bundled TTFs; do
        # not invent one. The file list + licence text pin what ships.
        "version": None,
        "licenses": [("OFL-1.1", "SIL Open Font License 1.1")],
        # Derived from the licence file's first line at generation
        # time, so the notices always quote the shipped text.
        "copyright": None,
        "license_file": f"{_DESIGN}/assets/licenses/{slug}-OFL.txt",
        "license_markers": ["SIL Open Font License, Version 1.1"],
        "files": [f"{_DESIGN}/res/font/{slug}_{weight}.ttf"
                  for weight in (400, 500, 600, 700)],
        "evidence": None,
        "description": "Bundled font family (weights 400/500/600/700)",
    }


# Third-party assets bundled in the APK outside Maven. Paths are
# repo-relative. Adding a font file, an assets/licenses/*.txt, or a
# vendored asset without declaring it here fails --fail-on-unknown;
# declaring one whose files or licence text have moved/changed
# always fails. This table is the licence call of record for them.
BUNDLED_COMPONENTS = (
    _font_family("Space Grotesk", "space_grotesk"),
    _font_family("DM Sans", "dm_sans"),
    _font_family("JetBrains Mono", "jetbrains_mono"),
    {
        "name": "Noto Sans Math",
        # Subset of Noto Sans Math Regular 2.001 (Greek + math
        # operators/symbols) embedded in vector PDFs; regenerated
        # by scripts/print/subset_math_font.py, which pins the
        # source version and charset.
        "version": "2.001",
        "licenses": [("OFL-1.1", "SIL Open Font License 1.1")],
        "copyright": None,
        "license_file": (
            "feature/print/src/main/assets/licenses/"
            "noto_sans_math-OFL.txt"
        ),
        "license_markers": ["SIL Open Font License, Version 1.1"],
        "files": [
            "feature/print/src/main/resources/fonts/"
            "noto_sans_math_subset.ttf"
        ],
        "evidence": ("scripts/print/subset_math_font.py", "2.001"),
        "description": "Bundled math font subset for print PDF embedding",
    },
    {
        "name": "Lucide",
        # Vendored from lucide-react; the pin is also stated in
        # Icons.kt and validated below so a re-vendor cannot drift
        # past the notices.
        "version": "0.575.0",
        "licenses": [("ISC", "ISC License"),
                     ("MIT", "MIT License (Feather-derived portions)")],
        "copyright": (
            "Copyright (c) for portions of Lucide are held by Cole "
            "Bemis 2013-2026 as part of Feather (MIT). All other "
            "copyright (c) for Lucide are held by Lucide "
            "Contributors 2026."
        ),
        "license_file": f"{_DESIGN}/assets/licenses/lucide-ISC.txt",
        "license_markers": ["ISC License", "The MIT License (MIT)"],
        "files": [_ICONS_KT],
        "evidence": (_ICONS_KT, "lucide-react"),
        "description": "Vendored Lucide icon path data (subset)",
    },
)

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


def _tree_files(root, pattern):
    return sorted(
        path.relative_to(root).as_posix()
        for path in root.glob(pattern)
        if "build" not in path.relative_to(root).parts
    )


def validate_bundled(root):
    """Check BUNDLED_COMPONENTS against the tree at `root`.

    Returns (problems, undeclared, licence_texts): `problems` are
    declared components that no longer match the tree (always
    fatal); `undeclared` are font/licence files present in the tree
    with no declaration (fatal only under --fail-on-unknown, like an
    unmapped Maven group); `licence_texts` maps component name to
    (copyright, full licence text) read from the shipped asset file.
    """
    problems = []
    licence_texts = {}
    declared = set()
    for comp in BUNDLED_COMPONENTS:
        declared.add(comp["license_file"])
        declared.update(comp["files"])
        for rel in [comp["license_file"], *comp["files"]]:
            if not (root / rel).is_file():
                problems.append(
                    f"{comp['name']}: declared file missing: {rel}")
        licence_path = root / comp["license_file"]
        if licence_path.is_file():
            text = licence_path.read_text(encoding="utf-8")
            for marker in comp["license_markers"]:
                if marker not in text:
                    problems.append(
                        f"{comp['name']}: {comp['license_file']} no "
                        f"longer contains {marker!r} — licence call "
                        "needs revisiting")
            copyright_line = comp["copyright"]
            if copyright_line is None:
                copyright_line = text.splitlines()[0].strip() if text \
                    else ""
                if not copyright_line.startswith("Copyright"):
                    problems.append(
                        f"{comp['name']}: {comp['license_file']} does "
                        "not start with a Copyright line")
            elif copyright_line not in text:
                problems.append(
                    f"{comp['name']}: declared copyright not found in "
                    f"{comp['license_file']} — licence text changed, "
                    "update BUNDLED_COMPONENTS")
            licence_texts[comp["name"]] = (copyright_line, text)
        if comp["evidence"] is not None:
            rel, needle = comp["evidence"]
            evidence_path = root / rel
            if evidence_path.is_file():
                body = evidence_path.read_text(encoding="utf-8")
                # The version pin must be stated where the asset is
                # vendored, so re-vendoring forces a table update.
                for token in (needle, comp["version"]):
                    if token and token not in body:
                        problems.append(
                            f"{comp['name']}: {rel} no longer states "
                            f"{token!r} — vendored version may have "
                            "changed, update BUNDLED_COMPONENTS")
    found = set()
    for pattern in ("**/src/main/res/font/*.ttf",
                    "**/src/main/res/font/*.otf",
                    "**/src/main/resources/fonts/*.ttf",
                    "**/src/main/assets/licenses/*.txt"):
        found.update(_tree_files(root, pattern))
    undeclared = sorted(found - declared)
    return problems, undeclared, licence_texts


def bundled_sbom_components(licence_texts):
    components = []
    for comp in BUNDLED_COMPONENTS:
        slug = comp["name"].lower().replace(" ", "-")
        purl = f"pkg:generic/{slug}"
        if comp["version"]:
            purl += f"@{comp['version']}"
        entry = {
            "type": "library",
            "bom-ref": purl,
            "name": comp["name"],
            "purl": purl,
            "description": comp["description"],
            "licenses": [{"license": {"id": spdx, "name": name}}
                         for spdx, name in comp["licenses"]],
            "properties": [
                {"name": "knowly:bundled-files",
                 "value": ", ".join(comp["files"])},
                {"name": "knowly:licence-file",
                 "value": comp["license_file"]},
            ],
        }
        if comp["version"]:
            entry["version"] = comp["version"]
        copyright_line = licence_texts.get(comp["name"], ("", ""))[0]
        if copyright_line:
            entry["copyright"] = copyright_line
        components.append(entry)
    return components


def render_notices(version, projects, components, licence_texts):
    lines = [
        "# Third-party notices",
        "",
        f"Knowly for Android {version} — generated by "
        "`scripts/release/generate_sbom.py` from the resolved "
        "`releaseRuntimeClasspath` graph plus the bundled assets "
        "declared in that script (validated against the tree). Do "
        "not hand-edit; regenerate per release (docs/RELEASING.md). "
        "Knowly's own code is MIT (see LICENSE); brand/sample assets "
        "are carved out (see NOTICE.md).",
        "",
        "## Knowly modules in this build",
        "",
    ]
    lines += [f"- `{p}`" for p in projects] or ["- (none parsed)"]
    lines += ["", "## Third-party components (Maven dependencies)", "",
              "| Component | Version | Licence |",
              "|---|---|---|"]
    for (group, artifact), comp_version in sorted(components.items()):
        spdx, _ = GROUP_LICENSES.get(group, ("NOASSERTION", ""))
        lines.append(
            f"| `{group}:{artifact}` | {comp_version} | {spdx} |")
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
        "## Bundled third-party assets (fonts and icons)",
        "",
        "These ship inside the APK outside Maven, so they never "
        "appear in the dependency graph above. Their full licence "
        "texts — copied verbatim from the files shipped in the APK "
        "under `assets/licenses/` — follow the table.",
        "",
        "| Component | Version | Licence |",
        "|---|---|---|",
    ]
    for comp in BUNDLED_COMPONENTS:
        licences = " + ".join(spdx for spdx, _ in comp["licenses"])
        lines.append(f"| {comp['name']} | {comp['version'] or '—'} "
                     f"| {licences} |")
    for comp in BUNDLED_COMPONENTS:
        copyright_line, text = licence_texts.get(
            comp["name"], ("", ""))
        lines += ["", f"### {comp['name']}", "",
                  f"{comp['description']}.", ""]
        if copyright_line:
            lines += [copyright_line, ""]
        lines += ["Bundled files:"]
        lines += [f"- `{rel}`" for rel in comp["files"]]
        lines += [f"- Licence text shipped in the APK: "
                  f"`{comp['license_file']}`", "",
                  "```text", text.rstrip("\n"), "```"]
    lines.append("")
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True,
                        help="App versionName for the SBOM metadata")
    parser.add_argument("--out-dir", default="build/release-artifacts")
    parser.add_argument("--deps-file",
                        help="Captured :app:dependencies output; "
                             "default runs Gradle")
    parser.add_argument("--repo-root",
                        default=str(Path(__file__).resolve()
                                    .parents[2]),
                        help="Tree the bundled-asset declaration is "
                             "validated against (default: this "
                             "script's repo)")
    parser.add_argument("--fail-on-unknown", action="store_true",
                        help="Exit 1 if any group has no licence "
                             "mapping or any bundled font/licence "
                             "file is undeclared")
    args = parser.parse_args(argv)

    problems, undeclared, licence_texts = validate_bundled(
        Path(args.repo_root))
    if problems:
        print("Bundled-asset declaration does not match the tree:",
              file=sys.stderr)
        for problem in problems:
            print(f"  {problem}", file=sys.stderr)
        return 1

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
    bundled = bundled_sbom_components(licence_texts)
    sbom_components += bundled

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

    notices_path = out_dir / "THIRD-PARTY-NOTICES.md"
    notices_path.write_text(
        render_notices(args.version, projects, components,
                       licence_texts),
        encoding="utf-8")

    print(f"SBOM: {sbom_path} ({len(sbom_components)} components, "
          f"{len(bundled)} bundled, {len(projects)} Knowly modules)")
    print(f"Notices: {notices_path}")
    if unknown:
        print("Groups with no licence mapping: "
              + ", ".join(unknown), file=sys.stderr)
    if undeclared:
        print("Bundled font/licence files with no declaration in "
              "BUNDLED_COMPONENTS: " + ", ".join(undeclared),
              file=sys.stderr)
    if (unknown or undeclared) and args.fail_on_unknown:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
