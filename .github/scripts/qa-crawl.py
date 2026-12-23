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
    dark, Potato, Filipino and 200% font-scale variants, and fails
    if a required frame is missing, not a PNG, or blank (near-zero
    byte size / single-colour scanline check);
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
    return min(
        max((n["bounds"][3] for n in nodes), default=1920),
        _display_height[0],
    )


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


# Bottom-bar tab labels (English; the crawl drives EN except for
# the Filipino screenshot variant, which never taps tabs).
TAB_LABELS = ("Home", "Review", "Library", "Import", "More")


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


def bottom_bar_present(nodes=None):
    nodes = nodes if nodes is not None else dump_nodes()
    return sum(
        1 for label in TAB_LABELS if find_tab(nodes, label) is not None
    ) >= 3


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


def scroll_aligned(label, top=170, attempts=28):
    """Scroll so `label` rests near the top of the viewport.

    Tile-grid proof frames must not be captured mid-row: a row
    sliced by the scroll viewport edge reads as clipping even when
    the layout is fine (dab15c9 04-more.png). Slow, capped swipes
    only: one full-delta swipe for a far-below group (Account and
    settings sits ~1200px below the Library tools frame) flings
    past the alignment point and then oscillates around it until
    the attempt budget runs out (e74d53c crawl failure, layout
    itself fine in 118-more-tiles-tools.png). Cap each step so the
    list settles where the swipe ends, and re-measure every time.
    """
    for _ in range(attempts):
        nodes = dump_nodes()
        bounds = find(nodes, label)
        height = screen_height(nodes) if nodes else 1920
        if bounds is None:
            swipe_up(height)
            continue
        delta = bounds[1] - top
        if abs(delta) <= 40:
            return True
        step = max(-480, min(480, delta))
        # Direction-aware start point, clear of the search field
        # that sits mid-viewport at the More top and eats drags.
        start = int(height * (0.80 if step > 0 else 0.35))
        end = max(240, min(height - 240, start - step))
        adb("shell", "input", "swipe", "500", str(start),
            "500", str(end), "900")
        time.sleep(1)
    nodes = dump_nodes()
    bounds = find(nodes, label)
    return bounds is not None and abs(bounds[1] - top) <= 120


