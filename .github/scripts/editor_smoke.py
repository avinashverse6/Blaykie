"""Cold restart check on a freshly provisioned CI emulator with synthetic text only."""
import json
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "io.github.avinashverse6.blaykie.debug"
TITLE = "EditCheck"
BODY = "originaltext"


def shell(*args):
    return subprocess.check_output(["adb", "shell", *args], text=True, timeout=25)


def report_failure():
    # Disposable debug fixture only. Report offsets, operation types and lengths, never document text.
    for path in shell("run-as", PACKAGE, "find", "files", "-name", "session.json").splitlines():
        if not re.fullmatch(r"files/[a-zA-Z0-9_/-]*session\.json", path):
            continue
        session = json.loads(shell("run-as", PACKAGE, "cat", path))
        for op in session.get("edits", []):
            word = op.get("word") or {}
            print("operation", op.get("block"), op.get("type", "edit"), len(op.get("text", "")),
                  word.get("tool"), word.get("start"), word.get("end"), len(word.get("value", "")))
        draft = session.get("draft") or {}
        print("draft", draft.get("block"), len(draft.get("text", "")))
    print("Android fatal exception:", "FATAL EXCEPTION" in shell("logcat", "-b", "crash", "-d"))


def find(label=None, *, focused=False):
    deadline = time.monotonic() + 35
    visible = []
    while time.monotonic() < deadline:
        if "dumped" not in shell("uiautomator", "dump", "/sdcard/editor.xml"):
            time.sleep(0.5)
            continue
        xml = shell("cat", "/sdcard/editor.xml")
        if "<hierarchy" not in xml:
            continue
        visible = []
        for node in ET.fromstring(xml).iter("node"):
            if node.get("package") != PACKAGE or node.get("enabled") != "true":
                continue
            visible.append(node.get("text") or node.get("content-desc"))
            if focused and (node.get("class") != "android.widget.EditText" or node.get("focused") != "true"):
                continue
            if label == "<size>" and re.fullmatch(r"Size|\d+(?:\.\d+)?", node.get("text", "")):
                return node
            if (label is None or label in (node.get("text"), node.get("content-desc"))
                    # UIAutomator may expose the editor's zero-width separator
                    # between runs that have distinct ParagraphStyles.
                    or ("\n" in label and node.get("text") in
                        (label.replace("\n", " "), label.replace("\n", "\u2060")))):
                return node
        time.sleep(0.3)
    report_failure()
    raise AssertionError(f"Could not find {label!r}, focused={focused}, visible={list(filter(None, visible))[:20]}")


