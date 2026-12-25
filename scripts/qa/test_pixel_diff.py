#!/usr/bin/env python3
"""Regression tests for pixel_diff.py.

Builds PNGs with a stdlib encoder (every scanline filter type, the
colour types adb screencap emits, palette) so the stdlib decoder is
proven without Pillow, then exercises diff ratios, thresholds,
tolerance, ignore-top cropping, missing/new/size-mismatch handling,
--fail-on-diff gating holes (new frames, zero-frame comparisons,
nonsensical settings), pixel_diff_stability.py gating-readiness
judgements over planted reports,
report rendering, baseline update (stale pruning, provenance
manifest stamping/verification), the strict --verify-manifest
gate (planted fixtures per failure class), and CLI exit codes.
Run in CI
before the emulator job so a broken diff tool fails in seconds.
"""

import hashlib
import json
import struct
import subprocess
import sys
import tempfile
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import pixel_diff as pd
import pixel_diff_stability as pds

FAILURES = []


def check(name, condition, detail=""):
    if condition:
        print(f"ok   {name}")
    else:
        print(f"FAIL {name} {detail}")
        FAILURES.append(name)


def _chunk(ctype, payload):
    return (struct.pack(">I", len(payload)) + ctype + payload
            + struct.pack(">I", zlib.crc32(ctype + payload) & 0xFFFFFFFF))


def encode_png(width, height, channels, pixels, color_type=None,
               filter_type=0, palette=None, bit_depth=8, interlace=0):
    """Encode raw pixel bytes as a PNG with one filter for all rows."""
    if color_type is None:
        color_type = {1: 0, 2: 4, 3: 2, 4: 6}[channels]
    stride = width * channels
    raw = bytearray()
    prev = bytes(stride)
    for y in range(height):
        row = pixels[y * stride:(y + 1) * stride]
        filtered = bytearray(stride)
        for i in range(stride):
            a = row[i - channels] if i >= channels else 0
            b = prev[i]
            c = prev[i - channels] if i >= channels else 0
            if filter_type == 0:
                pred = 0
            elif filter_type == 1:
                pred = a
            elif filter_type == 2:
                pred = b
            elif filter_type == 3:
                pred = (a + b) >> 1
            else:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
            filtered[i] = (row[i] - pred) & 0xFF
        raw.append(filter_type)
        raw += filtered
        prev = row
    ihdr = struct.pack(">IIBBBBB", width, height, bit_depth, color_type,
                       0, 0, interlace)
    out = b"\x89PNG\r\n\x1a\n" + _chunk(b"IHDR", ihdr)
    if palette is not None:
        out += _chunk(b"PLTE", palette)
    out += _chunk(b"IDAT", zlib.compress(bytes(raw)))
    out += _chunk(b"IEND", b"")
    return out


def solid(width, height, rgba):
    return bytes(rgba) * (width * height)


# ------------------------------------------------------------ decoder tests

for channels, ctype in ((1, 0), (2, 4), (3, 2), (4, 6)):
    pixels = bytes((i * 37 + 11) % 256 for i in range(7 * 5 * channels))
    for ftype in range(5):
        png = encode_png(7, 5, channels, pixels, ctype, ftype)
        w, h, c, decoded = pd.decode_png_stdlib(png)
        check(f"stdlib decode ctype={ctype} filter={ftype}",
              (w, h, c) == (7, 5, channels) and decoded == pixels)

palette = bytes([255, 0, 0, 0, 255, 0, 0, 0, 255])
indices = bytes([0, 1, 2, 2, 1, 0])
png = encode_png(3, 2, 1, indices, color_type=3, palette=palette)
w, h, c, decoded = pd.decode_png_stdlib(png)
check("palette expands to RGB",
      (w, h, c) == (3, 2, 3)
      and decoded == bytes([255, 0, 0, 0, 255, 0, 0, 0, 255,
                            0, 0, 255, 0, 255, 0, 255, 0, 0]))

