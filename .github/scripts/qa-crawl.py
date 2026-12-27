#!/usr/bin/env python3
"""Wave 3 QA crawl: click-every-button inventory + screenshot parity.

Runs on the API 26 emulator AFTER study-smoke.py (app in the demo
profile, English, light theme, on Home). For every reachable
destination it:

  * enumerates every clickable/enabled UIAutomator node (text,
    content-desc, class, bounds) into screenshots/qa-inventory.json,
    marking denylisted controls as gated with a reason instead of
    tapping them (destructive, system-picker/share/print/mic, or
    profile-changing controls are never launched from CI);
  * taps the scripted safe path through each destination, dialog and
    form (open + cancel), asserting the destination composes and the
    back path returns;
  * captures labelled PNG screenshots of the major screens in light,
    dark, Potato, Filipino and 200% font-scale variants -- the
    pending reader/create/study-systems/notebooks/exams/exam-paper
    surfaces in every variant too (login excluded: unreachable from
    the demo profile without the gated exit-demo/sign-out route,
    androidTest covers it) -- and fails if a required frame is
    missing, not a PNG, or blank (near-zero byte size /
    single-colour scanline check);
  * writes screenshots/qa-index.md, a human-readable contact sheet
    listing every frame and every gated control.

Deterministic per-control proof lives in the Compose instrumentation
suites (feature/*/src/androidTest); this crawl proves the real app
composes every destination and produces the parity screenshots.
Exit 0 on success, 1 with diagnostics on failure.
"""

import json
import os
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zlib

PACKAGE = "io.github.frxdwashere.knowly"
SHOTS_DIR = os.environ.get("KNOWLY_SCREENSHOTS_DIR", "screenshots")
DUMP_PATH = "/sdcard/window_dump.xml"

# Controls never tapped from CI: destructive, leaves the app into a
# system surface (picker/share/print/mic), or changes profile state.
# They are recorded in the inventory as gated with the reason.
GATED_PATTERNS = [
    (r"delete|remove account|sign out", "destructive/account"),
    (r"choose a file|pick|import pdf|add image|record|voice",
     "system picker/microphone"),
    (r"share|save pdf|save docx|print$|save backup|export",
     "share sheet/print framework/file picker"),
    (r"exit demo|re-enter demo", "profile-changing (smoke owns it)"),
    (r"replace my library|confirm import", "destructive import"),
]

inventory = {"screens": [], "screenshots": [], "gated": [], "failures": []}
shot_counter = [100]


def fail(message):
    print(f"::error::qa crawl: {message}")
    inventory["failures"].append(message)


def adb(*args):
    return subprocess.run(
        ["adb", *args], capture_output=True, text=True, timeout=60,
    )


def dump_nodes():
    adb("shell", "uiautomator", "dump", DUMP_PATH)
    xml = adb("shell", "cat", DUMP_PATH).stdout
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
        nodes.append({
            "text": node.get("text", ""),
            "desc": node.get("content-desc", ""),
            "package": node.get("package", ""),
            "class": node.get("class", ""),
            "clickable": node.get("clickable") == "true",
            "enabled": node.get("enabled") == "true",
            "bounds": tuple(int(v) for v in bounds.groups()),
        })
    return nodes


_display_height = [None]


def screen_height(nodes):
    # Bound by the real display: offscreen composed items report
    # bounds below the fold, and tapping there misses (login demo
    # CTA, 39b9b7c smoke; same fix as study-smoke.py).
    if _display_height[0] is None:
        match = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size").stdout)
        _display_height[0] = int(match.group(2)) if match else 1920
    deepest = max((n["bounds"][3] for n in nodes), default=1920)
    if deepest <= 0:
        # Every composed node is above the viewport (overshot
        # list): a non-positive height would invert swipe
        # directions and scroll further away from the target.
        return _display_height[0]
    return min(deepest, _display_height[0])


_display_width = [None]


def screen_width(nodes):
    # Real display width for drag columns; node bounds can exceed
    # it (offscreen composed items), so never derive it from them.
    if _display_width[0] is None:
        match = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size").stdout)
        _display_width[0] = int(match.group(1)) if match else 1080
    return _display_width[0]


def find(nodes, label):
    # Smallest-area match: a full-screen surface can carry the same
    # description as the real control, and zero-area merged
    # semantics carry labels too; both miss.
    matches = [
        n["bounds"] for n in nodes
        if (n["text"] == label or n["desc"] == label)
        and n["bounds"][2] > n["bounds"][0]
        and n["bounds"][3] > n["bounds"][1]
    ]
    if not matches:
        return None
    return min(matches, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))


def find_containing(nodes, needle):
    for n in nodes:
        b = n["bounds"]
        if (needle in n["text"] or needle in n["desc"]) and \
                b[2] > b[0] and b[3] > b[1]:
            return b
    return None


def find_entry(nodes, label):
    """Bounds of a feature-entry row for `label`, or None.

    Entry rows merge semantics into desc="$title. $body", so the
    exact-text node tap_label hunts may not exist as its own node
    (at 200% the title wraps/ellipsises inside the merged row:
    CI 51874109086 reader/exams entries tapped but create/
    notebooks -- between them in the same list -- never matched
    exact text and the hunt scrolled past). Accept exact text/
    desc or the merged-desc prefix; smallest area wins so a
    body mentioning the label cannot shadow the row.

    Deck rows merge differently: LightDeckRow's description is
    "$action. $title. $subtitle. $meta" ("Open deck. Demo: …"),
    so the title is a middle segment, never the prefix. Accept
    a whole ". $label. " segment (or trailing ". $label") too,
    so the named-deck hunt matches the merged row even when no
    exact title text node is dumped.
    """
    matches = [
        n["bounds"] for n in nodes
        if (n["text"] == label or n["desc"] == label
            or n["desc"].startswith(label + ". ")
            or (". " + label + ". ") in n["desc"]
            or n["desc"].endswith(". " + label))
        and n["bounds"][2] > n["bounds"][0]
        and n["bounds"][3] > n["bounds"][1]
    ]
    if not matches:
        return None
    return min(matches, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))


