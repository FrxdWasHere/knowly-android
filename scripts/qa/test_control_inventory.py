#!/usr/bin/env python3
"""Planted-fixture tests for control_inventory.py.

Run: python3 scripts/qa/test_control_inventory.py
"""

import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import control_inventory as ci  # noqa: E402


def check(name, condition):
    if not condition:
        raise AssertionError(name)
    print(f"ok: {name}")


def main():
    counts, detail, tags, field, templates = ci.inventory_file(
        """
        // KnowlyButton(text = "comment fake", onClick = {})
        val copy = "KnowlyChip(label = \\"string fake\\")"
        @Composable
        fun Screen() {
            KnowlyButton(text = "Go", onClick = {})
            KnowlyChip(label = "A", selected = true, onClick = {})
            Button(onClick = {}) { Text("Material") }
            Box(Modifier.clickable { })
            KnowlyCard(onClick = {}) { Text("tappable") }
            KnowlyCard { KnowlyButton(text = "inner", onClick = {}) }
            KnowlyConfirmDialog(title = "Sure?")
            Box(Modifier.testTag("screen-root"))
            Box(Modifier.testTag("row-$id"))
            Box(Modifier.testTag(dynamicTag))
            Field(fieldTestTag = "email-field")
            Field(fieldTestTag = "note-field-${entry.key}")
        }
        fun KnowlyButton(text: String, onClick: () -> Unit) {}
        """)
    check("primitives exclude comment/string fakes and the definition",
          counts["ds_primitives"] == 3)  # Go, chip, inner
    check("material button counted", counts["material"] == 1)
    check("modifier clickable counted",
          counts["modifier_clickables"] == 1)
    check("only onClick card is a control; inner onClick does not leak",
          counts["cards"] == 2 and counts["cards_clickable"] == 1)
    check("composite excluded from headline",
          counts["composites"] == 1 and counts["headline"] == 6)
    check("testTag split static/template/non-literal",
          (counts["testtag_sites"], counts["testtag_static"],
           counts["testtag_template"],
           counts["testtag_nonliteral"]) == (3, 1, 1, 1))
    check("static tag literals collected", tags == {"screen-root"})
    check("fieldTestTag split static/template",
          field == {"email-field"}
          and counts["field_testtag_static"] == 1
          and counts["field_testtag_template"] == 1)
    check("template literals collected from both forms",
          templates == {"row-$id", "note-field-${entry.key}"})

    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        (root / "settings.gradle.kts").write_text(
            'include(":app")\ninclude(":core:designsystem")\n'
            'include(":feature:home")\n')
        for module in ("app", "core/designsystem", "feature/home"):
            main_dir = root / module / "src" / "main"
            main_dir.mkdir(parents=True)
            (main_dir / "Screen.kt").write_text(
                'fun S() { KnowlyButton(text = "x", onClick = {}) }')
        test_dir = root / "app" / "src" / "androidTest"
        test_dir.mkdir(parents=True)
        (root / "app/src/main/Tagged.kt").write_text(
            'fun S() { Box(Modifier.testTag("used"))'
            ' Box(Modifier.testTag("dead-marker"))'
            ' Field(fieldTestTag = "typed-field") }')
        (test_dir / "T.kt").write_text(
            'fun t() { onNodeWithTag("a"); onAllNodesWithTag("a");'
            ' clickTag("used"); hasTestTag("used");'
            ' assertTagShown("used"); assertTagEnabled("used", true);'
            ' typeInto("typed-field", "x");'
            ' replaceInto("typed-field", "y"); topOf("used");'
            ' setLanguageTag("fil") }')
        result = ci.collect(root)
        check("design-system sites excluded from shipped headline",
              result["shipped_totals"]["headline"] == 2
              and result["modules"][":core:designsystem"]["headline"] == 1)
        check("androidTest tag refs counted incl. tag helpers",
              result["androidtest_tag_ref_sites"] == 9
              and result["androidtest_tag_refs_distinct"] == 3
              and result["androidtest_tag_refs_matching_definition"] == 2)
        check("setLanguageTag is not a tag reference",
              "fil" not in result[
                  "androidtest_tag_refs_without_definition"])
        check("unreferenced definitions named",
              result["unreferenced_tag_literals"] == ["dead-marker"])
        check("ratchet passes at the count, fails below it",
              ci.main(["x", str(root), "--max-unreferenced=1"]) == 0
              and ci.main(["x", str(root), "--max-unreferenced=0"]) == 1)
    print("all control_inventory tests passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
