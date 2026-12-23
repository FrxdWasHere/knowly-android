#!/usr/bin/env python3
"""Instrumentation-coverage gate: no androidTest source set left behind.

CI compiles instrumentation tests in the build job and runs them on
the API 26 emulator, but both steps name their Gradle tasks module by
module. A module whose androidTest sources are not named in either
step is never compiled or run in CI, so its tests rot silently —
exactly what happened to :app (OnboardingScreensTest, the first-run
flow) while all seven feature modules were listed.

This gate derives the module list from settings.gradle.kts, finds
every module with Kotlin or Java sources under src/androidTest, and
fails if .github/workflows/ci.yml does not name both
:<module>:assembleDebugAndroidTest (compile, build job) and
:<module>:connectedDebugAndroidTest (run, emulator job) for it.
Adding androidTest sources to a new module therefore fails CI until
the workflow is extended, instead of passing unnoticed.

Tightened after the login/bottom-bar/import coverage audit: a task name
mentioned only in a ci.yml comment, or as a prefix of a longer task
name, no longer counts as wiring; Java androidTest sources count
exactly like Kotlin ones; and a module whose androidTest sources
contain no @Test at all fails too, so deleting the last test class
(or leaving only helpers) cannot keep CI green while running
nothing. The success line reports the total @Test count so the
number is visible in every CI log.

Usage: python3 scripts/qa/check_instrumentation_coverage.py [repo-root]
Exit 0 = every androidTest module is wired into CI, 1 = gaps listed.
"""

import re
import sys
from pathlib import Path

INCLUDE = re.compile(r'include\(\s*"(:[^"]+)"\s*\)')
REQUIRED_TASKS = ("assembleDebugAndroidTest", "connectedDebugAndroidTest")
TEST_ANNOTATION = re.compile(r"@Test\b")
SOURCE_SUFFIXES = (".kt", ".java")


def _android_test_sources(module_dir: Path) -> list[Path]:
    android_test = module_dir / "src" / "androidTest"
    if not android_test.is_dir():
        return []
    return sorted(
        path
        for path in android_test.rglob("*")
        if path.is_file() and path.suffix in SOURCE_SUFFIXES
    )


def _module_dir(root: Path, module: str) -> Path:
    return root.joinpath(*module.lstrip(":").split(":"))


def modules_with_android_tests(root: Path) -> list[str]:
    """Gradle module paths (e.g. ':feature:home') that have Kotlin or
    Java instrumentation-test sources, per settings.gradle.kts."""
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    return [
        module
        for module in INCLUDE.findall(settings)
        if _android_test_sources(_module_dir(root, module))
    ]


def android_test_count(root: Path, module: str) -> int:
    """Number of @Test annotations in one module's androidTest set."""
    return sum(
        len(TEST_ANNOTATION.findall(path.read_text(encoding="utf-8")))
        for path in _android_test_sources(_module_dir(root, module))
    )


def _ci_wiring_text(root: Path) -> str:
    """ci.yml with comment lines removed: a task named only in a
    comment is documentation, not wiring, and must not pass."""
    ci = (root / ".github" / "workflows" / "ci.yml").read_text(
        encoding="utf-8"
    )
    return "\n".join(
        line for line in ci.splitlines()
        if not line.lstrip().startswith("#")
    )


def _task_wired(ci_text: str, module: str, task: str) -> bool:
    # Whole task token only: ':app:assembleDebugAndroidTestFoo' or a
    # longer module path ending in this one must not satisfy the gate.
    pattern = re.compile(
        r"(?<![\w:.-])" + re.escape(f"{module}:{task}") + r"(?![\w-])"
    )
    return pattern.search(ci_text) is not None


def missing_wiring(root: Path) -> list[str]:
    """One message per wiring gap: (module, task) absent from ci.yml,
    or a module whose androidTest sources hold no @Test at all."""
    ci_text = _ci_wiring_text(root)
    gaps = []
    for module in modules_with_android_tests(root):
        if android_test_count(root, module) == 0:
            gaps.append(
                f"{module} has src/androidTest sources but no @Test "
                "in them; CI would compile and run nothing"
            )
        for task in REQUIRED_TASKS:
            if not _task_wired(ci_text, module, task):
                gaps.append(
                    f"{module} has src/androidTest sources but ci.yml "
                    f"never runs {module}:{task}"
                )
    return gaps


def main() -> int:
    root = (
        Path(sys.argv[1])
        if len(sys.argv) > 1
        else Path(__file__).resolve().parents[2]
    )
    gaps = missing_wiring(root)
    if gaps:
        print("instrumentation tests not wired into CI:")
        print("\n".join(gaps))
        return 1
    modules = modules_with_android_tests(root)
    total = sum(android_test_count(root, module) for module in modules)
    print(
        "instrumentation-coverage gate: "
        f"{len(modules)} androidTest module(s), {total} @Test(s), "
        f"compiled and run in CI ({', '.join(modules)})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
