#!/usr/bin/env python3
"""Doc-count checker: recount source, verify the numbers docs claim.

Counts quoted in the docs (JVM/instrumentation `@Test`s, testTag
sites, EN/FIL string entries, static control sites) were hand-
recounted each wave and drifted — README said 1,231 JVM tests while
the QA docs said 1,245, and nobody noticed until a manual audit.
This checker recounts from source and verifies every registered
claim, so a wave that changes a count fails CI until the docs that
quote it are updated in the same wave.

Design: an explicit claim registry, not fuzzy number scraping.
Each claim is (file, label, regex with one named group `n`, recount
key). The regex anchors on the claim's surrounding words, so
historical numbers elsewhere in the same file (dated audits,
superseded totals, the Wave 3 record paragraph) are never matched
and cannot false-fail. A registered pattern that matches nothing
is a FAILURE (the claim was moved, reworded, or deleted silently —
update the doc or the registry deliberately), and a pattern that
matches more than once is a failure too (ambiguous anchor; tighten
it). Whitespace is collapsed before matching, so line wrapping in
the Markdown does not matter; wording does.

CHANGELOG.md is scoped: only the `## [Unreleased]` section is
searched, and within it only the FIRST (most recent) statement of
each count is checked — older Unreleased bullets are dated
snapshots of earlier waves and versioned sections are history.
If Unreleased has no bullets (just released), changelog claims are
skipped rather than failing on an empty section.

Recount definitions (the same methods the docs state):
- JVM/instrumentation tests: `@Test\\b` occurrences in `.kt`/`.java`
  under each module's `src/test` / `src/androidTest` (module list
  from settings.gradle.kts; identical to
  check_instrumentation_coverage.py for instrumentation). Test
  "files" = source files in the source set, whether or not each
  holds an `@Test`. Instrumentation "modules" = modules with at
  least one androidTest `@Test`.
- Strings: `<string>` + `<plurals>` entries (by `name`) in
  `src/main/res/values/strings*.xml` (EN) and
  `values-fil/strings*.xml` (FIL), per module and total, plus
  unique-key and file counts per locale. "Per locale" claims are
  registered twice, once against EN and once against FIL, so a
  parity break fails even if one locale still matches the doc.
- Controls/testTags: imported from the sibling control_inventory.py
  (`collect(root)`), so the headline, per-module, per-kind,
  cross-check, testTag-site/static/template/non-literal,
  fieldTestTag, distinct-literal, tag-reference and unreferenced
  numbers here are exactly that tool's numbers, never a second
  implementation that can drift from it.
- `collectAsStateWithLifecycle` / plain `collectAsState` call
  sites in `src/main` (PERFORMANCE.md), and committed pixel
  baselines (`qa-baselines/screenshots/*.png`, QA-CONTROL-PROOF.md).

Per-module claims (QA-WAVE3 table rows, per-module lists) are
generated from the modules the recount actually finds, so adding
a module (or a module gaining its first androidTest/testTag/string
entries) fails until the doc tables gain the row. A module that
drops to zero leaves a stale row the totals still catch.

Not registered, deliberately: parity percentages and other
judgement estimates, contrast ratios / dp / version pins / dates
(not source counts), the 92 tracked rows in QA-CONTROL-PROOF.md
(plan-side matrix, not in this repo), question-type totals (enum
semantics, not a count this checker recounts), and every dated or
superseded figure. Adding a claim = one registry line below plus,
for a new recount, one key in recount().

Usage: python3 scripts/qa/check_doc_counts.py [repo-root]
           [--failures-only] [--json]
Exit 0 = every claim matches its recount, 1 = mismatch / missing
pattern / ambiguous pattern (table printed either way).
"""

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import control_inventory  # noqa: E402  (sibling; see docstring)

INCLUDE = re.compile(r'include\(\s*"(:[^"]+)"\s*\)')
TEST_ANNOTATION = re.compile(r"@Test\b")
SOURCE_SUFFIXES = (".kt", ".java")
NUM = r"(?P<n>[\d,]+)"


