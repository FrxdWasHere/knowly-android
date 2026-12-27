#!/usr/bin/env python3
"""Regression tests for qa-crawl.py navigation guards.

Reproduces the 3190f9c crawl failure with a fake device state
machine: returning from the Cram surface lands on the study hub
scrolled down (LazyColumn disposed the 'Exam sitting' card above
the fold), the old leave logic backed hub -> Review root ->
launcher, and every later tap wandered the launcher. Also covers
the hide_keyboard mShowRequested race that exited at the More
root. Run: python3 .github/scripts/qa_crawl_test.py
"""

import importlib.util
import os
import types
import unittest
from unittest import mock

_spec = importlib.util.spec_from_file_location(
    "qa_crawl", os.path.join(os.path.dirname(__file__), "qa-crawl.py"))
qa = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(qa)
qa.time = types.SimpleNamespace(sleep=lambda _s: None)

PKG = qa.PACKAGE
LAUNCHER = "com.google.android.apps.nexuslauncher"


def node(text, package=PKG, bounds=(0, 100, 500, 200), desc=""):
    return {"text": text, "desc": desc, "package": package,
            "class": "", "clickable": True, "enabled": True,
            "bounds": bounds}


def tab_nodes():
    return [node(label, bounds=(i * 200, 1750, i * 200 + 180, 1900))
            for i, label in enumerate(qa.TAB_LABELS)]


SCREENS = {
    # Study surface setup screen.
    "cram": [node("Back", bounds=(0, 0, 120, 100)), node("Start")],
    # Hub scrolled down to Cram: 'Exam sitting' disposed.
    "hub_scrolled": [node("Back", bounds=(0, 0, 120, 100)),
                     node("Cram"), node("Arena")],
    # Hub at top: Cram card below the fold, not composed.
    "hub_top": [node("Back", bounds=(0, 0, 120, 100)),
                node("Study systems"), node("Exam sitting")],
    "root": tab_nodes() + [node("Daily Review")],
    "more_root": tab_nodes() + [node("Search quick access")],
    "keyboard": [node("q", package="com.google.android.inputmethod.latin"),
                 node("p", package="com.google.android.inputmethod.latin")],
    # Achievements card overshot: label sliced by the top edge,
    # most of the card still visible.
    "achievements_sliced": [node("Achievements",
                                 bounds=(0, -100, 500, 300))],
    # Overshot further: card entirely above the viewport.
    "achievements_above": [node("Achievements",
                                bounds=(0, -400, 500, -50))],
    "achievements_visible": tab_nodes() + [
        node("Achievements", bounds=(0, 400, 500, 600))],
    # Search field whose floating label merged away; only the
    # placeholder needle remains.
    "more_placeholder": tab_nodes() + [
        node("Exam, notebooks, tags\u2026",
             bounds=(100, 300, 900, 420))],
    "launcher": [node("Gmail", package=LAUNCHER),
                 node("Home screen 1 of 1", package=LAUNCHER)],
    # Notebooks with the IME up over the lower half (CI
    # 51328360427): 'New notebook' centre (287, 1051) is under
    # the IME suggestion strip, whose tap opened the API 26
    # permission dialog in com.android.packageinstaller.
    # Print picker -> studio (CI 51486886385: deck tap reported
    # success, paper never composed, no visible evidence).
    "print_picker": [
        node("Back", bounds=(0, 0, 120, 100)),
        node("Print studio", bounds=(53, 300, 600, 420)),
        node("Choose a deck, exam, course, module, or cheat sheet "
             "to preview, print, save as PDF or DOCX, or share.",
             bounds=(53, 450, 1000, 600)),
        node("Demo: Science 10 Essentials",
             bounds=(53, 750, 1027, 900)),
        node("", bounds=(0, 1800, 1080, 1920))],
    "print_studio": [
        node("Back", bounds=(0, 0, 120, 100)),
        node("", desc="Print preview, page 1 of 2. "
                      "Light paper with dark ink.",
             bounds=(53, 300, 1027, 1400)),
        # No 'Page 1 of 2' counter node: it sits below the tall
        # preview, absent from the real dump (CI 51493540601).
        node("Print", bounds=(53, 1600, 500, 1720)),
        node("", bounds=(0, 1800, 1080, 1920))],
    "notebooks_keyboard": [
        node("", bounds=(0, 0, 1080, 1920)),
        node("Back", bounds=(32, 84, 196, 210)),
        node("Notebooks", bounds=(53, 460, 470, 580)),
        node("New notebook", bounds=(53, 983, 521, 1120)),
        node("Import bundle", bounds=(550, 983, 1022, 1109))],
}

# Back/tap-Back transitions; root -> launcher is the exit the
# guards must never trigger.
BACK_TO = {"cram": "hub_scrolled", "hub_scrolled": "hub_scrolled",
           "hub_top": "root", "root": "launcher",
           "more_root": "launcher", "keyboard": "more_root",
           "launcher": "launcher",
           "print_picker": "more_root",
           "print_studio": "print_picker"}


class FakeDevice:
    def __init__(self, screen):
        self.screen = screen
        self.visited = [screen]
        self.commands = []
        self.ime_requested = False
        self.ime_shown = False
        # Back presses the shown IME eats before it hides
        # (None = never hides).
        self.ime_hide_after = 1
        self.ime_presses = 0
        # Deep-list model for scroll_to_top_until (CI 51456908821):
        # steps remaining above the visible tile group; a centre
        # drag is eaten by the control under it, off-centre drags
        # move two steps. None = not in deep-list mode.
        self.deep_steps = None
        # Print deck-row taps that miss before one lands
        # (CI 51486886385 model).
        self.print_missed_taps = 0

    def go(self, screen):
        self.screen = screen
        self.visited.append(screen)

    def dump_nodes(self):
        if self.deep_steps is not None:
            if self.deep_steps == 0:
                return tab_nodes() + [
                    node("Hanapin sa mabilisang access",
                         bounds=(53, 200, 900, 300)),
                    node("Gumawa at magbasa",
                         bounds=(53, 500, 900, 600))]
            # Bounds shift as the list moves, like a real dump.
            y = 200 + self.deep_steps * 10
            return tab_nodes() + [
                node("Gumawa at magbasa", bounds=(53, y, 900, y + 100))]
        return [dict(n) for n in SCREENS[self.screen]]

    def adb(self, *args):
        self.commands.append(args)
        out = ""
        if args[:2] == ("shell", "wm"):
            out = "Physical size: 1080x1920"
        elif args[:3] == ("shell", "am", "start"):
            self.go("root")
        elif args[:2] == ("shell", "dumpsys"):
            out = ("mInputShown=true mShowRequested=true"
                   if self.ime_shown else
                   "mShowRequested=true" if self.ime_requested
                   else "mInputShown=false mShowRequested=false")
        elif args[:3] == ("shell", "input", "keyevent"):
            if self.ime_shown:
                # A shown IME consumes back; it cannot exit.
                self.ime_presses += 1
                if self.ime_hide_after is not None and \
                        self.ime_presses >= self.ime_hide_after:
                    self.ime_shown = False
                    self.ime_requested = False
                    if self.screen == "keyboard":
                        self.go("more_root")
            else:
                self.go(BACK_TO[self.screen])
        elif args[:3] == ("shell", "input", "tap"):
            # In-app Back bar sits at the top-left in the fixtures.
            if int(args[4]) < 150 and self.screen in BACK_TO:
                self.go(BACK_TO[self.screen])
            elif self.screen == "print_picker" and \
                    750 <= int(args[4]) <= 900:
                if self.print_missed_taps > 0:
                    self.print_missed_taps -= 1
                else:
                    self.go("print_studio")
        elif args[:3] == ("shell", "input", "swipe"):
            if self.deep_steps is not None:
                # Finger down toward the top; centre column eaten.
                if int(args[6]) > int(args[4]) and \
                        not 400 <= int(args[3]) <= 600:
                    self.deep_steps = max(0, self.deep_steps - 2)
            # Finger down (end below start) scrolls toward the top.
            elif int(args[6]) > int(args[4]) and \
                    self.screen == "hub_scrolled":
                self.go("hub_top")
            elif int(args[6]) > int(args[4]) and \
                    self.screen == "achievements_above":
                self.go("achievements_visible")
        return types.SimpleNamespace(stdout=out, returncode=0)