for name, bad in (
        ("non-PNG rejected", b"not a png at all"),
        ("16-bit rejected by stdlib",
         encode_png(2, 2, 4, solid(2, 2, (1, 2, 3, 4)), bit_depth=16)),
        ("interlaced rejected by stdlib",
         encode_png(2, 2, 4, solid(2, 2, (1, 2, 3, 4)), interlace=1)),
        ("truncated rejected", encode_png(4, 4, 4, solid(4, 4, (9, 9, 9, 9)))[:40])):
    try:
        pd.decode_png_stdlib(bad)
        check(name, False, "no PngError raised")
    except pd.PngError:
        check(name, True)

if pd.pillow_available():
    pixels = bytes((i * 53 + 7) % 256 for i in range(9 * 4 * 4))
    png = encode_png(9, 4, 4, pixels, filter_type=4)
    check("pillow decode matches stdlib",
          pd.decode_png(png, use_pillow=True)
          == pd.decode_png(png, use_pillow=False))
    a = bytes((i * 31 + 3) % 256 for i in range(50 * 40 * 4))
    b = bytes((i * 31 + (40 if i % 97 == 0 else 3)) % 256
              for i in range(50 * 40 * 4))
    check("pillow diff matches python diff",
          pd.diff_pixels(a, b, 4, 8, use_pillow=True)
          == pd.diff_pixels(a, b, 4, 8, use_pillow=False))
else:
    print("skip pillow decode (Pillow not installed)")

# --------------------------------------------------------------- diff logic

base = encode_png(10, 10, 4, solid(10, 10, (100, 100, 100, 255)))
same = pd.compare_image(base, base, tolerance=8, use_pillow=False)
check("identical bytes short-circuit", same["status"] == "identical")

# One pixel of 100 changed hard -> ratio 0.01.
pix = bytearray(solid(10, 10, (100, 100, 100, 255)))
pix[0:4] = bytes([255, 0, 0, 255])
one = pd.compare_image(base, encode_png(10, 10, 4, bytes(pix)),
                       tolerance=8, use_pillow=False)
check("one changed pixel ratio", one["changed_pixels"] == 1
      and abs(one["diff_ratio"] - 0.01) < 1e-9, str(one))

# Every pixel nudged by 4 with tolerance 8 -> no change; tolerance 2 -> all.
nudged = encode_png(10, 10, 4, solid(10, 10, (104, 100, 100, 255)))
check("within channel tolerance",
      pd.compare_image(base, nudged, 8, use_pillow=False)["changed_pixels"] == 0)
check("beyond channel tolerance",
      pd.compare_image(base, nudged, 2, use_pillow=False)["changed_pixels"] == 100)

# RGB baseline vs RGBA candidate with same colours -> no change.
rgb = encode_png(6, 6, 3, solid(6, 6, (10, 20, 30)))
rgba = encode_png(6, 6, 4, solid(6, 6, (10, 20, 30, 255)))
check("RGB vs RGBA compares shared channels",
      pd.compare_image(rgb, rgba, 8, use_pillow=False)["changed_pixels"] == 0)

check("size mismatch reported",
      pd.compare_image(base, encode_png(5, 10, 4, solid(5, 10, (0, 0, 0, 255))),
                       8, use_pillow=False)["status"] == "size-mismatch")

# Change confined to the top 2 rows disappears with ignore_top=2.
pix = bytearray(solid(10, 10, (100, 100, 100, 255)))
for i in range(10 * 2):
    pix[i * 4:(i + 1) * 4] = bytes([0, 0, 0, 255])
top_changed = encode_png(10, 10, 4, bytes(pix))
check("ignore-top crops status-bar change",
      pd.compare_image(base, top_changed, 8, ignore_top=2,
                       use_pillow=False)["changed_pixels"] == 0)
check("top change visible without crop",
      pd.compare_image(base, top_changed, 8, use_pillow=False)["changed_pixels"] == 20)

