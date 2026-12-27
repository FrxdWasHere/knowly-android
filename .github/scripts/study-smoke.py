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


_display_width = [None]


def screen_width(nodes):
    # Real display width for align drag columns; node bounds
    # can exceed it (offscreen composed items), so never
    # derive it from them. Same helper as qa-crawl.py.
    if _display_width[0] is None:
        match = re.search(r"(\d+)x(\d+)",
                          adb("shell", "wm", "size").stdout)
        _display_width[0] = int(match.group(1)) if match else 1080
    return _display_width[0]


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
# Matched EXACTLY, never by prefix: the in-content DemoBanner
# on Library/Review/More/deck detail carries the identical
# title (w4_demo_label == shell_demo_strip) with the
# explanation appended in its merged description, near the
# top of the list. A prefix match read that banner as shell
# furniture, collapsing clear_bottom to the banner top and
# flinging every deck row below it out of the tap hunt
# ("no demo deck row tappable in Library", d4ebca8/93c8973).
# The shell strip is a bare exact-text node in the lower
# half; the in-content banner never is. Mirror of qa-crawl.py.
DEMO_STRIP_LABELS = ("Demo profile \u2014 sample decks only",
                     "Demo profile \u2014 mga sample deck lang")


def clear_bottom(nodes, height):
    """Lowest y a tap target's bottom may reach and still be
    fully clear of the shell furniture below the content
    viewport: the demo strip (its text top minus the banner's
    own vertical padding) and the bottom-bar items, else the
    old height-40 screen-edge rule."""
    bottom = height - 40
    for text, desc, bounds in nodes:
        if (text in DEMO_STRIP_LABELS
                or desc in DEMO_STRIP_LABELS) \
                and bounds[1] >= height * 0.5:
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


def swipe_down(height):
    # Hunt back toward the list top (align_containing anchor
    # disposed above the viewport). Same geometry as
    # qa-crawl.py's swipe_down; main()'s More-search hunt keeps
    # its own local variant tuned for that screen.
    adb("shell", "input", "swipe", "500", str(int(height * 0.35)),
        "500", str(int(height * 0.75)), "600")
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
    a swipe -- makes the captured offset reproducible. What it
    cannot pin: which question was dealt first. The sitting seed
    is wall-clock (Wave2Screens EXAM branch mints
    System.currentTimeMillis() per surface visit) and assembly
    shuffles selection + order from it, so Question 1 is a fresh
    draw from the 60-question demo pool every run -- that, not
    the countdown (29:28 in both the 90d8cd7 baseline and the
    356ff65 candidate), is the 8.8-18.7% changed class on this
    frame in every collected report. No crawl-side settle/pin
    fixes a seed; see qa-baselines/README.md known-noisy entry.
    Best-effort: the smoke's job is navigation proof, so a miss
    only prints.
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


def exam_sitting_note(nodes):
    """One-line identity of the dealt first question, for the log.

    11-exam-sitting changes in every pixel report because the
    sitting seed is wall-clock (see scroll_to_top), so Question 1
    is redrawn per run. Logging which question was dealt makes a
    future changed report self-diagnosing from the CI log alone,
    without downloading the screenshots artifact to tell a fresh
    draw from a real UI change. Pure over dump_nodes() output.
    """
    texts = [text.strip() for text, _, _ in nodes if text.strip()]
    parts = []
    for prefix in ("Question ", "Time left"):
        match = next((t for t in texts if t.startswith(prefix)), None)
        if match:
            parts.append(match)
    meta = next((t for t in texts if t.upper().startswith("DEMO:")),
                None)
    if meta:
        parts.append(meta)
    chrome = ("Back", "Exam sitting", "Submit exam", "Previous",
              "Next")
    question = max(
        (t for t in texts
         if t not in parts and t not in chrome
         and not t.startswith(("Question ", "Time left"))
         and "CRAM" not in t.upper()),
        key=len, default=None)
    if question:
        parts.append(question[:120])
    return " | ".join(parts) if parts else "(no question text in dump)"