class QaCrawlGuardTest(unittest.TestCase):
    def setUp(self):
        qa.inventory["failures"] = []
        qa.inventory["screens"] = []
        qa._away_reported[0] = False
        qa._display_height[0] = None
        qa._display_width[0] = None

    def install(self, screen):
        device = FakeDevice(screen)
        qa.dump_nodes = device.dump_nodes
        qa.adb = device.adb
        return device

    def test_cram_return_scroll_searches_hub_instead_of_exiting(self):
        device = self.install("cram")
        ok = qa.leave_until("Exam sitting", exact=True, attempts=8,
                            context="returning from study surface 'Cram'")
        self.assertTrue(ok)
        self.assertEqual(device.screen, "hub_top")
        self.assertNotIn("root", device.visited)
        self.assertNotIn("launcher", device.visited)
        self.assertEqual(qa.inventory["failures"], [])

    def test_overshoot_to_root_stops_and_fails(self):
        device = self.install("hub_top")
        # Needle never appears; one back reaches the root, then
        # the crawl must stop there, not back into the launcher.
        ok = qa.leave_until("No such card", exact=True, attempts=8)
        self.assertFalse(ok)
        self.assertEqual(device.screen, "root")
        self.assertNotIn("launcher", device.visited)
        self.assertTrue(qa.inventory["failures"])

    def test_leave_from_launcher_relaunches_and_fails(self):
        device = self.install("launcher")
        ok = qa.leave_until(tab_root=True)
        self.assertFalse(ok)
        self.assertEqual(device.screen, "root")
        self.assertTrue(any(c[:3] == ("shell", "am", "start")
                            for c in device.commands))
        self.assertTrue(qa.inventory["failures"])

    def test_tab_root_leave_never_backs(self):
        device = self.install("root")
        self.assertTrue(qa.leave_until(tab_root=True))
        self.assertEqual(device.screen, "root")
        self.assertFalse(any("keyevent" in c for c in device.commands))

    def test_back_at_root_refused(self):
        device = self.install("root")
        qa.back(1)
        self.assertEqual(device.screen, "root")
        self.assertFalse(any("keyevent" in c for c in device.commands))

    def test_tap_on_launcher_recovers_without_tapping_it(self):
        device = self.install("launcher")
        self.assertFalse(qa.tap_label("More", attempts=3))
        self.assertEqual(device.screen, "root")
        self.assertFalse(any(c[:3] in (("shell", "input", "tap"),
                                       ("shell", "input", "swipe"))
                             for c in device.commands))
        self.assertTrue(qa.inventory["failures"])

    def test_hide_keyboard_ignores_show_requested_race(self):
        # IME requested but keys not up yet at the More root: a
        # back press now would exit the app. Must not press.
        device = self.install("more_root")
        device.ime_requested = True
        qa.hide_keyboard()
        self.assertEqual(device.screen, "more_root")
        self.assertFalse(any("keyevent" in c for c in device.commands))

    def test_hide_keyboard_presses_when_input_shown_without_keys(self):
        # API 26: keyboard up (mInputShown) but keys absent from
        # the app-window dump. Must still press back to hide it,
        # or it covers the More tiles for the rest of the crawl.
        device = self.install("keyboard")
        device.ime_shown = True
        # Keys not in dump: simulate app-window-only dump.
        SCREENS["keyboard"] = [node("Search quick access")]
        try:
            qa.hide_keyboard()
        finally:
            SCREENS["keyboard"] = [
                node("q", package="com.google.android.inputmethod.latin"),
                node("p", package="com.google.android.inputmethod.latin")]
        self.assertEqual(device.screen, "more_root")
        self.assertTrue(any("keyevent" in c for c in device.commands))

    def test_hide_keyboard_presses_when_keys_visible(self):
        device = self.install("keyboard")
        qa.hide_keyboard()
        self.assertEqual(device.screen, "more_root")
        self.assertTrue(any("keyevent" in c for c in device.commands))



class QaCrawlKeyboardAndOvershootTest(unittest.TestCase):
    def setUp(self):
        qa.inventory["failures"] = []
        qa.inventory["screens"] = []
        qa._away_reported[0] = False
        qa._display_height[0] = None
        qa._display_width[0] = None

    def install(self, screen):
        device = FakeDevice(screen)
        qa.dump_nodes = device.dump_nodes
        qa.adb = device.adb
        return device

    def test_hide_keyboard_verifies_and_represses_until_down(self):
        # First back eaten while IME animates; must press again
        # and only return once mInputShown is false.
        device = self.install("keyboard")
        device.ime_shown = True
        device.ime_hide_after = 2
        SCREENS["keyboard"] = [node("Search quick access")]
        try:
            qa.hide_keyboard()
        finally:
            SCREENS["keyboard"] = [
                node("q", package="com.google.android.inputmethod.latin"),
                node("p", package="com.google.android.inputmethod.latin")]
        self.assertEqual(device.ime_presses, 2)
        self.assertFalse(device.ime_shown)
        self.assertEqual(device.screen, "more_root")
        self.assertEqual(qa.inventory["failures"], [])

    def test_hide_keyboard_caps_presses_and_fails_strictly(self):
        device = self.install("more_root")
        device.ime_shown = True
        device.ime_hide_after = None
        qa.hide_keyboard()
        self.assertEqual(device.ime_presses, 3)
        self.assertEqual(device.screen, "more_root")
        self.assertNotIn("launcher", device.visited)
        self.assertTrue(any("keyboard still shown" in f
                            for f in qa.inventory["failures"]))

    def test_go_more_hides_keyboard_and_verifies_bottom_bar(self):
        # e7559d5: keyboard up over More covered tiles/bottom
        # bar. go_more must dismiss it, never exit, and leave
        # the bar provably present for tile steps.
        device = self.install("more_root")
        device.ime_shown = True
        qa.go_more()
        self.assertFalse(device.ime_shown)
        self.assertEqual(device.screen, "more_root")
        self.assertNotIn("launcher", device.visited)
        self.assertTrue(qa.bottom_bar_present())
        self.assertEqual(qa.inventory["failures"], [])

    def test_search_field_placeholder_fallback(self):
        device = self.install("more_placeholder")
        field = qa.find_search_field(device.dump_nodes())
        self.assertEqual(field, (500, 360))

    def test_search_field_label_taps_below_label(self):
        nodes = [node("Search quick access",
                      bounds=(100, 200, 600, 260))]
        self.assertEqual(qa.find_search_field(nodes), (500, 350))

    def test_tap_label_sliced_by_top_edge_taps_visible_part(self):
        device = self.install("achievements_sliced")
        self.assertTrue(qa.tap_label("Achievements", attempts=4))
        taps = [c for c in device.commands
                if c[:3] == ("shell", "input", "tap")]
        self.assertEqual(len(taps), 1)
        self.assertTrue(0 < int(taps[0][4]) < 300)
        self.assertFalse(any("swipe" in c for c in device.commands))

    def test_tap_label_hides_keyboard_before_tapping_occluded(self):
        # CI 51328360427: tapping 'New notebook' through the IME
        # suggestion strip opened the contacts permission dialog
        # (com.android.packageinstaller on API 26) and the strict
        # foreground gate failed the crawl. The keyboard must go
        # down before the tap is issued.
        device = self.install("notebooks_keyboard")
        device.ime_shown = True
        self.assertTrue(qa.tap_label("New notebook", attempts=6))
        self.assertFalse(device.ime_shown)
        kinds = [c[2] for c in device.commands
                 if c[:2] == ("shell", "input")]
        self.assertEqual(kinds, ["keyevent", "tap"])
        tap = [c for c in device.commands
               if c[:3] == ("shell", "input", "tap")][0]
        self.assertEqual((tap[3], tap[4]), ("287", "1051"))
        self.assertEqual(qa.inventory["failures"], [])

    def test_tap_label_never_taps_through_stuck_keyboard(self):
        device = self.install("notebooks_keyboard")
        device.ime_shown = True
        device.ime_hide_after = None
        self.assertFalse(qa.tap_label("New notebook", attempts=6))
        self.assertFalse(any(c[:3] in (("shell", "input", "tap"),
                                       ("shell", "input", "swipe"))
                             for c in device.commands))
        self.assertTrue(any("keyboard still shown" in f
                            for f in qa.inventory["failures"]))

    def test_tap_containing_hides_keyboard_before_tapping(self):
        device = self.install("notebooks_keyboard")
        device.ime_shown = True
        self.assertTrue(qa.tap_containing("New notebook",
                                          attempts=6))
        kinds = [c[2] for c in device.commands
                 if c[:2] == ("shell", "input")]
        self.assertEqual(kinds, ["keyevent", "tap"])
        self.assertEqual(qa.inventory["failures"], [])

    def test_tap_label_above_viewport_scrolls_back_down(self):
        device = self.install("achievements_above")
        self.assertTrue(qa.tap_label("Achievements", attempts=6))
        self.assertEqual(device.screen, "achievements_visible")