def _module_dir(root, module):
    return root.joinpath(*module.lstrip(":").split(":"))


def _sources(directory):
    if not directory.is_dir():
        return []
    return sorted(p for p in directory.rglob("*")
                  if p.is_file() and p.suffix in SOURCE_SUFFIXES)


def _count_tests(files):
    return sum(len(TEST_ANNOTATION.findall(
        p.read_text(encoding="utf-8", errors="replace"))) for p in files)


def recount(root):
    """Flat {recount_key: int} recounted from source under root."""
    root = Path(root)
    modules = INCLUDE.findall(
        (root / "settings.gradle.kts").read_text(encoding="utf-8"))
    counts = {"modules_total": len(modules)}

    for kind, prefix in (("test", "jvm"), ("androidTest", "instr")):
        total = files_total = modules_with = 0
        for module in modules:
            files = _sources(_module_dir(root, module) / "src" / kind)
            n = _count_tests(files)
            counts[f"{prefix}_tests:{module}"] = n
            total += n
            files_total += len(files)
            modules_with += bool(n)
            if kind == "androidTest":
                for path in files:
                    counts[f"instr_file:{path.stem}"] = _count_tests([path])
        counts[f"{prefix}_tests_total"] = total
        counts[f"{prefix}_test_files"] = files_total
        counts[f"{prefix}_modules"] = modules_with

    for locale, values_dir in (("en", "values"), ("fil", "values-fil")):
        strings = plurals = files_total = modules_with = 0
        keys = []
        for module in modules:
            res = _module_dir(root, module) / "src/main/res" / values_dir
            files = sorted(res.glob("strings*.xml")) if res.is_dir() else []
            module_entries = 0
            for path in files:
                for entry in ET.parse(path).getroot():
                    if entry.tag in ("string", "plurals"):
                        keys.append(entry.get("name"))
                        module_entries += 1
                        if entry.tag == "string":
                            strings += 1
                        else:
                            plurals += 1
            counts[f"strings_entries:{locale}:{module}"] = module_entries
            files_total += len(files)
            modules_with += bool(module_entries)
        counts[f"strings:{locale}"] = strings
        counts[f"plurals:{locale}"] = plurals
        counts[f"strings_entries:{locale}"] = strings + plurals
        counts[f"strings_unique_keys:{locale}"] = len(set(keys))
        counts[f"strings_files:{locale}"] = files_total
        counts[f"strings_modules:{locale}"] = modules_with

    inv = control_inventory.collect(root)
    shipped = inv["shipped_totals"]
    counts["control_headline"] = shipped["headline"]
    counts["control_ds_primitives"] = shipped["ds_primitives"]
    counts["control_material"] = shipped["material"]
    counts["control_modifier_clickables"] = shipped["modifier_clickables"]
    counts["control_cards_clickable"] = shipped["cards_clickable"]
    counts["control_cards_total"] = shipped["cards"]
    counts["control_composites"] = shipped["composites"]
    for label, key in (("onClick=", "control_onclick_sites"),
                       ("onValueChange=", "control_onvaluechange_sites"),
                       ("onCheckedChange=", "control_oncheckedchange_sites"),
                       ("semantics", "control_semantics_blocks"),
                       ("roles", "control_role_sites")):
        counts[key] = shipped[label]
    for module, module_counts in inv["modules"].items():
        counts[f"control_headline:{module}"] = module_counts["headline"]
        counts[f"control_onclick_sites:{module}"] = module_counts["onClick="]
        counts[f"testtag_sites:{module}"] = module_counts["testtag_sites"]
    for name, n in inv["detail_shipped"].items():
        counts[f"control_detail:{name}"] = n
    all_tags = {key: sum(c.get(key, 0) for c in inv["modules"].values())
                for key in ("testtag_sites", "testtag_static",
                            "testtag_template", "testtag_nonliteral",
                            "field_testtag_literals",
                            "field_testtag_static",
                            "field_testtag_template")}
    counts.update(all_tags)
    counts["testtag_modules"] = sum(
        bool(c.get("testtag_sites")) for c in inv["modules"].values())
    counts["testtag_distinct_static"] = len(inv["static_tag_literals"])
    counts["field_testtag_distinct_static"] = len(inv["field_tag_literals"])
    counts["tag_definition_distinct"] = \
        inv["definition_tag_literals_distinct"]
    counts["tag_ref_sites"] = inv["androidtest_tag_ref_sites"]
    counts["tag_ref_distinct"] = inv["androidtest_tag_refs_distinct"]
    counts["tag_ref_matching"] = \
        inv["androidtest_tag_refs_matching_definition"]
    counts["tag_ref_unmatched_distinct"] = (
        counts["tag_ref_distinct"] - counts["tag_ref_matching"])
    counts["tag_unreferenced"] = len(inv["unreferenced_tag_literals"])

    for label, pattern in (
            ("collect_lifecycle",
             re.compile(r"\bcollectAsStateWithLifecycle\s*\(")),
            ("collect_plain", re.compile(r"\bcollectAsState\s*\("))):
        sites = files_with = 0
        for module in modules:
            for path in _sources(_module_dir(root, module) / "src/main"):
                n = len(pattern.findall(path.read_text(
                    encoding="utf-8", errors="replace")))
                sites += n
                files_with += bool(n)
        counts[f"{label}_sites"] = sites
        counts[f"{label}_files"] = files_with

    baselines = root / "qa-baselines" / "screenshots"
    counts["pixel_baseline_pngs"] = (
        len(list(baselines.glob("*.png"))) if baselines.is_dir() else 0)
    counts["_modules"] = modules
    return counts