# Exact-anchor alignment, ported from qa-crawl.py's
# scroll_aligned machinery (the scripts are standalone CI
# entry points with hyphenated names, so they duplicate small
# guards instead of importing each other -- clear_bottom and
# screen_height already follow that convention; qa_crawl_test
# pins the ALIGN_* constants and helper outputs of the two
# copies together so they cannot drift silently).
#
# Alignment constants for scroll_aligned. The pixel gate allows
# 0.2% changed pixels; shifting a tile-grid frame by even 1-2px
# moves every card edge and text glyph, which is already several
# percent (measured on the committed baselines), so an acceptance
# WINDOW cannot be deterministic -- only an exact anchor can.
# Report 1/5 against the 90d8cd7 baseline (b510435) changed
# exactly the 11 scroll_aligned More/More-tiles frames
# (2.3-12.3%) while every pin-to-top More frame (115/154/163)
# stayed ok: the old loop accepted +/-8px, accepted +/-40px
# after 3 in-band corrections, and accepted +/-120px at budget
# end, and its drags were not touch-slop compensated (a 32-40px
# correction drag is at/under Compose's 18dp touch slop, ~47px
# at the Nexus 5X profile's density, so in-band corrections
# moved little or nothing and the loop settled for wherever the
# coarse steps happened to land -- which depends on the
# run-varying starting offset: previous frame, chip-tap hunt).
ALIGN_BACKOFF_PX = 120
ALIGN_MAX_STEP_PX = 480
ALIGN_SLOP_INIT_PX = 48
ALIGN_SLOP_MAX_PX = 96
# a166148 crawl (run 51922931193): 'Create and read' needed 17
# drags to pin and 'Study' / 'Account and settings' exhausted
# the old 18-drag budget unpinned (last delta -1px / +4px,
# frames 117/119), while constant-slop simulations converge in
# <=8 -- the device's effective slop varies with scroll
# position/content under the finger, so exact landing can take
# more trials. 30 is still a hard bound: exhausting it fails
# the crawl loudly, never accepts an in-band rest.
ALIGN_MAX_DRAGS = 30
# Desired movements below this are correction drags, at/above
# it approach/backoff drags; the two regimes eat different
# effective slop (see _align_regime).
ALIGN_CORRECTION_MAX_PX = 60
_ALIGN_COLUMNS = (0.46, 0.22, 0.78)


def _align_drag(delta, slop_px):
    """Signed drag distance (px, + = finger up) to move the
    heading by `delta` (heading top minus target top).

    The finger must travel the touch slop before the list moves,
    and the slop portion does not scroll, so the drag is the
    desired movement plus the slop estimate. Desired movement
    is capped so one drag never flings across the whole list."""
    if delta == 0:
        return 0
    desired = max(-ALIGN_MAX_STEP_PX,
                  min(ALIGN_MAX_STEP_PX, delta))
    # Floor the (float) slop estimate: rounding it up biases
    # every landing 1px past the anchor, which at a 0.2% pixel
    # threshold is already a changed frame.
    slop = int(slop_px)
    return desired + (slop if desired > 0 else -slop)


def _align_duration_ms(drag_px):
    """Swipe duration keeping release velocity ~111px/s, below
    Compose's minimum fling velocity (50dp/s, ~131px/s at this
    profile's density), so the list stops where the finger
    stops instead of coasting a run-dependent distance. The old
    fixed 900ms gave a 480px step a >500px/s release."""
    return max(1000, min(4800, abs(drag_px) * 9))


def _align_regime(desired_movement):
    """Slop-estimate key for a desired movement: (direction,
    regime). Approach/backoff drags (~ALIGN_BACKOFF_PX or
    more, finger starting low/high over tile rows) and small
    correction drags (finger over whatever sits near the
    anchor) eat different effective slop, because the content
    under the finger and the drag length differ. One estimate
    per direction conflates the two regimes the same way the
    old single estimate conflated directions (bd3711c): the
    approach lands a few px short, the correction -- planned
    with the approach's lesson -- overshoots past the anchor,
    the backoff returns to ~ALIGN_BACKOFF_PX out, and the
    cycle repeats without ever landing delta == 0 (a166148:
    'Study' exhausted 18 drags at delta=-1px, 'Account and
    settings' at delta=+4px, the two parities of that cycle).
    Separate estimates per (direction, regime) let each regime
    learn its own slop."""
    direction = "up" if desired_movement > 0 else "down"
    regime = ("correction"
              if abs(desired_movement) < ALIGN_CORRECTION_MAX_PX
              else "approach")
    return (direction, regime)


