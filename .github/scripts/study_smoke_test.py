#!/usr/bin/env python3
"""Regression tests for study-smoke.py tap guards and the
feedback-frame exact pin.

CI 51932644730: 'Start Daily Review' was sliced by the Home
content viewport above the shell demo strip -- clipped bounds
(116,1452,964,1492) looked on-screen, four centre taps were
eaten, and the study session never composed, so the emulator
job died before the QA crawl even ran. tap_label must scroll
such a target clear of the strip/bottom bar before tapping,
and tap anyway if it cannot move (list at its end).

align_containing pins 07-study-check-feedback: it used to
accept a settled anchor within 8px of top, or within 40px
after 3 micro-corrections -- the acceptance-window flaw
qa-crawl's scroll_aligned removed for the More frames
(b510435: all 11 window-accepted frames changed 2.3-12.3%
in the pixel report, pin-to-top frames stayed ok), with
uncompensated 32px-floor correction drags at/under Compose
touch slop. These tests pin the exact-anchor replacement:
slop-compensated slow drags, per-(direction, regime) learned
slop, delta == 0 only (or a proven scroll clamp).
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

    def test_clear_bottom_ignores_in_content_demo_banner(self):
        # Library's in-content DemoBanner shares the shell
        # strip's title, with its explanation appended in the
        # merged description near the top of the list. It is
        # content, not shell furniture: only the bottom bar
        # limits the tap zone (d4ebca8/93c8973 deck-row hunt).
        nodes = [
            ("", "Demo profile \u2014 sample decks only. "
                 "You are in the demo. These sample decks "
                 "are separate from your library",
             (53, 575, 1027, 660)),
            ("Demo: English at Filipino", "",
             (210, 1090, 680, 1140)),
        ]
        nodes += [
            (label, "", (i * 200, 1610, i * 200 + 180, 1794))
            for i, label in enumerate(smoke.TAB_LABELS)
        ]
        self.assertEqual(smoke.clear_bottom(nodes, 1920), 1570)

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


def feedback_nodes(y):
    # Full-height background node pins screen_height at the
    # 1920 display height regardless of the anchor's position.
    return [("", "", (0, 0, 1080, 1920)),
            ("Correct answer: Paris", "", (53, y, 900, y + 100))]


class StudySmokeAlignContainingTest(unittest.TestCase):
    """Exact pin for 07-study-check-feedback (top=1200)."""

    def setUp(self):
        smoke._display_height[0] = 1920
        smoke._display_width[0] = 1080
        smoke._swipe_count[0] = 0

    def _scripted(self, ys):
        # Anchor top at each y in `ys` (last repeats; None =
        # anchor absent), recording swipes.
        state = {"i": 0, "swipes": []}

        def dump():
            y = ys[min(state["i"], len(ys) - 1)]
            state["i"] += 1
            if y is None:
                return [("", "", (0, 0, 1080, 1920))]
            return feedback_nodes(y)

        def adb(*args):
            if args[:3] == ("shell", "input", "swipe"):
                state["swipes"].append(args)
            out = ("Physical size: 1080x1920"
                   if args[:2] == ("shell", "wm") else "")
            return types.SimpleNamespace(stdout=out, returncode=0)

        smoke.dump_nodes = dump
        smoke.adb = adb
        return state

    def test_already_exact_needs_three_settled_dumps(self):
        state = self._scripted([1200])
        self.assertTrue(smoke.align_containing("Correct answer:",
                                               top=1200))
        self.assertEqual(state["swipes"], [])
        self.assertGreaterEqual(state["i"], 3)

    def test_waits_for_settle_and_lands_exact(self):
        # Anchor glides 1500 -> 1400 -> 1300 under momentum,
        # rests exactly at 1200 after one correction: no swipe
        # while bounds change, acceptance delta == 0 across
        # three settled dumps. The one drag is slop-compensated
        # (100px desired + 48px initial slop = 148px) and slow
        # (1332ms, ~111px/s release, below fling velocity) --
        # not the old fixed-900ms uncompensated step.
        state = self._scripted(
            [1500, 1400, 1300, 1300, 1200, 1200, 1200])
        self.assertTrue(smoke.align_containing("Correct answer:",
                                               top=1200))
        self.assertEqual(state["swipes"], [
            ("shell", "input", "swipe", "496", "1536",
             "496", "1388", "1332")])

    def test_never_accepts_within_8px(self):
        # Old loop accepted the first settled 1208 outright.
        state = self._scripted([1208, 1208, 1192, 1192] * 20)
        self.assertFalse(smoke.align_containing("Correct answer:",
                                                top=1200))
        self.assertEqual(len(state["swipes"]),
                         smoke.ALIGN_MAX_DRAGS)

    def test_never_accepts_in_band_rest(self):
        # Oscillating 30px either side never lands on the
        # anchor: old loop accepted this after 3 corrections;
        # the exact loop exhausts its drag budget instead.
        state = self._scripted([1230, 1230, 1170, 1170] * 20)
        self.assertFalse(smoke.align_containing("Correct answer:",
                                                top=1200))
        self.assertEqual(len(state["swipes"]),
                         smoke.ALIGN_MAX_DRAGS)

    def test_clamp_rest_is_deterministic(self):
        # Anchor rests 30px off and no drag in any column moves
        # it: scroll clamp, an exact rest even though
        # delta != 0 -- but only after large drags in all three
        # columns, so one eaten column cannot fake it.
        state = self._scripted([1230])
        self.assertTrue(smoke.align_containing("Correct answer:",
                                               top=1200))
        columns = {c[3] for c in state["swipes"]}
        self.assertGreaterEqual(len(columns), 3)

    def test_absent_anchor_hunt_is_bounded(self):
        # Anchor never composes: the old 24-swipe hunt bound
        # still applies (not the 160-dump loop budget), and
        # the miss returns False so the caller fails loudly.
        state = self._scripted([None])
        self.assertFalse(smoke.align_containing("Correct answer:",
                                                top=1200))
        self.assertEqual(len(state["swipes"]), 24)

    def _physics(self, start_y, model):
        # Anchor top at state["y"]; a swipe drag (finger
        # travel, + = up) moves it by model(drag, ms, y).
        state = {"y": start_y, "swipes": []}

        def dump():
            return feedback_nodes(state["y"])

        def adb(*args):
            if args[:3] == ("shell", "input", "swipe"):
                drag = int(args[4]) - int(args[6])
                state["swipes"].append(args)
                state["y"] -= model(drag, int(args[7]),
                                     state["y"])
            out = ("Physical size: 1080x1920"
                   if args[:2] == ("shell", "wm") else "")
            return types.SimpleNamespace(stdout=out, returncode=0)

        smoke.dump_nodes = dump
        smoke.adb = adb
        return state

    def test_converges_exact_under_drag_physics_models(self):
        # Same model classes that limit-cycled qa-crawl's
        # scroll_aligned before per-(direction, regime) slop
        # learning + integral bias (bd3711c direction
        # asymmetry, a166148 position/regime dependence),
        # replayed against the feedback anchor at top=1200
        # from run-varying starting offsets.
        def slop_model(drag, _ms, _y):
            return (1 if drag > 0 else -1) * max(0, abs(drag) - 47)

        def asymmetric(slop_up, slop_down):
            def model(drag, _ms, _y):
                if drag > 0:
                    return max(0, drag - slop_up)
                return -max(0, -drag - slop_down)
            return model

        def position_dependent(drag, _ms, y):
            offset = ((y // 53) % 7) - 3
            slop = (22 if drag > 0 else 25) + offset
            return (1 if drag > 0 else -1) * max(0, abs(drag) - slop)

        def regime_asymmetric(drag, _ms, _y):
            slop = (22 if drag > 0 else 25) \
                + (12 if abs(drag) < 60 else 0)
            return (1 if drag > 0 else -1) * max(0, abs(drag) - slop)

        models = (slop_model, asymmetric(21, 23),
                  asymmetric(23, 21), position_dependent,
                  regime_asymmetric)
        for model in models:
            for delta in (600, 430, 121, 30, 1, -1, -30, -600):
                state = self._physics(1200 + delta, model)
                self.assertTrue(
                    smoke.align_containing("Correct answer:",
                                           top=1200),
                    f"{model} from delta={delta}")
                self.assertEqual(state["y"], 1200,
                                 f"{model} delta={delta}")
                self.assertLessEqual(len(state["swipes"]),
                                     smoke.ALIGN_MAX_DRAGS)


class ExamSittingNoteTest(unittest.TestCase):
    # 356ff65 (run 52139996791): 11-exam-sitting changed 8.84%
    # vs the 90d8cd7 baseline with identical chrome, offset, and
    # countdown (29:28 both) -- Question 1 was a different draw
    # (wall-clock sitting seed). The note logs the dealt
    # question so the next changed report diagnoses itself.
    def test_note_names_dealt_question(self):
        nodes = [
            ("Back", "", (32, 86, 196, 212)),
            ("EXAM · CRAM · ARENA · FOCUS", "", (100, 274, 612, 306)),
            ("Exam sitting", "", (53, 340, 380, 398)),
            ("Question 1 of 30", "", (53, 450, 318, 484)),
            ("Time left 29:28", "", (53, 568, 338, 608)),
            ("DEMO: SCIENCE 10 ESSENTIALS · WORD BANK · EASY", "",
             (164, 738, 938, 806)),
            ("Water is made of ___ and ___.", "", (116, 868, 925, 922)),
            ("Submit exam", "", (416, 1540, 660, 1586)),
        ]
        self.assertEqual(
            smoke.exam_sitting_note(nodes),
            "Question 1 of 30 | Time left 29:28 | "
            "DEMO: SCIENCE 10 ESSENTIALS · WORD BANK · EASY | "
            "Water is made of ___ and ___.")

    def test_note_empty_dump(self):
        self.assertEqual(smoke.exam_sitting_note([]),
                         "(no question text in dump)")


if __name__ == "__main__":
    unittest.main(verbosity=2)