# ---------------------------------------------------------------- claims

class Claim:
    """One doc claim: regex group `n` in `file` must equal recount[key].

    scope "all": pattern must match exactly once in the file.
    scope "changelog": first match in the Unreleased section only
    (see module docstring); skipped if Unreleased has no bullets.
    """

    def __init__(self, file, label, pattern, key, scope="all"):
        self.file, self.label, self.pattern = file, label, pattern
        self.key, self.scope = key, scope
        self.regex = re.compile(pattern)


def _per_locale(file, label, pattern, key_template, scope="all"):
    """A 'per locale' claim checked against EN and FIL separately."""
    return [Claim(file, f"{label} (EN)", pattern,
                  key_template.format(locale="en"), scope=scope),
            Claim(file, f"{label} (FIL)", pattern,
                  key_template.format(locale="fil"), scope=scope)]


README = "README.md"
CHANGELOG = "CHANGELOG.md"
PROOF = "docs/QA-CONTROL-PROOF.md"
WAVE3 = "docs/QA-WAVE3-CLICK-EVERY-BUTTON.md"
PARITY = "docs/WEB-PARITY.md"
RELEASING = "docs/RELEASING.md"
A11Y = "docs/ACCESSIBILITY.md"
PERF = "docs/PERFORMANCE.md"
EXAMS = "docs/PROPER-EXAMS-ANDROID.md"

