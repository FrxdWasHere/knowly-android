#!/usr/bin/env python3
"""Static interactive-control inventory for Knowly Android.

Counts interactive-control *call sites* in `src/main` Kotlin/Java
sources, per module and per file, so the QA docs can quote a control
total that is recounted from source instead of a stale hand-kept row
count. This is a static inventory, NOT proof any control works: a
call site is not a rendered control (one site inside a loop/list
renders many controls; a site behind a condition may render none;
a feature-local wrapper composable is counted once at its definition
body, not at each of its call sites), and nothing here taps anything.
UI-tested proof stays with the instrumentation suites and the CI
crawl (see docs/QA-CONTROL-PROOF.md).

Categories (call sites, definition sites excluded):

- design-system primitives: KnowlyButton / KnowlyPrimaryButton /
  KnowlySecondaryButton / KnowlyIconButton / KnowlyChip /
  KnowlySwitch / KnowlyTextField / KnowlySearchField / KnowlySlider /
  KnowlySegmented / KnowlyOptionRow / KnowlyDeckRow — each requires
  a handler, so each call site is one interactive control.
- Material controls used directly (Button family, IconButton, FABs,
  Switch/Checkbox/RadioButton, TextField family, Slider, chips,
  Tab/navigation items, DropdownMenuItem).
- modifier clickables: `.clickable` / `.combinedClickable` /
  `.selectable` / `.toggleable`.
- `KnowlyCard(onClick = ...)` — cards are containers by default, so
  only cards whose argument list carries a top-level `onClick =`
  count as controls (positional onClick would be missed; none of
  the current call sites use it, but the limit stands).
- composites (reported, NOT in the headline sum): KnowlyDialog /
  KnowlyConfirmDialog / KnowlySheet / KnowlyBottomBar /
  LabelChipsRow / LabelFilterRow / LabelPickerDialog — containers
  that render a variable number of controls inside.

Cross-checks (overlapping, never added to the headline):
`onClick =` / `onValueChange =` / `onCheckedChange =` argument
sites, `.semantics` blocks, `Role.*` semantics roles,
`detectTapGestures` sites, and `.testTag(` sites split into static
literals / string templates / non-literal expressions, plus how
many distinct static tag literals androidTest references by literal.
Tag references count every selector form the suites use, not just
`onNodeWithTag`/`onAllNodesWithTag`: `hasTestTag` and the local
helpers that take a tag as first argument (`clickTag`,
`assertTagEnabled`, `assertTagShown`, `typeInto`, `replaceInto`,
`topOf`) — counting only `onNodeWithTag` missed 155 of 287 reference
sites and could not name the unreferenced definition literals,
which are now listed (and ratcheted in CI via `--max-unreferenced`
so a new dead marker fails instead of accumulating silently).
`fieldTestTag` literals split static/template like `.testTag`.

Headline total = primitives + Material + modifier clickables +
clickable cards in shipped UI modules (`:app` + `:feature:*`).
`:core:designsystem` call sites are implementation/delegation
(e.g. KnowlyPrimaryButton delegating to KnowlyButton) plus the
not-shipped Gallery.kt component sheet, so they are tabulated but
excluded from the headline to avoid double-counting the same
control. Comments and string contents are blanked before matching
so copy text cannot fake a control; code inside a string template
`${...}` is blanked with the string and would be missed.

Usage: python3 scripts/qa/control_inventory.py [repo-root] [--json]
       [--files N]   (also list the N files with most control sites)
       [--max-unreferenced=N]
                     (exit 1 if unreferenced static tag literals
                      exceed N; CI ratchets this at the current count)
Exit 0 otherwise (inventory, not a gate).
"""

import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

INCLUDE = re.compile(r'include\(\s*"(:[^"]+)"\s*\)')
SOURCE_SUFFIXES = (".kt", ".java")

