#!/usr/bin/env python3
"""Planted-fixture tests for check_doc_counts.py.

Run: python3 scripts/qa/test_check_doc_counts.py
"""

import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import check_doc_counts as cdc  # noqa: E402

NUM = cdc.NUM


def check(name, condition):
    if not condition:
        raise AssertionError(name)
    print(f"ok: {name}")


def write(root, rel, text):
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)
    return path


def build_tree(root):
    """Fake repo: JVM 3, instrumentation 2, headline 3, testTag
    sites 3 (2 static + 1 template), fieldTestTag 1, distinct
    definitions 3, tag refs 2/2/2, unreferenced 1, strings
    3 + 1 plurals = 4 entries per locale, 2 pixel baselines."""
    write(root, "settings.gradle.kts",
          'include(":app")\ninclude(":core:designsystem")\n'
          'include(":feature:home")\n')
    write(root, "app/src/main/Main.kt",
          'fun S() { KnowlyButton(text = "x", onClick = {})\n'
          '  Box(Modifier.testTag("used"))\n'
          '  Box(Modifier.testTag("dead"))\n'
          '  Field(fieldTestTag = "email")\n'
          '  val s by flow.collectAsStateWithLifecycle() }\n')
    write(root, "feature/home/src/main/Home.kt",
          'fun S() { KnowlyChip(label = "a", onClick = {})\n'
          '  KnowlyChip(label = "b", onClick = {})\n'
          '  Box(Modifier.testTag("row-$id")) }\n')
    write(root, "core/designsystem/src/main/Ds.kt",
          'fun S() { KnowlyButton(text = "ds", onClick = {}) }\n')
    write(root, "app/src/test/T.kt", "@Test fun a() {}\n@Test fun b() {}\n")
    write(root, "feature/home/src/test/H.kt", "@Test fun c() {}\n")
    write(root, "app/src/androidTest/A.kt",
          '@Test fun a() { onNodeWithTag("used") }\n'
          '@Test fun b() { typeInto("email", "x") }\n')
    app_strings = ('<resources><string name="a">A</string>'
                   '<string name="b">B</string>'
                   '<plurals name="c"><item quantity="one">1</item>'
                   '<item quantity="other">n</item></plurals></resources>')
    write(root, "app/src/main/res/values/strings.xml", app_strings)
    write(root, "app/src/main/res/values-fil/strings.xml", app_strings)
    home_strings = '<resources><string name="d">D</string></resources>'
    write(root, "feature/home/src/main/res/values/strings.xml",
          home_strings)
    write(root, "feature/home/src/main/res/values-fil/strings.xml",
          home_strings)
    write(root, "qa-baselines/screenshots/one.png", "x")
    write(root, "qa-baselines/screenshots/two.png", "x")


README_OK = ("built, with 3 JVM unit `@Test`s in 2 files across all 3\n"
             "> modules and 2 instrumentation `@Test`s in 1 files across\n"
             "> 1 modules wired into CI.\n")
PROOF_OK = ("**3 interactive-control call sites** in shipped modules. "
            "testTags: 3 `.testTag(` call sites across 2 modules "
            "(2 static literals, 1 string templates, 0 non-literal "
            "expressions), plus 1 `fieldTestTag` literals "
            "(1 static + 0 template). 3 distinct static definition "
            "literals (2 `.testTag` + 1 `fieldTestTag`, no overlap). "
            "The remaining 1 defined static tags are never selected "
            "by literal; CI ratchets the count at 1 "
            "(`--max-unreferenced=1`). Baseline dir holds the 2 PNGs.\n")
CHANGELOG_OK = ("# Changelog\n\n## [Unreleased]\n\n### Added\n"
                "- Latest wave. JVM tests 3; 2 instrumentation tests; "
                "3 shipped-UI control call sites; names the 1 "
                "unreferenced static testTags; 3 testTag call sites; "
                "4 string entries per locale.\n"
                "- Older wave, dated snapshot. JVM tests 1; "
                "1 instrumentation tests; 99 shipped-UI control call "
                "sites; names the 9 unreferenced static testTags; "
                "1 testTag call sites; 2 string entries per locale.\n\n"
                "## [0.1.0] - 2026-01-01\n\n"
                "- Historical release. JVM tests 1; "
                "1 instrumentation tests.\n")


def fixture_claims():
    """Representative registry slice, same anchors as the real one."""
    claims = [c for c in cdc.STATIC_CLAIMS
              if c.file in (cdc.README, cdc.CHANGELOG)
              or (c.file == cdc.PROOF and c.label in ("headline control sites", "testTag sites",
                             "testTag modules", "testTag static literals",
                             "testTag string templates",
                             "testTag non-literal",
                             "fieldTestTag literals", "fieldTestTag static",
                             "fieldTestTag template",
                             "distinct definition literals",
                             "distinct static .testTag literals",
                             "distinct static fieldTestTag literals",
                             "unreferenced static tags",
                             "unreferenced ratchet",
                             "unreferenced ratchet flag",
                             "pixel baseline PNGs"))]
    claims += cdc._per_locale(
        cdc.A11Y, "string entries per locale",
        rf"plurals = {NUM} entries per locale",
        "strings_entries:{locale}")
    return claims


def statuses(results):
    return {(r["file"], r["label"]): r["status"] for r in results}


