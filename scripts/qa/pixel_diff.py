#!/usr/bin/env python3
"""Pixel-diff baseline comparison for qa-crawl screenshots.

Compares a baseline screenshot directory against a candidate one
(matched by relative ``*.png`` path) and reports, per image, the
fraction of pixels that changed beyond a per-channel tolerance.
This is the baseline half of docs/QA-CONTROL-PROOF.md blocker 4:
qa-crawl.py already captures labelled frames with a non-blank gate
and a contact sheet; this tool is what turns two captures into a
regression signal.

Report-only by default: exit 0 even when images changed, so CI can
publish the report without a flaky gate. Pass --fail-on-diff to exit
1 when any image is changed/missing/new/size-mismatched/error, when
zero frames were compared (an empty comparison must never pass a
gate vacuously), or when the baseline manifest drifted (only
sensible once baselines have proven stable across several CI runs;
scripts/qa/pixel_diff_stability.py judges that from the reports).

Typical flow:
  # create/refresh baselines from a known-good crawl artifact
  # (--prune-stale asserts the candidate is the complete frame set:
  # baseline PNGs absent from it are deleted, so a renumbered crawl
  # does not leave stale frames reporting missing-in-candidate
  # forever; --provenance stamps where the set came from)
  python3 scripts/qa/pixel_diff.py qa-baselines/screenshots screenshots \\
      --update-baseline --prune-stale \\
      --provenance source_commit=<sha> --provenance source_run=<id>
  # compare a fresh crawl against the baselines
  python3 scripts/qa/pixel_diff.py qa-baselines/screenshots screenshots \\
      --report-json screenshots/pixel-diff.json \\
      --report-md screenshots/pixel-diff.md
  # gate the committed baseline set itself (no candidate, no
  # emulator, no Pillow): manifest must exist, parse, carry its
  # schema/provenance fields, and match the frames on disk exactly
  python3 scripts/qa/pixel_diff.py qa-baselines/screenshots \\
      --verify-manifest

Every --update-baseline also stamps <baseline-dir>/manifest.json
(schema knowly-pixel-baseline-manifest/1: provenance, per-image
sha256/bytes/dimensions, byte-identical duplicate groups). Compare
runs verify the baseline dir against that manifest when present
and report drift (missing/extra/hash-mismatched frames, malformed
manifest) alongside the pixel report; drift counts as bad under
--fail-on-diff. A baseline set predating manifests reports
"absent" and never fails for that alone.

--verify-manifest is the strict standalone gate for the committed
baseline set: no candidate dir, exits 1 on a missing/unparseable
manifest, missing schema/provenance fields, zero frames, a listed
frame absent on disk, an unlisted PNG present, a sha256/bytes/
dimensions mismatch, or inconsistent duplicate groups. It proves
manifest integrity only -- that the committed frames are exactly
the set the manifest describes -- not that the frames are current
or that fresh captures will match them; the pixel comparison
stays report-only until it has proven stable.

Decoding uses Pillow when importable (fast, handles every PNG
variant) and falls back to a stdlib decoder covering what
``adb screencap`` produces (8-bit, non-interlaced, colour types
0/2/3/4/6). The fallback is correct but pure-Python slow on
full-screen frames; CI pip-installs Pillow for the report step.

Screenshot filenames carry qa-crawl's sequence number, so adding or
removing a crawl step renumbers later frames and shows up here as
missing+new pairs until baselines are refreshed. The status-bar
clock changes every run: --ignore-top-pixels crops it out.
"""

import argparse
import fnmatch
import hashlib
import json
import shutil
import struct
import sys
import zlib
from datetime import datetime, timezone
from pathlib import Path

SCHEMA = "knowly-pixel-diff/1"
MANIFEST_NAME = "manifest.json"
MANIFEST_SCHEMA = "knowly-pixel-baseline-manifest/1"
# qa-crawl writes optional "<name>-unverified.png" frames when a
# variant check could not be verified; they are diagnostics, not
# baseline material, so they never count as new/changed.
DEFAULT_EXCLUDES = ("*-unverified.png",)
CHANNELS = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}


class PngError(ValueError):
    pass


# ---------------------------------------------------------------- PNG decode