# ------------------------------------------------------------ directory level

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    baseline, candidate = root / "base", root / "cand"
    (baseline / "sub").mkdir(parents=True)
    candidate.mkdir()
    (baseline / "100-home.png").write_bytes(base)
    (candidate / "100-home.png").write_bytes(base)
    (baseline / "101-more.png").write_bytes(base)
    (candidate / "101-more.png").write_bytes(
        encode_png(10, 10, 4, solid(10, 10, (0, 0, 0, 255))))
    (baseline / "102-gone.png").write_bytes(base)
    (candidate / "103-new.png").write_bytes(base)
    (candidate / "104-home-unverified.png").write_bytes(base)
    (baseline / "sub" / "105-nested.png").write_bytes(base)
    (candidate / "sub").mkdir()
    (candidate / "sub" / "105-nested.png").write_bytes(nudged)
    (candidate / "qa-index.md").write_text("not an image")

    report = pd.compare_dirs(baseline, candidate, threshold=0.002,
                             tolerance=8, use_pillow=False)
    by_name = {i["name"]: i["status"] for i in report["images"]}
    check("dir statuses", by_name == {
        "100-home.png": "identical",
        "101-more.png": "changed",
        "102-gone.png": "missing-in-candidate",
        "103-new.png": "new-in-candidate",
        "sub/105-nested.png": "ok",
    }, str(by_name))
    check("unverified frames excluded",
          "104-home-unverified.png" not in by_name)
    check("counts tally", report["counts"].get("changed") == 1
          and report["counts"].get("identical") == 1)
    md = pd.render_markdown(report)
    check("markdown names flagged images",
          "101-more.png" in md and "102-gone.png" in md
          and "100-home.png" not in md)

    # CLI: report-only exits 0 despite changes; --fail-on-diff exits 1.
    cli = [sys.executable, str(Path(__file__).with_name("pixel_diff.py"))]
    run = subprocess.run(cli + [str(baseline), str(candidate), "--no-pillow",
                                "--report-json", str(root / "r.json"),
                                "--report-md", str(root / "r.md")],
                         capture_output=True, text=True)
    check("CLI report-only exit 0", run.returncode == 0, run.stderr)
    check("CLI wrote reports", (root / "r.json").is_file()
          and "Pixel-diff" in (root / "r.md").read_text())
    run = subprocess.run(cli + [str(baseline), str(candidate), "--no-pillow",
                                "--fail-on-diff"],
                         capture_output=True, text=True)
    check("CLI --fail-on-diff exit 1", run.returncode == 1)

    # Missing baseline dir: report-only 0, fail-on-diff 1.
    run = subprocess.run(cli + [str(root / "nope"), str(candidate)],
                         capture_output=True, text=True)
    check("CLI missing baseline report-only exit 0", run.returncode == 0)
    run = subprocess.run(cli + [str(root / "nope"), str(candidate),
                                "--fail-on-diff"],
                         capture_output=True, text=True)
    check("CLI missing baseline fail-on-diff exit 1", run.returncode == 1)

    # --update-baseline copies candidate PNGs (minus unverified), then
    # a fresh comparison is clean except the previously-missing frame.
    fresh = root / "fresh-base"
    run = subprocess.run(cli + [str(fresh), str(candidate),
                                "--update-baseline"],
                         capture_output=True, text=True)
    check("update-baseline exit 0", run.returncode == 0, run.stderr)
    check("update-baseline copied PNGs only",
          (fresh / "100-home.png").is_file()
          and (fresh / "sub" / "105-nested.png").is_file()
          and not (fresh / "104-home-unverified.png").exists()
          and not (fresh / "qa-index.md").exists())
    report = pd.compare_dirs(fresh, candidate, use_pillow=False)
    check("post-update comparison clean",
          all(i["status"] in ("identical", "ok") for i in report["images"]),
          str(report["counts"]))

    # Refuses to build baselines from an empty candidate dir.
    empty = root / "empty"
    empty.mkdir()
    run = subprocess.run(cli + [str(root / "b2"), str(empty),
                                "--update-baseline"],
                         capture_output=True, text=True)
    check("update-baseline refuses empty candidate", run.returncode == 1)

