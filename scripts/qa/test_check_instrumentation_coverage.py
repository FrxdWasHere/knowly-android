#!/usr/bin/env python3
"""Tests for check_instrumentation_coverage.py.

Run: python3 -m unittest scripts.qa.test_check_instrumentation_coverage
or:  python3 scripts/qa/test_check_instrumentation_coverage.py
"""

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_instrumentation_coverage import (  # noqa: E402
    android_test_count,
    missing_wiring,
    modules_with_android_tests,
    raw_perform_click_sites,
)


def make_repo(
    root: Path,
    modules: dict[str, bool],
    ci_tasks: list[str],
    source: str = "class ExampleTest { @Test fun works() {} }\n",
    source_name: str = "ExampleTest.kt",
):
    """modules: gradle path -> has androidTest Kotlin sources."""
    includes = "\n".join(f'include("{m}")' for m in modules)
    (root / "settings.gradle.kts").write_text(includes + "\n", encoding="utf-8")
    for module, has_tests in modules.items():
        module_dir = root.joinpath(*module.lstrip(":").split(":"))
        if has_tests:
            test_dir = module_dir / "src" / "androidTest"
            test_dir.mkdir(parents=True)
            (test_dir / source_name).write_text(source, encoding="utf-8")
        else:
            module_dir.mkdir(parents=True)
    workflow = root / ".github" / "workflows"
    workflow.mkdir(parents=True)
    (workflow / "ci.yml").write_text(
        "\n".join(
            task if task.startswith("#") else f"./gradlew {task}"
            for task in ci_tasks
        )
        + "\n",
        encoding="utf-8",
    )


class InstrumentationCoverageTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_fully_wired_module_passes(self):
        make_repo(
            self.root,
            {":app": True, ":core:model": False},
            [":app:assembleDebugAndroidTest",
             ":app:connectedDebugAndroidTest"],
        )
        self.assertEqual(modules_with_android_tests(self.root), [":app"])
        self.assertEqual(missing_wiring(self.root), [])

    def test_unwired_module_is_reported_for_both_tasks(self):
        # The original bug: :app had tests, CI named only features.
        make_repo(
            self.root,
            {":app": True, ":feature:home": True},
            [":feature:home:assembleDebugAndroidTest",
             ":feature:home:connectedDebugAndroidTest"],
        )
        gaps = missing_wiring(self.root)
        self.assertEqual(len(gaps), 2)
        self.assertTrue(any(":app:assembleDebugAndroidTest" in g
                            for g in gaps))
        self.assertTrue(any(":app:connectedDebugAndroidTest" in g
                            for g in gaps))

    def test_compiled_but_never_run_is_reported(self):
        make_repo(
            self.root,
            {":feature:reader": True},
            [":feature:reader:assembleDebugAndroidTest"],
        )
        gaps = missing_wiring(self.root)
        self.assertEqual(len(gaps), 1)
        self.assertIn("connectedDebugAndroidTest", gaps[0])

    def test_module_without_android_test_sources_is_ignored(self):
        make_repo(self.root, {":core:sync": False}, [])
        self.assertEqual(modules_with_android_tests(self.root), [])
        self.assertEqual(missing_wiring(self.root), [])

    def test_empty_android_test_dir_is_ignored(self):
        make_repo(self.root, {":app": False}, [])
        (self.root / "app" / "src" / "androidTest").mkdir(parents=True)
        self.assertEqual(modules_with_android_tests(self.root), [])

    def test_task_named_only_in_a_comment_is_not_wiring(self):
        make_repo(
            self.root,
            {":app": True},
            ["# :app:assembleDebugAndroidTest",
             "# :app:connectedDebugAndroidTest"],
        )
        gaps = missing_wiring(self.root)
        self.assertEqual(len(gaps), 2)

    def test_longer_task_name_does_not_satisfy_the_gate(self):
        make_repo(
            self.root,
            {":app": True},
            [":app:assembleDebugAndroidTestFoo",
             ":app:connectedDebugAndroidTest"],
        )
        gaps = missing_wiring(self.root)
        self.assertEqual(len(gaps), 1)
        self.assertIn("assembleDebugAndroidTest", gaps[0])

    def test_java_android_test_sources_count(self):
        make_repo(
            self.root,
            {":feature:home": True},
            [],
            source="class ExampleTest { @Test void works() {} }\n",
            source_name="ExampleTest.java",
        )
        self.assertEqual(
            modules_with_android_tests(self.root), [":feature:home"]
        )
        self.assertEqual(len(missing_wiring(self.root)), 2)

    def test_sources_without_any_test_fail_even_when_wired(self):
        # Deleting the last test class must not keep CI green.
        make_repo(
            self.root,
            {":app": True},
            [":app:assembleDebugAndroidTest",
             ":app:connectedDebugAndroidTest"],
            source="class TestHelpers\n",
        )
        gaps = missing_wiring(self.root)
        self.assertEqual(len(gaps), 1)
        self.assertIn("no @Test", gaps[0])
        self.assertEqual(android_test_count(self.root, ":app"), 0)

    def test_android_test_count_counts_annotations(self):
        make_repo(
            self.root,
            {":app": True},
            [":app:assembleDebugAndroidTest",
             ":app:connectedDebugAndroidTest"],
            source=(
                "class T { @Test fun a() {} @Test fun b() {} }\n"
            ),
        )
        self.assertEqual(android_test_count(self.root, ":app"), 2)
        self.assertEqual(missing_wiring(self.root), [])

    def test_raw_perform_click_outside_click_node_fails(self):
        make_repo(
            self.root,
            {":app": True},
            [":app:assembleDebugAndroidTest",
             ":app:connectedDebugAndroidTest"],
            source=(
                "class T { @Test fun a() { "
                "rule.onNodeWithText(\"x\").performClick() } }\n"
            ),
        )
        sites = raw_perform_click_sites(self.root)
        self.assertEqual(len(sites), 1)
        self.assertIn("raw performClick", sites[0])

    def test_perform_click_inside_click_node_passes(self):
        make_repo(
            self.root,
            {":app": True},
            [":app:assembleDebugAndroidTest",
             ":app:connectedDebugAndroidTest"],
            source=(
                "class T {\n"
                "  private fun clickNode(node: N) {\n"
                "    node.performClick()\n"
                "  }\n"
                "  @Test fun a() { clickNode(n) }\n"
                "}\n"
            ),
        )
        self.assertEqual(raw_perform_click_sites(self.root), [])


if __name__ == "__main__":
    unittest.main()