def _unfilter(raw, width, height, bpp):
    """Undo PNG scanline filters. raw includes one filter byte/row."""
    stride = width * bpp
    if len(raw) < height * (stride + 1):
        raise PngError("truncated IDAT data")
    out = bytearray(height * stride)
    prev = bytearray(stride)
    pos = 0
    for y in range(height):
        ftype = raw[pos]
        pos += 1
        row = bytearray(raw[pos:pos + stride])
        pos += stride
        if ftype == 0:
            pass
        elif ftype == 1:  # Sub
            for i in range(bpp, stride):
                row[i] = (row[i] + row[i - bpp]) & 0xFF
        elif ftype == 2:  # Up
            for i in range(stride):
                row[i] = (row[i] + prev[i]) & 0xFF
        elif ftype == 3:  # Average
            for i in range(stride):
                left = row[i - bpp] if i >= bpp else 0
                row[i] = (row[i] + ((left + prev[i]) >> 1)) & 0xFF
        elif ftype == 4:  # Paeth
            for i in range(stride):
                a = row[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                row[i] = (row[i] + pred) & 0xFF
        else:
            raise PngError(f"unknown PNG filter type {ftype}")
        out[y * stride:(y + 1) * stride] = row
        prev = row
    return bytes(out)


def decode_png_stdlib(data):
    """Decode an 8-bit non-interlaced PNG to (width, height, channels, bytes).

    Palette images are expanded to RGB. Raises PngError for anything
    outside that envelope (16-bit, interlaced) so the caller can
    report it instead of silently mis-diffing.
    """
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise PngError("not a PNG file")
    pos = 8
    width = height = bit_depth = color_type = interlace = None
    palette = None
    idat = bytearray()
    while pos + 8 <= len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        ctype = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + length]
        if len(chunk) < length:
            raise PngError("truncated PNG chunk")
        if ctype == b"IHDR":
            (width, height, bit_depth, color_type,
             _comp, _filt, interlace) = struct.unpack(">IIBBBBB", chunk[:13])
        elif ctype == b"PLTE":
            palette = chunk
        elif ctype == b"IDAT":
            idat += chunk
        elif ctype == b"IEND":
            break
        pos += 12 + length
    if width is None:
        raise PngError("missing IHDR")
    if bit_depth != 8:
        raise PngError(f"unsupported bit depth {bit_depth} (stdlib decoder)")
    if interlace:
        raise PngError("interlaced PNG (stdlib decoder)")
    if color_type not in CHANNELS:
        raise PngError(f"unsupported colour type {color_type}")
    channels = CHANNELS[color_type]
    try:
        raw = zlib.decompress(bytes(idat))
    except zlib.error as exc:
        raise PngError(f"corrupt IDAT: {exc}") from exc
    pixels = _unfilter(raw, width, height, channels)
    if color_type == 3:
        if palette is None:
            raise PngError("palette image without PLTE")
        rgb = bytearray(width * height * 3)
        for i, idx in enumerate(pixels):
            base = idx * 3
            if base + 2 >= len(palette):
                raise PngError("palette index out of range")
            rgb[i * 3:i * 3 + 3] = palette[base:base + 3]
        return width, height, 3, bytes(rgb)
    return width, height, channels, pixels


def decode_png_pillow(data):
    import io

    from PIL import Image

    with Image.open(io.BytesIO(data)) as img:
        img = img.convert("RGBA") if img.mode in ("RGBA", "LA", "PA") \
            else img.convert("RGB")
        return img.width, img.height, len(img.getbands()), img.tobytes()


def pillow_available():
    try:
        import PIL  # noqa: F401
    except ImportError:
        return False
    return True


def decode_png(data, use_pillow=None):
    """Decode PNG bytes; use_pillow=None auto-detects Pillow."""
    if use_pillow is None:
        use_pillow = pillow_available()
    if use_pillow:
        try:
            return decode_png_pillow(data)
        except Exception as exc:  # Pillow raises many exception types
            raise PngError(f"Pillow decode failed: {exc}") from exc
    return decode_png_stdlib(data)


# -------------------------------------------------------------------- diffing

def _diff_pixels_pillow(a, b, channels, tolerance):
    from PIL import Image, ImageChops

    mode = {1: "L", 2: "LA", 3: "RGB", 4: "RGBA"}[channels]
    total = len(a) // channels
    size = (total, 1)
    diff = ImageChops.difference(Image.frombytes(mode, size, a),
                                 Image.frombytes(mode, size, b))
    histogram = diff.histogram()
    abs_sum = sum((i % 256) * count for i, count in enumerate(histogram))
    lut = [255 if v > tolerance else 0 for v in range(256)]
    mask = None
    for band in diff.split():
        flagged = band.point(lut)
        mask = flagged if mask is None else ImageChops.lighter(mask, flagged)
    changed = mask.histogram()[255]
    return changed, total, abs_sum / max(1, len(a))