# ------------------------------------------- baseline manifest + pruning

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    baseline, candidate = root / "base", root / "cand"
    candidate.mkdir()
    (candidate / "100-home.png").write_bytes(base)
    (candidate / "101-home-again.png").write_bytes(base)  # duplicate
    (candidate / "102-more.png").write_bytes(nudged)
    (candidate / "103-more-unverified.png").write_bytes(base)
    cli = [sys.executable, str(Path(__file__).with_name("pixel_diff.py"))]

    # Absent manifest: reported, never a failure by itself.
    check("manifest absent before first stamp",
          pd.verify_baseline_manifest(baseline)["status"] == "absent")

    run = subprocess.run(
        cli + [str(baseline), str(candidate), "--update-baseline",
               "--provenance", "source_commit=abc1234",
               "--provenance", "source_run=42"],
        capture_output=True, text=True)
    check("update with provenance exit 0", run.returncode == 0, run.stderr)
    manifest = json.loads((baseline / "manifest.json").read_text())
    check("manifest schema/provenance/count",
          manifest["schema"] == pd.MANIFEST_SCHEMA
          and manifest["provenance"] == {"source_commit": "abc1234",
                                         "source_run": "42"}
          and manifest["image_count"] == 3)
    check("manifest hashes/dimensions",
          manifest["images"]["100-home.png"]["sha256"]
          == hashlib.sha256(base).hexdigest()
          and manifest["images"]["100-home.png"]["width"] == 10
          and manifest["images"]["100-home.png"]["bytes"] == len(base))
    check("manifest duplicate groups",
          manifest["duplicate_groups"]
          == [["100-home.png", "101-home-again.png"]])
    check("manifest excludes unverified frames",
          "103-more-unverified.png" not in manifest["images"])
    check("manifest verifies ok",
          pd.verify_baseline_manifest(baseline)["status"] == "ok")
    report = pd.compare_dirs(baseline, candidate, use_pillow=False)
    check("compare report carries manifest ok",
          report["baseline_manifest"]["status"] == "ok"
          and "Baseline manifest: ok" in pd.render_markdown(report))

    # Re-stamping an unchanged set preserves generated_at (no churn).
    stamp = manifest["generated_at"]
    pd.update_baseline(baseline, candidate,
                       provenance={"source_commit": "abc1234",
                                   "source_run": "42"})
    check("unchanged re-stamp keeps timestamp",
          json.loads((baseline / "manifest.json").read_text())
          ["generated_at"] == stamp)

    # Drift: tampered bytes, an extra (unverified) frame, a missing
    # frame, and a malformed manifest are each reported by name.
    (baseline / "102-more.png").write_bytes(base)
    drift = pd.verify_baseline_manifest(baseline)
    check("hash mismatch is drift",
          drift["status"] == "drift"
          and drift["hash_mismatch"] == ["102-more.png"], str(drift))
    run = subprocess.run(cli + [str(baseline), str(candidate),
                                "--no-pillow", "--fail-on-diff"],
                         capture_output=True, text=True)
    check("manifest drift fails --fail-on-diff", run.returncode == 1)
    run = subprocess.run(cli + [str(baseline), str(candidate),
                                "--no-pillow"],
                         capture_output=True, text=True)
    check("manifest drift report-only exit 0", run.returncode == 0)
    pd.update_baseline(baseline, candidate)
    (baseline / "103-more-unverified.png").write_bytes(base)
    (baseline / "101-home-again.png").unlink()
    drift = pd.verify_baseline_manifest(baseline)
    check("extra+missing frames are drift",
          drift["extra"] == ["103-more-unverified.png"]
          and drift["missing"] == ["101-home-again.png"], str(drift))
    check("drift named in markdown",
          "103-more-unverified.png" in pd.render_markdown(
              pd.compare_dirs(baseline, candidate, use_pillow=False)))
    (baseline / "manifest.json").write_text("{not json")
    check("malformed manifest reported",
          pd.verify_baseline_manifest(baseline)["status"] == "malformed")

    # Pruning is opt-in: without --prune-stale a renumbered frame
    # lingers; with it, stale frames (incl. nested + unverified)
    # go and emptied directories are dropped.
    stale_base = root / "stale-base"
    (stale_base / "old").mkdir(parents=True)
    (stale_base / "099-renumbered.png").write_bytes(base)
    (stale_base / "old" / "098-nested.png").write_bytes(base)
    (stale_base / "097-x-unverified.png").write_bytes(base)
    result = pd.update_baseline(stale_base, candidate)
    check("no prune without opt-in",
          result["pruned"] == []
          and (stale_base / "099-renumbered.png").is_file())
    check("unpruned stale frames show as manifest drift",
          pd.verify_baseline_manifest(stale_base)["status"] == "drift")
    result = pd.update_baseline(stale_base, candidate, prune_stale=True)
    check("prune-stale removes stale frames",
          result["pruned"] == ["097-x-unverified.png",
                               "099-renumbered.png",
                               "old/098-nested.png"]
          and not (stale_base / "old").exists(), str(result))
    check("post-prune manifest verifies ok",
          pd.verify_baseline_manifest(stale_base)["status"] == "ok")

    # Refusals: non-PNG candidate, same dir, malformed provenance.
    (candidate / "104-bogus.png").write_bytes(b"not a png")
    try:
        pd.update_baseline(root / "b3", candidate)
        check("non-PNG candidate refused", False)
    except pd.PngError:
        check("non-PNG candidate refused", True)
    (candidate / "104-bogus.png").unlink()
    try:
        pd.update_baseline(candidate, candidate)
        check("same-dir update refused", False)
    except pd.PngError:
        check("same-dir update refused", True)
    run = subprocess.run(cli + [str(root / "b4"), str(candidate),
                                "--update-baseline",
                                "--provenance", "no-equals-sign"],
                         capture_output=True, text=True)
    check("malformed --provenance exit 1", run.returncode == 1)