class QaCrawlVerifiedScreenshotTest(unittest.TestCase):
    """d9fedb1: 139-library-200pct showed More + keyboard while
    the crawl passed. Variant frames must prove destination and
    keyboard-down before capture under the variant name."""

    def setUp(self):
        qa.inventory["failures"] = []
        qa._away_reported[0] = False
        qa._display_height[0] = None
        qa._display_width[0] = None
        self.shots = []
        self._real_screenshot = qa.screenshot
        qa.screenshot = lambda name, required=True: \
            self.shots.append((name, required)) or True
        SCREENS["library_root"] = tab_nodes() + [
            node("Your decks"), node("Search decks and cards")]

    def tearDown(self):
        qa.screenshot = self._real_screenshot
        SCREENS.pop("library_root", None)

    def install(self, screen):
        device = FakeDevice(screen)
        qa.dump_nodes = device.dump_nodes
        qa.adb = device.adb
        return device

    def test_wrong_destination_not_recorded_as_variant(self):
        self.install("more_root")
        ok = qa.verified_screenshot(
            "library-200pct", qa.LIBRARY_HEADINGS,
            absent=qa.MORE_TOP_HEADINGS)
        self.assertFalse(ok)
        self.assertEqual(
            self.shots, [("library-200pct-unverified", False)])
        self.assertTrue(any("library-200pct" in f
                            for f in qa.inventory["failures"]))

    def test_right_destination_captured(self):
        self.install("library_root")
        ok = qa.verified_screenshot(
            "library-200pct", qa.LIBRARY_HEADINGS,
            absent=qa.MORE_TOP_HEADINGS)
        self.assertTrue(ok)
        self.assertEqual(self.shots, [("library-200pct", True)])
        self.assertEqual(qa.inventory["failures"], [])

    def test_scroll_to_top_until_needle_composes(self):
        # CI 51277438066: fixed 4 swipes from the language card
        # stopped mid-tile-grid; scroll until the heading exists.
        device = self.install("hub_scrolled")
        self.assertTrue(
            qa.scroll_to_top_until(("Exam sitting",), attempts=6))
        self.assertEqual(device.screen, "hub_top")

    def test_scroll_to_top_until_bounded_when_absent(self):
        self.install("root")
        self.assertFalse(
            qa.scroll_to_top_until(("No such heading",), attempts=3))

    def test_scroll_to_top_until_deep_list_centre_drag_eaten(self):
        # CI 51456908821: from the Filipino language card the old
        # 12 short centre swipes stopped at 'Gumawa at magbasa'
        # with the search label above the fold. A deep list whose
        # centre drags are eaten must still reach the top needle
        # on the default budget by varying the drag column.
        device = self.install("more_root")
        device.deep_steps = 18
        self.assertTrue(qa.scroll_to_top_until(
            ("Hanapin sa mabilisang access",)))
        self.assertEqual(device.deep_steps, 0)
        columns = {c[3] for c in device.commands
                   if c[:3] == ("shell", "input", "swipe")}
        self.assertGreater(len(columns), 1)

    def test_scroll_to_top_until_stuck_at_top_stops_early(self):
        # Needle absent and the list cannot move (already at its
        # top): give up after a few still swipes instead of
        # burning the full budget, so verification fails fast on
        # the real visible list.
        device = self.install("more_root")
        device.deep_steps = 0
        self.assertFalse(qa.scroll_to_top_until(("No such heading",)))
        swipes = [c for c in device.commands
                  if c[:3] == ("shell", "input", "swipe")]
        self.assertLessEqual(len(swipes), 4)

    def _scripted(self, ys, label="Create and read"):
        # Dump sequence: heading top at each y in `ys` (last one
        # repeats), recording swipes. hide_keyboard's dumpsys
        # probe gets a keyboard-down answer.
        state = {"i": 0, "swipes": []}

        def dump():
            y = ys[min(state["i"], len(ys) - 1)]
            state["i"] += 1
            return tab_nodes() + [
                node(label, bounds=(53, y, 900, y + 100))]

        def adb(*args):
            if args[:3] == ("shell", "input", "swipe"):
                state["swipes"].append(args)
            out = ("mInputShown=false mShowRequested=false"
                   if args[:2] == ("shell", "dumpsys")
                   else "Physical size: 1080x1920"
                   if args[:2] == ("shell", "wm") else "")
            return types.SimpleNamespace(stdout=out, returncode=0)

        qa.dump_nodes = dump
        qa.adb = adb
        return state

    def test_scroll_to_top_pin_keeps_swiping_past_compose(self):
        # Pixel reports dbe1804/df6eba8: the needle composes (in
        # the dump) long before the list reaches its top, so the
        # unpinned return captured 154-more-filipino-top at a
        # run-dependent offset. pin_top must keep swiping until
        # the signature stops moving.
        state = self._scripted(
            [900, 700, 500, 300, 200, 200, 200],
            label="Hanapin sa mabilisang access")
        self.assertTrue(qa.scroll_to_top_until(
            ("Hanapin sa mabilisang access",), pin_top=True))
        # Swipes continued past first compose (dump 1) until the
        # top repeated; an unpinned call returns with 0 swipes.
        self.assertGreaterEqual(len(state["swipes"]), 4)

    def test_scroll_aligned_waits_for_settle_and_lands_exact(self):
        # Heading glides 600 -> 500 -> 300 under momentum, rests
        # exactly at the 170 anchor after one correction: no
        # swipe may fire while bounds are changing, and
        # acceptance is delta == 0 across three settled dumps,
        # not the old +/-8/+/-40 band (b510435 report 1/5: all
        # 11 band-accepted More frames changed 2.3-12.3%).
        state = self._scripted([600, 500, 300, 300, 170, 170, 170])
        self.assertTrue(qa.scroll_aligned("Create and read"))
        self.assertEqual(len(state["swipes"]), 1)

    def test_scroll_aligned_never_accepts_in_band_rest(self):
        # Heading oscillates 30px either side of the anchor and
        # never lands on it: the old loop accepted this in-band
        # rest after 3 corrections; the exact-anchor loop must
        # exhaust its drag budget and report False instead.
        ys = [200, 200, 140, 140] * 20
        state = self._scripted(ys)
        self.assertFalse(qa.scroll_aligned("Create and read"))
        self.assertEqual(len(state["swipes"]), qa.ALIGN_MAX_DRAGS)

    def test_scroll_aligned_clamp_rest_is_deterministic(self):
        # Heading rests 30px off and no drag in any column moves
        # it: the list is at its scroll clamp, an exact rest
        # even though delta != 0, so acceptance is correct --
        # but only after large drags in all three columns, so a
        # single eaten drag column cannot fake it.
        state = self._scripted([200])
        self.assertTrue(qa.scroll_aligned("Create and read"))
        columns = {c[3] for c in state["swipes"]}
        self.assertGreaterEqual(len(columns), 3)

    def test_scroll_to_top_until_never_swipes_launcher(self):
        device = self.install("launcher")
        self.assertFalse(qa.scroll_to_top_until(("Search quick access",)))
        self.assertFalse(any(c[:3] == ("shell", "input", "swipe")
                             for c in device.commands))
        self.assertTrue(qa.inventory["failures"])

    def test_print_preview_retaps_when_still_on_picker(self):
        # CI 51486886385: first deck tap missed (picker still
        # composed); the visit must re-tap once, then prove the
        # paper and return to the picker.
        device = self.install("print_picker")
        device.print_missed_taps = 1
        self.assertTrue(
            qa.print_preview_visit("print-preview-light"))
        self.assertEqual(device.screen, "print_picker")
        self.assertEqual(
            self.shots, [("print-preview-light", True)])
        self.assertEqual(qa.inventory["failures"], [])

    def test_print_preview_duplicate_back_fails(self):
        # 564f525 frames: host Back pill + studio arrow both
        # composed (visible ['Back', 'Back', ...]). The visit
        # must fail rather than screenshot the duplicate as proof.
        device = self.install("print_picker")
        original = SCREENS["print_studio"]
        SCREENS["print_studio"] = original + [
            node("", desc="Back", bounds=(53, 200, 200, 300))]
        try:
            self.assertFalse(
                qa.print_preview_visit("print-preview-light"))
        finally:
            SCREENS["print_studio"] = original
        self.assertEqual(device.screen, "print_picker")
        self.assertTrue(any(
            "2 Back controls" in f
            for f in qa.inventory["failures"]))
        self.assertEqual(
            self.shots, [("print-preview-light-unverified", False)])

    def test_print_preview_failure_reports_visible_texts(self):
        device = self.install("print_picker")
        device.print_missed_taps = 99
        self.assertFalse(
            qa.print_preview_visit("print-preview-light"))
        self.assertTrue(any(
            "Choose a deck" in f
            for f in qa.inventory["failures"]))
        self.assertEqual(
            self.shots, [("print-preview-light-unverified", False)])

    def test_keyboard_open_blocks_variant_frame(self):
        device = self.install("library_root")
        device.ime_shown = True
        device.ime_hide_after = None
        ok = qa.verified_screenshot(
            "library-200pct", qa.LIBRARY_HEADINGS,
            absent=qa.MORE_TOP_HEADINGS)
        self.assertFalse(ok)
        self.assertEqual(
            self.shots, [("library-200pct-unverified", False)])
        self.assertTrue(any("keyboard" in f
                            for f in qa.inventory["failures"]))