DS_PRIMITIVES = (
    "KnowlyButton", "KnowlyPrimaryButton", "KnowlySecondaryButton",
    "KnowlyIconButton", "KnowlyChip", "KnowlySwitch",
    "KnowlyTextField", "KnowlySearchField", "KnowlySlider",
    "KnowlySegmented", "KnowlyOptionRow", "KnowlyDeckRow",
)
MATERIAL = (
    "Button", "TextButton", "OutlinedButton", "ElevatedButton",
    "FilledTonalButton", "IconButton", "FloatingActionButton",
    "ExtendedFloatingActionButton", "SmallFloatingActionButton",
    "LargeFloatingActionButton", "Switch", "Checkbox", "RadioButton",
    "TriStateCheckbox", "TextField", "OutlinedTextField",
    "BasicTextField", "Slider", "RangeSlider", "FilterChip",
    "AssistChip", "SuggestionChip", "InputChip", "ElevatedFilterChip",
    "ElevatedAssistChip", "ElevatedSuggestionChip", "Tab",
    "NavigationBarItem", "NavigationRailItem", "NavigationDrawerItem",
    "DropdownMenuItem",
)
COMPOSITES = (
    "KnowlyDialog", "KnowlyConfirmDialog", "KnowlySheet",
    "KnowlyBottomBar", "LabelChipsRow", "LabelFilterRow",
    "LabelPickerDialog",
)
MODIFIER_CLICKABLES = ("clickable", "combinedClickable", "selectable",
                       "toggleable")


def _call_re(names):
    # Call site, not a definition (`fun Name(`) and not a longer name.
    return re.compile(
        r"(?<!fun )(?<!\w)(" + "|".join(names) + r")\s*\(")


DS_RE = _call_re(DS_PRIMITIVES)
MATERIAL_RE = _call_re(MATERIAL)
COMPOSITE_RE = _call_re(COMPOSITES)
CARD_RE = re.compile(r"(?<!fun )(?<!\w)KnowlyCard\s*([({])")
MODIFIER_RE = re.compile(
    r"\.(" + "|".join(MODIFIER_CLICKABLES) + r")\s*[({]")
HANDLER_RES = {
    "onClick=": re.compile(r"\bonClick\s*="),
    "onValueChange=": re.compile(r"\bonValueChange\s*="),
    "onCheckedChange=": re.compile(r"\bonCheckedChange\s*="),
}
SEMANTICS_RE = re.compile(r"\.semantics\s*[({]")
ROLE_RE = re.compile(r"\bRole\.(\w+)")
GESTURE_RE = re.compile(r"\bdetectTapGestures\s*[({]")
TESTTAG_SITE_RE = re.compile(r"\.testTag\s*\(")
TESTTAG_LITERAL_RE = re.compile(r'\.testTag\s*\(\s*"([^"]*)"')
FIELD_TAG_RE = re.compile(r'\bfieldTestTag\s*=\s*"([^"]*)"')
# Every literal tag-selector form in the androidTest suites: the
# Compose APIs plus local helpers whose first argument is a tag.
# (setLanguageTag is a locale, not a testTag — deliberately absent.)
TAG_REF_RE = re.compile(
    r"\b(?:on(?:AllNodes|Node)WithTag|hasTestTag|clickTag"
    r"|assertTagEnabled|assertTagShown|typeInto|replaceInto|topOf)"
    r'\s*\(\s*"([^"]*)"')