STATIC_CLAIMS = [
    # README status block
    Claim(README, "JVM @Tests", rf"with {NUM} JVM unit `@Test`s",
          "jvm_tests_total"),
    Claim(README, "JVM test files",
          rf"JVM unit `@Test`s in {NUM} files", "jvm_test_files"),
    Claim(README, "modules", rf"across all {NUM} (?:> )?modules and",
          "modules_total"),
    Claim(README, "instrumentation @Tests",
          rf"and {NUM} instrumentation `@Test`s in", "instr_tests_total"),
    Claim(README, "instrumentation test files",
          rf"instrumentation `@Test`s in {NUM} files across",
          "instr_test_files"),
    Claim(README, "instrumentation modules",
          rf"files across (?:> )?{NUM} modules wired into CI", "instr_modules"),
    # CHANGELOG: most recent statement of each count in Unreleased
    Claim(CHANGELOG, "JVM tests (latest Unreleased statement)",
          rf"JVM tests {NUM}", "jvm_tests_total", scope="changelog"),
    Claim(CHANGELOG, "instrumentation tests (latest Unreleased)",
          rf"{NUM} instrumentation tests", "instr_tests_total",
          scope="changelog"),
    Claim(CHANGELOG, "control sites (latest Unreleased)",
          rf"{NUM} shipped-UI control call sites", "control_headline",
          scope="changelog"),
    Claim(CHANGELOG, "unreferenced testTags (latest Unreleased)",
          rf"names the {NUM} unreferenced static testTags",
          "tag_unreferenced", scope="changelog"),
    Claim(CHANGELOG, "testTag sites (latest Unreleased)",
          rf"{NUM} testTag call sites", "testtag_sites",
          scope="changelog"),
    *_per_locale(CHANGELOG, "string entries per locale (latest "
                 "Unreleased)", rf"{NUM} string entries per locale",
                 "strings_entries:{locale}", scope="changelog"),
    # QA-CONTROL-PROOF: static control recount
    Claim(PROOF, "headline control sites",
          rf"\*\*{NUM} interactive-control call sites\*\*",
          "control_headline"),
    Claim(PROOF, "headline repeat (implemented-in-code)",
          rf"The {NUM} static sites above", "control_headline"),
    Claim(PROOF, "design-system primitives",
          rf"= {NUM} design-system primitives", "control_ds_primitives"),
    Claim(PROOF, "direct Material controls",
          rf"\+ {NUM} direct Material controls", "control_material"),
    Claim(PROOF, "modifier clickables",
          rf"\+ {NUM} modifier clickables", "control_modifier_clickables"),
    Claim(PROOF, "clickable KnowlyCard",
          rf"\+ {NUM} `KnowlyCard\(onClick = …\)` of",
          "control_cards_clickable"),
    Claim(PROOF, "KnowlyCard total", rf"of {NUM} cards\.",
          "control_cards_total"),
    Claim(PROOF, "composite containers",
          rf"Excluded from the headline: {NUM} composite containers",
          "control_composites"),
    Claim(PROOF, "design-system sites excluded",
          rf"all {NUM} `:core:designsystem` sites",
          "control_headline::core:designsystem"),
    Claim(PROOF, "onClick= sites", rf"{NUM} `onClick =`,",
          "control_onclick_sites"),
    Claim(PROOF, "onValueChange= sites", rf"{NUM} `onValueChange =`,",
          "control_onvaluechange_sites"),
    Claim(PROOF, "onCheckedChange= sites",
          rf"{NUM} `onCheckedChange =`,", "control_oncheckedchange_sites"),
    Claim(PROOF, ".semantics blocks", rf"{NUM} `\.semantics` blocks",
          "control_semantics_blocks"),
    Claim(PROOF, "Role.* sites", rf"{NUM} `Role\.\*`",
          "control_role_sites"),
    Claim(PROOF, ":feature:create onClick= sites",
          rf"where {NUM} `onClick =` handler sites",
          "control_onclick_sites::feature:create"),
    Claim(PROOF, ":feature:create headline repeat",
          rf"vs {NUM} headline sites", "control_headline::feature:create"),
    # QA-CONTROL-PROOF: test counts
    Claim(PROOF, "instrumentation @Tests",
          rf"\*\*{NUM}\*\* androidTest `@Test`s in", "instr_tests_total"),
    Claim(PROOF, "instrumentation test files",
          rf"androidTest `@Test`s in {NUM} files across",
          "instr_test_files"),
    Claim(PROOF, "instrumentation modules",
          rf"files across {NUM} modules \(`:app`", "instr_modules"),
    Claim(PROOF, "JVM @Tests", rf"JVM unit tests: {NUM} `@Test`s across",
          "jvm_tests_total"),
    Claim(PROOF, "JVM test files",
          rf"`@Test`s across {NUM} files under `src/test`",
          "jvm_test_files"),
    Claim(PROOF, "modules", rf"spanning all {NUM} modules",
          "modules_total"),
    Claim(PROOF, "instrumentation per-module sum",
          rf"\(sum {NUM}\)", "instr_tests_total"),
    # QA-CONTROL-PROOF: testTags
    Claim(PROOF, "testTag sites",
          rf"testTags: {NUM} `\.testTag\(` call sites across",
          "testtag_sites"),
    Claim(PROOF, "testTag modules",
          rf"`\.testTag\(` call sites across {NUM} modules",
          "testtag_modules"),
    Claim(PROOF, "testTag static literals",
          rf"{NUM} static literals,", "testtag_static"),
    Claim(PROOF, "testTag string templates",
          rf"static literals, {NUM} string templates", "testtag_template"),
    Claim(PROOF, "testTag non-literal",
          rf"string templates, {NUM} non-literal", "testtag_nonliteral"),
    Claim(PROOF, "fieldTestTag literals",
          rf"plus {NUM} `fieldTestTag` literals \(", 
          "field_testtag_literals"),
    Claim(PROOF, "fieldTestTag static",
          rf"`fieldTestTag` literals \({NUM} static \+",
          "field_testtag_static"),
    Claim(PROOF, "fieldTestTag template",
          rf"static \+ {NUM} template\)", "field_testtag_template"),
    Claim(PROOF, "distinct definition literals",
          rf"{NUM} distinct static definition literals \(",
          "tag_definition_distinct"),
    Claim(PROOF, "distinct static .testTag literals",
          rf"definition literals \({NUM} `\.testTag`",
          "testtag_distinct_static"),
    Claim(PROOF, "distinct static fieldTestTag literals",
          rf"\+ {NUM} `fieldTestTag`, no overlap\)",
          "field_testtag_distinct_static"),
    Claim(PROOF, "androidTest tag-ref sites",
          rf"references tags by literal at {NUM} sites /", "tag_ref_sites"),
    Claim(PROOF, "androidTest tag-ref distinct",
          rf"sites / {NUM} distinct values", "tag_ref_distinct"),
    Claim(PROOF, "tag refs matching a definition",
          rf"{NUM} of which match a definition literal",
          "tag_ref_matching"),
    Claim(PROOF, "tag refs unmatched (template-expanded)",
          rf"the other {NUM} are template-expanded",
          "tag_ref_unmatched_distinct"),
    Claim(PROOF, "unreferenced static tags",
          rf"remaining {NUM} defined static tags are never selected",
          "tag_unreferenced"),
    Claim(PROOF, "unreferenced ratchet",
          rf"ratchets the count at {NUM}", "tag_unreferenced"),
    Claim(PROOF, "unreferenced ratchet flag",
          rf"--max-unreferenced={NUM}", "tag_unreferenced"),
    Claim(PROOF, "pixel baseline PNGs", rf"holds the {NUM} PNGs",
          "pixel_baseline_pngs"),
    # QA-WAVE3
    Claim(WAVE3, "instrumentation @Tests (gate line)",
          rf"check_instrumentation_coverage\.py`: {NUM} `@Test`s at the",
          "instr_tests_total"),
    Claim(WAVE3, "instrumentation @Tests (recount method)",
          rf"reports for instrumentation \({NUM}\)", "instr_tests_total"),
    Claim(WAVE3, "JVM @Tests (table total)",
          rf"\| \*\*Total\*\* \| \*\*{NUM}\*\* \|", "jvm_tests_total"),
    Claim(WAVE3, "instrumentation @Tests (table total)",
          rf"\| \*\*Total\*\* \| \*\*[\d,]+\*\* \| \*\*{NUM}\*\* \|",
          "instr_tests_total"),
    Claim(WAVE3, "instrumentation test files",
          rf"Instrumentation lives in {NUM} files across",
          "instr_test_files"),
    Claim(WAVE3, "instrumentation modules",
          rf"Instrumentation lives in [\d,]+ files across {NUM} modules\.",
          "instr_modules"),
    *_per_locale(WAVE3, "<string> entries",
                 rf"resources hold {NUM} `<string>` \+",
                 "strings:{locale}"),
    *_per_locale(WAVE3, "<plurals> entries",
                 rf"\+ {NUM} `<plurals>` =", "plurals:{locale}"),
    *_per_locale(WAVE3, "string entries per locale",
                 rf"= {NUM} entries per locale across",
                 "strings_entries:{locale}"),
    Claim(WAVE3, "string-entry modules",
          rf"entries per locale across {NUM} modules",
          "strings_modules:en"),
    Claim(WAVE3, "testTag sites",
          rf"`testTag\(` call sites in `src/main`: {NUM}", "testtag_sites"),
    # WEB-PARITY / RELEASING / PROPER-EXAMS test totals
    Claim(PARITY, "JVM @Tests", rf"{NUM} JVM `@Test`s and",
          "jvm_tests_total"),
    Claim(PARITY, "instrumentation @Tests",
          rf"{NUM} instrumentation `@Test`s across", "instr_tests_total"),
    Claim(PARITY, "instrumentation modules",
          rf"instrumentation `@Test`s across {NUM} androidTest modules",
          "instr_modules"),
    Claim(RELEASING, "instrumentation @Tests",
          rf"{NUM} instrumentation `@Test`s in source",
          "instr_tests_total"),
    Claim(EXAMS, "instrumentation @Tests",
          rf"; {NUM} androidTest tests total across", "instr_tests_total"),
    Claim(EXAMS, "instrumentation modules",
          rf"androidTest tests total across {NUM} modules\)",
          "instr_modules"),
    # ACCESSIBILITY localisation counts
    *_per_locale(A11Y, "strings", rf"{NUM} strings \+",
                 "strings:{locale}"),
    *_per_locale(A11Y, "plurals", rf"strings \+ {NUM} plurals =",
                 "plurals:{locale}"),
    *_per_locale(A11Y, "string entries per locale",
                 rf"plurals = {NUM} entries per locale",
                 "strings_entries:{locale}"),
    *_per_locale(A11Y, "unique string keys",
                 rf"\({NUM} unique keys;", "strings_unique_keys:{locale}"),
    *_per_locale(A11Y, "strings*.xml files per locale",
                 rf"across {NUM} `strings\*\.xml` files per locale",
                 "strings_files:{locale}"),
    # PERFORMANCE flow-collection counts
    Claim(PERF, "collectAsStateWithLifecycle sites",
          rf"\({NUM} `collectAsStateWithLifecycle` call sites in",
          "collect_lifecycle_sites"),
    Claim(PERF, "collectAsStateWithLifecycle files",
          rf"call sites in {NUM} main-source files",
          "collect_lifecycle_files"),
    Claim(PERF, "plain collectAsState sites",
          r"(?P<n>zero|[\d,]+) plain `collectAsState`",
          "collect_plain_sites"),
]