class QaCrawlVariantSurfaceTest(unittest.TestCase):
    """Pending variant surfaces (check_variant_coverage
    PENDING_VARIANT_FRAMES): reader/create/notebooks/exams/
    exam-paper/study-systems in dark/Potato/Filipino/200%.
    Login is excluded -- unreachable from the demo profile
    without the gated exit-demo/sign-out route -- and Filipino
    navigation must never press system back, whose root guard
    only knows the English tabs."""

    # PENDING_VARIANT_FRAMES minus login, per variant.
    EXPECTED_SURFACES = ("reader", "create", "notebooks", "exams",
                         "exam-paper", "study-systems")

    def setUp(self):
        qa.inventory["failures"] = []
        qa.inventory["screens"] = []
        qa._away_reported[0] = False
        qa._display_height[0] = None
        qa._display_width[0] = None

    def install(self, screen):
        device = FakeDevice(screen)
        qa.dump_nodes = device.dump_nodes
        qa.adb = device.adb
        return device

    def test_plan_covers_pending_surfaces_except_login(self):
        for variant in ("dark", "potato", "filipino", "200pct"):
            self.assertEqual(
                qa.variant_visit_plan(variant),
                tuple(f"{s}-{variant}"
                      for s in self.EXPECTED_SURFACES))
            self.assertNotIn(f"login-{variant}",
                             qa.variant_visit_plan(variant))
        surfaces = [s["surface"] for s in qa.VARIANT_SURFACES]
        self.assertNotIn("login", surfaces)
        # exam-paper has no root entry: it is sat from exams.
        self.assertNotIn("exam-paper", surfaces)

    def test_every_surface_has_both_languages(self):
        for spec in qa.VARIANT_SURFACES:
            self.assertIn(spec["root"], ("library", "review"))
            for lang in ("en", "fil"):
                self.assertTrue(spec["entry"][lang])
                self.assertTrue(spec["needles"][lang])
                # Needles prove the destination, so none may be
                # the entry label that also sits on the root.
                self.assertNotIn(spec["entry"][lang],
                                 spec["needles"][lang])

    def test_filipino_strings_are_the_shipped_ones(self):
        # values-fil tab_*/w2_* and StudyStrings FIL, verbatim;
        # "Proper Exams" is untranslated in FIL as shipped.
        self.assertEqual(
            qa.FIL_TAB_LABELS,
            ("Panimula", "Balik-aral", "Aklatan", "Mag-import",
             "Higit pa"))
        self.assertEqual(qa.VARIANT_BACK_LABEL["fil"], "Bumalik")
        entries = {s["surface"]: s["entry"]["fil"]
                   for s in qa.VARIANT_SURFACES}
        self.assertEqual(entries, {
            "reader": "Mga course at module",
            "create": "Create at Forge",
            "notebooks": "Mga notebook",
            "exams": "Proper Exams",
            "study-systems": "Mga sistema ng pag-aaral",
        })
        self.assertEqual(qa.EXAM_SIT_LABEL["fil"],
                         "Simulan ang exam")
        self.assertEqual(qa.EXAM_PAPER_NEEDLES["fil"],
                         ("ang nasagutan",))

    def test_wait_for_any_second_needle_and_absent(self):
        self.install("hub_top")
        self.assertIsNotNone(qa.wait_for_any(
            ("No such heading", "Exam sitting"), attempts=2))
        self.assertIsNone(qa.wait_for_any(
            ("No such heading",), attempts=2))

    def test_fil_root_detection_and_leave_via_bumalik(self):
        fil_tabs = [node(label, bounds=(i * 200, 1750,
                                        i * 200 + 180, 1900))
                    for i, label in enumerate(qa.FIL_TAB_LABELS)]
        SCREENS["fil_root"] = fil_tabs + [node("Aklatan")]
        SCREENS["fil_reader"] = [
            node("Bumalik", bounds=(0, 0, 200, 100)),
            node("Mga kurso, module at cheat sheet")]
        BACK_TO["fil_reader"] = "fil_root"
        try:
            device = self.install("fil_reader")
            self.assertFalse(qa._fil_at_root())
            self.assertTrue(
                qa._fil_leave_to_root("leaving variant reader"))
            self.assertEqual(device.screen, "fil_root")
            self.assertTrue(qa._fil_at_root())
            # The English root guard cannot see this root, which
            # is exactly why no system back may be pressed here.
            self.assertFalse(qa.on_tab_root(device.dump_nodes()))
            self.assertFalse(any("keyevent" in c
                                 for c in device.commands))
            self.assertEqual(qa.inventory["failures"], [])
        finally:
            SCREENS.pop("fil_root", None)
            SCREENS.pop("fil_reader", None)
            BACK_TO.pop("fil_reader", None)

    def test_fil_leave_without_back_bar_uses_system_back(self):
        # Reader hub under Filipino labels composes no Bumalik
        # bar and no tab bar (CI 51824526334 stranded there).
        # Not at a root, so system back pops the pushed
        # destination; it must never be pressed at a FIL root
        # (covered by the Bumalik test above: zero keyevents).
        fil_tabs = [node(label, bounds=(i * 200, 1750,
                                        i * 200 + 180, 1900))
                    for i, label in enumerate(qa.FIL_TAB_LABELS)]
        SCREENS["fil_root"] = fil_tabs + [node("Aklatan")]
        SCREENS["fil_reader_nobar"] = [
            node("Mga kurso, module at cheat sheet")]
        BACK_TO["fil_reader_nobar"] = "fil_root"
        try:
            device = self.install("fil_reader_nobar")
            self.assertTrue(
                qa._fil_leave_to_root("leaving variant reader"))
            self.assertEqual(device.screen, "fil_root")
            self.assertTrue(any("keyevent" in c
                                for c in device.commands))
            self.assertEqual(qa.inventory["failures"], [])
        finally:
            SCREENS.pop("fil_root", None)
            SCREENS.pop("fil_reader_nobar", None)
            BACK_TO.pop("fil_reader_nobar", None)

    def _run_visits(self, variant, lang, tap_results=None):
        shots, roots, leaves = [], [], []
        tap_results = tap_results or {}
        with mock.patch.object(
                qa, "_variant_go_root",
                side_effect=lambda l, r: roots.append((l, r))), \
                mock.patch.object(
                    qa, "_variant_leave",
                    side_effect=lambda l, r, context:
                    leaves.append((l, r))), \
                mock.patch.object(
                    qa, "tap_entry_label",
                    side_effect=lambda label, attempts=40:
                    tap_results.get(label, True)), \
                mock.patch.object(
                    qa, "tap_label",
                    side_effect=lambda label, attempts=14:
                    tap_results.get(label, True)), \
                mock.patch.object(
                    qa, "wait_for_any",
                    side_effect=lambda needles, attempts=10: [1]), \
                mock.patch.object(
                    qa, "verified_screenshot",
                    side_effect=lambda name, needles:
                    shots.append(name) or True), \
                mock.patch.object(qa, "back"), \
                mock.patch.object(qa, "_tap_back_bar",
                                  return_value=True):
            qa.variant_surface_visits(variant, lang=lang)
        return shots, roots, leaves

    def test_visits_capture_plan_in_order_each_variant(self):
        for variant, lang in (("dark", "en"), ("potato", "en"),
                              ("filipino", "fil"),
                              ("200pct", "en")):
            shots, roots, leaves = self._run_visits(variant, lang)
            self.assertEqual(tuple(shots),
                             qa.variant_visit_plan(variant))
            # Every surface starts and ends at its root, so the
            # variant restore always runs from a known place.
            self.assertEqual(len(roots), len(qa.VARIANT_SURFACES))
            self.assertEqual(roots, leaves)
            self.assertTrue(all(l == lang for l, _ in roots))
        self.assertEqual(qa.inventory["failures"], [])

    def test_find_entry_matches_merged_desc_prefix(self):
        nodes = [
            node("", desc="Create & Forge. Build decks, modules",
                 bounds=(0, 400, 1000, 700)),
            node("About Create & Forge. More", bounds=(0, 800, 1000, 900)),
        ]
        self.assertEqual(qa.find_entry(nodes, "Create & Forge"),
                         (0, 400, 1000, 700))
        self.assertIsNone(qa.find_entry(nodes, "Notebooks"))

    def test_find_entry_matches_deck_row_merged_desc_segment(self):
        # LightDeckRow merges desc="$action. $title. $subtitle.
        # $meta": the deck title is a middle segment, never the
        # prefix the feature-entry rows use. The named-deck hunt
        # must still match the merged row when no exact title
        # text node is dumped.
        nodes = [
            node("", desc="Open deck. Demo: English at Filipino. "
                          "A small original starter deck. "
                          "English / Filipino",
                 bounds=(53, 1070, 1027, 1355)),
            node("", desc="Open deck. Demo: Math 10 Warm-Up. "
                          "A small original starter deck.",
                 bounds=(53, 1390, 1027, 1600)),
        ]
        self.assertEqual(
            qa.find_entry(nodes, "Demo: English at Filipino"),
            (53, 1070, 1027, 1355))

    def test_missing_entry_fails_loudly_and_continues(self):
        shots, _, _ = self._run_visits(
            "dark", "en", tap_results={"Create & Forge": False})
        self.assertNotIn("create-dark", shots)
        self.assertIn("reader-dark", shots)
        self.assertIn("study-systems-dark", shots)
        self.assertTrue(any("Create & Forge" in f
                            for f in qa.inventory["failures"]))

    def test_root_top_needles_are_shipped_list_internal_strings(self):
        # CI 51865735580: create/notebooks 200pct entries stranded
        # above the viewport. The pin needles must be the real
        # values/values-fil strings from the first list items --
        # never a tab/entry label (composed at any offset or on
        # the wrong root) and never fixed-header text.
        self.assertEqual(qa.VARIANT_ROOT_TOP_NEEDLES, {
            "en": {"library": ("Search decks and cards",
                               "decks shown"),
                   "review": ("Start Daily Review",
                              "Review one deck",
                              "Nothing to review")},
            "fil": {"library": ("Maghanap ng deck at card",
                                "deck ang ipinapakita"),
                    "review": ("Simulan ang Daily Review",
                               "Balikan ang isang deck",
                               "Walang babalikan")},
        })
        entries = {s["entry"][lang] for s in qa.VARIANT_SURFACES
                   for lang in ("en", "fil")}
        tabs = set(qa.TAB_LABELS) | set(qa.FIL_TAB_LABELS)
        for roots in qa.VARIANT_ROOT_TOP_NEEDLES.values():
            self.assertEqual(set(roots), {"library", "review"})
            for needles in roots.values():
                self.assertTrue(needles)
                self.assertFalse(set(needles) & entries)
                self.assertFalse(set(needles) & tabs)

    def test_go_root_pins_library_and_review_both_languages(self):
        calls = []
        with mock.patch.object(qa, "go_library"), \
                mock.patch.object(qa, "go_home"), \
                mock.patch.object(qa, "go_more"), \
                mock.patch.object(qa, "_fil_go_tab",
                                  return_value=True), \
                mock.patch.object(qa, "tap_label",
                                  return_value=True), \
                mock.patch.object(
                    qa, "scroll_to_top_until",
                    side_effect=lambda needles, pin_top=False:
                    calls.append((needles, pin_top)) or True):
            for lang in ("en", "fil"):
                for root in ("library", "review"):
                    self.assertTrue(qa._variant_go_root(lang, root))
            # More/Home carry no entry hunt (go_more already
            # pins); they must not gain a second scroll-to-top.
            self.assertTrue(qa._variant_go_root("en", "more"))
            self.assertTrue(qa._variant_go_root("en", "home"))
            self.assertTrue(qa._variant_go_root("fil", "more"))
        self.assertEqual(calls, [
            (qa.VARIANT_ROOT_TOP_NEEDLES[lang][root], True)
            for lang in ("en", "fil")
            for root in ("library", "review")])

    def test_go_root_fil_tab_failure_skips_pin(self):
        # A Filipino tab that never tapped means we may not be on
        # the root at all; pinning would swipe a pushed
        # destination hunting a root needle.
        with mock.patch.object(qa, "_fil_go_tab",
                               return_value=False), \
                mock.patch.object(qa, "scroll_to_top_until") as pin:
            self.assertFalse(qa._variant_go_root("fil", "library"))
        pin.assert_not_called()

    def _deep_library(self, top_label, steps=9):
        # Preserved Library scroll `steps` screens deep at 200%
        # (CI 51865735580): the search label is disposed until
        # the list reaches its top, deck-row bounds shift as it
        # moves, and only the true top repeats a signature.
        state = {"steps": steps, "swipes": []}

        def dump():
            if state["steps"] == 0:
                return tab_nodes() + [
                    node(top_label, bounds=(53, 300, 900, 420)),
                    node("Demo: Science 10 Essentials",
                         bounds=(53, 600, 900, 900))]
            y = 300 + state["steps"] * 10
            return tab_nodes() + [
                node("Demo: Science 10 Essentials",
                     bounds=(53, y, 900, y + 300))]

        def adb(*args):
            if args[:3] == ("shell", "input", "swipe"):
                state["swipes"].append(args)
                if int(args[6]) > int(args[4]):
                    state["steps"] = max(0, state["steps"] - 1)
            out = ("mInputShown=false mShowRequested=false"
                   if args[:2] == ("shell", "dumpsys")
                   else "Physical size: 1080x1920"
                   if args[:2] == ("shell", "wm") else "")
            return types.SimpleNamespace(stdout=out, returncode=0)

        qa.dump_nodes = dump
        qa.adb = adb
        return state

    def test_go_root_library_pins_from_deep_preserved_scroll(self):
        # The old path (go_library 3 swipe_downs, twice) travels
        # 6 screens; this root sits 9 deep, so Create/Notebooks
        # stayed above the viewport. The pin must keep swiping
        # until the top needle composes and the list stops.
        state = self._deep_library("Search decks and cards")
        with mock.patch.object(qa, "go_library"):
            self.assertTrue(qa._variant_go_root("en", "library"))
        self.assertEqual(state["steps"], 0)
        self.assertGreater(len(state["swipes"]), 6)
        self.assertIsNotNone(qa.find_containing(
            qa.dump_nodes(), "Search decks and cards"))
        self.assertEqual(qa.inventory["failures"], [])

    def test_go_root_fil_library_pins_from_deep_scroll(self):
        # Filipino worked before the pin; it must keep working
        # through the same needle-driven path with FIL needles,
        # never system back at the root.
        state = self._deep_library("Maghanap ng deck at card")
        with mock.patch.object(qa, "_fil_go_tab",
                               return_value=True):
            self.assertTrue(qa._variant_go_root("fil", "library"))
        self.assertEqual(state["steps"], 0)
        self.assertGreater(len(state["swipes"]), 6)
        self.assertIsNotNone(qa.find_containing(
            qa.dump_nodes(), "Maghanap ng deck at card"))
        self.assertEqual(qa.inventory["failures"], [])