def blank_comments_and_strings(text):
    """Blank comments/string/char contents, preserving length+lines."""
    out = list(text)
    i, n = 0, len(text)

    def blank(start, end):
        for j in range(start, min(end, n)):
            if out[j] != "\n":
                out[j] = " "

    while i < n:
        pair = text[i:i + 2]
        if pair == "//":
            end = text.find("\n", i)
            end = n if end == -1 else end
            blank(i, end)
            i = end
        elif pair == "/*":
            depth, j = 1, i + 2
            while j < n and depth:
                if text[j:j + 2] == "/*":
                    depth += 1
                    j += 2
                elif text[j:j + 2] == "*/":
                    depth -= 1
                    j += 2
                else:
                    j += 1
            blank(i, j)
            i = j
        elif text[i:i + 3] == '"""':
            end = text.find('"""', i + 3)
            end = n if end == -1 else end + 3
            blank(i, end)
            i = end
        elif text[i] == '"':
            j = i + 1
            while j < n and text[j] not in '"\n':
                j += 2 if text[j] == "\\" else 1
            end = min(j + 1, n)
            blank(i, end)
            i = end
        elif text[i] == "'" and re.match(r"'(\\.|[^'\\\n])'", text[i:]):
            blank(i, i + (4 if text[i + 1] == "\\" else 3))
            i += 4 if text[i + 1] == "\\" else 3
        else:
            i += 1
    return "".join(out)


def _card_clickable_count(blanked):
    """KnowlyCard sites whose top-level args carry `onClick =`."""
    total = clickable = 0
    for match in CARD_RE.finditer(blanked):
        total += 1
        if match.group(1) == "{":  # trailing-lambda only: no args
            continue
        depth, j = 0, match.end() - 1  # at the opening paren
        segments, start = [], j + 1
        while j < len(blanked):
            char = blanked[j]
            if char in "([{":
                depth += 1
            elif char in ")]}":
                depth -= 1
                if depth == 0:
                    segments.append(blanked[start:j])
                    break
            elif char == "," and depth == 1:
                segments.append(blanked[start:j])
                start = j + 1
            j += 1
        if any(re.match(r"\s*onClick\s*=", seg) for seg in segments):
            clickable += 1
    return total, clickable


def inventory_file(text):
    blanked = blank_comments_and_strings(text)
    cards, cards_clickable = _card_clickable_count(blanked)
    counts = Counter()
    counts["ds_primitives"] = len(DS_RE.findall(blanked))
    counts["material"] = len(MATERIAL_RE.findall(blanked))
    counts["modifier_clickables"] = len(MODIFIER_RE.findall(blanked))
    counts["cards"] = cards
    counts["cards_clickable"] = cards_clickable
    counts["composites"] = len(COMPOSITE_RE.findall(blanked))
    counts["headline"] = (counts["ds_primitives"] + counts["material"]
                          + counts["modifier_clickables"]
                          + cards_clickable)
    for label, regex in HANDLER_RES.items():
        counts[label] = len(regex.findall(blanked))
    counts["semantics"] = len(SEMANTICS_RE.findall(blanked))
    counts["roles"] = len(ROLE_RE.findall(blanked))
    counts["gestures"] = len(GESTURE_RE.findall(blanked))
    # testTags need the literals, so match the original text.
    sites = TESTTAG_SITE_RE.findall(text)
    literals = TESTTAG_LITERAL_RE.findall(text)
    counts["testtag_sites"] = len(sites)
    counts["testtag_static"] = sum("$" not in lit for lit in literals)
    counts["testtag_template"] = sum("$" in lit for lit in literals)
    counts["testtag_nonliteral"] = len(sites) - len(literals)
    field_literals = FIELD_TAG_RE.findall(text)
    counts["field_testtag_literals"] = len(field_literals)
    counts["field_testtag_static"] = sum(
        "$" not in lit for lit in field_literals)
    counts["field_testtag_template"] = sum(
        "$" in lit for lit in field_literals)
    detail = Counter(DS_RE.findall(blanked))
    detail.update(MATERIAL_RE.findall(blanked))
    detail.update("." + name for name in MODIFIER_RE.findall(blanked))
    detail.update(COMPOSITE_RE.findall(blanked))
    return counts, detail, set(
        lit for lit in literals if "$" not in lit), set(
        lit for lit in field_literals if "$" not in lit), set(
        lit for lit in literals + field_literals if "$" in lit)