# Per-kind detail rows in QA-CONTROL-PROOF (shipped modules).
for _name in ("KnowlyChip", "KnowlyButton", "KnowlySecondaryButton",
              "KnowlyPrimaryButton", "KnowlyTextField", "KnowlyOptionRow",
              "KnowlyIconButton", "KnowlySwitch", "KnowlySearchField",
              "KnowlySlider", "KnowlySegmented",
              "KnowlyConfirmDialog", "KnowlyDialog", "LabelChipsRow",
              "LabelPickerDialog", "LabelFilterRow", "KnowlySheet",
              "KnowlyBottomBar"):
    STATIC_CLAIMS.append(Claim(
        PROOF, f"{_name} sites", rf"{_name} {NUM}",
        f"control_detail:{_name}"))
for _name in ("clickable", "selectable", "toggleable"):
    STATIC_CLAIMS.append(Claim(
        PROOF, f".{_name} sites", rf"`\.{_name}` {NUM}",
        f"control_detail:.{_name}"))

# Per-suite instrumentation counts in QA-WAVE3 (matrix + :app split).
for _suite in ("HomeQaTest", "ReaderQaTest", "CreateQaTest",
               "StudySystemsQaTest", "NotebooksQaTest", "PrintQaTest",
               "SocialQaTest", "SocialScreensTest", "LoginScreensTest"):
    STATIC_CLAIMS.append(Claim(
        WAVE3, f"{_suite} @Tests", rf"`{_suite}` \({NUM}[,)]",
        f"instr_file:{_suite}"))