# -------------------------------------- strict --verify-manifest gate

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    cli = [sys.executable, str(Path(__file__).with_name("pixel_diff.py"))]
    counter = [0]

    def stamped():
        """Fresh baseline dir stamped by update_baseline itself:
        100/101 byte-identical (one duplicate group), 102 distinct."""
        counter[0] += 1
        cand = root / f"cand{counter[0]}"
        cand.mkdir()
        (cand / "100-home.png").write_bytes(base)
        (cand / "101-home-again.png").write_bytes(base)
        (cand / "102-more.png").write_bytes(nudged)
        dest = root / f"base{counter[0]}"
        pd.update_baseline(dest, cand,
                           provenance={"source_commit": "abc1234"})
        return dest

    def mutate(dest, fn):
        manifest = json.loads((dest / "manifest.json").read_text())
        fn(manifest)
        (dest / "manifest.json").write_text(json.dumps(manifest))

    def gate_fails(name, dest, needle):
        gate = pd.verify_manifest_gate(dest)
        check(name, gate["status"] == "fail"
              and any(needle in e for e in gate["errors"]),
              str(gate["errors"]))

    # Happy path: function and CLI (no candidate arg) both pass.
    dest = stamped()
    gate = pd.verify_manifest_gate(dest)
    check("gate passes stamped set", gate["status"] == "ok"
          and gate["image_count"] == 3 and gate["errors"] == [],
          str(gate))
    run = subprocess.run(cli + [str(dest), "--verify-manifest"],
                         capture_output=True, text=True)
    check("CLI --verify-manifest exit 0 without candidate",
          run.returncode == 0 and "manifest OK" in run.stdout,
          run.stderr)

    # Manifest missing / baseline dir missing / unparseable.
    dest = stamped()
    (dest / "manifest.json").unlink()
    gate_fails("gate: manifest missing", dest, "manifest missing")
    gate_fails("gate: baseline dir missing", root / "nope",
               "does not exist")
    dest = stamped()
    (dest / "manifest.json").write_text("{not json")
    gate_fails("gate: manifest unparseable", dest, "unparseable")
    dest = stamped()
    (dest / "manifest.json").write_text("[1, 2]")
    gate_fails("gate: manifest not an object", dest, "not a JSON object")

    # Schema / provenance / stamp fields missing or malformed.
    dest = stamped()
    mutate(dest, lambda m: m.pop("schema"))
    gate_fails("gate: schema missing", dest, "schema")
    dest = stamped()
    mutate(dest, lambda m: m.update(schema="other/9"))
    gate_fails("gate: schema unexpected", dest, "schema")
    dest = stamped()
    mutate(dest, lambda m: m.pop("provenance"))
    gate_fails("gate: provenance missing", dest, "provenance")
    dest = stamped()
    mutate(dest, lambda m: m.update(provenance={}))
    gate_fails("gate: provenance empty", dest, "provenance")
    dest = stamped()
    mutate(dest, lambda m: m.update(provenance={"source_commit": ""}))
    gate_fails("gate: provenance value empty", dest, "provenance")
    dest = stamped()
    mutate(dest, lambda m: m.pop("generated_at"))
    gate_fails("gate: generated_at missing", dest, "generated_at")
    dest = stamped()
    mutate(dest, lambda m: m.pop("image_count"))
    gate_fails("gate: image_count missing", dest, "image_count")
    dest = stamped()
    mutate(dest, lambda m: m.update(image_count=99))
    gate_fails("gate: image_count mismatch", dest, "image_count")

    # Zero frames (manifest otherwise well-formed).
    dest = root / "zero"
    dest.mkdir()
    (dest / "manifest.json").write_text(json.dumps({
        "schema": pd.MANIFEST_SCHEMA,
        "generated_at": "2026-12-25T14:15:28Z",
        "provenance": {"source_commit": "abc1234"},
        "image_count": 0, "duplicate_groups": [], "images": {}}))
    gate_fails("gate: zero frames", dest, "zero frames")

    # Frame listed but absent; PNG present but unlisted (incl.
    # an unverified diagnostic, which is never baseline material).
    dest = stamped()
    (dest / "101-home-again.png").unlink()
    gate_fails("gate: listed frame absent", dest,
               "absent on disk: 101-home-again.png")
    dest = stamped()
    (dest / "103-extra.png").write_bytes(base)
    gate_fails("gate: unlisted PNG present", dest,
               "not listed in manifest: 103-extra.png")
    dest = stamped()
    (dest / "103-x-unverified.png").write_bytes(base)
    gate_fails("gate: unlisted unverified PNG present", dest,
               "103-x-unverified.png")

    # Tampered frame bytes; per-frame record fields wrong/missing.
    dest = stamped()
    (dest / "102-more.png").write_bytes(base)
    gate = pd.verify_manifest_gate(dest)
    check("gate: sha256 mismatch", gate["status"] == "fail"
          and gate.get("hash_mismatch") == ["102-more.png"]
          and any("sha256 mismatch" in e for e in gate["errors"]),
          str(gate["errors"]))
    dest = stamped()
    mutate(dest, lambda m: m["images"]["100-home.png"].pop("sha256"))
    gate_fails("gate: frame sha256 missing", dest, "sha256 missing")
    dest = stamped()
    mutate(dest, lambda m: m["images"]["100-home.png"]
           .update(width=m["images"]["100-home.png"]["width"] + 1))
    gate_fails("gate: dimensions mismatch", dest, "dimensions mismatch")
    dest = stamped()
    mutate(dest, lambda m: m["images"]["100-home.png"]
           .update(bytes=m["images"]["100-home.png"]["bytes"] + 1))
    gate_fails("gate: bytes mismatch", dest, "bytes mismatch")

    # Duplicate-group inconsistency, both directions; absent
    # duplicate_groups is tolerated (older stamps).
    dest = stamped()
    mutate(dest, lambda m: m.update(duplicate_groups=[]))
    gate_fails("gate: duplicate group dropped", dest, "duplicate_groups")
    dest = stamped()
    mutate(dest, lambda m: m.update(
        duplicate_groups=[["100-home.png", "102-more.png"]]))
    gate_fails("gate: duplicate group invented", dest, "duplicate_groups")
    dest = stamped()
    mutate(dest, lambda m: m.update(
        duplicate_groups=[["100-home.png", "101-home-again.png"],
                          ["100-home.png", "101-home-again.png"]]))
    gate_fails("gate: duplicate group repeated", dest, "duplicate_groups")
    dest = stamped()
    mutate(dest, lambda m: m.pop("duplicate_groups"))
    check("gate: duplicate_groups absent tolerated",
          pd.verify_manifest_gate(dest)["status"] == "ok")

    # Multiple problems are all named in one run (no fail-fast).
    dest = stamped()
    (dest / "101-home-again.png").unlink()
    (dest / "103-extra.png").write_bytes(base)
    gate = pd.verify_manifest_gate(dest)
    check("gate: collects all errors", gate["status"] == "fail"
          and gate.get("missing") == ["101-home-again.png"]
          and gate.get("extra") == ["103-extra.png"], str(gate))

    # CLI: tampered set exits 1 naming the frame; mode conflicts
    # and a missing candidate (without --verify-manifest) exit
    # nonzero; the two-positional compare CLI is unchanged.
    dest = stamped()
    (dest / "102-more.png").write_bytes(base)
    run = subprocess.run(cli + [str(dest), "--verify-manifest"],
                         capture_output=True, text=True)
    check("CLI --verify-manifest tampered exit 1",
          run.returncode == 1 and "102-more.png" in run.stderr,
          run.stderr)
    run = subprocess.run(cli + [str(dest), str(dest),
                                "--verify-manifest"],
                         capture_output=True, text=True)
    check("CLI --verify-manifest rejects candidate arg",
          run.returncode != 0)
    run = subprocess.run(cli + [str(dest), "--verify-manifest",
                                "--update-baseline"],
                         capture_output=True, text=True)
    check("CLI --verify-manifest rejects --update-baseline",
          run.returncode != 0)
    run = subprocess.run(cli + [str(dest)],
                         capture_output=True, text=True)
    check("CLI missing candidate without gate exit nonzero",
          run.returncode != 0)