def collect(root):
    settings = (root / "settings.gradle.kts").read_text()
    modules = INCLUDE.findall(settings)
    per_module, per_file = {}, {}
    detail_total = Counter()
    static_tags, field_tags, template_tags = set(), set(), set()
    for module in modules:
        module_dir = root / module.lstrip(":").replace(":", "/")
        main_dir = module_dir / "src" / "main"
        totals = Counter()
        files = sorted(
            p for p in main_dir.rglob("*")
            if p.is_file() and p.suffix in SOURCE_SUFFIXES
        ) if main_dir.is_dir() else []
        for path in files:
            counts, detail, tags, field, templates = inventory_file(
                path.read_text(errors="replace"))
            totals.update(counts)
            static_tags |= tags
            field_tags |= field
            template_tags |= templates
            rel = str(path.relative_to(root))
            if counts["headline"] or counts["testtag_sites"]:
                per_file[rel] = dict(counts)
            if module == ":app" or module.startswith(":feature:"):
                detail_total.update(detail)
        totals["files"] = len(files)
        per_module[module] = dict(totals)
    # androidTest literal tag references (proof-side cross-check).
    tag_refs = []
    for module in modules:
        test_dir = (root / module.lstrip(":").replace(":", "/")
                    / "src" / "androidTest")
        if test_dir.is_dir():
            for path in sorted(test_dir.rglob("*")):
                if path.is_file() and path.suffix in SOURCE_SUFFIXES:
                    tag_refs += TAG_REF_RE.findall(
                        path.read_text(errors="replace"))
    shipped = [m for m in modules
               if m == ":app" or m.startswith(":feature:")]
    headline = Counter()
    for module in shipped:
        headline.update(per_module[module])
    return {
        "modules": per_module,
        "shipped_modules": shipped,
        "shipped_totals": dict(headline),
        "detail_shipped": dict(detail_total.most_common()),
        "static_tag_literals": sorted(static_tags),
        "field_tag_literals": sorted(field_tags),
        "definition_tag_literals_distinct": len(static_tags | field_tags),
        "androidtest_tag_ref_sites": len(tag_refs),
        "androidtest_tag_refs_distinct": len(set(tag_refs)),
        "androidtest_tag_refs_matching_static": len(
            set(tag_refs) & static_tags),
        "androidtest_tag_refs_matching_definition": len(
            set(tag_refs) & (static_tags | field_tags)),
        "template_tag_literals": sorted(template_tags),
        # Defined but never selected by literal in androidTest:
        # reached by semantics, or dead markers. Named so the set
        # can shrink deliberately instead of drifting.
        "unreferenced_tag_literals": sorted(
            (static_tags | field_tags) - set(tag_refs)),
        "androidtest_tag_refs_without_definition": sorted(
            set(tag_refs) - (static_tags | field_tags)),
        "per_file": per_file,
    }


