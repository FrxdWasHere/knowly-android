#!/usr/bin/env python3
"""Regression tests for study-smoke.py tap guards.

CI 51932644730: 'Start Daily Review' was sliced by the Home
content viewport above the shell demo strip -- clipped bounds
(116,1452,964,1492) looked on-screen, four centre taps were
eaten, and the study session never composed, so the emulator
job died before the QA crawl even ran. tap_label must scroll
such a target clear of the strip/bottom bar before tapping,
and tap anyway if it cannot move (list at its end).
Run: python3 .github/scripts/study_smoke_test.py
"""

import importlib.util
import os
import types
import unittest

_spec = importlib.util.spec_from_file_location(
    "study_smoke", os.path.join(os.path.dirname(__file__),
                                "study-smoke.py"))
smoke = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(smoke)
smoke.time = types.SimpleNamespace(sleep=lambda _s: None)


def home_nodes(start_bounds):
    # (text, content_desc, bounds) as dump_nodes returns them;
    # geometry from the CI 51932644730 failure screenshot/dump.
    nodes = [
        ("Start Daily Review", "", start_bounds),
        ("Demo profile \u2014 sample decks only", "",
         (100, 1520, 900, 1560)),
    ]
    nodes += [
        (label, "", (i * 200, 1610, i * 200 + 180, 1794))
        for i, label in enumerate(smoke.TAB_LABELS)
    ]
    return nodes


class StudySmokeClearBottomTest(unittest.TestCase):
    def setUp(self):
        smoke._display_height[0] = 1920
        self.commands = []
        smoke.adb = lambda *args: self.commands.append(args) or \
            types.SimpleNamespace(stdout="", returncode=0)

    def test_clear_bottom_uses_strip_and_tabs(self):
        nodes = home_nodes((116, 1452, 964, 1492))
        self.assertEqual(smoke.clear_bottom(nodes, 1794), 1480)
        self.assertEqual(smoke.clear_bottom([], 1794), 1754)

    def test_tap_label_scrolls_clipped_target_clear(self):
        screens = [home_nodes((116, 1452, 964, 1492)),
                   home_nodes((116, 1200, 964, 1340))]
        smoke.dump_nodes = lambda: screens.pop(0) if screens \
            else home_nodes((116, 1200, 964, 1340))
        self.assertTrue(smoke.tap_label("Start Daily Review",
                                        attempts=4))
        kinds = [c[2] for c in self.commands
                 if c[:2] == ("shell", "input")]
        self.assertEqual(kinds, ["swipe", "tap"])
        tap = [c for c in self.commands
               if c[:3] == ("shell", "input", "tap")][0]
        self.assertEqual((tap[3], tap[4]), ("540", "1270"))

    def test_tap_label_taps_anyway_when_target_cannot_move(self):
        smoke.dump_nodes = lambda: home_nodes((116, 1452, 964, 1492))
        self.assertTrue(smoke.tap_label("Start Daily Review",
                                        attempts=6))
        kinds = [c[2] for c in self.commands
                 if c[:2] == ("shell", "input")]
        self.assertEqual(kinds, ["swipe", "swipe", "tap"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