def _align_plan(delta, slops, biases=None):
    """(drag_px, is_backoff, desired_movement, regime) for a
    settled `delta`. `slops`/`biases` map _align_regime keys
    to the learned slop estimate / integral landing bias.

    A heading resting just above the target (small negative
    delta -- an overshoot, or the previous frame's landing) is
    backed off below the target and re-approached from the same
    side every time, so any residual landing bias has the same
    sign and size run to run instead of depending on which side
    the starting offset happened to be. Each direction/regime
    is compensated with its own slop estimate (see
    _align_regime/_align_learn) plus its integral bias (see
    scroll_aligned: a repeated landing error is added to the
    next drag of that regime verbatim, breaking limit cycles
    that slop averaging alone cannot).

    A negative up estimate (coast exceeding the eaten slop)
    can make a small positive delta's approach drag zero or
    wrong-signed -- the minimum movement overshoots the
    anchor -- so that case backs off below the target first
    and approaches from ALIGN_BACKOFF_PX out, where the drag
    is safely positive."""
    biases = biases or {}

    def planned(desired):
        regime = _align_regime(desired)
        drag = _align_drag(
            desired, slops.get(regime, ALIGN_SLOP_INIT_PX))
        drag += biases.get(regime, 0)
        # Hard cap: a pathological repeat (heading never moves
        # but never proves a clamp) must not grow the drag
        # off-screen; the budget ends the loop loudly instead.
        cap = ALIGN_MAX_STEP_PX + ALIGN_SLOP_MAX_PX
        return max(-cap, min(cap, drag)), regime

    if -200 <= delta < 0:
        desired = delta - ALIGN_BACKOFF_PX
        drag, regime = planned(desired)
        return drag, True, desired, regime
    if delta > 0:
        desired = min(delta, ALIGN_MAX_STEP_PX)
        drag, regime = planned(desired)
        if drag <= 0:
            desired = delta - ALIGN_BACKOFF_PX
            drag, regime = planned(desired)
            return drag, True, desired, regime
        return drag, False, desired, regime
    desired = max(delta, -ALIGN_MAX_STEP_PX)
    drag, regime = planned(desired)
    return drag, False, desired, regime


def _align_learn(slop_px, prev_delta, drag_px, new_delta):
    """Update the slop estimate from one drag's movement.

    Movement is prev_delta - new_delta (+ = heading moved up).
    Under the slop model movement = drag - sign(drag)*slop, so
    |drag| - |movement| estimates the slop the device actually
    ate (0 under a jump-to-finger model; the bd3711c crawl's
    failed 'Wika ng system' pin -- 18 drags, last delta=118px,
    slop=22.7px -- is reproduced exactly by 21px eaten on
    up-drags and 23px on down-drags); averaging converges on
    it without hard-coding either model. (No gain damping:
    simulated slop/jump/fling physics converge in <=5 drags
    without it, and damping breaks the jump model, whose
    minimum movement is the slop itself; the slow release
    below fling velocity is the overshoot defense.)

    Callers keep one estimate PER (DIRECTION, REGIME) (see
    _align_regime): drags starting at different screen points
    over different content, or of very different lengths, eat
    different slop, and a shared estimate makes the
    backoff/approach pair a limit cycle -- each regime's
    lesson corrupts the other's estimate and no drag ever
    lands delta == 0 (bd3711c: 'Wika ng system' cycled
    118 <-> -1 for the whole budget; a166148: 'Study' /
    'Account and settings' cycled through -1px / +4px)."""
    movement = prev_delta - new_delta
    if movement == 0 or movement * drag_px > 0:
        # Negative implied slop = coast past the finger exceeded
        # the eaten slop; clipping it at 0 would leave every
        # approach overshooting by the coast and limit-cycle
        # through the backoff, so the estimate may go negative
        # (_align_plan backs off when that makes an approach
        # drag wrong-signed).
        implied = max(-ALIGN_SLOP_MAX_PX,
                      min(ALIGN_SLOP_MAX_PX,
                          abs(drag_px) - abs(movement)))
        if abs(implied - slop_px) <= 1.0:
            # Snap to the measured slop once within 1px of it:
            # pure averaging approaches the true slop
            # asymptotically, and from below _align_drag floors
            # the estimate, so every correction drag comes up
            # 1px short of crossing the slop and moves nothing
            # (delta=1 stall) forever.
            return float(implied)
        # Float estimate, weighted toward the latest drag:
        # integer averaging stalls 1px above the true slop
        # (48 vs 47) and every landing overshoots by that 1px.
        slop_px = 0.25 * slop_px + 0.75 * implied
    return slop_px