# --------------------------------- --fail-on-diff gating holes

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    cli = [sys.executable, str(Path(__file__).with_name("pixel_diff.py"))]
    baseline, candidate = root / "base", root / "cand"
    baseline.mkdir(); candidate.mkdir()
    (baseline / "100-home.png").write_bytes(base)
    (candidate / "100-home.png").write_bytes(base)
    # A new-in-candidate frame alone must fail the gate: a
    # renumbered/extra crawl frame passing silently would let a
    # future --fail-on-diff gate bless an unbaselined surface.
    (candidate / "101-extra.png").write_bytes(base)
    run = subprocess.run(cli + [str(baseline), str(candidate),
                                "--no-pillow", "--fail-on-diff"],
                         capture_output=True, text=True)
    check("gate: new-in-candidate alone fails", run.returncode == 1,
          run.stderr)
    run = subprocess.run(cli + [str(baseline), str(candidate),
                                "--no-pillow"],
                         capture_output=True, text=True)
    check("report-only: new-in-candidate still exit 0",
          run.returncode == 0)
    (candidate / "101-extra.png").unlink()
    run = subprocess.run(cli + [str(baseline), str(candidate),
                                "--no-pillow", "--fail-on-diff"],
                         capture_output=True, text=True)
    check("gate: clean comparison passes", run.returncode == 0,
          run.stderr)
    # Zero frames compared must not pass a gate vacuously.
    empty_a, empty_b = root / "ea", root / "eb"
    empty_a.mkdir(); empty_b.mkdir()
    run = subprocess.run(cli + [str(empty_a), str(empty_b),
                                "--fail-on-diff"],
                         capture_output=True, text=True)
    check("gate: zero frames compared fails", run.returncode == 1
          and "zero frames" in run.stderr, run.stderr)
    run = subprocess.run(cli + [str(empty_a), str(empty_b)],
                         capture_output=True, text=True)
    check("report-only: zero frames exit 0", run.returncode == 0)
    # Settings that would silently widen/narrow the gate are usage
    # errors, in both modes.
    for name, extra in (
            ("threshold >= 1", ["--threshold", "1"]),
            ("threshold negative", ["--threshold", "-0.1"]),
            ("tolerance > 255", ["--channel-tolerance", "256"]),
            ("ignore-top negative", ["--ignore-top-pixels", "-1"])):
        run = subprocess.run(cli + [str(baseline), str(candidate)]
                             + extra, capture_output=True, text=True)
        check(f"gate settings rejected: {name}",
              run.returncode != 0, run.stderr)

