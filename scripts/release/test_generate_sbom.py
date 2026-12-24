#!/usr/bin/env python3
"""Tests for generate_sbom.py.

The bundled-asset gap these pin: OFL-1.1 fonts and the vendored
Lucide icons ship in the APK outside Maven, so a notices/SBOM file
generated from the dependency graph alone silently omitted them.
They must appear in both outputs, with their licence texts copied
verbatim from the shipped asset files, and the declaration must be
validated against the tree so a new font/licence file (or a moved
or re-vendored one) cannot drift past the gate.

Run: python3 scripts/release/test_generate_sbom.py
"""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from generate_sbom import BUNDLED_COMPONENTS, validate_bundled  # noqa: E402

SCRIPT = Path(__file__).resolve().parent / "generate_sbom.py"
REPO_ROOT = Path(__file__).resolve().parents[2]

DEPS = """\
releaseRuntimeClasspath - Runtime classpath of release.
+--- project :core:designsystem
+--- androidx.compose.ui:ui:1.7.0
\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.0 -> 2.0.21
"""


def make_tree(root: Path):
    """Mirror the declared bundled files with synthetic contents."""
    for comp in BUNDLED_COMPONENTS:
        licence = root / comp["license_file"]
        licence.parent.mkdir(parents=True, exist_ok=True)
        copyright_line = comp["copyright"] or (
            f"Copyright 2020 The {comp['name']} Project Authors")
        markers = "\n".join(comp["license_markers"])
        licence.write_text(
            f"{copyright_line}\n\n{markers}\nLicence body for "
            f"{comp['name']}.\n", encoding="utf-8")
        for rel in comp["files"]:
            path = root / rel
            path.parent.mkdir(parents=True, exist_ok=True)
            if comp["evidence"] and rel == comp["evidence"][0]:
                path.write_text(
                    f"// vendored from {comp['evidence'][1]} "
                    f"{comp['version']}\n", encoding="utf-8")
            else:
                path.write_bytes(b"\x00\x01fake-font")


def run_generator(root: Path, out: Path, *extra):
    deps = root / "deps.txt"
    deps.write_text(DEPS, encoding="utf-8")
    return subprocess.run(
        [sys.executable, str(SCRIPT), "--version", "9.9.9",
         "--out-dir", str(out), "--deps-file", str(deps),
         "--repo-root", str(root), *extra],
        capture_output=True, text=True)


class RealTreeTest(unittest.TestCase):
    def test_declaration_matches_real_tree(self):
        problems, undeclared, texts = validate_bundled(REPO_ROOT)
        self.assertEqual(problems, [])
        self.assertEqual(undeclared, [])
        self.assertEqual(
            sorted(texts),
            ["DM Sans", "JetBrains Mono", "Lucide", "Noto Sans Math",
             "Space Grotesk"])


class GeneratedOutputTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name) / "repo"
        self.out = Path(self.tmp.name) / "out"
        make_tree(self.root)

    def tearDown(self):
        self.tmp.cleanup()

    def generate(self, *extra):
        result = run_generator(self.root, self.out, *extra)
        self.assertEqual(result.returncode, 0, result.stderr)
        notices = (self.out / "THIRD-PARTY-NOTICES.md").read_text(
            encoding="utf-8")
        sbom = json.loads(
            (self.out / "knowly-9.9.9-sbom.cdx.json").read_text(
                encoding="utf-8"))
        return notices, sbom

    def test_fonts_and_lucide_in_notices_with_licence_texts(self):
        notices, _ = self.generate("--fail-on-unknown")
        for name in ("Space Grotesk", "DM Sans", "JetBrains Mono",
                     "Lucide"):
            self.assertIn(name, notices)
        self.assertIn("OFL-1.1", notices)
        self.assertIn("ISC", notices)
        self.assertIn("0.575.0", notices)
        # Full licence texts verbatim from the shipped asset files,
        # copyright lines included (OFL/ISC notice conditions).
        for comp in BUNDLED_COMPONENTS:
            text = (self.root / comp["license_file"]).read_text(
                encoding="utf-8")
            self.assertIn(text.rstrip("\n"), notices)

    def test_fonts_and_lucide_in_sbom(self):
        _, sbom = self.generate("--fail-on-unknown")
        by_name = {c["name"]: c for c in sbom["components"]}
        for name in ("Space Grotesk", "DM Sans", "JetBrains Mono"):
            ids = [entry["license"]["id"]
                   for entry in by_name[name]["licenses"]]
            self.assertEqual(ids, ["OFL-1.1"])
            self.assertTrue(
                by_name[name]["copyright"].startswith("Copyright"))
        lucide = by_name["Lucide"]
        self.assertEqual(lucide["version"], "0.575.0")
        self.assertEqual(
            [entry["license"]["id"] for entry in lucide["licenses"]],
            ["ISC", "MIT"])
        # Maven components are still there alongside the bundled ones.
        self.assertIn("ui", by_name)
        self.assertEqual(by_name["kotlin-stdlib"]["version"], "2.0.21")

    def test_undeclared_font_fails_gate(self):
        stray = (self.root / "core/designsystem/src/main/res/font"
                 / "new_font_400.ttf")
        stray.write_bytes(b"\x00\x01fake-font")
        result = run_generator(self.root, self.out,
                               "--fail-on-unknown")
        self.assertEqual(result.returncode, 1)
        self.assertIn("new_font_400.ttf", result.stderr)
        # Without the flag it warns but still generates, mirroring
        # the unmapped-Maven-group semantics.
        result = run_generator(self.root, self.out)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("new_font_400.ttf", result.stderr)

    def test_undeclared_licence_asset_fails_gate(self):
        stray = (self.root
                 / "core/designsystem/src/main/assets/licenses"
                 / "mystery-MIT.txt")
        stray.write_text("MIT\n", encoding="utf-8")
        result = run_generator(self.root, self.out,
                               "--fail-on-unknown")
        self.assertEqual(result.returncode, 1)
        self.assertIn("mystery-MIT.txt", result.stderr)

    def test_missing_declared_licence_always_fails(self):
        (self.root / BUNDLED_COMPONENTS[0]["license_file"]).unlink()
        result = run_generator(self.root, self.out)
        self.assertEqual(result.returncode, 1)
        self.assertIn("Space Grotesk", result.stderr)

    def test_lucide_version_drift_always_fails(self):
        lucide = BUNDLED_COMPONENTS[-1]
        icons = self.root / lucide["evidence"][0]
        icons.write_text("// vendored from lucide-react 9.9.9\n",
                         encoding="utf-8")
        result = run_generator(self.root, self.out)
        self.assertEqual(result.returncode, 1)
        self.assertIn("Lucide", result.stderr)

    def test_licence_text_change_always_fails(self):
        lucide = BUNDLED_COMPONENTS[-1]
        licence = self.root / lucide["license_file"]
        licence.write_text("ISC License\nThe MIT License (MIT)\n"
                           "Copyright someone else entirely.\n",
                           encoding="utf-8")
        result = run_generator(self.root, self.out)
        self.assertEqual(result.returncode, 1)
        self.assertIn("copyright", result.stderr)


if __name__ == "__main__":
    unittest.main()