def diff_pixels(a, b, channels, tolerance, use_pillow=None):
    """Return (changed_pixels, total_pixels, mean_abs_channel_diff).

    a and b are same-length decoded pixel bytes. A pixel counts as
    changed when any channel differs by more than tolerance.
    """
    total = len(a) // channels
    if a == b:
        return 0, total, 0.0
    if use_pillow is None:
        use_pillow = pillow_available()
    if use_pillow:
        return _diff_pixels_pillow(a, b, channels, tolerance)
    changed = 0
    abs_sum = 0
    for i in range(0, len(a), channels):
        pixel_changed = False
        for c in range(channels):
            d = a[i + c] - b[i + c]
            if d < 0:
                d = -d
            abs_sum += d
            if d > tolerance:
                pixel_changed = True
        if pixel_changed:
            changed += 1
    return changed, total, abs_sum / max(1, len(a))


def _crop_top(pixels, width, height, channels, ignore_top):
    if ignore_top <= 0:
        return pixels, height
    keep = max(0, height - ignore_top)
    return pixels[ignore_top * width * channels:], keep


def compare_image(baseline_bytes, candidate_bytes, tolerance,
                  ignore_top=0, use_pillow=None):
    """Compare two PNG payloads; returns a result dict (no name)."""
    if baseline_bytes == candidate_bytes:
        return {"status": "identical", "diff_ratio": 0.0,
                "changed_pixels": 0, "mean_abs_diff": 0.0}
    bw, bh, bc, bpix = decode_png(baseline_bytes, use_pillow)
    cw, ch, cc, cpix = decode_png(candidate_bytes, use_pillow)
    if (bw, bh) != (cw, ch):
        return {"status": "size-mismatch", "diff_ratio": 1.0,
                "baseline_size": [bw, bh], "candidate_size": [cw, ch]}
    if bc != cc:
        # e.g. baseline RGB vs candidate RGBA: compare shared channels
        # by dropping alpha from the wider image.
        def drop_alpha(pix, chans):
            if chans == 4:
                return b"".join(pix[i:i + 3] for i in range(0, len(pix), 4))
            if chans == 2:
                return pix[0::2]
            return pix
        bpix, cpix = drop_alpha(bpix, bc), drop_alpha(cpix, cc)
        bc = cc = min(bc, cc)
    bpix, kept = _crop_top(bpix, bw, bh, bc, ignore_top)
    cpix, _ = _crop_top(cpix, cw, ch, cc, ignore_top)
    if kept == 0:
        return {"status": "identical", "diff_ratio": 0.0,
                "changed_pixels": 0, "mean_abs_diff": 0.0,
                "note": "entire frame inside ignored top rows"}
    changed, total, mean_abs = diff_pixels(bpix, cpix, bc, tolerance,
                                           use_pillow)
    return {"status": "compared", "diff_ratio": changed / total,
            "changed_pixels": changed, "total_pixels": total,
            "mean_abs_diff": round(mean_abs, 4)}


def collect_pngs(root, excludes):
    root = Path(root)
    found = {}
    if not root.is_dir():
        return found
    for path in sorted(root.rglob("*.png")):
        rel = path.relative_to(root).as_posix()
        if any(fnmatch.fnmatch(rel, pat) or
               fnmatch.fnmatch(path.name, pat) for pat in excludes):
            continue
        found[rel] = path
    return found


def _png_dimensions(data):
    """(width, height) from the IHDR, or None if not a PNG header."""
    if len(data) < 24 or data[:8] != b"\x89PNG\r\n\x1a\n" \
            or data[12:16] != b"IHDR":
        return None
    return struct.unpack(">II", data[16:24])


def _image_record(data):
    dims = _png_dimensions(data)
    return {
        "sha256": hashlib.sha256(data).hexdigest(),
        "bytes": len(data),
        "width": dims[0] if dims else None,
        "height": dims[1] if dims else None,
    }