# --------------------------- pixel_diff_stability readiness judge
# Planted reports only: no PNGs, no fabricated CI evidence. These
# prove the judge, not that the real comparison is stable.

def _report(images, threshold=0.002, manifest="ok"):
    return {"schema": pd.SCHEMA, "threshold": threshold,
            "channel_tolerance": 8, "ignore_top_pixels": 80,
            "baseline_manifest": {"status": manifest},
            "images": images, "_source": "planted.json"}

def _img(name, status, ratio=None):
    img = {"name": name, "status": status}
    if ratio is not None:
        img["diff_ratio"] = ratio
    return img

_clean = [_img("100-home.png", "identical", 0.0),
          _img("107-exam-paper-light.png", "ok", 0.0005)]
check("stability: 5 clean runs ready",
      pds.analyze([_report(_clean) for _ in range(5)])["ready"])
check("stability: too few runs not ready",
      not pds.analyze([_report(_clean) for _ in range(4)])["ready"])
try:
    pds.analyze([_report(_clean)], min_runs=1)
    check("stability: min_runs=1 rejected", False)
except ValueError:
    check("stability: min_runs=1 rejected", True)

_changed = [_img("100-home.png", "changed", 0.01),
            _img("107-exam-paper-light.png", "ok", 0.0005)]