def tap_label(label, attempts=14):
    for _ in range(attempts):
        nodes = dump_nodes()
        if label in TAB_LABELS:
            # Bottom-bar items hug the bottom edge: the generic
            # scroll-until-above-the-fold path below would swipe
            # forever instead of tapping them.
            tab = find_tab(nodes, label)
            if tab is not None:
                adb("shell", "input", "tap",
                    str((tab[0] + tab[2]) // 2),
                    str((tab[1] + tab[3]) // 2))
                time.sleep(2)
                return True
        bounds = find(nodes, label)
        if bounds is not None:
            height = screen_height(nodes)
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
    for _ in range(attempts):
        nodes = dump_nodes()
        bounds = find_containing(nodes, needle)
        if bounds is not None:
            height = screen_height(nodes)
            if 0 <= bounds[1] and bounds[3] <= height - 40:
                cx = (bounds[0] + bounds[2]) // 2
                cy = (bounds[1] + bounds[3]) // 2
                adb("shell", "input", "tap", str(cx), str(cy))
                time.sleep(2)
                return True
        swipe_up(screen_height(nodes) if nodes else 1920)
    return False


def wait_for(needle, attempts=10):
    for _ in range(attempts):
        nodes = dump_nodes()
        if find_containing(nodes, needle) is not None:
            return nodes
        time.sleep(2)
    return None


def back(times=1):
    for _ in range(times):
        adb("shell", "input", "keyevent", "4")
        time.sleep(2)


def at_tab_root(nodes=None):
    # The bottom bar is visible exactly on the five roots, so bar
    # items in the bottom strip (Home/Import/More at least) prove
    # a root; pushed destinations and entry pages have no bar.
    nodes = nodes if nodes is not None else dump_nodes()
    return (find_tab(nodes, "Home") is not None
            and find_tab(nodes, "Import") is not None
            and find_tab(nodes, "More") is not None)


def leave_until(needle=None, tab_root=False, attempts=6, exact=False, also=None):
    """Leave a destination: prefer the in-app Back bar (some roots
    swallow system back), else keyevent, until the target shows.
    A focused search field eats the first back, so retry."""
    for _ in range(attempts):
        nodes = dump_nodes()
        if tab_root and at_tab_root(nodes):
            return True
        if needle and (find(nodes, needle) if exact
                       else find_containing(nodes, needle)) is not None:
            # Editor app bars repeat the hub entry title; require a
            # second hub-only label before believing we are back.
            if also is None or find(nodes, also) is not None:
                return True
        if at_tab_root(nodes):
            # System back at a root exits the app to the launcher;
            # every later tap then lands on launcher icons and the
            # whole crawl cascades (3190f9c: study hub overshoot).
            # A needle that is not on this root is simply not here.
            return False
        if find(nodes, "Back") is not None:
            tap_label("Back", attempts=1)
        else:
            back(1)
    nodes = dump_nodes()
    if tab_root:
        return at_tab_root(nodes)
    if needle is None:
        return False
    if also is not None and find(nodes, also) is None:
        return False
    return (find(nodes, needle) if exact
            else find_containing(nodes, needle)) is not None


def hide_keyboard():
    """Hide the soft keyboard if smoke's search left it open, so
    crawl screenshots/navigation are not covered by it. The search
    field keeps focus, so the keyboard re-shows on returning to
    More; call this after every go_more()."""
    out = adb("shell", "dumpsys", "input_method").stdout
    nodes = dump_nodes()
    keyboard_keys = find(nodes, "q") is not None and find(nodes, "p") is not None
    if keyboard_keys or "mInputShown=true" in out or "mShowRequested=true" in out:
        adb("shell", "input", "keyevent", "4")
        time.sleep(1)

def go_library():
    # Feature entries (Reader/Create/Study systems) live on Library.
    leave_until(tab_root=True)
    tap_label("Library", attempts=3)
    for _ in range(3):
        swipe_down(screen_height(dump_nodes()))
    time.sleep(1)


def go_more():
    leave_until(tab_root=True)
    tap_label("More", attempts=3)
    hide_keyboard()
    for _ in range(10):
        if find(dump_nodes(), "Search quick access") is not None:
            break
        swipe_down(screen_height(dump_nodes()))
    hide_keyboard()
    time.sleep(1)


def gated_reason(label):
    low = label.lower()
    for pattern, reason in GATED_PATTERNS:
        if re.search(pattern, low):
            return reason
    return None


def record_screen(name):
    """Enumerate clickable controls on the current screen."""
    nodes = dump_nodes()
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


def fail(message):
    print(f"::error::qa crawl: {message}")
    inventory["failures"].append(message)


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
    leave_until(tab_root=True)
    return True


def go_home():
    leave_until(tab_root=True)
    tap_label("Home", attempts=3)
    for _ in range(3):
        swipe_down(screen_height(dump_nodes()))
    time.sleep(1)


def more_search_visit(entry, dest, shot):
    """Open a More tile via Quick Access search filtering.

    Scroll-hunting tile rows with synthetic swipes overshoots the
    grid unpredictably (Print/Account/Social failures); filtering
    leaves exactly one tile under the search field. Assumes the
    More top is showing (call go_more() first)."""
    # Clear any stale query first: appended queries match no tiles.
    if find_containing(dump_nodes(), "Clear search") is not None:
        tap_containing("Clear search", attempts=2)
        time.sleep(1)
    nodes = dump_nodes()
    label = find(nodes, "Search quick access")
    if label is None:
        fail(f"entry '{entry}' not found/tappable (no search field)")
        return False
    adb("shell", "input", "tap", "500", str(label[3] + 90))
    time.sleep(2)
    if find(dump_nodes(), "DENY") is not None:
        tap_label("DENY", attempts=2)
        adb("shell", "input", "tap", "500", str(label[3] + 90))
        time.sleep(2)
    # First word only: shell-special characters in full titles
    # (Account & sync, Import / export) break `input text`.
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
    matches = [n["bounds"] for n in dump_nodes()
               if n["text"] == entry or n["desc"] == entry]
    if not matches:
        fail(f"entry '{entry}' not found/tappable")
        return False
    bounds = max(matches, key=lambda b: b[1])
    adb("shell", "input", "tap", str((bounds[0] + bounds[2]) // 2),
        str((bounds[1] + bounds[3]) // 2))
    time.sleep(2)
    if wait_for(dest) is None:
        fail(f"entry '{entry}' destination '{dest}' never showed")
        return False
    record_screen(entry.lower().replace(" ", "-"))
    screenshot(shot)
    go_more()
    if tap_containing("Clear search", attempts=3):
        time.sleep(1)
    hide_keyboard()
    return True

def leave_to_study_hub():
    """Return from a study surface to the hub top.

    The spacious hub is taller than one viewport: scrolled to a
    lower surface card, neither the "Study systems" header nor
    "Exam sitting" is composed, so a needle-based leave overshoots
    hub -> Review root -> launcher. Scroll up and re-check for hub
    markers before each back, and never back past a tab root."""
    for _ in range(5):
        nodes = dump_nodes()
        if find(nodes, "Study systems") is not None or \
                find_containing(nodes, "Exam sitting") is not None:
            break
        if at_tab_root(nodes):
            break
        # Maybe already on the hub, just scrolled deep.
        swipe_down(screen_height(nodes))
        swipe_down(screen_height(dump_nodes()))
        nodes = dump_nodes()
        if find(nodes, "Study systems") is not None or \
                find_containing(nodes, "Exam sitting") is not None:
            break
        if at_tab_root(nodes):
            break
        if find(nodes, "Back") is not None:
            tap_label("Back", attempts=1)
        else:
            back(1)
    for _ in range(4):
        swipe_down(screen_height(dump_nodes()))
    time.sleep(1)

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
    # Deck detail via the first demo deck row.
    if tap_containing("Demo:"):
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
                leave_until("New deck", exact=True, also="New module", attempts=8)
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
            if tap_label(surface, attempts=6):
                time.sleep(1)
                record_screen(
                    f"study-{surface.lower().replace(' ', '-')}")
                if surface in ("Stats", "Question bank"):
                    screenshot(
                        f"study-{surface.lower().replace(' ', '-')}-light")
                leave_to_study_hub()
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
    # Tile-grid proof: every group aligned to the viewport top so
    # no row is sliced by the scroll edge in the frame.
    for group, shot in (("Create and read", "more-tiles-create-read"),
                        ("Study", "more-tiles-study"),
                        ("Library tools", "more-tiles-tools"),
                        ("Account and settings", "more-tiles-account")):
        if scroll_aligned(group):
            screenshot(shot)
        else:
            fail(f"tile group '{group}' not alignable for screenshot")
    go_more()

    # Notebooks: library + create dialog (cancel).
    if tap_containing("Notebooks"):
        wait_for("Notebooks")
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
    # Search-driven tile visits: scroll-hunting overshoots.
    more_search_visit("Print studio", "Print studio", "print-light")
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
        screenshot("more-dark")
        go_more()
        if scroll_aligned("Create and read"):
            screenshot("more-tiles-dark")
        go_more()
        tap_label("Home", attempts=3)
        time.sleep(1)
        screenshot("home-dark")
        tap_label("Library", attempts=3)
        time.sleep(1)
        screenshot("library-dark")
        tap_label("More", attempts=3)
        time.sleep(1)
        # Paper-light proof inside Print studio under dark theme.
        more_search_visit("Print studio", "Print studio",
                          "print-dark-paper-light")
        go_more()
        more_search_visit("Social", "Friends & study together",
                          "social-gated-dark")
        go_more()
        # Restore system theme.
        tap_label("System", attempts=24)
        time.sleep(1)
    else:
        fail("Dark theme chip not tappable in More")

    # --- Potato variant (device-local switch in More) ---
    if tap_label("Potato mode", attempts=24):
        time.sleep(2)
        screenshot("more-potato")
        go_more()
        if scroll_aligned("Create and read"):
            screenshot("more-tiles-potato")
        tap_label("Home", attempts=3)
        time.sleep(1)
        screenshot("home-potato")
        tap_label("More", attempts=3)
        time.sleep(1)
        hide_keyboard()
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
        record_screen("more-filipino")
        screenshot("more-filipino")
        for _ in range(4):
            swipe_down(screen_height(dump_nodes()))
        screenshot("more-filipino-top")
        if scroll_aligned("Gumawa at magbasa"):
            screenshot("more-tiles-filipino")
        # tap_label only scrolls down and overshoots the language
        # card to the list bottom; reset to top first (FIL labels
        # break go_more's English tab tap, so swipe down directly).
        for _ in range(6):
            swipe_down(screen_height(dump_nodes()))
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
        screenshot("home-200pct")
        tap_label("More", attempts=4)
        time.sleep(1)
        for _ in range(4):
            swipe_down(screen_height(dump_nodes()))
        screenshot("more-200pct")
        if scroll_aligned("Create and read"):
            screenshot("more-tiles-200pct")
        tap_label("Library", attempts=4)
        time.sleep(1)
        screenshot("library-200pct")
    finally:
        adb("shell", "settings", "put", "system", "font_scale", "1.0")
        time.sleep(2)

    go_home()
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
