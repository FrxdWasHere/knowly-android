#!/usr/bin/env python3
"""Instrumentation-coverage gate: no androidTest source set left behind.

CI compiles instrumentation tests in the build job and runs them on
the API 26 emulator, but both steps name their Gradle tasks module by
module. A module whose androidTest sources are not named in either
step is never compiled or run in CI, so its tests rot silently —
exactly what happened to :app (OnboardingScreensTest, the first-run
flow) while all seven feature modules were listed.

This gate derives the module list from settings.gradle.kts, finds
every module with Kotlin sources under src/androidTest, and fails if
.github/workflows/ci.yml does not name both
:<module>:assembleDebugAndroidTest (compile, build job) and
:<module>:connectedDebugAndroidTest (run, emulator job) for it.
Adding androidTest sources to a new module therefore fails CI until
the workflow is extended, instead of passing unnoticed.

Usage: python3 scripts/qa/check_instrumentation_coverage.py [repo-root]
Exit 0 = every androidTest module is wired into CI, 1 = gaps listed.
"""

import re
import sys
from pathlib import Path

INCLUDE = re.compile(r'include\(\s*"(:[^"]+)"\s*\)')
REQUIRED_TASKS = ("assembleDebugAndroidTest", "connectedDebugAndroidTest")


def modules_with_android_tests(root: Path) -> list[str]:
    """Gradle module paths (e.g. ':feature:home') that have Kotlin
    instrumentation-test sources, per settings.gradle.kts."""
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    modules = []
    for module in INCLUDE.findall(settings):
        module_dir = root.joinpath(*module.lstrip(":").split(":"))
        android_test = module_dir / "src" / "androidTest"
        if android_test.is_dir() and any(android_test.rglob("*.kt")):
            modules.append(module)
    return modules


def missing_wiring(root: Path) -> list[str]:
    """One message per (module, task) pair absent from ci.yml."""
    ci = (root / ".github" / "workflows" / "ci.yml").read_text(
        encoding="utf-8"
    )
    gaps = []
    for module in modules_with_android_tests(root):
        for task in REQUIRED_TASKS:
            if f"{module}:{task}" not in ci:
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
    print(
        "instrumentation-coverage gate: "
        f"{len(modules)} androidTest module(s) compiled and run in CI "
        f"({', '.join(modules)})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
