#!/usr/bin/env python3
"""Regression tests for check_perf_patterns.py.

Plants each banned pattern in a throwaway tree and asserts the gate
fails, and asserts the clean/allowlisted/comment/test-source shapes
pass. Run in CI before the gate itself so a broken gate fails in
seconds instead of silently passing everything.
"""

import subprocess
import sys
import tempfile
from pathlib import Path

GATE = Path(__file__).with_name("check_perf_patterns.py")


def run_gate(files: dict[str, str]) -> subprocess.CompletedProcess:
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for rel, text in files.items():
            path = root / rel
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
        return subprocess.run(
            [sys.executable, str(GATE), str(root)],
            capture_output=True, text=True,
        )


MAIN = "app/src/main/kotlin/Foo.kt"
TEST = "app/src/test/kotlin/FooTest.kt"

CASES = [
    # (name, files, expect_clean)
    ("clean main", {MAIN: "val x = flow.collectAsStateWithLifecycle()\n"}, True),
    ("plain collectAsState", {MAIN: "val x = flow.collectAsState()\n"}, False),
    ("plain collectAsState import",
     {MAIN: "import androidx.compose.runtime.collectAsState\n"}, False),
    ("uncapped readBytes", {MAIN: "val b = stream.readBytes()\n"}, False),
    ("capped read", {MAIN: "val b = stream.readBytesCapped(1024)\n"}, True),
    ("allowlisted readBytes",
     {"app/src/main/kotlin/SessionStore.kt": "val b = f.readBytes()\n"}, True),
    ("readBytes in comment", {MAIN: "// never call readBytes() here\n"}, True),
    ("runBlocking", {MAIN: "runBlocking { load() }\n"}, False),
    ("Thread.sleep", {MAIN: "Thread.sleep(100)\n"}, False),
    ("GlobalScope", {MAIN: "GlobalScope.launch { load() }\n"}, False),
    ("blocking in comment",
     {MAIN: "// runBlocking / Thread.sleep / GlobalScope are banned\n"}, True),
    ("test sources exempt",
     {TEST: "runBlocking { Thread.sleep(1); flow.collectAsState() }\n"}, True),
    ("build output exempt",
     {"app/build/generated/Foo.kt": "runBlocking { }\n",
      MAIN: "val x = 1\n"}, True),
]


def main() -> int:
    failures = []
    for name, files, expect_clean in CASES:
        result = run_gate(files)
        clean = result.returncode == 0
        if clean != expect_clean:
            failures.append(
                f"{name}: expected {'clean' if expect_clean else 'violation'}, "
                f"got exit {result.returncode}: {result.stdout.strip()}"
            )
    if failures:
        print("check_perf_patterns tests FAILED:")
        print("\n".join(failures))
        return 1
    print(f"check_perf_patterns tests: {len(CASES)} cases pass")
    return 0


if __name__ == "__main__":
    sys.exit(main())