def _align_slop_summary(slops):
    return "{" + ", ".join(
        f"{direction}/{regime}={value:.1f}px"
        for (direction, regime), value in sorted(slops.items())
    ) + "}"


def align_containing(needle, top, attempts=160):
    """Scroll so the first node containing `needle` rests with
    its top exactly at `top`; True only on an exact pin (or a
    proven scroll clamp).

    Same hardening for 07-study-check-feedback (1.4% vs 17.8%
    changed across the two pixel reports): the conditional
    swipe-up before capture left the feedback card at a
    run-dependent offset. The first fix mirrored qa-crawl's
    then-current acceptance -- settled within 8px, or within
    40px after 3 micro-corrections -- which is the acceptance-
    window flaw qa-crawl's scroll_aligned later removed: a
    1-2px shift already moves every card edge and glyph past
    the pixel gate, and the uncompensated 32px-floor
    correction drags sat at/under Compose touch slop, so the
    loop settled wherever the coarse steps landed, which
    depends on the run-varying starting offset. This is that
    exact-pin loop adapted to containing-match anchors:
    touch-slop-compensated drags slow enough to release below
    fling velocity, slop learned per (direction, regime) with
    an integral bias on repeated landings (see
    _align_regime/_align_learn/_align_plan), small overshoots
    backed off and re-approached from below, acceptance only
    at delta == 0 with bounds identical across three dumps.

    The one other deterministic rest is a scroll clamp: large
    drags in three different columns moving the anchor <=2px
    prove the list is at its limit and the offset is exact
    even though delta != 0 (top unreachable from that side).
    Anything else returns False; the caller still captures
    the frame as evidence but fails the smoke, so a
    non-deterministic offset is loud, never silently accepted.
    Hunt swipes for a not-yet-composed anchor keep the old
    24-swipe bound, separate from the drag budget.
    """
    slops = {}
    biases = {}
    seen_landings = set()
    prev_bounds = None
    stable = 0
    # (prev_delta, drag_px, backoff, column, desired, regime)
    pending = None
    no_move_columns = set()
    last_delta = None
    drags = 0
    hunts = 0
    for _ in range(attempts):
        nodes = dump_nodes()
        bounds = find_containing(nodes, needle)
        height = screen_height(nodes) if nodes else 1920
        if bounds is None:
            prev_bounds = None
            stable = 0
            pending = None
            if hunts >= 24:
                break
            hunts += 1
            # Hunt toward where the anchor last was: swiping up
            # for an anchor already disposed above the viewport
            # scrolls away from it forever.
            if last_delta is not None and last_delta < 0:
                swipe_down(height)
            else:
                swipe_up(height)
            continue
        if bounds != prev_bounds:
            # First sighting, or still moving under momentum:
            # never measure (or capture) mid-flight. Fresh
            # samples are required after every drag (prev_bounds
            # is reset there), so an eaten drag cannot borrow
            # the pre-drag sample as its settle proof.
            prev_bounds = bounds
            stable = 1
            time.sleep(1)
            continue
        stable += 1
        if stable < 2:
            time.sleep(1)
            continue
        # Settled measurement: bounds identical across two dumps.
        delta = bounds[1] - top
        last_delta = delta
        if pending is not None:
            (prev_delta, drag_px, _backoff, column,
             desired, regime) = pending
            pending = None
            movement = prev_delta - delta
            intended = prev_delta - desired
            landing = (regime, intended, delta)
            if delta != intended and landing in seen_landings:
                # Limit cycle: this regime has landed here
                # before and averaged slop lessons did not move
                # it. Add the full landing error to the
                # regime's integral bias (movement shifts ~1:1
                # with drag) and skip the slop lesson, which
                # would double-count the same error.
                biases[regime] = max(
                    -ALIGN_SLOP_MAX_PX,
                    min(ALIGN_SLOP_MAX_PX,
                        biases.get(regime, 0)
                        + desired - movement))
            else:
                slops[regime] = _align_learn(
                    slops.get(regime, ALIGN_SLOP_INIT_PX),
                    prev_delta, drag_px, delta)
            seen_landings.add(landing)
            if abs(movement) <= 2 and abs(drag_px) >= 90:
                no_move_columns.add(column)
                if len(no_move_columns) >= len(_ALIGN_COLUMNS):
                    # Large drags in every column moved nothing:
                    # scroll clamp (true top/bottom), a
                    # deterministic rest at delta != 0.
                    print(f"study smoke: align {needle!r} "
                          f"clamped at delta={delta}px after "
                          f"{drags} drags")
                    return True
            elif abs(movement) > 2:
                no_move_columns = set()
        if delta == 0:
            if stable >= 3:
                print(f"study smoke: align {needle!r} pinned "
                      f"at top={top} after {drags} drags "
                      f"(slops={_align_slop_summary(slops)} "
                      f"biases={biases})")
                return True
            # Third confirming sample before the caller
            # captures: a fling tail creeping <1px per dump
            # interval must not drift the frame between
            # acceptance and capture.
            time.sleep(1)
            continue
        if drags >= ALIGN_MAX_DRAGS:
            break
        drag_px, backoff, desired, regime = _align_plan(
            delta, slops, biases)
        # Vary the drag column only after a no-move drag (a
        # control under the finger may eat one column; it
        # cannot eat all three).
        column = next(
            (c for c in _ALIGN_COLUMNS
             if c not in no_move_columns),
            _ALIGN_COLUMNS[0])
        x = int(screen_width(nodes) * column)
        # Direction-aware start point; start/end keep the full
        # drag distance unclipped (the old end clipping to
        # [240, height-240] silently shortened drags).
        start = int(height * (0.80 if drag_px > 0 else 0.35))
        end = start - drag_px
        adb("shell", "input", "swipe", str(x), str(start),
            str(x), str(end), str(_align_duration_ms(drag_px)))
        time.sleep(1)
        drags += 1
        pending = (delta, drag_px, backoff, column,
                   desired, regime)
        prev_bounds = None
        stable = 0
    print(f"::error::study smoke: align {needle!r} did not pin "
          f"(last delta={last_delta}px, {drags} drags, "
          f"{hunts} hunts, "
          f"slops={_align_slop_summary(slops)} "
          f"biases={biases})")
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
    # Pin the feedback card to the exact anchor before
    # capturing; the conditional swipe-up above left it
    # run-dependent. Capture even on a missed pin (evidence),
    # but record the failure and fail the smoke at the end --
    # a frame at a run-dependent offset must not silently feed
    # the pixel report (qa-crawl pinned_screenshot rule);
    # deferring keeps the destination proof below running.
    feedback_pinned = align_containing("Correct answer:",
                                       top=1200)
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
    nodes = wait_for("Question 1 of")
    if nodes is None:
        fail("exam sitting never showed Question 1", dump_nodes())
    # Which question the wall-clock seed dealt first: the
    # 11-exam-sitting pixel diff is this draw, not the layout
    # (see exam_sitting_note). Logged, never asserted -- any
    # dealt question is a valid sitting.
    print("study smoke: exam sitting dealt: "
          + exam_sitting_note(nodes))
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
    # stopped scrolling. Offset and countdown reproduce (29:28
    # in baseline and 356ff65 candidate alike); the dealt
    # Question 1 does not -- wall-clock seed, see scroll_to_top.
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
    if not feedback_pinned:
        fail("feedback frame captured without an exact "
             "'Correct answer:' pin at top=1200; its scroll "
             "offset is not reproducible", dump_nodes())
    print("study smoke OK: demo review -> feedback, Wave 2 destinations "
          "composed, process alive")


if __name__ == "__main__":
    main()