def main(argv):
    args = [a for a in argv[1:] if not a.startswith("--")]
    root = Path(args[0]) if args else Path.cwd()
    top_files = 0
    max_unreferenced = None
    for arg in argv[1:]:
        if arg.startswith("--files="):
            top_files = int(arg.split("=", 1)[1])
        elif arg.startswith("--max-unreferenced="):
            max_unreferenced = int(arg.split("=", 1)[1])
    result = collect(root)
    unreferenced = result["unreferenced_tag_literals"]
    over = (max_unreferenced is not None
            and len(unreferenced) > max_unreferenced)
    if "--json" in argv:
        print(json.dumps(result, indent=2, sort_keys=True))
        if over:
            print(f"unreferenced tag literals {len(unreferenced)} "
                  f"> --max-unreferenced={max_unreferenced}",
                  file=sys.stderr)
        return 1 if over else 0
    totals = result["shipped_totals"]
    print("Static control inventory (call sites in src/main; "
          "not rendered controls, not UI-tested proof)")
    print(f"Shipped UI modules ({', '.join(result['shipped_modules'])}):")
    print(f"  headline control call sites: {totals['headline']}"
          f"  (design-system primitives {totals['ds_primitives']}"
          f" + Material {totals['material']}"
          f" + modifier clickables {totals['modifier_clickables']}"
          f" + clickable KnowlyCard {totals['cards_clickable']}"
          f" of {totals['cards']} cards)")
    print(f"  composites (containers, excluded): {totals['composites']}")
    print(f"  cross-checks (overlapping): onClick= {totals['onClick=']},"
          f" onValueChange= {totals['onValueChange=']},"
          f" onCheckedChange= {totals['onCheckedChange=']},"
          f" .semantics {totals['semantics']}, Role.* {totals['roles']},"
          f" detectTapGestures {totals['gestures']}")
    print(f"  testTag sites (shipped modules): {totals['testtag_sites']}"
          f" (static {totals['testtag_static']},"
          f" template {totals['testtag_template']},"
          f" non-literal {totals['testtag_nonliteral']});"
          f" fieldTestTag literals {totals['field_testtag_literals']}")
    all_tags = Counter()
    for counts in result["modules"].values():
        all_tags.update({k: counts.get(k, 0) for k in (
            "testtag_sites", "testtag_static", "testtag_template",
            "testtag_nonliteral", "field_testtag_literals")})
    print(f"  testTag sites (all modules incl. design system):"
          f" {all_tags['testtag_sites']}"
          f" (static {all_tags['testtag_static']},"
          f" template {all_tags['testtag_template']},"
          f" non-literal {all_tags['testtag_nonliteral']});"
          f" fieldTestTag literals {all_tags['field_testtag_literals']};"
          f" distinct definition literals"
          f" {result['definition_tag_literals_distinct']}"
          f" ({len(result['static_tag_literals'])} static testTag +"
          f" {len(result['field_tag_literals'])} fieldTestTag)")
    print(f"  androidTest literal tag refs:"
          f" {result['androidtest_tag_ref_sites']} sites,"
          f" {result['androidtest_tag_refs_distinct']} distinct,"
          f" {result['androidtest_tag_refs_matching_definition']}"
          f" matching a definition literal (the rest are"
          f" template-expanded instance tags or non-literal sites)")
    print(f"  unreferenced static tag literals: {len(unreferenced)}"
          + (f" ({', '.join(unreferenced)})" if unreferenced else ""))
    print()
    print("| Module | main files | headline | DS prim | Material |"
          " modifier | card-click | composites | onClick= | testTag |"
          " semantics |")
    print("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
    for module, counts in result["modules"].items():
        if not counts.get("headline") and not counts.get("testtag_sites"):
            continue
        shipped = module in result["shipped_modules"]
        label = module if shipped else f"{module} (excluded)"
        print(f"| {label} | {counts['files']} | {counts['headline']} |"
              f" {counts['ds_primitives']} | {counts['material']} |"
              f" {counts['modifier_clickables']} |"
              f" {counts['cards_clickable']} | {counts['composites']} |"
              f" {counts['onClick=']} | {counts['testtag_sites']} |"
              f" {counts['semantics']} |")
    print()
    print("Shipped-module detail by control kind:")
    for name, count in result["detail_shipped"].items():
        print(f"  {name}: {count}")
    if top_files:
        print()
        print(f"Top {top_files} files by headline control call sites:")
        ranked = sorted(result["per_file"].items(),
                        key=lambda kv: -kv[1]["headline"])[:top_files]
        for path, counts in ranked:
            print(f"  {counts['headline']:4}  {path}"
                  f"  (testTag {counts['testtag_sites']},"
                  f" onClick= {counts['onClick=']})")
    if over:
        print(f"FAIL: unreferenced tag literals {len(unreferenced)} "
              f"> --max-unreferenced={max_unreferenced}; select the "
              f"new tag in androidTest or drop the marker")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