def tap(node, near_start=False):
    x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    shell("input", "tap", str(min(x + 28, right - 1) if near_start else (x + right) // 2),
          str((y + bottom) // 2))


def start():
    shell("am", "start", "-W", "-n", PACKAGE + "/org.blaykie.nativeapp.MainActivity")


def close():
    tap(find("Done editing"))
    tap(find("Close document"))
    find("New document")


def reopen():
    shell("am", "force-stop", PACKAGE)
    start()
    tap(find(TITLE))


def ctrl(key):
    shell("input", "keycombination", "KEYCODE_CTRL_LEFT", "KEYCODE_" + key)
    time.sleep(0.5)


def field_ink(field, start_dp=0):
    # API 34 emulator, raw RGBA frame. Count dark pixels inside the synthetic
    # field only, so a checked toolbar button alone cannot satisfy this test.
    import struct
    frame = subprocess.check_output(["adb", "exec-out", "screencap"], timeout=25)
    width, height, fmt = struct.unpack_from("<III", frame)
    assert fmt in (1, 2) and len(frame) == 16 + width * height * 4
    x, y, right, bottom = map(int, re.findall(r"\d+", field.get("bounds")))
    # Compare only the leading glyphs of ten repeated m's. Exclude the
    # cursor and its handle at the end, which blink independently of bold.
    density = int(re.findall(r"density: (\d+)", shell("wm", "density"))[-1]) / 160
    x += round(start_dp * density)
    right = min(right, x + round(64 * density))
    return sum(max(frame[i:i+3]) < 100 for row in range(y, bottom)
               for i in range(16 + (row * width + x) * 4, 16 + (row * width + right) * 4, 4))


def active(node):
    # The content description may belong to a nested node of the toggle.
    x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    cx, cy = (x + right) // 2, (y + bottom) // 2
    nodes = ET.fromstring(shell("cat", "/sdcard/editor.xml")).iter("node")
    toggles = []
    for item in nodes:
        if item.get("package") != PACKAGE or item.get("checkable") != "true":
            continue
        left, top, r, b = map(int, re.findall(r"\d+", item.get("bounds")))
        if left <= cx < r and top <= cy < b:
            toggles.append(item.get("checked"))
    print("Emphasis", node.get("content-desc"), node.get("class"), node.get("bounds"),
          node.get("checkable"), node.get("checked"), toggles, flush=True)
    assert len(toggles) == 1, "Expected one checkable control at the tap location"
    return toggles[0] == "true"


def check_saved_word(sample):
    # Exercise a real long press inside a saved second word. Keep the selection
    # in place through both taps: moving the caret could hide a stale preview.
    pair = sample + " " + sample
    shell("input", "text", pair.replace(" ", "%s"))
    find(pair, focused=True)
    close()
    shell("am", "force-stop", PACKAGE)
    start()
    tap(find("BoldCheck"))
    tap(find(pair), near_start=True)
    field = find(pair, focused=True)
    x, y, _, bottom = map(int, re.findall(r"\d+", field.get("bounds")))
    density = int(re.findall(r"density: (\d+)", shell("wm", "density"))[-1]) / 160
    px, py = str(x + round(150 * density)), str((y + bottom) // 2)
    shell("input", "swipe", px, py, px, py, "850")

    def weights():
        field = find(pair, focused=True)
        return field_ink(field), field_ink(field, 128)

    before = weights()
    tap(find("Bold"))
    during = weights()
    tap(find("Bold"))
    after = weights()
    print("Saved words before, first B, second B:", before, during, after, flush=True)
    assert during[1] > before[1] * 1.12, "First B did not make the selected word bold"
    assert abs(after[1] - before[1]) < before[1] * 0.05, "Second B did not restore the word"
    assert before[0] == during[0] == after[0], "Bold changed unselected text"
    ctrl("A")


def check_bold():
    tap(find("New document"))
    tap(find("Document name"))
    find(focused=True)
    shell("input", "text", "BoldCheck")
    tap(find("Create"))
    find(focused=True)
    sample = "mmmmmmmmmm"
    check_saved_word(sample)
    shell("input", "text", sample)
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    plain = field_ink(find(sample, focused=True))
    ctrl("A")
    tap(find("Bold"))
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    bold = field_ink(find(sample, focused=True))
    print("First Bold tap, dark pixels before and after:", plain, bold, flush=True)
    first_active = active(find("Bold"))
    ctrl("A")
    tap(find("Bold"))
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    normal = field_ink(find(sample, focused=True))
    print("Second Bold tap, dark pixels:", normal, flush=True)
    second_active = active(find("Bold"))
    assert first_active and not second_active, "Standalone Bold did not toggle on then off"
    assert bold > max(plain, normal) * 1.12, "Bold alone did not visibly change the selected text"
    assert abs(normal - plain) < plain * 0.05, "Turning Bold off did not restore the original weight"
    tap(find("Bold"))
    tap(find("Show formatting tools"))
    tap(find("Centre"))
    assert active(find("Centre")), "Paragraph alignment did not change"
    assert active(find("Bold")), "Changing alignment discarded Bold for new text"
    tap(find("Align left"))
    assert active(find("Align left")), "Could not restore left alignment"
    tap(find("Return to keyboard"))
    find(sample, focused=True)
    assert active(find("Bold")), "Returning to the keyboard lost the insertion style"
    shell("input", "text", "abc")
    find(sample + "abc", focused=True)
    shell("input", "keyevent", "KEYCODE_DPAD_LEFT")
    button = find("Bold")
    assert active(button), "Caret in newly typed bold text lost Bold"
    tap(button)
    shell("input", "text", "x")
    find(sample + "abxc", focused=True)
    assert not active(find("Bold"))
    shell("input", "keyevent", "KEYCODE_DPAD_LEFT")
    assert active(find("Bold")), "The bold prefix disappeared after inserting plain text"
    shell("input", "keyevent", "KEYCODE_DPAD_RIGHT")
    assert not active(find("Bold")), "A caret move changed the plain insertion"
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    assert active(find("Bold")), "The original bold suffix was lost"
    ctrl("A")
    tap(find("Bold"))
    assert active(find("Bold")), "Bold did not cover a mixed selection"
    tap(find("Italic"))
    tap(find("Underline"))
    tap(find("Bold"))
    assert not active(find("Bold"))
    assert active(find("Italic")) and active(find("Underline"))
    close()
    print("Standalone Bold selection, toggle off and draft caret passed", flush=True)


def check_drag(body):
    # Start with a long press, then extend the selection to the third line without lifting.
    # Use the field bounds so this also works on different emulator densities.
    field = find(body, focused=True)
    x, y, right, bottom = map(int, re.findall(r"\d+", field.get("bounds")))
    height = (bottom - y) / 3
    start_x, start_y = x + int(height / 2), y + int(height / 2)
    end_x, end_y = x + (right - x) * 2 // 3, bottom - int(height / 2)
    print("Dragging within", field.get("bounds"), flush=True)
    commands = [f"input touchscreen motionevent DOWN {start_x} {start_y}", "sleep 0.85"]
    for i in range(1, 9):
        px = start_x + (end_x - start_x) * i // 8
        py = start_y + (end_y - start_y) * i // 8
        commands.append(f"input touchscreen motionevent MOVE {px} {py}")
    commands.append(f"input touchscreen motionevent UP {end_x} {end_y}")
    shell("; ".join(commands))
    tap(find("Bold"))
    assert active(find("Bold")), "Drag selection lost standalone Bold"
    tap(find("Show formatting tools"))
    find("Selected text")
    assert active(find("Bold")), "Ribbon lost the quick strip's Bold state"
    tap(find("Font"))
    tap(find("Lora"))
    find("Selected text")
    find("Lora")
    tap(find("Return to keyboard"))
    find(body, focused=True)
    close()
    print("Done closed the drag selection without re-opening the last paragraph", flush=True)
    for path in shell("run-as", PACKAGE, "find", "files", "-name", "session.json").splitlines():
        if not re.fullmatch(r"files/[a-zA-Z0-9_/-]*session\.json", path):
            continue
        session = json.loads(shell("run-as", PACKAGE, "cat", path))
        for op in session.get("edits", []):
            word = op.get("word") or {}
            if word.get("tool") == "Font" and word.get("value") == "Lora":
                assert op.get("block") == 0 and word.get("span") == 2, "Drag missed a paragraph"
                assert word.get("start") == 0 and word.get("end") == len(body), "Selection changed in ribbon"
                print("Drag to Font persisted the complete range over all three paragraphs", flush=True)
                reopen()
                tap(find(body.splitlines()[0]), near_start=True)
                find(body, focused=True)
                return
    report_failure()
    raise AssertionError("No font operation was saved")


def field_height(field):
    _, top, _, bottom = map(int, re.findall(r"\d+", field.get("bounds")))
    return bottom - top


def check_clipboard(first):
    tap(find(first), near_start=True)
    find(first, focused=True)
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    one_line = field_height(find(first, focused=True))
    body = first
    for line in ("secondline", "thirdline"):
        shell("input", "keyevent", "KEYCODE_ENTER")
        find(body + "\n", focused=True)
        print("Enter left a single trailing break in the focused field", flush=True)
        shell("input", "text", line)
        body += "\n" + line
        find(body, focused=True)
    three_lines = field_height(find(body, focused=True))
    print(f"Single line {one_line}px, three lines {three_lines}px", flush=True)
    # UIAutomator reports touch bounds, including Compose's 48 dp minimum.
    # Three 12 pt lines at 1.2 spacing fit in that minimum. Five lines do not.
    density = int(re.findall(r"density: (\d+)", shell("wm", "density"))[-1]) / 160
    for count, height in [(1, one_line), (3, three_lines)]:
        expected = max(48, count * 12 * 1.2) * density
        assert abs(height - expected) <= 3 * density, (count, height, expected)
    ctrl("A")
    ctrl("C")
    shell("input", "text", "q")
    find("q", focused=True)
    ctrl("A")
    ctrl("V")
    find(body, focused=True)
    check_drag(body)
    ctrl("A")
    shell("input", "text", "x")
    find("x", focused=True)
    close()
    reopen()
    find("x")
    print("Select all, copy, replace, paste and reselect across three paragraphs passed")


def inspect_size(expected=None, choose=None):
    tap(find("Show formatting tools"))
    size = find("<size>").get("text")
    print(f"Ribbon size={size}, expected={expected}, requested={choose}", flush=True)
    if expected is not None:
        assert size == expected, f"Expected size {expected}, saw {size}"
    if choose is not None:
        tap(find(size))
        tap(find(choose + " pt"))
        find(choose)
    tap(find("Return to keyboard"))
    find(focused=True)
    return size


def check_size():
    tap(find("x"), near_start=True)
    find("x", focused=True)
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    shell("input", "text", "y")
    find("xy", focused=True)
    shell("input", "keyevent", "KEYCODE_MOVE_HOME")
    shell("input", "keycombination", "KEYCODE_SHIFT_LEFT", "KEYCODE_DPAD_RIGHT")
    original = inspect_size(expected="12", choose="8")
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    inspect_size(expected=original, choose="9")
    shell("input", "text", "z")
    find("xyz", focused=True)
    close()
    reopen()
    tap(find("xyz"), near_start=True)
    find("xyz", focused=True)
    shell("input", "keyevent", "KEYCODE_MOVE_HOME")
    inspect_size(expected="8")
    # Anchor to the end after the ribbon detaches the previous input connection.
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    find("xyz", focused=True)
    shell("input", "keyevent", "KEYCODE_DPAD_LEFT")
    find("xyz", focused=True)
    inspect_size(expected=original)
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    inspect_size(expected="9")
    print("Selected x, untouched y and future z retain distinct sizes after cold restart", flush=True)
    tap(find("Show formatting tools"))
    tap(find("Mobile zoom"))
    tap(find("150%"))
    find("150%")
    tap(find("Return to keyboard"))
    find("xyz", focused=True)
    inspect_size(expected="9")
    print("150% mobile zoom preserves the 9 pt document size")
    # Reopen the mixed-size document, split between runs and persist both
    # paragraphs. The combined editing field must retain the real newline.
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    shell("input", "keyevent", "KEYCODE_DPAD_LEFT")
    shell("input", "keyevent", "KEYCODE_ENTER")
    find("xy\nz", focused=True)
    close()
    reopen()
    # Read mode must expose two actual paragraphs, regardless of how
    # Android reports a visually transformed separator in the editing field.
    find("z")
    tap(find("xy"), near_start=True)
    find("xy\nz", focused=True)
    print("Enter between styled runs preserved both paragraphs after restart", flush=True)


if __name__ == "__main__":
    assert shell("getprop", "ro.kernel.qemu").strip() == "1", "Use a disposable emulator"
    start()
    tap(find("Skip for now"))
    check_bold()
    tap(find("New document"))
    tap(find("Document name"))
    find(focused=True)
    shell("input", "text", TITLE)
    tap(find("Create"))
    find(focused=True)
    shell("input", "text", BODY)
    find(BODY, focused=True)
    close()
    reopen()
    tap(find(BODY), near_start=True)
    find(BODY, focused=True)
    for attempt in range(20):
        if "mInputShown=true" in shell("dumpsys", "input_method"):
            break
        time.sleep(0.3)
    else:
        raise AssertionError("No soft keyboard after tapping the reopened document")
    shell("input", "text", "z")
    changed = find(focused=True).get("text")
    assert changed.replace("z", "") == BODY and changed.count("z") == 1
    assert not changed.endswith("z"), "Caret jumped to the word end"
    close()
    reopen()
    find(changed)
    print("Cold reopen, word tap, focused input and persisted edit passed")
    try:
        check_clipboard(changed)
    finally:
        shell("am", "force-stop", PACKAGE)
        start()
        tap(find("New document"))
        tap(find("Document name"))
        find(focused=True)
        shell("input", "text", "SizeCheck")
        tap(find("Create"))
        find(focused=True)
        shell("input", "text", "x")
        find("x", focused=True)
        close()
        TITLE = "SizeCheck"
        reopen()
        check_size()