_result = pds.analyze([_report(_clean)] * 4 + [_report(_changed)])
check("stability: one changed run blocks, frame named",
      not _result["ready"]
      and any("100-home.png" in b for b in _result["blockers"]),
      str(_result["blockers"]))
# Known-noisy excuses small motion only, under the cap.
_result = pds.analyze(
    [_report(_changed) for _ in range(5)],
    known_noisy=("*-exam-paper-*.png", "100-home.png"))
check("stability: known-noisy within cap ready + warned",
      _result["ready"] and len(_result["warnings"]) == 1,
      str(_result))
_big = [_img("100-home.png", "changed", 0.5),
        _img("107-exam-paper-light.png", "ok", 0.0005)]
_result = pds.analyze([_report(_big) for _ in range(5)],
                      known_noisy=("100-home.png",))
check("stability: known-noisy over cap still blocks",
      not _result["ready"]
      and any("exceeds" in b for b in _result["blockers"]))
# Missing/new are never excused, even for known-noisy frames.
for _status in ("missing-in-candidate", "new-in-candidate",
                "size-mismatch", "error"):
    _bad = [_img("100-home.png", _status),
            _img("107-exam-paper-light.png", "ok", 0.0005)]
    _result = pds.analyze([_report(_bad) for _ in range(5)],
                          known_noisy=("100-home.png",))
    check(f"stability: {_status} never excused",
          not _result["ready"])
# Mixed settings / drifted manifest / vanished frame all block.
_result = pds.analyze([_report(_clean) for _ in range(4)]
                      + [_report(_clean, threshold=0.01)])
check("stability: mixed settings block",
      not _result["ready"]
      and any("settings" in b for b in _result["blockers"]))
_result = pds.analyze([_report(_clean) for _ in range(4)]
                      + [_report(_clean, manifest="drift")])
check("stability: manifest drift blocks", not _result["ready"])
_result = pds.analyze([_report(_clean) for _ in range(4)]
                      + [_report(_clean[:1])])
check("stability: frame absent from a report blocks",
      not _result["ready"]
      and any("absent from report" in b
              for b in _result["blockers"]))
# Thin headroom warns without blocking; worst list is ordered.
_thin = [_img("100-home.png", "ok", 0.0015),
         _img("107-exam-paper-light.png", "ok", 0.0005)]
_result = pds.analyze([_report(_thin) for _ in range(5)])
check("stability: thin headroom warns, still ready",
      _result["ready"]
      and any("thin headroom" in w for w in _result["warnings"])
      and _result["worst"][0]["name"] == "100-home.png",
      str(_result))

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    cli = [sys.executable,
           str(Path(__file__).with_name("pixel_diff_stability.py"))]
    paths = []
    for i in range(5):
        path = root / f"run{i}.json"
        report = _report(_clean)
        report.pop("_source")
        path.write_text(json.dumps(report))
        paths.append(str(path))
    run = subprocess.run(cli + paths, capture_output=True, text=True)
    check("stability CLI: ready exit 0",
          run.returncode == 0 and "READY" in run.stdout, run.stderr)
    run = subprocess.run(cli + paths[:2] + ["--json"],
                         capture_output=True, text=True)
    check("stability CLI: too few runs exit 1 + json",
          run.returncode == 1
          and json.loads(run.stdout)["ready"] is False)
    (root / "bad.json").write_text("{not json")
    run = subprocess.run(cli + [str(root / "bad.json")],
                         capture_output=True, text=True)
    check("stability CLI: malformed report exit 2",
          run.returncode == 2)
    (root / "empty.json").write_text(json.dumps(
        {**_report([]), "_source": None}))
    run = subprocess.run(cli + [str(root / "empty.json")],
                         capture_output=True, text=True)
    check("stability CLI: zero-frame report exit 2",
          run.returncode == 2)


if FAILURES:
    print(f"\n{len(FAILURES)} failure(s): {FAILURES}")
    sys.exit(1)
print("\nall pixel_diff tests passed")
