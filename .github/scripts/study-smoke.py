#!/usr/bin/env python3
"""API 26 emulator smoke: open the demo review, reach feedback.

Drives the real app (MainActivity -> demo profile -> Daily Review)
through UIAutomator dumps: tap "Start Daily Review", wait for the
first question, then take the one path that works for every question
type without knowing which type was dealt first (Skip, or
Show answer -> Good for a flashcard) and assert the feedback card
and Next/Finish appear.

The deterministic answer -> Check answer -> feedback assertions for
all nine types live in the Compose instrumentation tests
(feature/home/src/androidTest/.../StudySessionScreenTest.kt), which
CI runs on the same emulator right after this script. This script's
job is the real navigation + feedback composition in the real app,
which is where the 2026-12-20 Check crash lived.

Exit 0 on success, 1 with a diagnostic dump tail on failure.
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "io.github.frxdwashere.knowly"
SHOTS_DIR = os.environ.get("KNOWLY_SCREENSHOTS_DIR", "screenshots")
DUMP_PATH = "/sdcard/window_dump.xml"


def adb(*args):
    return subprocess.run(
        ["adb", *args], capture_output=True, text=True, timeout=60,
    )


def dump_nodes():
    """Return [(text, content_desc, (x1, y1, x2, y2)), ...] or []."""
    adb("shell", "uiautomator", "dump", DUMP_PATH)
    result = adb("shell", "cat", DUMP_PATH)
    xml = result.stdout
    start = xml.find("<?xml")
    if start < 0:
        return []
    try:
        root = ET.fromstring(xml[start:])
    except ET.ParseError:
        return []
    nodes = []
    for node in root.iter("node"):
        bounds = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",
                          node.get("bounds", ""))
        if not bounds:
            continue
        nodes.append((
            node.get("text", ""),
            node.get("content-desc", ""),
            tuple(int(v) for v in bounds.groups()),
        ))
    return nodes


_display_height = [None]


def display_height():
    # Real display height: UIAutomator bounds for composed-but-
    # offscreen items exceed it, and using the max node bottom as
    # the screen height let tap_label tap below the fold (login
    # demo CTA, 39b9b7c smoke).
    if _display_height[0] is None:
        result = adb("shell", "wm", "size")
        match = re.search(r"(\d+)x(\d+)", result.stdout)
        _display_height[0] = int(match.group(2)) if match else 1920
    return _display_height[0]


def screen_height(nodes):
    return min(
        max((b[3] for _, _, b in nodes), default=1920),
        display_height(),
    )


def find(nodes, label):
    # Smallest-area match: skip zero-area merged semantics and
    # full-screen surfaces carrying the same label (login demo
    # CTA); tapping either misses the real control.
    matches = [
        bounds for text, desc, bounds in nodes
        if (text == label or desc == label)
        and bounds[2] > bounds[0] and bounds[3] > bounds[1]
    ]
    if not matches:
        return None
    return min(matches, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))


def find_containing(nodes, needle):
    for text, desc, bounds in nodes:
        if (needle in text or needle in desc) and \
                bounds[2] > bounds[0] and bounds[3] > bounds[1]:
            return bounds
    return None


# Bottom-bar tab labels (the smoke drives the English shell).
TAB_LABELS = ("Home", "Review", "Library", "Import", "More")


def find_tab(nodes, label):
    """Bounds of bottom-bar item `label`, or None.

    Bar items live in the bottom strip and merge label + badge
    into their content-desc ("Review. 3 due"), while destination
    headings repeat the same words ("Library") higher up: only a
    bottom-strip match is the bar item."""
    height = screen_height(nodes)
    matches = [
        bounds for text, desc, bounds in nodes
        if (text == label or desc == label
            or desc.startswith(label + ". "))
        and bounds[2] > bounds[0]
        and bounds[1] >= height * 0.80
        and bounds[3] <= height
    ]
    if not matches:
        return None
    return min(matches, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))


def bottom_bar_present(nodes=None):
    """Bar up = at least three tab items in the bottom strip
    (Review's badge description can hide its exact label)."""
    nodes = nodes if nodes is not None else dump_nodes()
    return sum(
        1 for label in TAB_LABELS if find_tab(nodes, label) is not None
    ) >= 3


# Shell demo strip (Home only, EN/FIL): it sits in the shell
# column between the content viewport and the bottom bar, so
# the viewport's clip edge is the strip's top, not the screen
# bottom. A control sliced by that edge reports clipped bounds
# whose centre still looks on-screen, but the tap lands on the
# visible sliver at the clip boundary and is eaten (CI
# 51932644730: 'Start Daily Review' bounds (116,1452,964,1492),
# four centre taps, session never composed; the previous run's
# taller sliver (116,1423,964,1492) happened to register).
DEMO_STRIP_PREFIX = "Demo profile \u2014"


def clear_bottom(nodes, height):
    """Lowest y a tap target's bottom may reach and still be
    fully clear of the shell furniture below the content
    viewport: the demo strip (its text top minus the banner's
    own vertical padding) and the bottom-bar items, else the
    old height-40 screen-edge rule."""
    bottom = height - 40
    for text, desc, bounds in nodes:
        if text.startswith(DEMO_STRIP_PREFIX) or \
                desc.startswith(DEMO_STRIP_PREFIX):
            bottom = min(bottom, bounds[1] - 40)
    for label in TAB_LABELS:
        tab = find_tab(nodes, label)
        if tab is not None:
            bottom = min(bottom, tab[1] - 40)
    return bottom


_swipe_count = [0]


def swipe_up(height):
    # Alternate start points: a fixed 0.65 start lands inside the
    # More search field (header now scrolls with the list) and the
    # drag is eaten; a fixed 0.80 start lands on the shell demo
    # banner on Home, also not scrollable. Alternating 0.70/0.52
    # guarantees a start on scrollable content within two tries.
    _swipe_count[0] += 1
    # Short, slow travel: a fast 600ms swipe flings the list far
    # past the gesture distance and skips whole tile rows between
    # UIAutomator dumps (Print studio overshoot, bcbe360).
    start = 0.72 if _swipe_count[0] % 2 else 0.52
    adb("shell", "input", "swipe", "500", str(int(height * start)),
        "500", str(int(height * (start - 0.17))), "1000")
    time.sleep(1)


def tap_label(label, attempts=16):
    """Tap the node with this exact text/description, scrolling to it.

    Nudge by the exact excess when the node is composed but below
    (or above) the fold: full-page swipes overshot tile rows on
    More and landed at the list bottom (Print studio, b62d0e7).
    """
    occluded_bounds = None
    occluded_still = 0
    for _ in range(attempts):
        nodes = dump_nodes()
        if label in TAB_LABELS:
            # Bottom-bar items hug the bottom edge: the generic
            # scroll-until-above-the-fold path below would swipe
            # forever instead of tapping them.
            tab = find_tab(nodes, label)
            if tab is not None:
                print(f"study smoke: tap tab {label!r} at "
                      f"{(tab[0] + tab[2]) // 2},{(tab[1] + tab[3]) // 2} "
                      f"bounds={tab}")
                adb("shell", "input", "tap",
                    str((tab[0] + tab[2]) // 2),
                    str((tab[1] + tab[3]) // 2))
                time.sleep(2)
                return True
        bounds = find(nodes, label)
        height = screen_height(nodes) if nodes else 1920
        if bounds is not None:
            cx = (bounds[0] + bounds[2]) // 2
            cy = (bounds[1] + bounds[3]) // 2
            # Fully clear of the shell furniture below the
            # viewport, not clipped by its bottom edge: a centre
            # tap on a half-visible button can miss (see
            # clear_bottom). If nudging cannot move it (list
            # already at its end under an in-content banner),
            # tap anyway after two still nudges rather than
            # exhaust the hunt -- the tap may well register.
            limit = clear_bottom(nodes, height)
            if 0 <= bounds[1] and bounds[3] > limit:
                if bounds == occluded_bounds:
                    occluded_still += 1
                else:
                    occluded_bounds = bounds
                    occluded_still = 0
                if occluded_still < 2:
                    excess = bounds[3] - (limit - 240)
                    start = int(height * 0.70)
                    adb("shell", "input", "swipe", "500", str(start),
                        "500", str(max(240, start - excess)), "700")
                    time.sleep(1)
                    continue
            if 0 <= bounds[1] and bounds[3] <= height - 40:
                print(f"study smoke: tap {label!r} at {cx},{cy} "
                      f"bounds={bounds} height={height}")
                adb("shell", "input", "tap", str(cx), str(cy))
                time.sleep(2)
                return True
            if bounds[3] > height - 40:
                excess = bounds[3] - (height - 240)
                start = int(height * 0.70)
                adb("shell", "input", "swipe", "500", str(start),
                    "500", str(max(240, start - excess)), "700")
                time.sleep(1)
                continue
            if bounds[1] < 0:
                start = int(height * 0.35)
                adb("shell", "input", "swipe", "500", str(start),
                    "500", str(start - bounds[1] + 80), "700")
                time.sleep(1)
                continue
        swipe_up(height)
    return False


def wait_for(needle, attempts=12):
    for _ in range(attempts):
        nodes = dump_nodes()
        if find_containing(nodes, needle) is not None:
            return nodes
        time.sleep(2)
    return None


def _signature(nodes):
    return tuple(nodes)


def scroll_to_top(attempts=10):
    """Swipe toward the top until a full swipe moves nothing.

    Pixel-report hardening: 11-exam-sitting was captured wherever
    the Submit hunt's variable swipe count stopped (4.7% changed
    in one report, 14.5% in the next, vs the 12b9808 baseline).
    Pinning to the true top -- visible signature unchanged across
    a swipe -- makes the captured offset reproducible. The live
    countdown digits still vary; that is the documented
    known-noisy part, not the scroll offset. Best-effort: the
    smoke's job is navigation proof, so a miss only prints.
    """
    signature = None
    still = 0
    for _ in range(attempts):
        nodes = dump_nodes()
        current = _signature(nodes)
        if current == signature:
            still += 1
            if still >= 2:
                return True
        else:
            signature = current
            still = 0
        height = screen_height(nodes) if nodes else 1920
        adb("shell", "input", "swipe", "500",
            str(int(height * 0.30)), "500",
            str(int(height * 0.80)), "500")
        time.sleep(1)
    print("study smoke: scroll_to_top did not pin; capturing anyway")
    return False


def align_containing(needle, top, attempts=24):
    """Scroll so the first node containing `needle` rests at `top`.

    Same hardening for 07-study-check-feedback (1.4% vs 17.8%
    changed across the two pixel reports): the conditional
    swipe-up before capture left the feedback card at a
    run-dependent offset. Settled acceptance mirrors qa-crawl's
    scroll_aligned: bounds unchanged across two dumps and within
    8px of target, or settled in-band after micro-corrections
    stop converging. Best-effort, never fails the smoke.
    """
    prev_bounds = None
    corrections = 0
    for _ in range(attempts):
        nodes = dump_nodes()
        bounds = find_containing(nodes, needle)
        height = screen_height(nodes) if nodes else 1920
        if bounds is None:
            prev_bounds = None
            swipe_up(height)
            continue
        if bounds != prev_bounds:
            prev_bounds = bounds
            time.sleep(1)
            continue
        delta = bounds[1] - top
        if abs(delta) <= 8:
            return True
        if abs(delta) <= 40 and corrections >= 3:
            return True
        if abs(delta) <= 40:
            corrections += 1
        step = max(-480, min(480, delta))
        if abs(step) < 32:
            step = 32 if step > 0 else -32
        start = int(height * (0.80 if step > 0 else 0.35))
        end = max(240, min(height - 240, start - step))
        adb("shell", "input", "swipe", "500", str(start),
            "500", str(end), "900")
        time.sleep(1)
    print(f"study smoke: align {needle!r} did not settle; "
          "capturing anyway")
    return False


def screenshot(name):
    """Real emulator rendering capture (Fred asked for screenshots)."""
    os.makedirs(SHOTS_DIR, exist_ok=True)
    path = os.path.join(SHOTS_DIR, name + ".png")
    result = subprocess.run(
        ["adb", "exec-out", "screencap", "-p"],
        capture_output=True, timeout=60,
    )
    if result.returncode == 0 and result.stdout.startswith(b"\x89PNG"):
        with open(path, "wb") as fh:
            fh.write(result.stdout)
        print(f"study smoke: screenshot {path} ({len(result.stdout)} bytes)")
    else:
        print(f"study smoke: screenshot {name} FAILED rc={result.returncode}")


def fail(message, nodes=None):
    print(f"::error::study smoke: {message}")
    if nodes:
        texts = [t for t, _, _ in nodes if t]
        print("::error::visible texts: " + " | ".join(texts[:40]))
    sys.exit(1)


def main():
    # First run is login-first: screenshot the login page, explore
    # the demo, then onboarding intro + questionnaire + summary.
    if wait_for("Keep the flame going", attempts=5) is not None:
        if bottom_bar_present():
            fail("bottom bar visible on the login page", dump_nodes())
        screenshot("00-login")
        for _ in range(3):
            if not tap_label("Explore the demo"):
                fail("login demo CTA not tappable", dump_nodes())
            time.sleep(2)
            screenshot("00-login-after-demo-tap")
            if find_containing(dump_nodes(), "Keep the flame") is None:
                break
        else:
            fail("login demo CTA tap did not leave login", dump_nodes())
    if wait_for("Study anything", attempts=5) is not None:
        if bottom_bar_present():
            fail("bottom bar visible on onboarding", dump_nodes())
        screenshot("00-onboarding-intro")
        for _ in range(3):
            if not tap_label("Next"):
                fail("onboarding Next not tappable", dump_nodes())
            time.sleep(1)
        if wait_for("What are you studying for") is None:
            fail("onboarding questionnaire did not compose", dump_nodes())
        screenshot("00-onboarding-questionnaire")
        # Continue is disabled until each step has an answer:
        # goal, subjects, level, minutes, mode.
        for answer in ("Exams", "Science", "Some basics",
                       "15 min", "Review cards", "No thanks"):
            if not tap_label(answer):
                fail(f"onboarding answer {answer!r} not tappable",
                     dump_nodes())
            time.sleep(1)
            if not tap_label("Continue"):
                fail("onboarding Continue not tappable", dump_nodes())
            time.sleep(1)
        if wait_for("Your study plan") is None:
            fail("onboarding summary did not compose", dump_nodes())
        screenshot("00-onboarding-summary")
        if not tap_label("Start studying"):
            fail("onboarding Start not tappable", dump_nodes())
        time.sleep(2)
    screenshot("01-home")
    if not bottom_bar_present():
        fail("bottom bar missing on the Home root", dump_nodes())
    # Home (demo profile) -> Daily Review over the demo decks.
    # Retry the entry tap like tap_until_feedback below: one tap can
    # land while Home is still settling after onboarding and be
    # eaten (78755cb R8 smoke flake; same failure hit debug too).
    nodes = None
    for _ in range(4):
        if find_containing(dump_nodes(), "Question 1 of") is not None:
            nodes = dump_nodes()
            break
        if not tap_label("Start Daily Review"):
            fail("'Start Daily Review' not found/tappable on home screen",
                 dump_nodes())
        nodes = wait_for("Question 1 of", attempts=4)
        if nodes is not None:
            break
    if nodes is None:
        screenshot("06-study-question-FAILED")
        fail("study session did not compose 'Question 1 of'", dump_nodes())
    print("study smoke: demo review session composed")
    if bottom_bar_present(nodes):
        fail("bottom bar visible in the pushed study session", nodes)
    screenshot("06-study-question")

    # One type-agnostic path to feedback: flashcards reveal + grade,
    # everything else can Skip straight to the feedback card. A tap
    # can land while the list is still settling (first CI run: Skip
    # tap registered nowhere and the question stayed up), so retry
    # the tap until feedback actually appears instead of trusting
    # one tap + a passive wait.
    def tap_until_feedback(label):
        for _ in range(6):
            if find_containing(dump_nodes(), "Correct answer:") is not None:
                return True
            if tap_label(label, attempts=4):
                if wait_for("Correct answer:", attempts=4) is not None:
                    return True
        return find_containing(dump_nodes(), "Correct answer:") is not None

    if find(nodes, "Show answer") is not None:
        if not tap_label("Show answer"):
            fail("'Show answer' not tappable", dump_nodes())
        if not tap_until_feedback("Good"):
            fail("flashcard grade 'Good' never reached feedback",
                 dump_nodes())
    elif not tap_until_feedback("Skip"):
        fail("'Skip' never reached feedback", dump_nodes())

    nodes = wait_for("Correct answer:")
    if nodes is None:
        fail("feedback card ('Correct answer:') never appeared",
             dump_nodes())
    if find(nodes, "Next") is None and find(nodes, "Finish") is None:
        # Feedback may need a scroll for Next/Finish to compose visibly;
        # the dump already proved feedback, so scroll and re-check.
        swipe_up(screen_height(nodes))
        nodes = dump_nodes()
        if find(nodes, "Next") is None and find(nodes, "Finish") is None:
            fail("feedback shown but neither Next nor Finish present",
                 nodes)
    print("study smoke: feedback card and Next/Finish present")
    # Pin the feedback card to a fixed offset before capturing;
    # the conditional swipe-up above left it run-dependent.
    align_containing("Correct answer:", top=1200)
    screenshot("07-study-check-feedback")

    # Wave 2 destinations: back to Home, then every new route must
    # compose in the real app (reader/create/study from Home entries;
    # notebooks/print/account/social from More). Study also starts an
    # Exam sitting so its Check/feedback path composes.
    def back(times=1):
        for _ in range(times):
            adb("shell", "input", "keyevent", "4")
            time.sleep(2)

    def visit(entry, needle, backs=1, shot=None):
        if not tap_label(entry):
            fail(f"entry '{entry}' not found/tappable", dump_nodes())
        if wait_for(needle) is None:
            fail(f"destination '{entry}' never showed '{needle}'",
                 dump_nodes())
        print(f"study smoke: destination '{entry}' composed")
        if shot:
            screenshot(shot)
        # Some destinations own an in-app Back bar and swallow the
        # system back at their root; prefer the visible Back.
        if find(dump_nodes(), "Back") is not None:
            tap_label("Back", attempts=2)
            time.sleep(1)
            backs -= 1
        if backs > 0:
            back(backs)

    back(1)  # study session -> leave confirmation -> Home
    if wait_for("Leave session", attempts=4) is not None:
        if not tap_label("Leave session"):
            fail("'Leave session' not tappable", dump_nodes())
    visit("Courses & modules", "Read", shot="08-reader")
    visit("Create & Forge", "Create", shot="09-create-forge")
    if not tap_label("Study systems"):
        fail("entry 'Study systems' not found/tappable", dump_nodes())
    if wait_for("Exam sitting") is None:
        fail("study-systems hub never composed", dump_nodes())
    screenshot("10-study-systems")
    if not tap_label("Exam sitting"):
        fail("'Exam sitting' not tappable", dump_nodes())
    if not tap_label("Start"):
        fail("exam 'Start' not tappable", dump_nodes())
    if wait_for("Question 1 of") is None:
        fail("exam sitting never showed Question 1", dump_nodes())
    # Exam mode defers grading: Previous/Next/Submit sit below the
    # options on small screens; scroll to them.
    for _ in range(6):
        nodes = dump_nodes()
        if find(nodes, "Submit exam") is not None:
            break
        swipe_up(screen_height(nodes))
    else:
        fail("exam sitting never showed Submit exam", dump_nodes())
    print("study smoke: exam sitting composed with Submit exam")
    # Capture from the pinned top, not wherever the Submit hunt
    # stopped scrolling; only the countdown digits should vary.
    scroll_to_top()
    screenshot("11-exam-sitting")
    back(3)  # sitting -> surface -> hub -> Home
    if not tap_label("More"):
        fail("'More' tab not tappable", dump_nodes())

    def swipe_down(height):
        adb("shell", "input", "swipe", "500", str(int(height * 0.40)),
            "500", str(int(height * 0.68)), "900")
        time.sleep(1)

    def more_visit(entry, needle, shot):
        """Open a Quick Access tile via the More search field.

        Scroll-hunting tile rows with synthetic swipes kept
        overshooting whole rows between dumps; filtering by search
        leaves exactly one tile, deterministically tappable. This
        also exercises the search + clear affordance for real.
        """
        for _ in range(10):
            nodes = dump_nodes()
            # Placeholder text is not exposed in the dump; the
            # field label is, and the field sits just below it.
            bounds = find(nodes, "Search quick access")
            if bounds is not None and bounds[3] + 160 <= screen_height(nodes) - 40:
                break
            swipe_down(screen_height(nodes) if nodes else 1920)
        else:
            fail("More search field not found", dump_nodes())
        cx = (bounds[0] + bounds[2]) // 2
        cy = bounds[3] + 80  # into the field below its label
        adb("shell", "input", "tap", str(cx), str(cy))
        time.sleep(1)
        # First keyboard open on API 26 pops a contacts-permission
        # dialog for the AOSP keyboard; deny it and re-tap the field.
        deny = find(dump_nodes(), "DENY")
        if deny is not None:
            adb("shell", "input", "tap",
                str((deny[0] + deny[2]) // 2),
                str((deny[1] + deny[3]) // 2))
            time.sleep(1)
            adb("shell", "input", "tap", str(cx), str(cy))
            time.sleep(1)
        adb("shell", "input", "text", entry.split()[0])
        time.sleep(1)
        deny = find(dump_nodes(), "DENY")
        if deny is not None:
            adb("shell", "input", "tap",
                str((deny[0] + deny[2]) // 2),
                str((deny[1] + deny[3]) // 2))
            time.sleep(1)
        back(1)  # hide keyboard; the filtered tile stays
        # The query text itself is an exact-match node above the
        # tile (Social), so tap the lowest exact-match node.
        tapped = False
        for _ in range(6):
            nodes = dump_nodes()
            candidates = [b for t, d, b in nodes
                          if t == entry or d == entry]
            if candidates:
                bounds = max(candidates, key=lambda b: b[1])
                if bounds[3] <= screen_height(nodes) - 40:
                    adb("shell", "input", "tap",
                        str((bounds[0] + bounds[2]) // 2),
                        str((bounds[1] + bounds[3]) // 2))
                    time.sleep(2)
                    tapped = True
                    break
            swipe_up(screen_height(nodes) if nodes else 1920)
        if not tapped:
            fail(f"entry '{entry}' not found/tappable", dump_nodes())
        if wait_for(needle) is None:
            fail(f"destination '{entry}' never showed '{needle}'",
                 dump_nodes())
        print(f"study smoke: destination '{entry}' composed")
        screenshot(shot)
        if find(dump_nodes(), "Back") is not None:
            tap_label("Back", attempts=2)
            time.sleep(1)
        else:
            back(1)
        # Clear the filter for the next visit if it survived.
        nodes = dump_nodes()
        clear = find(nodes, "Clear search")
        if clear is not None:
            adb("shell", "input", "tap",
                str((clear[0] + clear[2]) // 2),
                str((clear[1] + clear[3]) // 2))
            time.sleep(1)

    more_visit("Notebooks", "Notebooks", "12-notebooks")
    more_visit("Print studio", "Print studio", "13-print")
    more_visit("Account & sync", "Keep the flame going",
               "14-account-gated")
    more_visit("Social", "Friends & study together", "15-social-gated")

    # Shell tabs + deck detail.
    screenshot("04-more")
    if tap_label("Review"):
        wait_for("Daily Review", attempts=4)
        screenshot("02-review")
    if tap_label("Library"):
        time.sleep(2)
        screenshot("03-library")
        if tap_label("Demo: Science 10 Essentials"):
            time.sleep(2)
            screenshot("05-deck-detail")
            back(1)
    # Import is its own bottom-bar item, reachable from any root,
    # and the bar stays up on the Import root itself.
    if tap_label("Import"):
        wait_for("Import and export", attempts=4)
        if not bottom_bar_present():
            fail("bottom bar missing on the Import root", dump_nodes())
        screenshot("06-import-bottom-bar")
    if tap_label("Home"):
        time.sleep(2)
        screenshot("01-home-final")

    pid = adb("shell", "pidof", PACKAGE).stdout.strip()
    if not pid:
        fail("app process died during study smoke")
    print("study smoke OK: demo review -> feedback, Wave 2 destinations "
          "composed, process alive")


if __name__ == "__main__":
    main()