def verify_baseline_manifest(baseline_dir):
    """Check the baseline dir against its stamped manifest.json.

    Returns {"status": "absent"|"ok"|"drift"|"malformed", ...}.
    Extra means any *.png on disk the manifest does not list --
    including *-unverified.png diagnostics, which are never
    baseline material and whose presence means a refresh copied
    the wrong set. Absent is not drift: sets committed before
    manifests existed stay reportable until their next refresh.
    """
    baseline_dir = Path(baseline_dir)
    manifest_path = baseline_dir / MANIFEST_NAME
    if not manifest_path.is_file():
        return {"status": "absent"}
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        listed = manifest["images"]
        if manifest.get("schema") != MANIFEST_SCHEMA \
                or not isinstance(listed, dict):
            raise ValueError("unexpected manifest schema/shape")
    except (OSError, ValueError, KeyError, TypeError) as exc:
        return {"status": "malformed", "error": str(exc)}
    on_disk = {p.relative_to(baseline_dir).as_posix(): p
               for p in sorted(baseline_dir.rglob("*.png"))}
    missing = sorted(set(listed) - set(on_disk))
    extra = sorted(set(on_disk) - set(listed))
    mismatched = sorted(
        name for name in set(listed) & set(on_disk)
        if _image_record(on_disk[name].read_bytes())["sha256"]
        != listed[name].get("sha256"))
    result = {
        "status": "drift" if (missing or extra or mismatched) else "ok",
        "image_count": len(listed),
        "provenance": manifest.get("provenance", {}),
        "generated_at": manifest.get("generated_at"),
    }
    if missing:
        result["missing"] = missing
    if extra:
        result["extra"] = extra
    if mismatched:
        result["hash_mismatch"] = mismatched
    return result


def _is_positive_int(value):
    return isinstance(value, int) and not isinstance(value, bool) \
        and value > 0


