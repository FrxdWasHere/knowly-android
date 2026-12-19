#!/usr/bin/env python3
"""Verify the fixture corpus against manifest.json SHA-256 hashes.

Fixture changes are contract changes: if this fails, either the corpus was
edited without regenerating the manifest (regenerate deliberately, in a
contract PR) or a file is corrupted. CI runs this before tests.
"""
import hashlib
import json
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent


def sha256(path: pathlib.Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main() -> int:
    manifest = json.loads((HERE / "manifest.json").read_text(encoding="utf-8"))
    entries = [(f["file"], f["sha256"], f.get("bytes")) for f in manifest["fixtures"]]
    golden = manifest.get("goldenVectors") or {}
    if golden.get("file") and golden.get("sha256"):
        entries.append((golden["file"], golden["sha256"], None))

    failures = []
    for name, expected_hash, expected_bytes in entries:
        path = HERE / name
        if not path.exists():
            failures.append(f"{name}: missing")
            continue
        actual_hash = sha256(path)
        if actual_hash != expected_hash:
            failures.append(f"{name}: sha256 {actual_hash} != manifest {expected_hash}")
        if expected_bytes is not None and path.stat().st_size != expected_bytes:
            failures.append(
                f"{name}: bytes {path.stat().st_size} != manifest {expected_bytes}"
            )

    if failures:
        print("Fixture manifest verification FAILED:")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print(f"Fixture manifest OK: {len(entries)} files hash-verified.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
