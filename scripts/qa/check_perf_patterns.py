#!/usr/bin/env python3
"""Perf-pattern gate: lifecycle-aware collection, capped stream reads.

Plain `collectAsState` keeps collecting (and recomposing) while the
app is backgrounded; `collectAsStateWithLifecycle` stops below
STARTED. Every UI flow collection in this codebase goes through the
lifecycle variant — this gate fails CI if the plain one creeps back
into any main source set. Test sources are exempt (they drive flows
directly and have no lifecycle owner to respect).

`readBytes()` on a stream materialises it whole before any size cap
can refuse it; picker/network streams must go through a capped
reader (`readBytesCapped` / `readTextCapped` / `readCapped`). The
allowlisted files read app-owned files whose length is checked
first (notebook media) or that only this app writes (identity
stores) — a new `readBytes()` anywhere else fails the gate.

Blocking/thread escapes are gated too (zero occurrences in main
sources when added, 2026-12-25): `runBlocking` and `Thread.sleep`
on a UI-adjacent path freeze frames/input, and `GlobalScope`
launches outlive the screen that started them with no
cancellation. Main code uses structured scopes
(viewModelScope / lifecycleScope / rememberCoroutineScope) and
suspending delay instead. Test sources stay exempt: runBlocking
is the normal way to drive a suspend function from a JVM test.

Usage: python3 scripts/qa/check_perf_patterns.py [repo-root]
Exit 0 = clean, 1 = violations listed on stdout.
"""

import re
import sys
from pathlib import Path

PLAIN = re.compile(r"\.collectAsState\s*\(")
PLAIN_IMPORT = "import androidx.compose.runtime.collectAsState"
READ_BYTES = re.compile(r"\.readBytes\s*\(\s*\)")
READ_BYTES_ALLOWLIST = {
    "NotebookStore.kt",  # length-checked against MAX_MEDIA_BYTES
    "NotebookScreens.kt",  # length-checked against MAX_MEDIA_BYTES
    "SessionStore.kt",  # app-owned encrypted session file
    "FilePendingAuthStore.kt",  # app-owned encrypted pending-auth file
}
BLOCKING = [
    (re.compile(r"\brunBlocking\s*[({]"),
     "runBlocking in main sources — suspend instead"),
    (re.compile(r"\bThread\.sleep\s*\("),
     "Thread.sleep in main sources — use delay()"),
    (re.compile(r"\bGlobalScope\b"),
     "GlobalScope in main sources — use a structured scope"),
]


def main() -> int:
    root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2]
    violations = []
    for kt in sorted(root.rglob("*.kt")):
        parts = kt.parts
        if "src" not in parts or "main" not in parts:
            continue
        if "build" in parts:
            continue
        for lineno, line in enumerate(
            kt.read_text(encoding="utf-8", errors="replace").splitlines(), 1
        ):
            if PLAIN.search(line) or PLAIN_IMPORT in line:
                violations.append(
                    f"{kt.relative_to(root)}:{lineno}: {line.strip()}"
                )
            stripped = line.strip()
            if stripped.startswith(("*", "//")):
                continue
            if (
                READ_BYTES.search(line)
                and kt.name not in READ_BYTES_ALLOWLIST
            ):
                violations.append(
                    f"{kt.relative_to(root)}:{lineno}: uncapped readBytes() "
                    f"— use a capped reader: {stripped}"
                )
            for pattern, message in BLOCKING:
                if pattern.search(line):
                    violations.append(
                        f"{kt.relative_to(root)}:{lineno}: {message}: "
                        f"{stripped}"
                    )
    if violations:
        print("perf-pattern violations in main sources:")
        print("\n".join(violations))
        return 1
    print("perf-pattern gate: no non-lifecycle collectAsState, "
          "no uncapped readBytes(), no runBlocking/Thread.sleep/"
          "GlobalScope in main sources")
    return 0


if __name__ == "__main__":
    sys.exit(main())
