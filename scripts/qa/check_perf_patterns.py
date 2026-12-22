#!/usr/bin/env python3
"""Perf-pattern gate: flows must be collected lifecycle-aware.

Plain `collectAsState` keeps collecting (and recomposing) while the
app is backgrounded; `collectAsStateWithLifecycle` stops below
STARTED. Every UI flow collection in this codebase goes through the
lifecycle variant — this gate fails CI if the plain one creeps back
into any main source set. Test sources are exempt (they drive flows
directly and have no lifecycle owner to respect).

Usage: python3 scripts/qa/check_perf_patterns.py [repo-root]
Exit 0 = clean, 1 = violations listed on stdout.
"""

import re
import sys
from pathlib import Path

PLAIN = re.compile(r"\.collectAsState\s*\(")
PLAIN_IMPORT = "import androidx.compose.runtime.collectAsState"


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
    if violations:
        print("collectAsState (non-lifecycle) in main sources — use "
              "collectAsStateWithLifecycle:")
        print("\n".join(violations))
        return 1
    print("perf-pattern gate: no non-lifecycle collectAsState in main sources")
    return 0


if __name__ == "__main__":
    sys.exit(main())
