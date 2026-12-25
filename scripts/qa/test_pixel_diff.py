#!/usr/bin/env python3
"""Regression tests for pixel_diff.py.

Builds PNGs with a stdlib encoder (every scanline filter type, the
colour types adb screencap emits, palette) so the stdlib decoder is
proven without Pillow, then exercises diff ratios, thresholds,
tolerance, ignore-top cropping, missing/new/size-mismatch handling,
report rendering, baseline update, and CLI exit codes. Run in CI
before the emulator job so a broken diff tool fails in seconds.
"""

import struct
import subprocess
import sys
import tempfile
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import pixel_diff as pd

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

if FAILURES:
    print(f"\n{len(FAILURES)} failure(s): {FAILURES}")
    sys.exit(1)
print("\nall pixel_diff tests passed")