def verify_manifest_gate(baseline_dir):
    """Strict manifest-integrity gate for a committed baseline set.

    Unlike verify_baseline_manifest (compare-mode reporting, where
    an absent manifest is tolerated for pre-manifest sets), every
    inconsistency here is an error: manifest missing/unparseable,
    schema/generated_at/provenance/image_count/images fields
    missing or malformed, zero frames, a listed frame absent, a
    PNG on disk the manifest does not list, per-frame sha256/
    bytes/dimensions not matching the file, and -- when recorded --
    duplicate_groups that do not exactly match the byte-identical
    groups implied by the per-frame hashes. All errors are
    collected, not fail-fast, so one CI run names every problem.

    Returns {"status": "ok"|"fail", "errors": [...], ...}; the
    missing/extra/hash_mismatch lists mirror the compare-mode
    report keys when non-empty.
    """
    baseline_dir = Path(baseline_dir)
    errors = []
    result = {"status": "fail", "baseline_dir": str(baseline_dir),
              "errors": errors}
    if not baseline_dir.is_dir():
        errors.append(f"baseline dir {baseline_dir} does not exist")
        return result
    manifest_path = baseline_dir / MANIFEST_NAME
    if not manifest_path.is_file():
        errors.append(f"manifest missing: {manifest_path} "
                      "(refresh baselines with --update-baseline "
                      "to stamp one)")
        return result
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        errors.append(f"manifest unparseable: {manifest_path}: {exc}")
        return result
    if not isinstance(manifest, dict):
        errors.append("manifest is not a JSON object")
        return result

    if manifest.get("schema") != MANIFEST_SCHEMA:
        errors.append(
            f"manifest schema missing or unexpected: "
            f"{manifest.get('schema')!r} (want {MANIFEST_SCHEMA!r})")
    generated_at = manifest.get("generated_at")
    if not isinstance(generated_at, str) or not generated_at:
        errors.append("manifest generated_at missing")
    else:
        try:
            datetime.strptime(generated_at, "%Y-%m-%dT%H:%M:%SZ")
        except ValueError:
            errors.append(f"manifest generated_at malformed: "
                          f"{generated_at!r} "
                          "(want YYYY-MM-DDTHH:MM:SSZ)")
    provenance = manifest.get("provenance")
    if not isinstance(provenance, dict) or not provenance:
        errors.append("manifest provenance missing or empty "
                      "(stamp it with --provenance KEY=VALUE, e.g. "
                      "source_commit=<sha>)")
        provenance = {}
    else:
        for key, value in sorted(provenance.items()):
            if not key or not isinstance(value, str) or not value:
                errors.append(f"manifest provenance entry malformed: "
                              f"{key!r}={value!r}")
    result["provenance"] = provenance
    result["generated_at"] = generated_at

    listed = manifest.get("images")
    if not isinstance(listed, dict):
        errors.append("manifest images missing or not an object")
        return result
    if not listed:
        errors.append("manifest lists zero frames")
    image_count = manifest.get("image_count")
    if not _is_positive_int(image_count) and image_count != 0:
        errors.append(f"manifest image_count missing or malformed: "
                      f"{image_count!r}")
    elif image_count != len(listed):
        errors.append(f"manifest image_count {image_count} does not "
                      f"match {len(listed)} listed frame(s)")
    result["image_count"] = len(listed)

    for name in sorted(listed):
        parts = Path(name).parts
        if not name.endswith(".png") or Path(name).is_absolute() \
                or ".." in parts or "\\" in name:
            errors.append(f"manifest frame name malformed: {name!r} "
                          "(want a relative *.png path)")

    on_disk = {p.relative_to(baseline_dir).as_posix(): p
               for p in sorted(baseline_dir.rglob("*"))
               if p.is_file() and p.suffix.lower() == ".png"}
    missing = sorted(set(listed) - set(on_disk))
    extra = sorted(set(on_disk) - set(listed))
    if missing:
        result["missing"] = missing
        errors.append("listed frame(s) absent on disk: "
                      + ", ".join(missing))
    if extra:
        result["extra"] = extra
        errors.append("PNG(s) on disk not listed in manifest: "
                      + ", ".join(extra))

    mismatched = []
    for name in sorted(set(listed) & set(on_disk)):
        record = listed[name]
        if not isinstance(record, dict):
            errors.append(f"{name}: manifest record is not an object")
            continue
        sha = record.get("sha256")
        if not isinstance(sha, str) or len(sha) != 64 \
                or any(c not in "0123456789abcdef" for c in sha):
            errors.append(f"{name}: manifest sha256 missing or "
                          f"malformed: {sha!r}")
            sha = None
        for field in ("bytes", "width", "height"):
            if not _is_positive_int(record.get(field)):
                errors.append(f"{name}: manifest {field} missing or "
                              f"malformed: {record.get(field)!r}")
        try:
            actual = _image_record(on_disk[name].read_bytes())
        except OSError as exc:
            errors.append(f"{name}: unreadable: {exc}")
            continue
        if sha is not None and actual["sha256"] != sha:
            mismatched.append(name)
            errors.append(f"{name}: sha256 mismatch (manifest {sha}, "
                          f"on disk {actual['sha256']})")
        if _is_positive_int(record.get("bytes")) \
                and actual["bytes"] != record["bytes"]:
            errors.append(f"{name}: bytes mismatch (manifest "
                          f"{record['bytes']}, on disk "
                          f"{actual['bytes']})")
        if actual["width"] is None:
            errors.append(f"{name}: on-disk file is not a PNG "
                          "(no IHDR dimensions)")
        elif _is_positive_int(record.get("width")) \
                and _is_positive_int(record.get("height")) \
                and (actual["width"], actual["height"]) \
                != (record["width"], record["height"]):
            errors.append(f"{name}: dimensions mismatch (manifest "
                          f"{record['width']}x{record['height']}, "
                          f"on disk {actual['width']}x"
                          f"{actual['height']})")
    if mismatched:
        result["hash_mismatch"] = mismatched

    # Duplicate groups are validated when recorded: they must be
    # exactly the byte-identical groups implied by the listed
    # hashes -- no missing group, no invented group, no frame in
    # two groups. Absent is tolerated (older stamps); a refresh
    # re-stamps them.
    if "duplicate_groups" in manifest:
        recorded = manifest["duplicate_groups"]
        by_hash = {}
        for name, record in listed.items():
            if isinstance(record, dict) \
                    and isinstance(record.get("sha256"), str):
                by_hash.setdefault(record["sha256"], []).append(name)
        implied = {frozenset(group) for group in by_hash.values()
                   if len(group) > 1}
        if not isinstance(recorded, list) or any(
                not isinstance(group, list)
                or len(group) < 2
                or len(set(group)) != len(group)
                or any(not isinstance(n, str) or n not in listed
                       for n in group)
                for group in recorded):
            errors.append("manifest duplicate_groups malformed: "
                          f"{recorded!r} (want a list of groups of "
                          ">=2 distinct listed frames)")
        else:
            recorded_sets = [frozenset(group) for group in recorded]
            if len(set(recorded_sets)) != len(recorded_sets):
                errors.append("manifest duplicate_groups repeats a "
                              "group")
            if set(recorded_sets) != implied:
                errors.append(
                    "manifest duplicate_groups inconsistent with "
                    "per-frame sha256 values: recorded "
                    f"{sorted(sorted(g) for g in recorded_sets)}, "
                    f"implied {sorted(sorted(g) for g in implied)}")

    if not errors:
        result["status"] = "ok"
    return result


