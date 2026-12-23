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
    "launcher": [node("Gmail", package=LAUNCHER),
                 node("Home screen 1 of 1", package=LAUNCHER)],
}

# Back/tap-Back transitions; root -> launcher is the exit the
# guards must never trigger.
BACK_TO = {"cram": "hub_scrolled", "hub_scrolled": "hub_scrolled",
           "hub_top": "root", "root": "launcher",
           "more_root": "launcher", "keyboard": "more_root",
           "launcher": "launcher"}


class FakeDevice:
    def __init__(self, screen):
        self.screen = screen
        self.visited = [screen]
        self.commands = []
        self.ime_requested = False
        self.ime_shown = False

    def go(self, screen):
        self.screen = screen
        self.visited.append(screen)

    def dump_nodes(self):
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
            self.go(BACK_TO[self.screen])
        elif args[:3] == ("shell", "input", "tap"):
            # In-app Back bar sits at the top-left in the fixtures.
            if int(args[4]) < 150 and self.screen in BACK_TO:
                self.go(BACK_TO[self.screen])
        elif args[:3] == ("shell", "input", "swipe"):
            # Finger down (end below start) scrolls toward the top.
            if int(args[6]) > int(args[4]) and \
                    self.screen == "hub_scrolled":
                self.go("hub_top")
        return types.SimpleNamespace(stdout=out, returncode=0)


class QaCrawlGuardTest(unittest.TestCase):
    def setUp(self):
        qa.inventory["failures"] = []
        qa.inventory["screens"] = []
        qa._away_reported[0] = False
        qa._display_height[0] = None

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


if __name__ == "__main__":
    unittest.main(verbosity=2)