def main():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        build_tree(root)
        counts = cdc.recount(root)
        check("recount: JVM/instrumentation totals, files, modules",
              (counts["jvm_tests_total"], counts["jvm_test_files"],
               counts["instr_tests_total"], counts["instr_test_files"],
               counts["instr_modules"], counts["modules_total"])
              == (3, 2, 2, 1, 1, 3))
        check("recount: per-module tests",
              counts["jvm_tests::app"] == 2
              and counts["jvm_tests::feature:home"] == 1
              and counts["instr_tests::app"] == 2
              and counts["instr_file:A"] == 2)
        check("recount: headline excludes design system",
              counts["control_headline"] == 3
              and counts["control_headline::core:designsystem"] == 1
              and counts["control_detail:KnowlyChip"] == 2)
        check("recount: testTag split, distinct, refs, unreferenced",
              (counts["testtag_sites"], counts["testtag_static"],
               counts["testtag_template"], counts["testtag_nonliteral"],
               counts["field_testtag_literals"],
               counts["tag_definition_distinct"], counts["tag_ref_sites"],
               counts["tag_ref_matching"], counts["tag_unreferenced"],
               counts["testtag_modules"]) == (3, 2, 1, 0, 1, 3, 2, 2, 1, 2))
        check("recount: strings EN and FIL",
              all(counts[f"strings_entries:{loc}"] == 4
                  and counts[f"strings:{loc}"] == 3
                  and counts[f"plurals:{loc}"] == 1
                  and counts[f"strings_unique_keys:{loc}"] == 4
                  and counts[f"strings_entries:{loc}::app"] == 3
                  for loc in ("en", "fil")))
        check("recount: flow collection + pixel baselines",
              counts["collect_lifecycle_sites"] == 1
              and counts["collect_plain_sites"] == 0
              and counts["pixel_baseline_pngs"] == 2)

        write(root, "README.md", README_OK)
        write(root, "docs/QA-CONTROL-PROOF.md", PROOF_OK)
        write(root, "CHANGELOG.md", CHANGELOG_OK)
        write(root, "docs/ACCESSIBILITY.md",
              "- 3 strings + 1 plurals = 4 entries per locale\n")
        claims = fixture_claims()
        results = cdc.check(root, claims)
        check("pass: every planted claim matches its recount",
              all(r["status"] == "ok" for r in results))
        check("historical changelog entries are not checked "
              "(older Unreleased bullet + versioned section both wrong)",
              all(r["status"] == "ok" for r in results
                  if r["file"] == cdc.CHANGELOG))

        # CLI exit 0 on the passing fixture (registry swapped in).
        saved_static, saved_dynamic = cdc.STATIC_CLAIMS, cdc.dynamic_claims
        cdc.STATIC_CLAIMS = claims
        cdc.dynamic_claims = lambda counts: []
        try:
            check("CLI exits 0 when claims pass",
                  cdc.main([str(root), "--failures-only"]) == 0)
            write(root, "README.md",
                  README_OK.replace("with 3 JVM", "with 4 JVM"))
            check("CLI exits 1 on a mismatch",
                  cdc.main([str(root), "--failures-only"]) == 1)
        finally:
            cdc.STATIC_CLAIMS, cdc.dynamic_claims = \
                saved_static, saved_dynamic
        result = statuses(cdc.check(root, claims))
        check("mismatch: stale number fails, neighbours still pass",
              result[(cdc.README, "JVM @Tests")] == "mismatch"
              and result[(cdc.README, "instrumentation @Tests")] == "ok")

        write(root, "README.md",
              README_OK.replace("with 3 JVM unit `@Test`s",
                                "with many JVM unit tests"))
        result = statuses(cdc.check(root, claims))
        check("missing pattern: reworded/deleted claim fails",
              result[(cdc.README, "JVM @Tests")] == "missing")

        write(root, "README.md", README_OK + README_OK)
        result = statuses(cdc.check(root, claims))
        check("ambiguous pattern: duplicated claim fails",
              result[(cdc.README, "JVM @Tests")] == "ambiguous")
        write(root, "README.md", README_OK)

        # EN/FIL parity break: FIL loses an entry, doc unchanged.
        write(root, "feature/home/src/main/res/values-fil/strings.xml",
              "<resources></resources>")
        result = statuses(cdc.check(root, claims))
        check("per-locale claim: FIL break fails, EN still passes",
              result[(cdc.A11Y, "string entries per locale (FIL)")]
              == "mismatch"
              and result[(cdc.A11Y, "string entries per locale (EN)")]
              == "ok")
        build_tree(root)  # restore strings

        # Empty Unreleased (just released): changelog claims skip.
        write(root, "CHANGELOG.md",
              "# Changelog\n\n## [Unreleased]\n\n"
              "## [0.1.0] - 2026-01-01\n\n- JVM tests 1.\n")
        result = statuses(cdc.check(root, claims))
        check("empty Unreleased: changelog claims skipped, not failed",
              all(s == "skipped" for (f, _), s in result.items()
                  if f == cdc.CHANGELOG))
        write(root, "CHANGELOG.md", CHANGELOG_OK)

    # Registry sanity: anchors compile, carry group n, surveyed files.
    surveyed = {cdc.README, cdc.CHANGELOG, cdc.PROOF, cdc.WAVE3,
                cdc.PARITY, cdc.RELEASING, cdc.A11Y, cdc.PERF, cdc.EXAMS}
    check("registry: every static claim is well-formed",
          all(c.file in surveyed and "n" in c.regex.groupindex
              for c in cdc.STATIC_CLAIMS))
    labels = [(c.file, c.label) for c in cdc.STATIC_CLAIMS]
    check("registry: no duplicate (file, label) claims",
          len(labels) == len(set(labels)))
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        build_tree(root)
        counts = cdc.recount(root)
        dynamic = cdc.dynamic_claims(counts)
        check("dynamic per-module claims key into the recount",
              dynamic and all(c.key in counts for c in dynamic))
    print("all check_doc_counts tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