def tap_entry_label(label, attempts=40):
    """Scroll-hunt a feature-entry row with gentle swipes.

    tap_label's half-screen fling can skip tall 200% rows between
    dumps; a third-screen drag cannot pass a row taller than the
    step without it composing in some dump.
    """
    keyboard_cleared = False
    occluded = [None, 0]
    for _ in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground(f"tap entry '{label}'")
            return False
        if app_state(nodes) == "unknown":
            time.sleep(1)
            continue
        bounds = find_entry(nodes, label)
        if _keyboard_occludes(nodes, bounds):
            if keyboard_cleared:
                return False
            keyboard_cleared = True
            hide_keyboard()
            continue
        height = screen_height(nodes) if nodes else 1920
        if bounds is not None:
            if bounds[1] < 0 and bounds[3] > 120:
                adb("shell", "input", "tap",
                    str((bounds[0] + bounds[2]) // 2),
                    str(bounds[3] // 2))
                time.sleep(2)
                return True
            if bounds[1] < 0 and bounds[3] <= 120:
                swipe_down(height)
                continue
            if _occluded_nudge(bounds, clear_bottom(nodes, height),
                               height, occluded):
                continue
            if 0 <= bounds[1] and bounds[3] <= height - 40:
                adb("shell", "input", "tap",
                    str((bounds[0] + bounds[2]) // 2),
                    str((bounds[1] + bounds[3]) // 2))
                time.sleep(2)
                return True
            if bounds[3] > height - 40:
                excess = bounds[3] - (height - 160)
                adb("shell", "input", "swipe", "500", str(height - 300),
                    "500", str(max(200, height - 300 - excess)), "400")
                time.sleep(1)
                continue
        adb("shell", "input", "swipe", "500", str(int(height * 0.68)),
            "500", str(int(height * 0.38)), "500")
        time.sleep(1)
    return False


# Bottom-bar tab labels (English; the crawl drives EN except for
# the Filipino screenshot variant, which never taps tabs).
TAB_LABELS = ("Home", "Review", "Library", "Import", "More")

# Distinctive destination headings for verified variant frames:
# tab labels repeat in the bottom bar on every root, so they
# prove nothing; eyebrows/search labels/deck counts are unique
# to their destination.
HOME_HEADINGS = ("Your study desk", "Due today")
LIBRARY_HEADINGS = ("Your decks", "Search decks and cards",
                    "deck shown", "decks shown")
MORE_TOP_HEADINGS = ("Search quick access", "Quick access")
MORE_LIST_HEADINGS = ("Theme", "Language", "Potato mode")
MORE_TILES_HEADINGS = ("Create and read",)


def find_tab(nodes, label):
    """Bounds of bottom-bar item `label`, or None.

    Bar items live in the bottom strip and merge label + badge
    into their content-desc ("Review. 3 due"), while destination
    headings repeat the same words ("Library") higher up: only a
    bottom-strip match is the bar item. The strip threshold also
    holds at 200% font scale, where the bar grows taller."""
    height = screen_height(nodes)
    matches = [
        n["bounds"] for n in nodes
        if (n["text"] == label or n["desc"] == label
            or n["desc"].startswith(label + ". "))
        and n["bounds"][2] > n["bounds"][0]
        and n["bounds"][1] >= height * 0.80
        and n["bounds"][3] <= height
    ]
    if not matches:
        return None
    return min(matches, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))



# Shell demo strip (Home only, EN/FIL): it sits in the shell
# column between the content viewport and the bottom bar, so
# the viewport's clip edge is the strip's top, not the screen
# bottom. A control sliced by that edge reports clipped bounds
# whose centre still looks on-screen, but the tap lands on the
# visible sliver at the clip boundary and is eaten (CI
# 51932644730 study-smoke: 'Start Daily Review' bounds
# (116,1452,964,1492), four centre taps, session never
# composed). Same guard as study-smoke.py's clear_bottom.
#
# The strip must be matched EXACTLY, never by prefix: the
# in-content DemoBanner on Library/Review/More/deck detail
# carries the identical title (w4_demo_label ==
# shell_demo_strip) with the explanation appended in its
# merged description ("Demo profile — sample decks only. You
# are in the demo…"), near the TOP of the list. The old
# prefix match read that banner as shell furniture, so
# clear_bottom collapsed to the banner top (~535px on
# Library) and every deck row below it counted as occluded:
# the hunt issued a ~1000px nudge swipe that flung the named
# demo deck row off/disposed it, then only ever swiped up,
# away from it, until the budget ran out ("no demo deck row
# tappable in Library", d4ebca8 + 93c8973; the row was fully
# visible at rest in the ok 104-library-light frame). The
# shell strip is a bare exact-text node in the lower half;
# the in-content banner never is.
DEMO_STRIP_LABELS = ("Demo profile \u2014 sample decks only",
                     "Demo profile \u2014 mga sample deck lang")


def clear_bottom(nodes, height):
    """Lowest y a tap target's bottom may reach and still be
    fully clear of the shell furniture below the content
    viewport: the demo strip (its text top minus the banner's
    own vertical padding) and the bottom-bar items, else the
    old height-40 screen-edge rule."""
    bottom = height - 40
    for n in nodes:
        if (n["text"] in DEMO_STRIP_LABELS
                or n["desc"] in DEMO_STRIP_LABELS) \
                and n["bounds"][1] >= height * 0.5:
            bottom = min(bottom, n["bounds"][1] - 40)
    for label in TAB_LABELS:
        tab = find_tab(nodes, label)
        if tab is not None:
            bottom = min(bottom, tab[1] - 40)
    return bottom


def _occluded_nudge(bounds, limit, height, state):
    """True when `bounds` is sliced by the viewport clip edge
    (bottom past clear_bottom) and a scroll nudge was issued
    instead of tapping the sliver. `state` is the caller's
    [bounds, still_count] pair: if nudging cannot move the
    target (list already at its end under an in-content
    banner), return False after two still nudges so the caller
    taps anyway rather than exhausting its hunt."""
    if bounds is None or bounds[1] < 0 or bounds[3] <= limit:
        return False
    if bounds == state[0]:
        state[1] += 1
    else:
        state[0] = bounds
        state[1] = 0
    if state[1] >= 2:
        return False
    excess = bounds[3] - (limit - 240)
    start = int(height * 0.70)
    adb("shell", "input", "swipe", "500", str(start),
        "500", str(max(240, start - excess)), "700")
    time.sleep(1)
    return True


def bottom_bar_present(nodes=None):
    nodes = nodes if nodes is not None else dump_nodes()
    return sum(
        1 for label in TAB_LABELS if find_tab(nodes, label) is not None
    ) >= 3


def at_tab_root(nodes=None):
    # The bottom bar is visible exactly on the five roots, so bar
    # items in the bottom strip (Home/Import/More at least) prove
    # a root; pushed destinations and entry pages have no bar.
    nodes = nodes if nodes is not None else dump_nodes()
    return (find_tab(nodes, "Home") is not None
            and find_tab(nodes, "Import") is not None
            and find_tab(nodes, "More") is not None)


def on_tab_root(nodes):
    """Root proof for stop decisions: the strict trio, or any
    three bar items (a badge/merge quirk on one item must not
    make the crawl press Back on a root and exit the app)."""
    return at_tab_root(nodes) or bottom_bar_present(nodes)


# Windows that legitimately cover the app without the crawl
# having left it: permission dialog, soft keyboard, system UI.
_SYSTEM_PACKAGES = {
    "android",
    "com.android.systemui",
    "com.android.permissioncontroller",
    "com.google.android.permissioncontroller",
}
_SYSTEM_PREFIXES = (
    "com.android.inputmethod",
    "com.google.android.inputmethod",
)


def app_state(nodes):
    """'app' / 'system' (overlay) / 'away' (launcher or another
    app is foreground) / 'unknown' (empty dump), from the node
    packages in a UIAutomator dump."""
    if not nodes:
        return "unknown"
    packages = {n.get("package", "") for n in nodes if n.get("package")}
    if not packages:
        return "unknown"
    if PACKAGE in packages:
        return "app"
    if all(p in _SYSTEM_PACKAGES or p.startswith(_SYSTEM_PREFIXES)
           for p in packages):
        return "system"
    return "away"


_away_reported = [False]


def ensure_app_foreground(context):
    """Relaunch guard: if the crawl has left the app (launcher or
    another app foreground), record a strict failure and bring
    Knowly back so the rest of the crawl still produces evidence.
    The failure stands even though recovery succeeds. Returns
    True when the app (or a system overlay over it) is up."""
    nodes = dump_nodes()
    if app_state(nodes) != "away":
        return app_state(nodes) in ("app", "system")
    packages = sorted({n.get("package", "") for n in nodes
                       if n.get("package")})
    if not _away_reported[0]:
        fail(f"app exited to {packages} during {context}; "
             "the crawl must never leave the app")
        _away_reported[0] = True
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(3)
    if app_state(dump_nodes()) in ("app", "system"):
        _away_reported[0] = False
        return True
    return False


def swipe_up(height):
    # Original fast travel: the crawl's attempt budgets are tuned
    # to it; slow short swipes exhausted attempts before entries
    # composed (24eaf4e crawl failures). Smoke uses search instead.
    adb("shell", "input", "swipe", "500", str(int(height * 0.75)),
        "500", str(int(height * 0.25)), "600")
    time.sleep(1)


def swipe_down(height):
    adb("shell", "input", "swipe", "500", str(int(height * 0.35)),
        "500", str(int(height * 0.75)), "600")
    time.sleep(1)


def _visible_signature(nodes):
    return tuple(
        (n["text"], n["desc"], n["bounds"]) for n in nodes
    )


def scroll_to_top_until(needles, attempts=32, pin_top=False):
    """Swipe toward the list top until one of `needles` composes.

    With pin_top, composing is not enough: a LazyColumn keeps
    items composed (and in the dump) well past the viewport, so
    the needle can compose while the list is still hundreds of
    pixels from its top, and a screenshot taken then lands at a
    run-dependent offset (154-more-filipino-top changed 42-47%
    across the dbe1804/df6eba8 pixel reports; the baseline frame
    itself is clipped mid-header). Pinning keeps swiping until a
    full swipe moves nothing -- the visible signature is
    unchanged -- which only happens at the true top, so the
    captured offset is the same every run.

    Fixed swipe counts break when the layout grows: 4 swipes from
    the Filipino language card no longer reached the More top
    after the spacious redesign, so 136-more-filipino-top was
    captured mid-tile-grid and failed verification (CI
    51277438066). Needle-driven, like go_more's search-field loop.
    12 short centre swipes still fell one swipe short in the
    Filipino variant (CI 51456908821, 138-more-filipino-top:
    visible list started at 'Gumawa at magbasa', the search field
    clipped at the viewport edge, its label not composed), so
    this uses a larger budget AND longer drags than swipe_down
    (0.30H -> 0.80H, ending above the bottom bar), varying the
    drag column so a control that eats a centre drag (segmented
    theme picker, switch, search field) cannot stall every
    attempt at the same spot. Three consecutive swipes that move
    nothing mean the list is already at its top (or stuck):
    stop there instead of burning the whole budget, and let the
    caller's verification fail on the real visible list. Never
    swipes foreign UI, and hides a re-shown keyboard first (its
    keys would eat the drags).
    """
    if app_state(dump_nodes()) == "away":
        # Relaunch guard records the failure; do not then swipe
        # whatever screen the relaunch lands on hunting a needle
        # that belongs to the destination we fell out of.
        ensure_app_foreground("scroll to top")
        return False
    hide_keyboard()
    columns = (0.46, 0.22, 0.78)
    signature = None
    still = 0
    for attempt in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground("scroll to top")
            return False
        needle_present = any(
            find_containing(nodes, needle) is not None
            for needle in needles)
        if needle_present and not pin_top:
            return True
        current = _visible_signature(nodes)
        if current == signature:
            still += 1
            if pin_top and needle_present and still >= 2:
                # Two full swipes (different drag columns, so an
                # eaten drag cannot fake it) moved nothing and
                # the needle is composed: pinned at the true top.
                return True
            if still >= 3:
                return False
        else:
            signature = current
            still = 0
        height = screen_height(nodes)
        width = screen_width(nodes)
        x = int(width * columns[attempt % len(columns)])
        adb("shell", "input", "swipe", str(x),
            str(int(height * 0.30)), str(x),
            str(int(height * 0.80)), "500")
        time.sleep(1)
    nodes = dump_nodes()
    return any(find_containing(nodes, needle) is not None
               for needle in needles)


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


def _align_bounds(nodes, label):
    """Bounds of the alignment anchor for `label`.

    Prefer an exact text match over a content-desc match: a
    switch/radio row can carry the heading's words as its desc
    with different bounds (Potato mode switch vs heading), and
    find()'s smallest-area rule could switch anchor identity
    mid-loop as composition changes, pinning a different node's
    top run to run. Smallest area wins within each kind."""
    for key in ("text", "desc"):
        matches = [
            n["bounds"] for n in nodes
            if n[key] == label
            and n["bounds"][2] > n["bounds"][0]
            and n["bounds"][3] > n["bounds"][1]
        ]
        if matches:
            return min(matches,
                       key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))
    return None


def _align_slop_summary(slops):
    return "{" + ", ".join(
        f"{direction}/{regime}={value:.1f}px"
        for (direction, regime), value in sorted(slops.items())
    ) + "}"


def scroll_aligned(label, top=170, attempts=160):
    """Scroll so `label` rests with its top exactly at `top`.

    Tile-grid proof frames must not be captured mid-row: a row
    sliced by the scroll viewport edge reads as clipping even
    when the layout is fine (dab15c9 04-more.png).

    Closed loop to an exact anchor, not an acceptance band (see
    the ALIGN_* comment: b510435 report 1/5 changed all 11
    frames captured through the old +/-8/+/-40/+/-120px
    acceptance, 2.3-12.3%, while pin-to-top frames stayed ok).
    Each drag is touch-slop compensated with a slop estimate
    learned per (direction, regime) from that regime's
    observed movement (see _align_learn/_align_regime: a
    shared estimate limit-cycles when up/down drags eat
    different slop, bd3711c 'Wika ng system', and likewise
    when approach and correction drags do, a166148 'Study' /
    'Account and settings'), slow enough to release below
    fling velocity; a small overshoot backs off and
    re-approaches from below. A landing that repeats a
    previous landing of the same regime adds its full landing
    error to that regime's integral bias instead of another
    averaged slop lesson, so a deterministic cycle is broken
    by construction rather than approached asymptotically.
    Acceptance is delta == 0 with bounds identical
    across three dumps, so the capture offset is the same every
    run regardless of the starting offset (previous frame,
    chip-tap hunt landing, language-switch relayout).

    The one other deterministic rest is a scroll clamp: if
    large drags in three different columns move the heading
    <=2px, the list is at its top/bottom limit and the offset
    is exact even though delta != 0 (the target is unreachable
    from that side). Anything else that exhausts the drag
    budget returns False -- callers still capture (skipping
    would renumber every later frame) but record a failure, so
    a non-deterministic frame is loud, never silently accepted.
    """
    # One slop estimate + integral bias per (direction, regime)
    # (see _align_regime); seen_landings detects limit cycles.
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
    for _ in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            # Never swipe/tap foreign UI (the launcher).
            ensure_app_foreground(f"scroll to '{label}'")
            return False
        bounds = _align_bounds(nodes, label)
        height = screen_height(nodes) if nodes else 1920
        if bounds is None:
            prev_bounds = None
            stable = 0
            pending = None
            # Hunt toward where the heading last was: swiping up
            # for a heading already disposed above the viewport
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
                    print(f"qa crawl: align '{label}' clamped at "
                          f"delta={delta}px after {drags} drags")
                    return True
            elif abs(movement) > 2:
                no_move_columns = set()
        if delta == 0:
            if stable >= 3:
                print(f"qa crawl: align '{label}' pinned at "
                      f"top={top} after {drags} drags "
                      f"(slops={_align_slop_summary(slops)} "
                      f"biases={biases})")
                return True
            # Third confirming sample before the caller captures:
            # a fling tail creeping <1px per dump interval must
            # not drift the frame between acceptance and capture.
            time.sleep(1)
            continue
        if drags >= ALIGN_MAX_DRAGS:
            break
        drag_px, backoff, desired, regime = _align_plan(
            delta, slops, biases)
        # Vary the drag column only after a no-move drag (a
        # control under the finger -- search field, switch, chip
        # row -- may eat one column; it cannot eat all three).
        column = next(
            (c for c in _ALIGN_COLUMNS if c not in no_move_columns),
            _ALIGN_COLUMNS[0])
        x = int(screen_width(nodes) * column)
        # Direction-aware start point, clear of the search field
        # that sits mid-viewport at the More top and eats drags.
        # Start/end keep the full drag distance unclipped.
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
    print(f"qa crawl: align '{label}' did not pin "
          f"(last delta={last_delta}px, {drags} drags, "
          f"slops={_align_slop_summary(slops)} "
          f"biases={biases})")
    return False


def _keyboard_occludes(nodes, bounds):
    """True when a tap/swipe for `bounds` would land on the IME.

    Bounds are in display coordinates, so a control under the
    keyboard still looks tappable: on Notebooks the search field
    kept focus from More, the IME covered the lower half, and
    'New notebook' (centre y=1051 of 1920) sat under the IME
    suggestion strip. Tapping its centre hit "Suggest contact
    names? Touch for info.", which opened the contacts
    permission dialog -- hosted by com.android.packageinstaller
    on API 26 -- and the strict foreground gate failed the crawl
    for leaving the app (CI 51328360427). The IME top is not in
    the dump, so anything reaching into the lower half counts as
    occluded while the keyboard is shown; bounds=None is the
    scroll-search swipe, which starts at 75% height, on the keys.
    """
    if bounds is not None and \
            bounds[3] <= screen_height(nodes) * 0.5:
        return False
    return keyboard_shown(nodes)


def tap_label(label, attempts=14):
    keyboard_cleared = False
    occluded = [None, 0]
    for _ in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            # Never swipe/tap foreign UI (the launcher): recover
            # and report the entry as not tappable instead.
            ensure_app_foreground(f"tap '{label}'")
            return False
        if app_state(nodes) == "unknown":
            time.sleep(1)
            continue
        if label in TAB_LABELS:
            # Bottom-bar items hug the bottom edge: the generic
            # scroll-until-above-the-fold path below would swipe
            # forever instead of tapping them.
            tab = find_tab(nodes, label)
            if tab is not None:
                if _keyboard_occludes(nodes, tab):
                    if keyboard_cleared:
                        return False
                    keyboard_cleared = True
                    hide_keyboard()
                    continue
                adb("shell", "input", "tap",
                    str((tab[0] + tab[2]) // 2),
                    str((tab[1] + tab[3]) // 2))
                time.sleep(2)
                return True
        bounds = find(nodes, label)
        if _keyboard_occludes(nodes, bounds):
            # Never tap or swipe through the IME (see
            # _keyboard_occludes): hide it once, re-measure, and
            # give up rather than tap keys if it will not go down.
            if keyboard_cleared:
                return False
            keyboard_cleared = True
            hide_keyboard()
            continue
        if bounds is not None:
            height = screen_height(nodes)
            if bounds[1] < 0 and bounds[3] > 120:
                # Overshot: label sliced by the top edge but most
                # of the card is visible. Tap the visible part;
                # swiping up (the old fallthrough) scrolls it
                # further away and it never comes back.
                adb("shell", "input", "tap",
                    str((bounds[0] + bounds[2]) // 2),
                    str(bounds[3] // 2))
                time.sleep(2)
                return True
            if bounds[1] < 0 and bounds[3] <= 120:
                # (Almost) entirely above the viewport: scroll
                # back toward the top instead of away from it.
                swipe_down(height)
                continue
            if _occluded_nudge(bounds, clear_bottom(nodes, height),
                               height, occluded):
                continue
            if 0 <= bounds[1] and bounds[3] <= height - 40:
                cx = (bounds[0] + bounds[2]) // 2
                cy = (bounds[1] + bounds[3]) // 2
                adb("shell", "input", "tap", str(cx), str(cy))
                time.sleep(2)
                return True
            if bounds[3] > height - 40:
                # Just below the fold: nudge by the excess instead of
                # a full-page swipe that flings past the entry.
                excess = bounds[3] - (height - 160)
                adb("shell", "input", "swipe", "500", str(height - 300),
                    "500", str(max(200, height - 300 - excess)), "400")
                time.sleep(1)
                continue
        swipe_up(screen_height(nodes) if nodes else 1920)
    return False


def tap_containing(needle, attempts=14):
    keyboard_cleared = False
    occluded = [None, 0]
    for _ in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground(f"tap '{needle}'")
            return False
        if app_state(nodes) == "unknown":
            time.sleep(1)
            continue
        bounds = find_containing(nodes, needle)
        if _keyboard_occludes(nodes, bounds):
            if keyboard_cleared:
                return False
            keyboard_cleared = True
            hide_keyboard()
            continue
        if bounds is not None:
            height = screen_height(nodes)
            if bounds[1] < 0 and bounds[3] > 120:
                adb("shell", "input", "tap",
                    str((bounds[0] + bounds[2]) // 2),
                    str(bounds[3] // 2))
                time.sleep(2)
                return True
            if bounds[1] < 0 and bounds[3] <= 120:
                swipe_down(height)
                continue
            if _occluded_nudge(bounds, clear_bottom(nodes, height),
                               height, occluded):
                continue
            if 0 <= bounds[1] and bounds[3] <= height - 40:
                cx = (bounds[0] + bounds[2]) // 2
                cy = (bounds[1] + bounds[3]) // 2
                adb("shell", "input", "tap", str(cx), str(cy))
                time.sleep(2)
                return True
            if bounds[3] > height - 40:
                # Just below the fold: nudge by the excess
                # instead of a full-page swipe that flings
                # past the row (d4ebca8 deck-detail hunt).
                excess = bounds[3] - (height - 160)
                adb("shell", "input", "swipe", "500",
                    str(height - 300), "500",
                    str(max(200, height - 300 - excess)), "400")
                time.sleep(1)
                continue
        swipe_up(screen_height(nodes) if nodes else 1920)
    return False


def wait_for(needle, attempts=10):
    for _ in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground(f"wait for '{needle}'")
            return None
        if find_containing(nodes, needle) is not None:
            return nodes
        time.sleep(2)
    return None


def back(times=1):
    """System back, but never at a tab root (that exits the app
    to the launcher) and never into foreign UI. A dialog or the
    keyboard over a root replaces the root in the dump, so the
    bar is absent then and the press still dismisses it."""
    for _ in range(times):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground("system back")
            return
        if on_tab_root(nodes):
            print("qa crawl: refusing system back at a tab root "
                  "(would exit the app)")
            return
        adb("shell", "input", "keyevent", "4")
        time.sleep(2)


def _needle_present(nodes, needle, exact, also):
    if needle is None:
        return False
    hit = find(nodes, needle) if exact else find_containing(nodes, needle)
    if hit is None:
        return False
    # Editor app bars repeat the hub entry title; require a
    # second hub-only label before believing we are back.
    return also is None or find(nodes, also) is not None


def _scroll_search(needle, exact, also, nodes):
    """Scroll-search for a hub needle that may be offscreen.

    Returning from a hub card preserves the hub scroll position,
    and a LazyColumn disposes offscreen cards: after Cram, the
    hub is scrolled down and 'Exam sitting' (above the fold) is
    simply not in the dump. Backing again overshoots to the tab
    root and strands the crawl there (3190f9c: every later study
    surface 'not tappable'). Search toward the top first, then
    downward, before any further back. Returns (nodes, result)
    with result in found/root/away/absent."""
    height = screen_height(nodes) if nodes else 1920
    for direction in (swipe_down,) * 10 + (swipe_up,) * 6:
        direction(height)
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            return nodes, "away"
        if _needle_present(nodes, needle, exact, also):
            return nodes, "found"
        if on_tab_root(nodes):
            return nodes, "root"
    return nodes, "absent"


def leave_until(needle=None, tab_root=False, attempts=6, exact=False,
                also=None, context=None):
    """Leave a destination: prefer the in-app Back bar (some roots
    swallow system back), else keyevent, until the target shows.
    A focused search field eats the first back, so retry.

    Hard stops, so the crawl can never exit the app: at a tab
    root it never presses back again (needle mode there is an
    overshoot and a recorded failure, not a reason to keep
    backing into the launcher), a hub needle is scroll-searched
    before backing past the hub, and a foreground package other
    than Knowly triggers the relaunch guard."""
    where = context or (f"seeking '{needle}'" if needle
                        else "seeking tab root")
    searches = 0
    backed = False
    for _ in range(attempts):
        nodes = dump_nodes()
        state = app_state(nodes)
        if state == "away":
            ensure_app_foreground(f"leave_until {where}")
            return False
        if state == "unknown":
            time.sleep(2)
            continue
        if _needle_present(nodes, needle, exact, also):
            return True
        if on_tab_root(nodes):
            if tab_root:
                return True
            fail(f"leave_until overshot to a tab root {where}; "
                 "stopping instead of backing out of the app")
            return False
        if needle and backed and searches < 3:
            # We have left the destination at least once; the
            # needle may just be offscreen on the hub. Scroll-
            # search before backing again.
            searches += 1
            nodes, result = _scroll_search(needle, exact, also, nodes)
            if result == "found":
                return True
            if result == "away":
                ensure_app_foreground(f"leave_until {where}")
                return False
            if result == "root":
                fail(f"leave_until overshot to a tab root {where}; "
                     "stopping instead of backing out of the app")
                return False
            if on_tab_root(nodes):
                fail(f"leave_until overshot to a tab root {where}; "
                     "stopping instead of backing out of the app")
                return False
        back_bounds = find(nodes, "Back")
        height = screen_height(nodes)
        if back_bounds is not None and 0 <= back_bounds[1] \
                and back_bounds[3] <= height:
            adb("shell", "input", "tap",
                str((back_bounds[0] + back_bounds[2]) // 2),
                str((back_bounds[1] + back_bounds[3]) // 2))
            time.sleep(2)
        else:
            back(1)
        backed = True
    nodes = dump_nodes()
    if app_state(nodes) == "away":
        ensure_app_foreground(f"leave_until {where}")
        return False
    if _needle_present(nodes, needle, exact, also):
        return True
    if tab_root and on_tab_root(nodes):
        return True
    fail(f"leave_until did not reach "
         f"{'tab root' if tab_root else repr(needle)} {where} "
         f"after {attempts} backs")
    return False


def keyboard_shown(nodes=None):
    """Soft keyboard provably up: q/p keys in the dump, or
    dumpsys mInputShown=true (API 26 keys stay out of the
    app-window dump)."""
    nodes = nodes if nodes is not None else dump_nodes()
    if find(nodes, "q") is not None and find(nodes, "p") is not None:
        return True
    out = adb("shell", "dumpsys", "input_method").stdout
    return "mInputShown=true" in out


def hide_keyboard():
    """Hide the soft keyboard if smoke's search left it open, so
    crawl screenshots/navigation are not covered by it. The search
    field keeps focus, so the keyboard re-shows on returning to
    More; call this after every go_more().

    Press back only once the keyboard is provably up: keys in the
    dump, or dumpsys mInputShown=true (on API 26 the keys never
    enter the app-window dump, so q/p alone gives up with the
    keyboard covering the More tiles -- e7559d5 115-more-light,
    tile groups/notebooks/search visits all unreachable).
    mShowRequested=true alone means the IME was asked to show but
    may not be up yet; a back press that lands before it shows
    goes to the app instead -- at the More root that exits to the
    launcher (3190f9c). So wait for it to show, then hide it, and
    verify it actually went down before returning: a single press
    can be eaten while the IME is still animating, and every
    later tile/entry step then taps keys instead of tiles."""
    presses = 0
    for _ in range(10):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground("hide keyboard")
            return
        shown = keyboard_shown(nodes)
        if shown:
            if presses >= 3:
                fail("keyboard still shown after 3 back presses; "
                     "tiles below it are unreachable")
                return
            adb("shell", "input", "keyevent", "4")
            presses += 1
            time.sleep(1)
            ensure_app_foreground("hide keyboard")
            continue
        if presses:
            # Verified down: no keys, mInputShown false.
            return
        out = adb("shell", "dumpsys", "input_method").stdout
        if "mShowRequested=true" not in out:
            return
        # IME on its way up: wait for it to show, then hide it.
        time.sleep(1)


def find_search_field(nodes):
    """Tap point (x, y) for the More Quick Access search field.

    The floating label ("Search quick access") sits above the
    input, so tap below it; when the label merges into the field
    semantics differently, the placeholder ("Exam, notebooks,
    tags...") is the field itself, so tap its centre. Either
    needle alone has missed in a dump before (Print studio 'no
    search field' while the field was on screen)."""
    label = find(nodes, "Search quick access")
    if label is not None:
        return (500, label[3] + 90)
    placeholder = find_containing(nodes, "notebooks, tags")
    if placeholder is not None:
        return ((placeholder[0] + placeholder[2]) // 2,
                (placeholder[1] + placeholder[3]) // 2)
    return None


def _go_tab(label):
    """Reach a tab root, recovering once via the relaunch guard
    if the crawl somehow left the app or is stranded deeper."""
    leave_until(tab_root=True, context=f"going to {label}")
    nodes = dump_nodes()
    if not on_tab_root(nodes):
        ensure_app_foreground(f"going to {label}")
        leave_until(tab_root=True, context=f"going to {label} (retry)")
    tap_label(label, attempts=3)


def go_library():
    # Feature entries (Reader/Create/Study systems) live on Library.
    _go_tab("Library")
    for _ in range(3):
        swipe_down(screen_height(dump_nodes()))
    time.sleep(1)


def go_more():
    _go_tab("More")
    hide_keyboard()
    # Needle-driven scroll to the More top, same robust path as
    # the Filipino variant: a fixed 10 short swipes is the budget
    # that fell short of the search label in CI 51456908821.
    # The placeholder needle covers the label-merged dump shape
    # find_search_field also accepts.
    scroll_to_top_until(("Search quick access", "notebooks, tags"),
                        pin_top=True)
    hide_keyboard()
    time.sleep(1)
    # Tile/entry steps tap coordinates the keyboard covers when
    # it is up. Verify the bottom bar is back in the dump before
    # handing More to the caller; if it is not, something (a
    # still-shown keyboard, a stranded destination) is covering
    # or replacing the root and later taps would land blind.
    if not bottom_bar_present():
        hide_keyboard()
        time.sleep(1)
        if not bottom_bar_present():
            fail("bottom bar not visible on More after hiding "
                 "the keyboard")


def gated_reason(label):
    low = label.lower()
    for pattern, reason in GATED_PATTERNS:
        if re.search(pattern, low):
            return reason
    return None


def record_screen(name):
    """Enumerate clickable controls on the current screen."""
    nodes = dump_nodes()
    if app_state(nodes) == "away":
        # Do not inventory launcher controls as an app screen
        # (3190f9c recorded the launcher as 'more').
        ensure_app_foreground(f"record screen '{name}'")
        inventory["screens"].append({"name": name, "controls": []})
        print(f"qa crawl: {name}: outside the app, no controls recorded")
        return dump_nodes()
    controls = []
    for n in nodes:
        if not n["clickable"]:
            continue
        label = n["text"] or n["desc"]
        if not label:
            # Merged semantics: the label lives on child text nodes
            # inside the clickable bounds.
            x0, y0, x1, y1 = n["bounds"]
            label = " ".join(
                t["text"] for t in nodes
                if t["text"] and x0 <= (t["bounds"][0] + t["bounds"][2]) // 2 <= x1
                and y0 <= (t["bounds"][1] + t["bounds"][3]) // 2 <= y1
            )[:120]
        if not label:
            continue
        reason = gated_reason(label)
        entry = {
            "label": label, "class": n["class"],
            "enabled": n["enabled"], "bounds": list(n["bounds"]),
            "gated": reason,
        }
        controls.append(entry)
        if reason:
            inventory["gated"].append(
                {"screen": name, "label": label, "reason": reason})
    inventory["screens"].append({"name": name, "controls": controls})
    print(f"qa crawl: {name}: {len(controls)} clickable controls "
          f"({sum(1 for c in controls if c['gated'])} gated)")
    return nodes


def png_is_nonblank(data):
    """Stdlib PNG check: signature, IHDR size, IDAT colour variance."""
    if not data.startswith(b"\x89PNG") or len(data) < 4000:
        return False
    try:
        width, height = struct.unpack(">II", data[16:24])
        if width == 0 or height == 0:
            return False
        idat = b""
        pos = 8
        while pos < len(data):
            length = struct.unpack(">I", data[pos:pos + 4])[0]
            ctype = data[pos + 4:pos + 8]
            if ctype == b"IDAT":
                idat += data[pos + 8:pos + 8 + length]
            pos += 12 + length
        raw = zlib.decompress(idat)
        # Sample bytes across scanlines; a blank frame is ~1 value.
        sample = raw[::max(1, len(raw) // 4096)]
        return len(set(sample)) > 8
    except Exception:
        return False


def screenshot(name, required=True):
    if app_state(dump_nodes()) == "away":
        # A launcher frame is nonblank and would pass the PNG
        # check; fail strictly, recover, then capture the app.
        ensure_app_foreground(f"screenshot '{name}'")
    shot_counter[0] += 1
    filename = f"{shot_counter[0]}-{name}.png"
    os.makedirs(SHOTS_DIR, exist_ok=True)
    path = os.path.join(SHOTS_DIR, filename)
    result = subprocess.run(
        ["adb", "exec-out", "screencap", "-p"],
        capture_output=True, timeout=60,
    )
    ok = result.returncode == 0 and png_is_nonblank(result.stdout)
    if result.returncode == 0 and result.stdout.startswith(b"\x89PNG"):
        with open(path, "wb") as fh:
            fh.write(result.stdout)
    inventory["screenshots"].append(
        {"name": name, "file": filename, "bytes": len(result.stdout),
         "nonblank": ok, "required": required})
    print(f"qa crawl: screenshot {filename} "
          f"({len(result.stdout)} bytes, nonblank={ok})")
    if required and not ok:
        inventory["failures"].append(f"screenshot {name} missing/blank")
    return ok


def verified_screenshot(name, needles, absent=()):
    """Variant frame gate: hide the keyboard, then prove the
    destination heading (one of `needles`, none of `absent`) is
    composed before capturing/recording under `name`.

    d9fedb1 139-library-200pct.png actually showed More with the
    keyboard open: the Library tab tap was eaten and the frame
    was captured unconditionally, so the crawl passed on a
    mislabelled screenshot. An unverified frame is still saved
    as '<name>-unverified' for diagnosis, never as the variant
    proof, and the crawl fails."""
    hide_keyboard()
    nodes = dump_nodes()
    visible = [n["text"] or n["desc"] for n in nodes
               if n["text"] or n["desc"]]
    problems = []
    if keyboard_shown(nodes):
        problems.append("keyboard still shown")
    if not any(find_containing(nodes, needle) is not None
               for needle in needles):
        problems.append(f"none of {list(needles)} composed")
    for needle in absent:
        if find_containing(nodes, needle) is not None:
            problems.append(f"'{needle}' present (wrong destination)")
    if problems:
        fail(f"variant screenshot '{name}' unverified: "
             + "; ".join(problems)
             + f"; visible: {visible[:40]}")
        screenshot(f"{name}-unverified", required=False)
        return False
    return screenshot(name)


def pinned_screenshot(name, label, needles=None):
    """Capture `name` with `label` pinned to the exact alignment
    anchor (scroll_aligned). The frame is captured even when the
    pin fails -- skipping it would renumber every later frame --
    but the failure is recorded, so a frame at a run-dependent
    offset fails the crawl instead of silently feeding the pixel
    report another changed frame (b510435: all 11 unpinned
    More/More-tiles frames changed, 2.3-12.3%)."""
    aligned = scroll_aligned(label)
    if needles is not None:
        ok = verified_screenshot(name, needles)
    else:
        ok = screenshot(name)
    if not aligned:
        fail(f"screenshot '{name}' captured without an exact "
             f"'{label}' pin; its scroll offset is not "
             "reproducible")
    return ok


def visit(entry, needle, shot, backs=1, containing=False):
    tapped = tap_containing(entry) if containing else tap_label(entry)
    for _ in range(2):
        if tapped:
            break
        go_more()
        time.sleep(1)
        tapped = tap_containing(entry) if containing else tap_label(entry)
    if not tapped:
        fail(f"entry '{entry}' not found/tappable")
        return False
    if wait_for(needle) is None:
        fail(f"destination '{entry}' never showed '{needle}'")
        back(backs)
        return False
    record_screen(shot)
    screenshot(shot)
    leave_until(tab_root=True, context=f"leaving '{entry}'")
    return True


def go_home():
    _go_tab("Home")
    for _ in range(3):
        swipe_down(screen_height(dump_nodes()))
    time.sleep(1)


def print_preview_visit(shot):
    """Open a demo deck from the Print picker and prove the paper.

    The picker frame alone never proved paper stays light: the
    dark 'print-dark-paper-light' shot showed only the picker in
    dark theme, no paper at all. Tapping the exact deck row (not
    its Flashcards sibling) opens PrintStudioScreen, whose preview
    carries the 'Print preview, page 1 of N. Light paper with dark
    ink.' description; require it before capturing, inventory the
    studio (Print/Share/Save record as gated, never tapped), then
    back to the picker. The page counter below the tall preview
    sits below the fold and is absent from the dump (CI
    51493540601: paper composed, 'Page 1 of 4' in the description,
    counter not visible) — the description already carries the
    page count, so it is the proof, not the counter.

    CI 51486886385: the deck tap reported success in both light
    and dark visits yet the paper never composed within budget,
    and the failure carried no visible-text evidence to tell a
    missed tap (still on the picker) from a studio load failure.
    So: one re-tap while the picker body is still composed, a
    longer compose budget (document build + pagination on API
    26), and on final failure the visible list plus an unverified
    frame."""
    composed = False
    for attempt in range(2):
        if not tap_label("Demo: Science 10 Essentials", attempts=6):
            fail("print picker demo deck row not tappable")
            return False
        if wait_for("Print preview, page 1 of", attempts=15) \
                is not None:
            composed = True
            break
        nodes = dump_nodes()
        if find_containing(
                nodes, "Choose a deck, exam, course, module") is None:
            break  # Navigated somewhere else; do not tap blind.
        print("qa crawl: print preview still on picker after tap "
              f"{attempt + 1}; re-tapping", flush=True)
    if not composed:
        nodes = dump_nodes()
        visible = [n["text"] or n["desc"] for n in nodes
                   if n["text"] or n["desc"]]
        fail("print preview paper never composed; "
             f"visible: {visible[:30]}")
        screenshot(f"{shot}-unverified", required=False)
        back(1)
        return False
    # Exactly one Back: the host pill plus the studio's own arrow
    # duplicated it in the 564f525 frames (visible ['Back',
    # 'Back', ...]); the host bar is now the sole affordance.
    backs = [n for n in dump_nodes()
             if (n["text"] == "Back" or n["desc"] == "Back")
             and n["bounds"][2] > n["bounds"][0]
             and n["bounds"][3] > n["bounds"][1]]
    if len(backs) != 1:
        fail(f"print preview has {len(backs)} Back controls, "
             "expected exactly 1")
        screenshot(f"{shot}-unverified", required=False)
        back(1)
        return False
    record_screen("print-studio-preview")
    screenshot(shot)
    back(1)
    if wait_for("Choose a deck, exam, course, module",
                attempts=5) is None:
        fail("print preview back did not return to the picker")
        return False
    return True


def more_search_visit(entry, dest, shot, then=None):
    """Open a More tile via Quick Access search filtering.

    Scroll-hunting tile rows with synthetic swipes overshoots the
    grid unpredictably (Print/Account/Social failures); filtering
    leaves exactly one tile under the search field. Assumes the
    More top is showing (call go_more() first). `then`, when
    given, runs at the destination after its screenshot and must
    leave the crawl back at that destination."""
    if app_state(dump_nodes()) == "away":
        ensure_app_foreground(f"search visit '{entry}'")
        fail(f"entry '{entry}' not found/tappable (outside the app)")
        return False
    # A re-shown keyboard (search field kept focus) covers the
    # tiles and eats the field tap; start from a verified-down
    # keyboard. Dark-variant visits reach here without go_more().
    hide_keyboard()
    # Clear any stale query first: appended queries match no tiles.
    if find_containing(dump_nodes(), "Clear search") is not None:
        tap_containing("Clear search", attempts=2)
        time.sleep(1)
    field = find_search_field(dump_nodes())
    if field is None:
        fail(f"entry '{entry}' not found/tappable (no search field)")
        return False
    adb("shell", "input", "tap", str(field[0]), str(field[1]))
    time.sleep(2)
    if find(dump_nodes(), "DENY") is not None:
        tap_label("DENY", attempts=2)
        adb("shell", "input", "tap", str(field[0]), str(field[1]))
        time.sleep(2)
    # First word only: shell-special characters in full titles
    # (Account & sync, Import / export) break `input text`.
    if app_state(dump_nodes()) == "away":
        ensure_app_foreground(f"search visit '{entry}'")
        fail(f"entry '{entry}' not found/tappable (outside the app)")
        return False
    adb("shell", "input", "text", entry.split()[0])
    time.sleep(2)
    # Lowest exact-match node: the query text itself also matches.
    nodes = dump_nodes()
    matches = [n["bounds"] for n in nodes
               if n["text"] == entry or n["desc"] == entry]
    if not matches:
        visible = [n["text"] or n["desc"] for n in nodes
                   if n["text"] or n["desc"]]
        print(f"qa crawl: search '{entry}' visible: {visible[:40]}",
              flush=True)
        fail(f"entry '{entry}' not found/tappable")
        return False
    # Keyboard can cover the filtered tile; hide it and re-dump
    # before tapping (Print/Social taps landed on keys).
    hide_keyboard()
    # Wait for the filtered tile to settle inside the viewport
    # (the list re-lays-out as the keyboard leaves); tapping a
    # stale, still-covered position is how Account/Social
    # destinations "never showed" while the tile was right there.
    bounds = None
    for _ in range(4):
        nodes = dump_nodes()
        matches = [n["bounds"] for n in nodes
                   if n["text"] == entry or n["desc"] == entry]
        if matches:
            candidate = max(matches, key=lambda b: b[1])
            if 0 <= candidate[1] and \
                    candidate[3] <= screen_height(nodes) - 40:
                bounds = candidate
                break
        time.sleep(1)
    if bounds is None:
        fail(f"entry '{entry}' not found/tappable "
             "(filtered tile never settled in viewport)")
        return False
    adb("shell", "input", "tap", str((bounds[0] + bounds[2]) // 2),
        str((bounds[1] + bounds[3]) // 2))
    time.sleep(2)
    if wait_for(dest) is None:
        fail(f"entry '{entry}' destination '{dest}' never showed")
        return False
    record_screen(entry.lower().replace(" ", "-"))
    screenshot(shot)
    if then is not None:
        then()
    go_more()
    if tap_containing("Clear search", attempts=3):
        time.sleep(1)
    hide_keyboard()
    return True


# --- Pending variant surfaces (reader/create/study-systems/
# notebooks/exams/exam-paper in dark/Potato/Filipino/200%) ---
# Declared report-only in scripts/qa/check_variant_coverage.py
# (PENDING_VARIANT_FRAMES) until a CI crawl produces the PNGs;
# capturing them here is what lets a baseline refresh promote
# them into the ratchet. Login is deliberately NOT captured by
# this crawl: it runs in the demo profile past the entry pages,
# and the only routes back to login are Exit demo / sign-out --
# profile-changing/destructive controls this crawl gates and
# never taps (see GATED_PATTERNS), and re-entering the demo
# afterwards is study-smoke's job, not a variant detour's.
# Login variant compositions stay covered by the separate-
# variant androidTest captures (LoginScreensTest).
#
# Entry labels are the Library/Review feature-entry rows
# (FeatureEntries LIBRARY_ENTRIES / REVIEW_ENTRIES), so every
# surface is reached the same way the light tour reaches it,
# notebooks included (its Library row, not the More tile, so no
# More search focus/keyboard carries over). Needles are
# destination-only headings near the top of each surface (entry
# labels repeat on the root behind, so they prove nothing),
# ordered topmost-first so the 200% variant, where lower cards
# may sit below the fold uncomposed, still verifies on the
# heading that is composed. Filipino strings are the real
# values-fil resources (tab_*, w2_*, reader_*, cr_*, nb_*,
# exams_*) and the StudyStrings/ExamPaperStrings FIL catalogues
# (study-systems and the exam paper take a strings catalogue,
# not Android resources); "Proper Exams" and the study eyebrow
# are untranslated in FIL, exactly as shipped.
FIL_TAB_LABELS = ("Panimula", "Balik-aral", "Aklatan",
                  "Mag-import", "Higit pa")
VARIANT_TABS = {
    "en": {"home": "Home", "review": "Review",
           "library": "Library", "more": "More"},
    "fil": {"home": "Panimula", "review": "Balik-aral",
            "library": "Aklatan", "more": "Higit pa"},
}
# w2_back / shell_back: the sole back affordance on pushed
# destinations (Wave2BackBar), in both languages.
VARIANT_BACK_LABEL = {"en": "Back", "fil": "Bumalik"}
# List-internal top needles for the entry roots (library_search_
# label / library_results, home_start_review / review_by_deck /
# w3l_review_empty_title, values + values-fil verbatim). The
# scaffold eyebrow/title/description are fixed header, composed
# at any scroll offset, so they prove nothing about the list
# position; these sit in the first list items and are disposed
# when the preserved scroll is deep. pin_top does the actual
# positioning (swipe until the signature stops moving); the
# needle only gates success, so a stuck list cannot pass.
VARIANT_ROOT_TOP_NEEDLES = {
    "en": {"library": ("Search decks and cards", "decks shown"),
           "review": ("Start Daily Review", "Review one deck",
                      "Nothing to review")},
    "fil": {"library": ("Maghanap ng deck at card",
                        "deck ang ipinapakita"),
            "review": ("Simulan ang Daily Review",
                       "Balikan ang isang deck",
                       "Walang babalikan")},
}
VARIANT_SURFACES = (
    {"surface": "reader", "root": "library",
     "entry": {"en": "Courses & modules",
               "fil": "Mga course at module"},
     "needles": {
         "en": ("Courses, modules and cheat sheets",
                "Search reading material"),
         "fil": ("Mga kurso, module at cheat sheet",
                 "Maghanap ng babasahin")}},
    {"surface": "create", "root": "library",
     "entry": {"en": "Create & Forge", "fil": "Create at Forge"},
     "needles": {
         "en": ("Build decks, modules", "New deck"),
         "fil": ("Bumuo ng deck, module", "Bagong deck")}},
    {"surface": "notebooks", "root": "library",
     "entry": {"en": "Notebooks", "fil": "Mga notebook"},
     "needles": {
         "en": ("Handwriting, notes and voice",
                "Search notebooks", "New notebook"),
         "fil": ("Sulat-kamay, tala at boses",
                 "Maghanap ng notebook", "Bagong notebook")}},
    {"surface": "exams", "root": "library",
     "entry": {"en": "Proper Exams", "fil": "Proper Exams"},
     "needles": {
         "en": ("Simulated papers", "Sit a full paper",
                "Sit exam"),
         "fil": ("Simulated papers", "Sumagot ng buong papel",
                 "Simulan ang exam")}},
    {"surface": "study-systems", "root": "review",
     "entry": {"en": "Study systems",
               "fil": "Mga sistema ng pag-aaral"},
     "needles": {
         "en": ("Exam · Cram · Arena · Focus", "Exam sitting"),
         "fil": ("Exam · Cram · Arena · Focus", "Pagsusulit",
                 "Sistema ng pag-aaral")}},
)
# The simulated paper is sat from the exams list, not a root
# entry of its own. exams_sit + ExamPaperStrings.answeredOf.
EXAM_SIT_LABEL = {"en": "Sit exam", "fil": "Simulan ang exam"}
EXAM_PAPER_NEEDLES = {"en": ("answered",),
                      "fil": ("ang nasagutan",)}
VARIANT_NAMES = ("dark", "potato", "filipino", "200pct")


def variant_frame_name(surface, variant):
    return f"{surface}-{variant}"


def variant_visit_plan(variant):
    """Frame names one variant section captures, in visit order:
    the five root-entry surfaces plus exam-paper, sat from the
    exams list between exams and study-systems. No login frame
    (see the table comment above)."""
    frames = []
    for spec in VARIANT_SURFACES:
        frames.append(variant_frame_name(spec["surface"], variant))
        if spec["surface"] == "exams":
            frames.append(variant_frame_name("exam-paper", variant))
    return tuple(frames)


def wait_for_any(needles, attempts=10):
    """wait_for for a heading set: the first needle to compose
    wins (at 200% only the topmost heading may be composed)."""
    for _ in range(attempts):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground(f"wait for one of {list(needles)}")
            return None
        if any(find_containing(nodes, needle) is not None
               for needle in needles):
            return nodes
        time.sleep(2)
    return None


def _fil_at_root(nodes=None):
    """Tab-root proof under Filipino labels. The English trio in
    at_tab_root/on_tab_root never matches here, and back() would
    press system back on a Filipino root and exit the app, so
    Filipino navigation must use this and the Bumalik bar only."""
    nodes = nodes if nodes is not None else dump_nodes()
    return sum(1 for label in FIL_TAB_LABELS
               if find_tab(nodes, label) is not None) >= 3


def _tap_back_bar(lang):
    """Tap the in-app Back/Bumalik bar if composed and visible.
    Never falls back to system back: under Filipino labels the
    root guard in back() cannot see the root, so a blind press
    there exits the app."""
    nodes = dump_nodes()
    if app_state(nodes) == "away":
        ensure_app_foreground("tap back bar")
        return False
    bounds = find(nodes, VARIANT_BACK_LABEL[lang])
    if bounds is None or bounds[1] < 0 or \
            bounds[3] > screen_height(nodes):
        return False
    adb("shell", "input", "tap", str((bounds[0] + bounds[2]) // 2),
        str((bounds[1] + bounds[3]) // 2))
    time.sleep(2)
    return True


def _fil_leave_to_root(context):
    """Leave a pushed destination under Filipino labels: hide
    any keyboard (it eats the first back), then tap Bumalik
    until a tab root composes; surfaces with no Bumalik bar
    (Reader hub) fall back to system back, pressed only while
    the Filipino tab bar is absent so it pops a pushed
    destination and never exits from a root."""
    hide_keyboard()
    for _ in range(4):
        nodes = dump_nodes()
        if app_state(nodes) == "away":
            ensure_app_foreground(context)
            return False
        if _fil_at_root(nodes):
            return True
        if _tap_back_bar("fil"):
            continue
        # No Bumalik bar composed (Reader hub, CI 51824526334:
        # reader-filipino captured, then stranded -- no back
        # bar, no tab bar). The tab bar is absent, so this is a
        # pushed destination, not a root: system back pops it
        # and cannot exit the app. Only ever pressed after the
        # _fil_at_root check above, never on a Filipino root.
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)
    if _fil_at_root():
        return True
    visible = [n["text"] or n["desc"] for n in dump_nodes()
               if n["text"] or n["desc"]]
    fail(f"could not leave to a tab root {context} under "
         f"Filipino labels; visible: {visible[:40]}")
    return False


def _fil_go_tab(root):
    """Reach a tab root under Filipino labels: leave any pushed
    destination, tap the FIL bottom-bar item directly (tap_label
    only special-cases the English tab labels and would
    scroll-hunt the bar label instead), then scroll toward the
    list top like go_library/go_home so entry rows above the
    preserved scroll position are reachable by tap_label's
    downward scroll."""
    label = VARIANT_TABS["fil"][root]
    _fil_leave_to_root(f"going to {label}")
    for _ in range(3):
        nodes = dump_nodes()
        tab = find_tab(nodes, label)
        if tab is not None:
            if _keyboard_occludes(nodes, tab):
                hide_keyboard()
                continue
            adb("shell", "input", "tap",
                str((tab[0] + tab[2]) // 2),
                str((tab[1] + tab[3]) // 2))
            time.sleep(2)
            break
        time.sleep(1)
    else:
        fail(f"Filipino tab '{label}' not tappable")
        return False
    for _ in range(3):
        swipe_down(screen_height(dump_nodes()))
    time.sleep(1)
    return True


def _variant_scroll_root_to_top(lang, root):
    """Pin an entry root (Library/Review) to its list top.

    Returning from a variant surface preserves the root scroll
    where its entry row was tapped, and tap_label only scrolls
    down the list: at 200% font scale that preserved offset is
    screens deep (tall deck rows above the Explore entries), so
    go_library's fixed 3 swipe_downs left Create/Notebooks
    above the viewport and the downward hunt scrolled away from
    them (CI 51865735580: create/notebooks 200pct entries not
    found, while reader -- hunted first, from the shallower
    library-200pct position -- and exams -- below the stranded
    offset -- captured). Needle-driven and pinned, like go_more,
    so the entry hunt always starts at the true top and scrolls
    down to the row, in either language. Best-effort: a needle
    that never composes returns False and the entry hunt's own
    failure names the surface, instead of double-failing here.
    """
    needles = VARIANT_ROOT_TOP_NEEDLES.get(lang, {}).get(root)
    if not needles:
        return True
    return scroll_to_top_until(needles, pin_top=True)


def _variant_go_root(lang, root):
    if lang == "fil":
        if not _fil_go_tab(root):
            return False
    elif root == "library":
        go_library()
    elif root == "review":
        # Entry is on Review (light tour); go_home first so a
        # stranded pushed destination is left before the tab tap.
        go_home()
        tap_label("Review", attempts=3)
        time.sleep(1)
    elif root == "more":
        go_more()
    else:
        go_home()
    if root in ("library", "review"):
        return _variant_scroll_root_to_top(lang, root)
    return True


def _variant_leave(lang, root, context):
    """Return to the surface's root after its frame, so the next
    visit (and the variant restore) starts from a known root."""
    if lang == "fil":
        return _fil_leave_to_root(context)
    if root == "library":
        go_library()
    elif root == "more":
        go_more()
    else:
        go_home()
    return True


def _exam_paper_variant_visit(variant, lang):
    """Sit the demo paper from the exams list and capture
    exam-paper-<variant>, then return to the exams list. The
    answered counter in the paper header is the proof (Submit
    sits below the fold, as in the light tour)."""
    frame = variant_frame_name("exam-paper", variant)
    if not tap_label(EXAM_SIT_LABEL[lang], attempts=8):
        fail(f"variant '{variant}': sit-exam entry "
             f"'{EXAM_SIT_LABEL[lang]}' not tappable")
        return False
    needles = EXAM_PAPER_NEEDLES[lang]
    if wait_for_any(needles) is None:
        fail(f"variant '{variant}': exam paper never showed "
             f"one of {list(needles)}")
        screenshot(f"{frame}-unverified", required=False)
    else:
        verified_screenshot(frame, needles)
    if lang == "fil":
        # One Bumalik level: paper -> exams list. The caller's
        # leave then takes the list back to the Library root.
        if not _tap_back_bar("fil"):
            # Same no-back-bar fallback as _fil_leave_to_root:
            # the paper is a pushed destination (no tab bar),
            # so system back pops to the exams list.
            if _fil_at_root():
                fail(f"variant '{variant}': exam paper has no "
                     "Bumalik bar to return to the exams list")
                return False
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(2)
    else:
        back(1)
    return True


def variant_surface_visits(variant, lang="en"):
    """Capture reader/create/notebooks/exams/exam-paper/
    study-systems in one variant. Assumes the variant is already
    applied (dark/Potato/Filipino/200%); the caller restores it
    afterwards. A missing entry or heading fails loudly (and
    saves an unverified frame) like the existing visits, but
    never strands the crawl: every surface ends back at its
    root, or the next visit's go-root recovers."""
    for spec in VARIANT_SURFACES:
        surface, root = spec["surface"], spec["root"]
        frame = variant_frame_name(surface, variant)
        entry, needles = spec["entry"][lang], spec["needles"][lang]
        _variant_go_root(lang, root)
        # Generous attempts: at 200% the entry rows wrap taller
        # and sit further down the root list; tap_label scrolls
        # down to them from the pinned root top (see
        # _variant_scroll_root_to_top -- without the pin, a deep
        # preserved scroll strands rows above the viewport).
        if not tap_entry_label(entry):
            # One retry from a re-pinned root top: a hunt that
            # flung past the row ends at the list bottom, where
            # no amount of downward scrolling recovers it.
            _variant_go_root(lang, root)
            if not tap_entry_label(entry):
                fail(f"variant '{variant}': entry '{entry}' for "
                     f"{surface} not found/tappable")
                continue
        if wait_for_any(needles) is None:
            fail(f"variant '{variant}': {surface} never showed "
                 f"one of {list(needles)}")
            screenshot(f"{frame}-unverified", required=False)
        else:
            # verified_screenshot hides the keyboard first
            # (notebooks/reader search focus) and re-proves the
            # heading before recording under the variant name.
            verified_screenshot(frame, needles)
            if surface == "exams":
                _exam_paper_variant_visit(variant, lang)
        _variant_leave(lang, root,
                       context=f"leaving variant {surface}")


def main():
    # --- Light tour: every destination + scripted dialogs/forms ---
    hide_keyboard()
    go_home()
    record_screen("home")
    screenshot("home-light")

    # Bottom bar on Home: all five labelled items in the bottom
    # strip, Import included as its own item.
    nodes = dump_nodes()
    missing = [label for label in TAB_LABELS
               if find_tab(nodes, label) is None]
    if missing:
        fail(f"bottom bar items missing on Home: {missing}")
    record_screen("bottom-bar")
    screenshot("bottom-bar-light")

    visit("Review", "Daily Review", "review-light", backs=0)
    visit("Library", "Library", "library-light", backs=0)
    # Deck detail via a named demo deck row: "Demo:" alone
    # takes whichever deck sorts first that run, which flips
    # the 105 frame between decks (report 5/5, 25.2%).
    if tap_entry_label("Demo: English at Filipino"):
        if wait_for("Study this deck") is not None:
            if bottom_bar_present():
                fail("bottom bar visible on pushed deck detail")
            record_screen("deck-detail")
            screenshot("deck-detail-light")
        else:
            fail("deck detail never composed")
        back(1)
    else:
        fail("no demo deck row tappable in Library")
    go_library()

    # Proper Exams: list (demo sample seeded) + simulated paper.
    if tap_label("Proper Exams", attempts=6):
        if wait_for("Sit exam") is not None:
            record_screen("exams")
            screenshot("exams-light")
            if tap_label("Sit exam", attempts=3):
                # Submit sits below the fold in the paper list;
                # the answered counter in the header proves it.
                if wait_for("answered") is not None:
                    record_screen("exam-paper")
                    screenshot("exam-paper-light")
                else:
                    fail("exam paper never composed")
                back(1)
            else:
                fail("sit exam not tappable")
        else:
            fail("exams list never composed")
        go_library()
    else:
        fail("proper exams entry not tappable")

    # Reader: hub + its three tabs.
    if tap_label("Courses & modules"):
        wait_for("Read")
        record_screen("reader")
        screenshot("reader-light")
        for tab in ("Reading", "Saved", "All"):
            if tap_label(tab, attempts=3):
                time.sleep(1)
                record_screen(f"reader-{tab.lower().replace(' ', '-')}")
        screenshot("reader-all-light")
        go_library()
    else:
        fail("reader entry not tappable")

    # Create: hub + every editor entry + Forge.
    if tap_label("Create & Forge"):
        wait_for("Create")
        record_screen("create")
        screenshot("create-light")
        for entry in ("New deck", "New module", "New course",
                      "New cheat sheet", "Prompt Forge",
                      "Goals & journal"):
            if tap_label(entry, attempts=6):
                time.sleep(1)
                record_screen(f"create-{entry.lower().replace(' ', '-')}")
                if entry == "Prompt Forge":
                    screenshot("create-forge-light")
                leave_until("New deck", exact=True, also="New module",
                            attempts=8,
                            context=f"returning from create "
                                    f"entry '{entry}'")
            else:
                fail(f"create entry '{entry}' not tappable")
        go_library()
    else:
        fail("create entry not tappable")

    # Study Systems: hub + every surface card. Entry is on Review.
    tap_label("Review", attempts=3)
    time.sleep(1)
    if tap_label("Study systems"):
        wait_for("Exam sitting")
        record_screen("study-systems")
        screenshot("study-systems-light")
        for surface in ("Cram", "Arena", "Focus",
                        "Repair queue", "Leeches", "Weak spots",
                        "Learning path", "Tag explorer", "Question bank",
                        "Card browser", "Achievements", "Stats"):
            # Spacious hub cards: lower surfaces need more
            # than 6 swipes from the hub top (Achievements).
            if tap_label(surface, attempts=16):
                time.sleep(1)
                record_screen(
                    f"study-{surface.lower().replace(' ', '-')}")
                if surface in ("Stats", "Question bank"):
                    screenshot(
                        f"study-{surface.lower().replace(' ', '-')}-light")
                # Exact needle, no 'also': at the hub top the
                # Cram card below is not composed, so requiring
                # both can never be satisfied there. leave_until
                # scroll-searches the hub before backing again
                # and hard-stops at the tab root.
                leave_until("Exam sitting", exact=True, attempts=8,
                            context=f"returning from study "
                                    f"surface '{surface}'")
            else:
                fail(f"study surface '{surface}' not tappable")
        go_home()
    else:
        fail("study systems entry not tappable")

    # More-tab destinations.
    go_more()
    wait_for("More")
    record_screen("more")
    screenshot("more-light")
    # Tile-grid proof: every group pinned to the exact alignment
    # anchor so no row is sliced by the scroll edge and the
    # offset reproduces run to run (pinned_screenshot).
    for group, shot in (("Create and read", "more-tiles-create-read"),
                        ("Study", "more-tiles-study"),
                        ("Library tools", "more-tiles-tools"),
                        ("Account and settings", "more-tiles-account")):
        pinned_screenshot(shot, group)
    go_more()

    # Notebooks: library + create dialog (cancel).
    if tap_containing("Notebooks"):
        wait_for("Notebooks")
        # Search focus carries over from More and re-shows the
        # IME over the lower half (120-notebooks-light.png,
        # CI 51328360427): hide it so the frame is clean and
        # 'New notebook' is not under the suggestion strip.
        hide_keyboard()
        record_screen("notebooks")
        screenshot("notebooks-light")
        if tap_label("New notebook", attempts=6):
            if wait_for("Blank") is not None:
                record_screen("notebooks-create-dialog")
                screenshot("notebooks-create-dialog-light")
            if not tap_label("Cancel", attempts=4):
                back(1)
        go_more()
    else:
        fail("notebooks entry not tappable")

    # Print studio (paper must stay light in dark variant below).
    # Search-driven tile visits: scroll-hunting overshoots. The
    # preview visit opens a demo deck so the paper itself, not
    # just the picker, is in frame.
    more_search_visit(
        "Print studio", "Print studio", "print-light",
        then=lambda: print_preview_visit("print-preview-light"))
    go_more()
    # Bookmarks & Notes hub + Timetable (web /bookmarks, /timetable).
    more_search_visit("Bookmarks & Notes", "Bookmarks & Notes",
                      "bookmarks-light")
    go_more()
    more_search_visit("Timetable", "Timetable", "timetable-light")
    go_more()
    # Binder Labels manager (web /labels): demo is read-only, so
    # this proves the surface + empty state, not the editor
    # (instrumentation covers create/picker/filter).
    more_search_visit("Binder Labels", "Binder Labels",
                      "labels-light")
    go_more()
    # Past-paper shelf (web /papers): demo shelf is empty and
    # read-only, so this proves the surface + empty state;
    # instrumentation covers filter/picker/log-sitting/
    # history/delete over real paper rows.
    more_search_visit("Past Papers", "Past Papers",
                      "papers-light")
    go_more()
    # Import is its own bottom-bar item: visit it from the bar,
    # prove the destination (bar still up there), then return via
    # the bar's More item.
    visit("Import", "Import and export", "import-export-demo-gate",
          backs=0)
    if not bottom_bar_present():
        fail("bottom bar missing on the Import root")
    go_more()
    more_search_visit("Account & sync", "Keep the flame going",
                      "account-gated-light")
    go_more()
    more_search_visit("Social", "Friends & study together",
                      "social-gated-light")
    go_more()

    # --- Dark variant ---
    if tap_label("Dark"):
        time.sleep(2)
        # Pin the frame to the Theme heading: capturing wherever
        # tap_label's scroll-hunt stopped left 131-more-dark at a
        # run-dependent offset (13% changed in both pixel
        # reports; 2.6% in b510435 under the old acceptance
        # band). pinned_screenshot captures regardless (no
        # renumbering) but fails the crawl if the pin misses.
        pinned_screenshot("more-dark", "Theme", MORE_LIST_HEADINGS)
        go_more()
        pinned_screenshot("more-tiles-dark", "Create and read",
                          MORE_TILES_HEADINGS)
        go_home()
        verified_screenshot("home-dark", HOME_HEADINGS,
                            absent=MORE_TOP_HEADINGS)
        go_library()
        verified_screenshot("library-dark", LIBRARY_HEADINGS,
                            absent=MORE_TOP_HEADINGS)
        go_more()
        # Paper-light proof inside Print studio under dark theme:
        # the preview frame must show light paper, not just the
        # dark picker.
        more_search_visit(
            "Print studio", "Print studio",
            "print-dark-paper-light",
            then=lambda: print_preview_visit(
                "print-preview-dark-paper-light"))
        go_more()
        more_search_visit("Social", "Friends & study together",
                          "social-gated-dark")
        # Pending surfaces in dark (reader/create/notebooks/
        # exams/exam-paper/study-systems; login excluded, see
        # VARIANT_SURFACES comment).
        variant_surface_visits("dark")
        go_more()
        # Restore system theme.
        tap_label("System", attempts=24)
        time.sleep(1)
    else:
        fail("Dark theme chip not tappable in More")

    # --- Potato variant (device-local switch in More) ---
    if tap_label("Potato mode", attempts=24):
        time.sleep(2)
        # Same pin as more-dark: 144-more-potato changed 38-44%
        # across the pixel reports from scroll-offset variance
        # alone. Aligning the heading keeps the switch (the
        # variant proof) in frame at a fixed position.
        pinned_screenshot("more-potato", "Potato mode",
                          MORE_LIST_HEADINGS)
        go_more()
        pinned_screenshot("more-tiles-potato", "Create and read",
                          MORE_TILES_HEADINGS)
        go_home()
        verified_screenshot("home-potato", HOME_HEADINGS,
                            absent=MORE_TOP_HEADINGS)
        # Pending surfaces in Potato, then restore the switch.
        variant_surface_visits("potato")
        go_more()
        tap_label("Potato mode", attempts=24)
        time.sleep(1)
    else:
        fail("Potato mode switch not found in More")

    # --- Filipino variant (switch back via stable 'English' label) ---
    # Language card sits above the Potato switch we just used, and
    # tap_label only scrolls down the list: reset to the More top.
    go_more()
    if tap_label("Filipino", attempts=20):
        time.sleep(2)
        # Pin to the language card's first row, as more-dark /
        # more-potato: 153-more-filipino changed ~39% in both
        # pixel reports from wherever the chip tap left the list.
        fil_aligned = scroll_aligned("Wika ng system")
        record_screen("more-filipino")
        verified_screenshot(
            "more-filipino",
            ("Maliwanag", "Madilim", "Wika ng system", "English"))
        if not fil_aligned:
            fail("screenshot 'more-filipino' captured without an "
                 "exact 'Wika ng system' pin; its scroll offset "
                 "is not reproducible")
        # Scroll target is the search label alone: it sits at the
        # very top, whereas a "Mga setting" tile lower down could
        # stop the scroll mid-list and still pass verification.
        scroll_to_top_until(("Hanapin sa mabilisang access",),
                            pin_top=True)
        verified_screenshot(
            "more-filipino-top",
            ("Hanapin sa mabilisang access", "Mabilisang access",
             "Mga setting"))
        pinned_screenshot("more-tiles-filipino",
                          "Gumawa at magbasa",
                          ("Gumawa at magbasa",))
        # Pending surfaces in Filipino, navigated under FIL tab
        # labels (Aklatan/Balik-aral) with Bumalik-bar leaves --
        # never system back, whose root guard only knows the
        # English tabs and would exit the app at a FIL root.
        variant_surface_visits("filipino", lang="fil")
        _fil_go_tab("more")
        # tap_label only scrolls down and overshoots the language
        # card to the list bottom; reset to top first (FIL labels
        # break go_more's English tab tap, so swipe down directly).
        # Scroll target is the search label alone: it sits at the
        # very top, whereas a "Mga setting" tile lower down could
        # stop the scroll mid-list and still pass verification.
        scroll_to_top_until(("Hanapin sa mabilisang access",),
                            pin_top=True)
        hide_keyboard()
        if not tap_label("English", attempts=24):
            visible = [n["text"] or n["desc"] for n in dump_nodes()
                       if n["text"] or n["desc"]]
            print(f"qa crawl: English switch visible: {visible[:40]}",
                  flush=True)
            fail("could not switch language back to English")
        time.sleep(2)
    else:
        fail("Filipino language chip not tappable in More")

    # --- 200% font scale variant ---
    adb("shell", "settings", "put", "system", "font_scale", "2.0")
    time.sleep(3)
    try:
        go_home()
        verified_screenshot("home-200pct", HOME_HEADINGS,
                            absent=MORE_TOP_HEADINGS)
        go_more()
        verified_screenshot("more-200pct", MORE_TOP_HEADINGS)
        pinned_screenshot("more-tiles-200pct", "Create and read",
                          MORE_TILES_HEADINGS)
        # go_library, not a raw tab tap: at 200% the More search
        # field re-shows the keyboard over the bar and eats the
        # tap (139-library-200pct showed More, keyboard open).
        go_library()
        verified_screenshot("library-200pct", LIBRARY_HEADINGS,
                            absent=MORE_TOP_HEADINGS)
        # Pending surfaces at 200%: entry labels wrap but their
        # text nodes keep the exact label, so the same tap_label
        # scroll-hunt as the light tour reaches them; headings
        # verify on the topmost composed needle.
        variant_surface_visits("200pct")
    finally:
        adb("shell", "settings", "put", "system", "font_scale", "1.0")
        time.sleep(2)

    go_home()
    if app_state(dump_nodes()) == "away":
        ensure_app_foreground("end of crawl")
    pid = adb("shell", "pidof", PACKAGE).stdout.strip()
    if not pid:
        fail("app process died during qa crawl")

    # --- Inventory + contact sheet ---
    os.makedirs(SHOTS_DIR, exist_ok=True)
    with open(os.path.join(SHOTS_DIR, "qa-inventory.json"), "w") as fh:
        json.dump(inventory, fh, indent=2)
    lines = ["# Knowly QA crawl contact sheet", "",
             "## Screenshots", ""]
    for shot in inventory["screenshots"]:
        lines.append(
            f"- `{shot['file']}` — {shot['name']} "
            f"({shot['bytes']} bytes, nonblank={shot['nonblank']})")
    lines += ["", "## Screens and clickable controls", ""]
    for screen in inventory["screens"]:
        lines.append(f"### {screen['name']}")
        for c in screen["controls"]:
            suffix = f" — GATED: {c['gated']}" if c["gated"] else ""
            lines.append(f"- {c['label']}{suffix}")
        lines.append("")
    lines += ["## Failures", ""]
    lines += [f"- {f}" for f in inventory["failures"]] or ["- none"]
    with open(os.path.join(SHOTS_DIR, "qa-index.md"), "w") as fh:
        fh.write("\n".join(lines) + "\n")

    if inventory["failures"]:
        for failure in inventory["failures"]:
            print(f"::error::qa crawl failure: {failure}")
        sys.exit(1)
    print("qa crawl OK: every destination composed, inventory and "
          "variant screenshots captured, process alive")


if __name__ == "__main__":
    main()