def compare_dirs(baseline_dir, candidate_dir, threshold=0.002,
                 tolerance=8, ignore_top=0, excludes=DEFAULT_EXCLUDES,
                 use_pillow=None):
    baseline = collect_pngs(baseline_dir, excludes)
    candidate = collect_pngs(candidate_dir, excludes)
    images = []
    for name in sorted(set(baseline) | set(candidate)):
        if name not in candidate:
            images.append({"name": name, "status": "missing-in-candidate"})
            continue
        if name not in baseline:
            images.append({"name": name, "status": "new-in-candidate"})
            continue
        try:
            result = compare_image(
                baseline[name].read_bytes(), candidate[name].read_bytes(),
                tolerance, ignore_top, use_pillow)
        except (PngError, OSError) as exc:
            images.append({"name": name, "status": "error",
                           "error": str(exc)})
            continue
        if result["status"] == "compared":
            result["status"] = ("changed" if result["diff_ratio"] > threshold
                                else "ok")
        result["name"] = name
        result["diff_ratio"] = round(result.get("diff_ratio", 0.0), 6)
        images.append(result)
    counts = {}
    for img in images:
        counts[img["status"]] = counts.get(img["status"], 0) + 1
    return {
        "schema": SCHEMA,
        "baseline_dir": str(baseline_dir),
        "candidate_dir": str(candidate_dir),
        "threshold": threshold,
        "channel_tolerance": tolerance,
        "ignore_top_pixels": ignore_top,
        "decoder": "pillow" if (use_pillow or
                                (use_pillow is None and pillow_available()))
                   else "stdlib",
        "counts": counts,
        "baseline_manifest": verify_baseline_manifest(baseline_dir),
        "images": images,
    }


def render_markdown(report):
    counts = report["counts"]
    lines = [
        "## Pixel-diff baseline report",
        "",
        f"Baseline `{report['baseline_dir']}` vs candidate "
        f"`{report['candidate_dir']}` — threshold "
        f"{report['threshold']:.4%} of pixels, channel tolerance "
        f"{report['channel_tolerance']}, ignore-top "
        f"{report['ignore_top_pixels']}px, decoder {report['decoder']}.",
        "",
        "| Status | Count |",
        "|---|---|",
    ]
    for status in sorted(counts):
        lines.append(f"| {status} | {counts[status]} |")
    manifest = report.get("baseline_manifest") or {"status": "absent"}
    if manifest["status"] == "absent":
        lines += ["", "Baseline manifest: absent (set predates "
                      "manifest stamping; next --update-baseline "
                      "refresh will stamp one)."]
    elif manifest["status"] == "ok":
        provenance = ", ".join(
            f"{k}={v}" for k, v in sorted(
                manifest.get("provenance", {}).items())) or "unstamped"
        lines += ["", f"Baseline manifest: ok "
                      f"({manifest['image_count']} images, "
                      f"provenance {provenance})."]
    else:
        detail = manifest.get("error") or "; ".join(
            f"{key}: {', '.join(manifest[key])}"
            for key in ("missing", "extra", "hash_mismatch")
            if manifest.get(key))
        lines += ["", f"Baseline manifest: **{manifest['status']}** "
                      f"— {detail}. Refresh baselines from a "
                      "known-good artifact; do not hand-edit frames."]
    flagged = [i for i in report["images"]
               if i["status"] not in ("identical", "ok")]
    if flagged:
        lines += ["", "| Image | Status | Diff ratio | Mean abs diff |",
                  "|---|---|---|---|"]
        for img in flagged:
            ratio = (f"{img['diff_ratio']:.4%}"
                     if "diff_ratio" in img else "—")
            mean = img.get("mean_abs_diff", "—")
            extra = f" ({img['error']})" if img.get("error") else ""
            lines.append(f"| {img['name']} | {img['status']}{extra} "
                         f"| {ratio} | {mean} |")
    else:
        lines += ["", "All compared images identical or within threshold."]
    return "\n".join(lines) + "\n"