class QaCrawlAlignTest(unittest.TestCase):
    """Exact-anchor alignment (b510435 pixel report 1/5): the
    11 changed frames were exactly the scroll_aligned
    More/More-tiles captures; pin-to-top frames stayed ok. The
    old acceptance (+/-8px, +/-40px after 3 corrections,
    +/-120px at budget end) plus uncompensated touch slop made
    the landing offset depend on the starting offset. These
    tests pin the replacement: slop-compensated slow drags,
    learned slop, same-side backoff, delta == 0 only."""

    def setUp(self):
        qa.inventory["failures"] = []
        qa._away_reported[0] = False
        qa._display_height[0] = None
        qa._display_width[0] = None

    def test_align_drag_compensates_slop_and_caps_step(self):
        # A 30px correction needs a 78px drag at the initial
        # 48px slop estimate; the old 32px floor drag was
        # at/under Compose touch slop and moved ~nothing.
        self.assertEqual(qa._align_drag(30, 48), 78)
        self.assertEqual(qa._align_drag(-30, 48), -78)
        self.assertEqual(qa._align_drag(2000, 48), 528)
        self.assertEqual(qa._align_drag(0, 48), 0)
        self.assertEqual(qa._align_drag(1, 48), 49)
        # Float slop estimate floors, never biases 1px past.
        self.assertEqual(qa._align_drag(30, 47.25), 77)

    def test_align_duration_releases_below_fling_velocity(self):
        for drag in (49, 78, 178, 528, -528):
            duration = qa._align_duration_ms(drag)
            # <= ~111px/s, under the ~131px/s minimum fling
            # velocity at the Nexus 5X density.
            self.assertLessEqual(abs(drag) * 1000 / duration, 112)

    def test_align_plan_backs_off_small_overshoot_only(self):
        # Per-(direction, regime) estimates: backoff/coarse
        # down-drags use the down/approach estimate, small
        # corrections the up/correction estimate.
        slops = {("up", "approach"): 21, ("up", "correction"): 21,
                 ("down", "approach"): 23,
                 ("down", "correction"): 23}
        drag, backoff, desired, regime = qa._align_plan(-30, slops)
        self.assertTrue(backoff)
        self.assertEqual(drag, qa._align_drag(-150, 23))
        self.assertEqual((desired, regime),
                         (-150, ("down", "approach")))
        # Far above the anchor is a coarse approach, not a
        # backoff; below the anchor approaches directly.
        self.assertEqual(qa._align_plan(-600, slops)[:2],
                         (-503, False))
        self.assertEqual(qa._align_plan(30, slops),
                         (51, False, 30, ("up", "correction")))
        self.assertEqual(qa._align_plan(121, slops),
                         (142, False, 121, ("up", "approach")))
        # Regime separation (a166148): a correction-regime
        # lesson must not move the approach drag, and vice
        # versa -- conflating them limit-cycled 'Study' at
        # delta=-1px and 'Account and settings' at +4px.
        slops[("up", "correction")] = 35
        self.assertEqual(qa._align_plan(121, slops)[0], 142)
        self.assertEqual(qa._align_plan(30, slops)[0], 65)
        # Integral bias adds verbatim to its regime's drag.
        self.assertEqual(
            qa._align_plan(121, slops,
                           {("up", "approach"): -1})[0], 141)
        # Negative up estimate (coast > eaten slop): a 30px
        # approach drag would be wrong-signed, so back off
        # below the anchor and approach from further out.
        slops[("up", "correction")] = -40
        drag, backoff, desired, regime = qa._align_plan(30, slops)
        self.assertTrue(backoff)
        self.assertEqual(drag, qa._align_drag(-90, 23))

    def test_align_learn_slop_models(self):
        # Slop-consumed model: drag 177 moves the heading 130
        # (47px eaten); within 1px of the measured slop the
        # estimate snaps to it instead of approaching it
        # asymptotically (from below, flooring the estimate
        # would stall every correction 1px short of crossing
        # the slop: delta=1, drag=47, movement=0, forever).
        self.assertEqual(
            qa._align_learn(48, 130, 177, 0), 47.0)
        self.assertEqual(
            qa._align_learn(46.6, 1, 47, 1), 47.0)
        # Jump-to-finger model: drag 178 moves it 178, overshoot
        # to -48; slop estimate falls toward 0.
        self.assertEqual(
            qa._align_learn(48, 130, 178, -48), 12.0)
        # Coast past the finger: drag 100 moves it 125, implied
        # slop -25; the estimate may go negative instead of
        # clipping at 0 and overshooting every approach.
        self.assertEqual(
            qa._align_learn(48, 100, 100, -25), -6.75)
        # No movement: slop estimate grows toward the drag, so
        # the next correction drags further (or proves a clamp).
        self.assertEqual(
            qa._align_learn(48, 30, 78, 30), 70.5)
        # Movement opposite the drag (relayout/bounce) teaches
        # nothing.
        self.assertEqual(
            qa._align_learn(48, 30, 78, 60), 48)

    def test_align_bounds_prefers_heading_text_over_desc(self):
        # The Potato switch can carry desc="Potato mode" with
        # smaller bounds than the heading text; the anchor must
        # stay the heading, not switch identity with composition.
        nodes = [
            node("", desc="Potato mode", bounds=(800, 185, 950, 265)),
            node("Potato mode", bounds=(105, 175, 500, 245)),
        ]
        self.assertEqual(qa._align_bounds(nodes, "Potato mode"),
                         (105, 175, 500, 245))
        self.assertEqual(
            qa._align_bounds(nodes[:1], "Potato mode"),
            (800, 185, 950, 265))
        self.assertIsNone(qa._align_bounds(nodes, "Theme"))

    def _physics(self, start_y, model, label="Create and read"):
        # Heading top at state["y"]; a swipe drag (finger travel,
        # + = up) moves it by model(drag, duration_ms, y).
        state = {"y": start_y, "swipes": []}

        def dump():
            return tab_nodes() + [
                node(label, bounds=(53, state["y"], 900,
                                    state["y"] + 100))]

        def adb(*args):
            if args[:3] == ("shell", "input", "swipe"):
                drag = int(args[4]) - int(args[6])
                state["swipes"].append(args)
                state["y"] -= model(drag, int(args[7]),
                                     state["y"])
            out = ("mInputShown=false mShowRequested=false"
                   if args[:2] == ("shell", "dumpsys")
                   else "Physical size: 1080x1920"
                   if args[:2] == ("shell", "wm") else "")
            return types.SimpleNamespace(stdout=out, returncode=0)

        qa.dump_nodes = dump
        qa.adb = adb
        return state

    def test_align_converges_exact_under_drag_physics_models(self):
        def slop_model(drag, _ms, _y):
            # Compose touch slop consumed: net = drag - 47px.
            return (1 if drag > 0 else -1) * max(0, abs(drag) - 47)

        def jump_model(drag, _ms, _y):
            # Slop crossed, then content jumps to the finger.
            return drag if abs(drag) > 47 else 0

        def fling_model(drag, ms, _y):
            # Slop model plus coast above fling velocity; the
            # slow release should keep this term at zero.
            velocity = abs(drag) * 1000 // ms
            coast = max(0, velocity - 130) // 5
            return slop_model(drag, ms, _y) + \
                (1 if drag > 0 else -1) * coast

        for model in (slop_model, jump_model, fling_model):
            # Starting offsets: deep below, just below, 1px off,
            # overshot above, far above (chip-hunt landings).
            for delta in (1300, 430, 121, 30, 1, -1, -30, -600):
                state = self._physics(170 + delta, model)
                self.assertTrue(
                    qa.scroll_aligned("Create and read"),
                    f"{model.__name__} from delta={delta}")
                self.assertEqual(state["y"], 170,
                                 f"{model.__name__} delta={delta}")
                self.assertLessEqual(len(state["swipes"]),
                                     qa.ALIGN_MAX_DRAGS)

    def test_align_converges_under_direction_asymmetric_slop(self):
        # bd3711c crawl (run 51913472489): every More pin landed
        # exact top=170 except 'Wika ng system', which exhausted
        # 18 drags at last delta=118px, slop=22.7px, capturing
        # more-filipino unpinned. That signature is reproduced
        # exactly by up-drags eating 21px of slop and down-drags
        # 23px under the old single shared estimate: the
        # approach overshoots by the 2px asymmetry, the backoff
        # (planned with the approach's lesson) lands at
        # delta=118, and the pair limit-cycles 118 <-> -1 for
        # the whole budget. Per-direction estimates must land
        # the exact anchor from every starting offset, for the
        # observed asymmetry, its mirror, and wider ones.
        def asymmetric(slop_up, slop_down,
                       coast_up=0, coast_down=0):
            def model(drag, _ms, _y):
                if drag > 0:
                    return max(0, drag - slop_up) + coast_up
                return -(max(0, -drag - slop_down) + coast_down)
            return model

        # (slop_up, slop_down, coast_up, coast_down); the coast
        # cases make the effective slop negative in one
        # direction, the other limit-cycle class.
        for params in ((21, 23, 0, 0), (23, 21, 0, 0),
                       (21, 35, 0, 0), (35, 21, 0, 0),
                       (21, 23, 30, 5), (21, 23, 5, 30)):
            model = asymmetric(*params)
            for delta in (1300, 430, 121, 30, 1, -1, -30, -600):
                state = self._physics(
                    170 + delta, model, label="Wika ng system")
                self.assertTrue(
                    qa.scroll_aligned("Wika ng system"),
                    f"params {params} from delta={delta}")
                self.assertEqual(
                    state["y"], 170,
                    f"params {params} delta={delta}")
                self.assertLessEqual(len(state["swipes"]),
                                     qa.ALIGN_MAX_DRAGS)

    def test_align_converges_under_position_dependent_slop(self):
        # a166148 crawl (run 51922931193): Filipino pin landed
        # and every variant More pin landed, but 'Study'
        # exhausted 18 drags at last delta=-1px (slop
        # up=22.3/down=25.0) and 'Account and settings' at
        # delta=+4px (up=25.1/down=22.2), frames 117/119
        # unpinned; even the successful 'Create and read' pin
        # took 17 drags. Constant asymmetric slop converges in
        # <=8 simulated drags, so the device's effective slop
        # must vary with scroll position/content under the
        # finger: approach drags and small correction drags
        # then eat different slop, and one estimate per
        # direction limit-cycles 120 -> small-positive -> -1
        # (the Study/Account signatures are the two parities).
        # These models reproduce that cycle under the old
        # controller; regime-separated estimates plus the
        # repeat-landing integral bias must land the exact
        # anchor (delta == 0, never an acceptance band).
        def position_dependent(period, amp, base_up, base_down):
            def model(drag, _ms, y):
                offset = ((y // period) % amp) - (amp // 2)
                slop = (base_up if drag > 0 else base_down) \
                    + offset
                return (1 if drag > 0 else -1) * \
                    max(0, abs(drag) - slop)
            return model

        # (label, period, amp, base_up, base_down): Study's
        # final estimates were up<down, Account's up>down.
        for label, period, amp, base_up, base_down in (
                ("Study", 53, 7, 22, 25),
                ("Study", 37, 9, 22, 25),
                ("Account and settings", 53, 7, 25, 22),
                ("Account and settings", 71, 5, 25, 22)):
            model = position_dependent(period, amp,
                                       base_up, base_down)
            for delta in (900, 600, 430, 121, 30, 4, -1, -30):
                state = self._physics(170 + delta, model,
                                      label=label)
                self.assertTrue(
                    qa.scroll_aligned(label),
                    f"{label} period={period} amp={amp} "
                    f"from delta={delta}")
                self.assertEqual(state["y"], 170,
                                 f"{label} delta={delta}")
                self.assertLessEqual(len(state["swipes"]),
                                     qa.ALIGN_MAX_DRAGS)

    def test_align_converges_under_regime_asymmetric_slop(self):
        # Same a166148 class, other axis: small correction
        # drags eat extra slop beyond the approach drags'
        # (short drags over the anchor's own row vs long drags
        # over tile rows), asymmetric by direction. A shared
        # per-direction estimate overshoots every correction
        # by the regime gap and cycles through the backoff.
        def regime_asymmetric(base_up, base_down, extra):
            def model(drag, _ms, _y):
                slop = (base_up if drag > 0 else base_down) \
                    + (extra if abs(drag) < 60 else 0)
                return (1 if drag > 0 else -1) * \
                    max(0, abs(drag) - slop)
            return model

        for label, base_up, base_down, extra in (
                ("Study", 22, 25, 8),
                ("Account and settings", 25, 22, 12),
                ("Account and settings", 25, 22, 20)):
            model = regime_asymmetric(base_up, base_down, extra)
            for delta in (600, 430, 121, 30, 4, -1, -30):
                state = self._physics(170 + delta, model,
                                      label=label)
                self.assertTrue(
                    qa.scroll_aligned(label),
                    f"{label} extra={extra} from delta={delta}")
                self.assertEqual(state["y"], 170,
                                 f"{label} delta={delta}")
                self.assertLessEqual(len(state["swipes"]),
                                     qa.ALIGN_MAX_DRAGS)

    def test_pinned_screenshot_captures_and_fails_on_miss(self):
        # A missed pin must still capture (skipping renumbers
        # every later frame) but record a crawl failure.
        shots = []
        with mock.patch.object(qa, "scroll_aligned",
                               return_value=False), \
                mock.patch.object(
                    qa, "screenshot",
                    side_effect=lambda name: shots.append(name)
                    or True):
            self.assertTrue(
                qa.pinned_screenshot("more-tiles-dark",
                                     "Create and read"))
        self.assertEqual(shots, ["more-tiles-dark"])
        self.assertTrue(any("more-tiles-dark" in f
                            for f in qa.inventory["failures"]))

    def test_pinned_screenshot_quiet_on_pin(self):
        shots = []
        with mock.patch.object(qa, "scroll_aligned",
                               return_value=True), \
                mock.patch.object(
                    qa, "verified_screenshot",
                    side_effect=lambda name, needles:
                    shots.append(name) or True):
            self.assertTrue(qa.pinned_screenshot(
                "more-dark", "Theme", qa.MORE_LIST_HEADINGS))
        self.assertEqual(shots, ["more-dark"])
        self.assertEqual(qa.inventory["failures"], [])

    def test_study_smoke_align_machinery_matches(self):
        # study-smoke.py's align_containing (07-study-check-
        # feedback) ports this exact-pin machinery instead of
        # importing it (standalone hyphenated CI entry points,
        # same convention as clear_bottom). Pin the two copies
        # together: a constant or helper change here that is
        # not mirrored there reopens the acceptance-window
        # flaw on the feedback frame.
        spec = importlib.util.spec_from_file_location(
            "study_smoke_align",
            os.path.join(os.path.dirname(__file__),
                         "study-smoke.py"))
        smoke = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(smoke)
        for name in ("ALIGN_BACKOFF_PX", "ALIGN_MAX_STEP_PX",
                     "ALIGN_SLOP_INIT_PX", "ALIGN_SLOP_MAX_PX",
                     "ALIGN_MAX_DRAGS", "ALIGN_CORRECTION_MAX_PX",
                     "_ALIGN_COLUMNS"):
            self.assertEqual(getattr(qa, name),
                             getattr(smoke, name), name)
        for delta in (-600, -200, -30, -1, 0, 1, 30, 121, 600):
            for slop in (-40, 0, 21, 47.25, 48, 96):
                self.assertEqual(qa._align_drag(delta, slop),
                                 smoke._align_drag(delta, slop))
            self.assertEqual(qa._align_duration_ms(delta),
                             smoke._align_duration_ms(delta))
            self.assertEqual(qa._align_regime(delta),
                             smoke._align_regime(delta))
        slops = {("up", "approach"): 21, ("up", "correction"): 35,
                 ("down", "approach"): 23,
                 ("down", "correction"): -40}
        biases = {("up", "approach"): -1,
                  ("down", "approach"): 3}
        for delta in (-600, -30, 30, 121, 600):
            self.assertEqual(qa._align_plan(delta, slops, biases),
                             smoke._align_plan(delta, slops,
                                               biases))
        for args in ((48, 130, 177, 0), (48, 130, 178, -48),
                     (48, 100, 100, -25), (48, 30, 78, 30),
                     (48, 30, 78, 60)):
            self.assertEqual(qa._align_learn(*args),
                             smoke._align_learn(*args))



class QaCrawlClearBottomTest(unittest.TestCase):
    """CI 51932644730: 'Start Daily Review' sliced by the Home
    content viewport above the shell demo strip -- clipped
    bounds (116,1452,964,1492) looked on-screen, four centre
    taps were eaten, the study session never composed. Tap
    hunts must scroll such a target clear of the strip/bottom
    bar before tapping, and tap anyway if it cannot move."""

    def setUp(self):
        qa._display_height[0] = 1920
        qa._display_width[0] = 1080
        self.commands = []
        qa.adb = lambda *args: self.commands.append(args) or \
            types.SimpleNamespace(stdout="", returncode=0)

    def home_nodes(self, start_bounds):
        return [
            node("Start Daily Review", bounds=start_bounds),
            node("Demo profile \u2014 sample decks only",
                 bounds=(100, 1520, 900, 1560)),
        ] + [node(label, bounds=(i * 200, 1610, i * 200 + 180, 1794))
             for i, label in enumerate(qa.TAB_LABELS)]

    def test_clear_bottom_uses_strip_and_tabs(self):
        nodes = self.home_nodes((116, 1452, 964, 1492))
        self.assertEqual(qa.clear_bottom(nodes, 1794), 1480)
        self.assertEqual(qa.clear_bottom([], 1794), 1754)

    def library_nodes(self, with_title_text=True):
        # Library at rest (104-library-light geometry): the
        # in-content DemoBanner near the top carries the shell
        # strip's exact title plus its explanation in the merged
        # description; the named demo deck row is fully visible
        # below it. The old prefix match read the banner as
        # shell furniture, clear_bottom collapsed to ~535, and
        # the occluded-nudge flung the row away (d4ebca8,
        # 93c8973: "no demo deck row tappable in Library").
        nodes = [
            node("", desc="Demo profile \u2014 sample decks "
                          "only. You are in the demo. These "
                          "sample decks are separate from "
                          "your library",
                 bounds=(53, 575, 1027, 660)),
            node("Search decks and cards",
                 bounds=(53, 720, 500, 770)),
            node("", desc="Open deck. Demo: English at "
                          "Filipino. A small original starter "
                          "deck. English / Filipino",
                 bounds=(53, 1070, 1027, 1355)),
        ]
        if with_title_text:
            nodes.append(node("Demo: English at Filipino",
                              bounds=(210, 1090, 680, 1140)))
        nodes += [node(label,
                       bounds=(i * 200, 1610, i * 200 + 180, 1794))
                  for i, label in enumerate(qa.TAB_LABELS)]
        return nodes

    def test_clear_bottom_ignores_in_content_demo_banner(self):
        # Only the bottom bar limits the tap zone on Library;
        # the banner at the top is content, not furniture.
        self.assertEqual(
            qa.clear_bottom(self.library_nodes(), 1920), 1570)

    def test_tap_entry_label_taps_visible_deck_row_no_swipe(self):
        for with_title_text in (True, False):
            self.commands = []
            nodes = self.library_nodes(with_title_text)
            qa.dump_nodes = lambda nodes=nodes: nodes
            self.assertTrue(qa.tap_entry_label(
                "Demo: English at Filipino", attempts=4))
            kinds = [c[2] for c in self.commands
                     if c[:2] == ("shell", "input")]
            self.assertEqual(kinds, ["tap"])

    def test_tap_label_scrolls_clipped_target_clear(self):
        screens = [self.home_nodes((116, 1452, 964, 1492)),
                   self.home_nodes((116, 1200, 964, 1340))]
        qa.dump_nodes = lambda: screens.pop(0) if screens \
            else self.home_nodes((116, 1200, 964, 1340))
        self.assertTrue(qa.tap_label("Start Daily Review",
                                     attempts=4))
        kinds = [c[2] for c in self.commands
                 if c[:2] == ("shell", "input")]
        self.assertEqual(kinds, ["swipe", "tap"])
        tap = [c for c in self.commands
               if c[:3] == ("shell", "input", "tap")][0]
        self.assertEqual((tap[3], tap[4]), ("540", "1270"))

    def test_tap_label_taps_anyway_when_target_cannot_move(self):
        qa.dump_nodes = lambda: self.home_nodes((116, 1452, 964, 1492))
        self.assertTrue(qa.tap_label("Start Daily Review",
                                     attempts=6))
        kinds = [c[2] for c in self.commands
                 if c[:2] == ("shell", "input")]
        self.assertEqual(kinds, ["swipe", "swipe", "tap"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