for _suite in ("ShellNavigationTest", "KnowlyShellComposeTest",
               "OnboardingScreensTest", "BottomBarTest",
               "ToggleSemanticsTest"):
    STATIC_CLAIMS.append(Claim(
        WAVE3, f"{_suite} @Tests", rf"`{_suite}` {NUM}",
        f"instr_file:{_suite}"))


def dynamic_claims(counts):
    """Per-module claims generated from what the recount found."""
    claims = []
    for module in counts["_modules"]:
        claims.append(Claim(
            WAVE3, f"JVM @Tests {module}",
            rf"\| `{re.escape(module)}` \| {NUM} \|",
            f"jvm_tests:{module}"))
        if counts[f"instr_tests:{module}"]:
            claims.append(Claim(
                WAVE3, f"instrumentation @Tests {module}",
                rf"\| `{re.escape(module)}` \| [\d,]+ \| {NUM} \|",
                f"instr_tests:{module}"))
            claims.append(Claim(
                PROOF, f"instrumentation @Tests {module}",
                rf"Instrumentation by module:[^.]*?"
                rf"`{re.escape(module)}` {NUM}",
                f"instr_tests:{module}"))
        else:
            # Em-dash row: fails (missing pattern) once the module
            # gains instrumentation tests but the table is not updated.
            claims.append(Claim(
                WAVE3, f"instrumentation @Tests {module} (none)",
                rf"\| `{re.escape(module)}` \| [\d,]+ \| (?P<n>—) \|",
                f"instr_tests:{module}"))
        if counts[f"control_headline:{module}"] and (
                module == ":app" or module.startswith(":feature:")):
            claims.append(Claim(
                PROOF, f"headline control sites {module}",
                rf"Per module:[^.]*?`{re.escape(module)}` {NUM}",
                f"control_headline:{module}"))
        if counts[f"testtag_sites:{module}"]:
            claims.append(Claim(
                PROOF, f"testTag sites {module}",
                rf"control_inventory\.py`:[^.]*?"
                rf"`{re.escape(module)}` {NUM}",
                f"testtag_sites:{module}"))
            claims.append(Claim(
                WAVE3, f"testTag sites {module}",
                rf"`src/main`: [\d,]+ \([^)]*?"
                rf"`{re.escape(module)}` {NUM}",
                f"testtag_sites:{module}"))
        if counts[f"strings_entries:en:{module}"]:
            for locale in ("en", "fil"):
                claims.append(Claim(
                    WAVE3,
                    f"string entries {module} ({locale.upper()})",
                    rf"entries per locale across [\d,]+ modules "
                    rf"\([^)]*?`{re.escape(module)}` {NUM}",
                    f"strings_entries:{locale}:{module}"))
    return claims


