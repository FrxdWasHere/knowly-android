#!/usr/bin/env python3
"""Planted-fixture tests for check_variant_coverage.py.

Proves the ratchet passes on the full variant set, fails naming
the frame when any dark/Potato/Filipino/200% frame is dropped,
ignores crawl sequence numbers, never lets an *-unverified.png
diagnostic satisfy coverage, classifies the dark paper-light
proofs as dark (not light), reports light-only surfaces as gaps
without failing, and keeps the pending Login captures
report-only until a pending PNG
lands -- then fails until it is promoted into the ratchet. Run in CI before the checker itself so a
broken ratchet cannot silently pass everything.
"""

import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import check_variant_coverage as vc

FAILURES = []


def check(name, condition, detail=""):
    if condition:
        print(f"ok   {name}")
    else:
        print(f"FAIL {name} {detail}")
        FAILURES.append(name)


def make_frames(root, stems, start=101):
    root.mkdir(parents=True, exist_ok=True)
    for i, stem in enumerate(stems):
        (root / f"{start + i}-{stem}.png").write_bytes(b"not-a-png")
    return root


def all_required():
    return [stem for variant in vc.RATCHET_VARIANTS
            for stem in vc.REQUIRED_VARIANT_FRAMES[variant]]


def main():
    # Classification / surface normalisation units.
    check("paper-light proof is dark",
          vc.classify("print-dark-paper-light") == "dark")
    check("paper-light surface is print",
          vc.surface("print-preview-dark-paper-light")
          == "print-preview")
    check("filipino-top surface is more",
          vc.surface("more-filipino-top") == "more")
    check("200pct classified", vc.classify("home-200pct") == "200pct")
    check("unsuffixed is default", vc.classify("home") == "default")
    check("sequence prefix stripped",
          vc.frame_stem("165-library-200pct.png") == "library-200pct")

    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        light = ["home-light", "review-light", "more-light",
                 "library-light", "print-light",
                 "print-preview-light", "social-gated-light"]

        full = make_frames(tmp / "full", light + all_required())
        result = vc.check_variant_coverage(full)
        check("full set passes", result["status"] == "ok",
              str(result["errors"]))
        check("counts per variant",
              result["counts"]["dark"] == 13
              and result["counts"]["potato"] == 9
              and result["counts"]["filipino"] == 9
              and result["counts"]["200pct"] == 10,
              str(result["counts"]))
        check("review is a dark gap, home is not",
              "review" in result["gaps"]["dark"]
              and "home" not in result["gaps"]["dark"],
              str(result["gaps"]["dark"]))
        check("print surfaces not dark gaps",
              "print" not in result["gaps"]["dark"]
              and "print-preview" not in result["gaps"]["dark"])
        check("more not a filipino gap",
              "more" not in result["gaps"]["filipino"])
        # Pending captures: Login x 4 variants (Reader, Create,
        # Notebooks, Exams, Exam Paper and Study Systems were
        # promoted into the ratchet from the 12b9808 crawl),
        # report-only while absent, excluded from the known-gaps
        # list, and disjoint from the ratchet they will join on
        # promotion.
        check("pending counts per variant",
              all(len(result["pending"][v]) == 1
                  for v in vc.RATCHET_VARIANTS),
              str(result["pending"]))
        check("pending surface is login only",
              {vc.surface(f) for f in
               vc.PENDING_VARIANT_FRAMES["dark"]}
              == {"login"})
        check("promoted surfaces are ratcheted in every variant",
              all(f"{surface}-{v}"
                  in vc.REQUIRED_VARIANT_FRAMES[v]
                  for v in vc.RATCHET_VARIANTS
                  for surface in ("reader", "create", "notebooks",
                                  "exams", "exam-paper",
                                  "study-systems")))
        check("pending disjoint from ratchet",
              all(not set(vc.PENDING_VARIANT_FRAMES[v])
                  & set(vc.REQUIRED_VARIANT_FRAMES[v])
                  for v in vc.RATCHET_VARIANTS))
        check("pending classify as their variant",
              all(vc.classify(f) == v
                  for v in vc.RATCHET_VARIANTS
                  for f in vc.PENDING_VARIANT_FRAMES[v]))
        check("eventual ratchet totals",
              {v: len(vc.REQUIRED_VARIANT_FRAMES[v])
               + len(vc.PENDING_VARIANT_FRAMES[v])
               for v in vc.RATCHET_VARIANTS}
              == {"dark": 14, "potato": 10, "filipino": 10,
                  "200pct": 11})
        light_pending = make_frames(
            tmp / "pending-gaps",
            light + ["reader-light", "login-light"]
            + all_required())
        result = vc.check_variant_coverage(light_pending)
        check("pending surface not a known gap, still passes",
              result["status"] == "ok"
              and "reader" not in result["gaps"]["dark"]
              and "login" not in result["gaps"]["dark"]
              and "login-dark" in result["pending"]["dark"],
              str(result["gaps"]["dark"]))
        # A pending PNG landing unratcheted fails, naming the
        # promotion; the same frame promoted (simulated by the
        # extra-frame case below with a non-pending name) passes.
        for landed in ("login-dark", "login-filipino",
                       "login-200pct"):
            case = make_frames(tmp / f"landed-{landed}",
                               light + all_required() + [landed])
            result = vc.check_variant_coverage(case)
            check(f"landed pending {landed} demands promotion",
                  result["status"] == "fail"
                  and result["pending_present"] == [landed]
                  and any(landed in e and "promote" in e
                          for e in result["errors"]),
                  str(result["errors"]))

        # Dropping any single ratcheted frame fails, naming it.
        for dropped in ("home-potato", "more-filipino",
                        "library-200pct", "social-gated-dark",
                        "reader-dark", "create-potato",
                        "notebooks-filipino", "exams-200pct",
                        "exam-paper-dark",
                        "study-systems-filipino"):
            stems = [s for s in light + all_required() if s != dropped]
            case = make_frames(tmp / f"drop-{dropped}", stems)
            result = vc.check_variant_coverage(case)
            check(f"dropping {dropped} fails naming it",
                  result["status"] == "fail"
                  and any(dropped in e for e in result["errors"]),
                  str(result["errors"]))

        # Renumbering the whole crawl still passes.
        renumbered = make_frames(tmp / "renumbered",
                                 light + all_required(), start=500)
        check("renumbered set passes",
              vc.check_variant_coverage(renumbered)["status"] == "ok")

        # An unverified diagnostic never satisfies coverage.
        stems = [s for s in light + all_required()
                 if s != "home-dark"] + ["home-dark-unverified"]
        case = make_frames(tmp / "unverified", stems)
        result = vc.check_variant_coverage(case)
        check("unverified does not satisfy ratchet",
              result["status"] == "fail"
              and any("home-dark" in e for e in result["errors"]),
              str(result["errors"]))

        # Extra variant frames are welcome (ratchet is a floor).
        case = make_frames(tmp / "extra",
                           light + all_required() + ["review-dark"])
        result = vc.check_variant_coverage(case)
        check("extra variant frame passes and closes its gap",
              result["status"] == "ok"
              and "review" not in result["gaps"]["dark"],
              str(result["errors"]))

        # Missing / empty dirs fail rather than passing vacuously.
        check("missing dir fails",
              vc.check_variant_coverage(tmp / "nope")["status"]
              == "fail")
        empty = tmp / "empty"
        empty.mkdir()
        check("empty dir fails",
              vc.check_variant_coverage(empty)["status"] == "fail")

        # CLI exit codes.
        script = Path(__file__).parent / "check_variant_coverage.py"
        ok = subprocess.run([sys.executable, str(script), str(full)],
                            capture_output=True, text=True)
        check("CLI exit 0 on full set", ok.returncode == 0,
              ok.stderr)
        bad = subprocess.run(
            [sys.executable, str(script), str(tmp / "drop-home-potato")],
            capture_output=True, text=True)
        check("CLI exit 1 naming dropped frame",
              bad.returncode == 1 and "home-potato" in bad.stderr,
              bad.stderr)

    # The committed baseline set itself must satisfy the ratchet.
    repo = Path(__file__).resolve().parents[2]
    committed = repo / "qa-baselines" / "screenshots"
    if committed.is_dir():
        result = vc.check_variant_coverage(committed)
        check("committed baselines pass ratchet",
              result["status"] == "ok", str(result["errors"]))

    if FAILURES:
        print(f"{len(FAILURES)} failure(s): {', '.join(FAILURES)}")
        return 1
    print("all variant-coverage tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