def update_baseline(baseline_dir, candidate_dir, excludes=DEFAULT_EXCLUDES,
                    prune_stale=False, provenance=None):
    """Copy candidate PNGs over the baseline dir and stamp a manifest.

    prune_stale deletes baseline *.png absent from the candidate
    set (the caller asserts the candidate is the complete frame
    set; without it a renumbered crawl leaves stale frames behind
    reporting missing-in-candidate on every later run). Returns
    {"copied": n, "pruned": [rel, ...], "manifest": path}.
    Refuses an empty candidate, a candidate frame that is not a
    PNG at all (a corrupt baseline would error every compare),
    and baseline == candidate (stamping a manifest into the
    candidate artifact dir helps nobody).
    """
    baseline_dir = Path(baseline_dir)
    candidate_dir = Path(candidate_dir)
    if baseline_dir.resolve() == candidate_dir.resolve():
        raise PngError("baseline and candidate dirs are the same; "
                       "refusing to stamp baselines in place")
    candidate = collect_pngs(candidate_dir, excludes)
    if not candidate:
        raise PngError(f"no candidate PNGs under {candidate_dir}; "
                       "refusing to empty the baselines")
    records = {}
    for rel, path in candidate.items():
        data = path.read_bytes()
        if _png_dimensions(data) is None:
            raise PngError(f"candidate {rel} is not a PNG; "
                           "refusing to baseline it")
        records[rel] = _image_record(data)
    for rel, path in candidate.items():
        dest = baseline_dir / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, dest)
    pruned = []
    if prune_stale and baseline_dir.is_dir():
        for path in sorted(baseline_dir.rglob("*.png")):
            rel = path.relative_to(baseline_dir).as_posix()
            if rel not in candidate:
                path.unlink()
                pruned.append(rel)
        # Drop directories the pruning emptied (deepest first).
        for path in sorted((p for p in baseline_dir.rglob("*")
                            if p.is_dir()),
                           key=lambda p: len(p.parts), reverse=True):
            try:
                path.rmdir()
            except OSError:
                pass  # not empty; keep
    by_hash = {}
    for rel, record in records.items():
        by_hash.setdefault(record["sha256"], []).append(rel)
    manifest = {
        "schema": MANIFEST_SCHEMA,
        "generated_at": datetime.now(timezone.utc).strftime(
            "%Y-%m-%dT%H:%M:%SZ"),
        "provenance": dict(provenance or {}),
        "image_count": len(records),
        "duplicate_groups": sorted(
            sorted(group) for group in by_hash.values()
            if len(group) > 1),
        "images": {rel: records[rel] for rel in sorted(records)},
    }
    manifest_path = baseline_dir / MANIFEST_NAME
    # Re-stamping an unchanged set must not churn the timestamp:
    # a refresh that changed nothing should produce no diff.
    if manifest_path.is_file():
        try:
            previous = json.loads(
                manifest_path.read_text(encoding="utf-8"))
            if previous.get("images") == manifest["images"] \
                    and previous.get("provenance") \
                    == manifest["provenance"] \
                    and previous.get("generated_at"):
                manifest["generated_at"] = previous["generated_at"]
        except (OSError, ValueError):
            pass
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(
        json.dumps(manifest, indent=2, sort_keys=True) + "\n",
        encoding="utf-8")
    return {"copied": len(candidate), "pruned": pruned,
            "manifest": str(manifest_path)}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("baseline_dir")
    parser.add_argument("candidate_dir", nargs="?", default=None,
                        help="candidate screenshot dir (required "
                             "unless --verify-manifest)")
    parser.add_argument("--verify-manifest", action="store_true",
                        help="strict standalone gate on the baseline "
                             "dir alone (no candidate): exit 1 if "
                             "manifest.json is missing/unparseable, "
                             "schema/provenance fields are missing, "
                             "zero frames are listed, a listed frame "
                             "is absent, an unlisted PNG is present, "
                             "a sha256/bytes/dimensions record does "
                             "not match the file, or recorded "
                             "duplicate groups are inconsistent")
    parser.add_argument("--threshold", type=float, default=0.002,
                        help="max changed-pixel ratio counted as ok "
                             "(default 0.002 = 0.2%%)")
    parser.add_argument("--channel-tolerance", type=int, default=8,
                        help="per-channel delta ignored as noise (default 8)")
    parser.add_argument("--ignore-top-pixels", type=int, default=0,
                        help="crop this many top rows before diffing "
                             "(status-bar clock)")
    parser.add_argument("--exclude", action="append", default=None,
                        help="extra filename glob to exclude (repeatable); "
                             "*-unverified.png is always excluded")
    parser.add_argument("--report-json", help="write JSON report here")
    parser.add_argument("--report-md", help="write Markdown report here")
    parser.add_argument("--update-baseline", action="store_true",
                        help="copy candidate PNGs over the baseline dir "
                             "instead of comparing, and stamp "
                             "manifest.json (provenance + sha256 per "
                             "frame) into it")
    parser.add_argument("--prune-stale", action="store_true",
                        help="with --update-baseline: delete baseline "
                             "PNGs absent from the candidate set "
                             "(asserts the candidate is the complete "
                             "frame set)")
    parser.add_argument("--provenance", action="append", default=None,
                        metavar="KEY=VALUE",
                        help="with --update-baseline: stamp this "
                             "provenance pair into manifest.json "
                             "(repeatable), e.g. source_commit=<sha>")
    parser.add_argument("--fail-on-diff", action="store_true",
                        help="exit 1 on changed/missing/new/"
                             "size-mismatch/error, zero frames "
                             "compared, or baseline-manifest drift "
                             "(default: report-only, always exit 0)")
    parser.add_argument("--no-pillow", action="store_true",
                        help="force the stdlib PNG decoder")
    args = parser.parse_args(argv)

    if args.verify_manifest:
        conflicts = [flag for flag, given in (
            ("candidate_dir", args.candidate_dir is not None),
            ("--update-baseline", args.update_baseline),
            ("--prune-stale", args.prune_stale),
            ("--provenance", bool(args.provenance)),
            ("--fail-on-diff", args.fail_on_diff),
            ("--report-json", bool(args.report_json)),
            ("--report-md", bool(args.report_md)),
        ) if given]
        if conflicts:
            parser.error("--verify-manifest takes only the baseline "
                         "dir; do not combine it with "
                         + ", ".join(conflicts))
        gate = verify_manifest_gate(args.baseline_dir)
        if gate["status"] != "ok":
            for error in gate["errors"]:
                print(f"::error::pixel-diff: baseline manifest: "
                      f"{error}", file=sys.stderr)
            return 1
        provenance = ", ".join(
            f"{k}={v}" for k, v in sorted(gate["provenance"].items()))
        print(f"pixel-diff: baseline manifest OK "
              f"({gate['image_count']} frame(s) in "
              f"{args.baseline_dir}, provenance {provenance})")
        return 0
    if args.candidate_dir is None:
        parser.error("candidate_dir is required unless "
                     "--verify-manifest is given")
    # Nonsensical comparison settings must fail loudly, never
    # silently widen/narrow a future gate: threshold >= 1 could
    # never flag a change, tolerance > 255 ignores every channel.
    if not 0.0 <= args.threshold < 1.0:
        parser.error("--threshold must be in [0, 1)")
    if not 0 <= args.channel_tolerance <= 255:
        parser.error("--channel-tolerance must be in [0, 255]")
    if args.ignore_top_pixels < 0:
        parser.error("--ignore-top-pixels must be >= 0")

    excludes = DEFAULT_EXCLUDES + tuple(args.exclude or ())
    if args.update_baseline:
        provenance = {}
        for pair in args.provenance or ():
            key, sep, value = pair.partition("=")
            if not sep or not key or not value:
                print(f"::error::pixel-diff: --provenance needs "
                      f"KEY=VALUE, got {pair!r}", file=sys.stderr)
                return 1
            provenance[key] = value
        try:
            result = update_baseline(
                args.baseline_dir, args.candidate_dir, excludes,
                prune_stale=args.prune_stale, provenance=provenance)
        except PngError as exc:
            print(f"::error::pixel-diff: {exc}", file=sys.stderr)
            return 1
        print(f"pixel-diff: copied {result['copied']} baseline PNG(s) "
              f"into {args.baseline_dir}, pruned "
              f"{len(result['pruned'])} stale"
              + (f" ({', '.join(result['pruned'])})"
                 if result["pruned"] else "")
              + f"; manifest stamped at {result['manifest']}")
        return 0

    if not Path(args.baseline_dir).is_dir():
        print(f"pixel-diff: no baseline dir {args.baseline_dir}; "
              "nothing to compare (create baselines with "
              "--update-baseline from a known-good crawl)")
        return 1 if args.fail_on_diff else 0

    report = compare_dirs(
        args.baseline_dir, args.candidate_dir,
        threshold=args.threshold, tolerance=args.channel_tolerance,
        ignore_top=args.ignore_top_pixels, excludes=excludes,
        use_pillow=False if args.no_pillow else None)
    markdown = render_markdown(report)
    print(markdown)
    if args.report_json:
        Path(args.report_json).parent.mkdir(parents=True, exist_ok=True)
        Path(args.report_json).write_text(
            json.dumps(report, indent=2) + "\n", encoding="utf-8")
    if args.report_md:
        Path(args.report_md).parent.mkdir(parents=True, exist_ok=True)
        Path(args.report_md).write_text(markdown, encoding="utf-8")
    bad = sum(report["counts"].get(s, 0) for s in
              ("changed", "missing-in-candidate", "new-in-candidate",
               "size-mismatch", "error"))
    manifest_status = report["baseline_manifest"]["status"]
    if manifest_status in ("drift", "malformed"):
        bad += 1
    if not report["images"]:
        # Zero frames compared (empty dirs, or --exclude ate the
        # whole set): report-only still exits 0, a gate must not
        # pass on no evidence.
        bad += 1
        print("pixel-diff: zero frames compared; nothing was "
              "actually verified", file=sys.stderr)
    if bad and args.fail_on_diff:
        print(f"::error::pixel-diff: {bad} image(s) changed/missing/"
              f"new/mismatched or no evidence (baseline manifest: "
              f"{manifest_status})", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