# -------------------------------------------------------------- checking

def _unreleased_section(text):
    """(section text, has bullets) for CHANGELOG's Unreleased part."""
    match = re.search(r"^## \[Unreleased\]\s*$", text, re.MULTILINE)
    if not match:
        return None, False
    rest = text[match.end():]
    next_heading = re.search(r"^## ", rest, re.MULTILINE)
    section = rest[:next_heading.start()] if next_heading else rest
    return section, bool(re.search(r"^- ", section, re.MULTILINE))


def _parse_claimed(raw):
    return {"zero": 0, "—": 0}.get(raw, None) \
        if raw in ("zero", "—") else int(raw.replace(",", ""))


def check(root, claims=None):
    """Verify claims against a fresh recount. Returns result dicts:
    {file, label, key, claimed, actual, status, detail} with status
    ok / mismatch / missing / ambiguous / skipped."""
    root = Path(root)
    counts = recount(root)
    if claims is None:
        claims = STATIC_CLAIMS + dynamic_claims(counts)
    texts = {}
    results = []
    for claim in claims:
        result = {"file": claim.file, "label": claim.label,
                  "key": claim.key, "claimed": None,
                  "actual": counts.get(claim.key),
                  "status": None, "detail": ""}
        path = root / claim.file
        if claim.file not in texts:
            texts[claim.file] = (path.read_text(encoding="utf-8")
                                 if path.is_file() else None)
        text = texts[claim.file]
        if text is None:
            result.update(status="missing", detail="file not found")
            results.append(result)
            continue
        if claim.scope == "changelog":
            section, has_bullets = _unreleased_section(text)
            if section is None:
                result.update(status="missing",
                              detail="no ## [Unreleased] section")
                results.append(result)
                continue
            if not has_bullets:
                result.update(status="skipped",
                              detail="Unreleased empty (just released)")
                results.append(result)
                continue
            text = section
        collapsed = re.sub(r"\s+", " ", text)
        matches = list(claim.regex.finditer(collapsed))
        if not matches:
            result.update(status="missing",
                          detail=f"pattern not found: {claim.pattern}")
        elif claim.scope != "changelog" and len(matches) > 1:
            result.update(
                status="ambiguous",
                claimed=_parse_claimed(matches[0].group("n")),
                detail=f"pattern matches {len(matches)} times; "
                       "tighten the anchor")
        elif result["actual"] is None:
            result.update(status="missing",
                          detail=f"no recount key {claim.key!r}")
        else:
            # Changelog: first match is the most recent statement;
            # older bullets in the section are dated snapshots.
            result["claimed"] = _parse_claimed(matches[0].group("n"))
            result["status"] = ("ok" if result["claimed"] == result["actual"]
                                else "mismatch")
        results.append(result)
    return results


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Verify numeric claims in docs against a source "
                    "recount (see module docstring).")
    parser.add_argument("root", nargs="?",
                        default=str(Path(__file__).resolve().parents[2]),
                        help="repo root (default: this script's repo)")
    parser.add_argument("--failures-only", action="store_true",
                        help="print only failing claims")
    parser.add_argument("--json", action="store_true",
                        help="machine-readable results")
    args = parser.parse_args(argv)

    try:
        results = check(Path(args.root))
    except (OSError, ET.ParseError) as error:
        print(f"doc-count checker: cannot recount: {error}",
              file=sys.stderr)
        return 1
    failures = [r for r in results
                if r["status"] not in ("ok", "skipped")]
    if args.json:
        print(json.dumps({"claims": len(results),
                          "failures": len(failures),
                          "results": results}, indent=2))
    else:
        shown = failures if args.failures_only else results
        width = max((len(r["file"]) for r in shown), default=0)
        for r in shown:
            claimed = "?" if r["claimed"] is None else f"{r['claimed']:,}"
            actual = "?" if r["actual"] is None else f"{r['actual']:,}"
            line = (f"{r['status'].upper():9} {r['file']:<{width}}  "
                    f"{r['label']}: claimed {claimed}, actual {actual} "
                    f"[{r['key']}]")
            if r["detail"]:
                line += f" — {r['detail']}"
            print(line)
        print(f"doc-count checker: {len(results)} claims, "
              f"{len(results) - len(failures)} ok/skipped, "
              f"{len(failures)} failing")
        if failures:
            print("Update the doc claim (or the registry anchor if the "
                  "claim was deliberately reworded/removed); do not "
                  "edit the recount to match a stale doc.")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
