"""Cold restart check on a freshly provisioned CI emulator with synthetic text only."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "io.github.avinashverse6.blaykie.debug"
TITLE = "EditCheck"
BODY = "originaltext"


def shell(*args):
    return subprocess.check_output(["adb", "shell", *args], text=True, timeout=25)


def find(label=None, *, focused=False):
    deadline = time.monotonic() + 35
    while time.monotonic() < deadline:
        shell("uiautomator", "dump", "/sdcard/editor.xml")
        xml = shell("cat", "/sdcard/editor.xml")
        if "<hierarchy" not in xml:
            continue
        for node in ET.fromstring(xml).iter("node"):
            if node.get("package") != PACKAGE or node.get("enabled") != "true":
                continue
            if focused and (node.get("class") != "android.widget.EditText" or node.get("focused") != "true"):
                continue
            if label is None or label in (node.get("text"), node.get("content-desc")):
                return node
        time.sleep(0.3)
    raise AssertionError(f"Could not find {label!r}, focused={focused}")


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


if __name__ == "__main__":
    assert shell("getprop", "ro.kernel.qemu").strip() == "1", "Use a disposable emulator"
    start()
    tap(find("Skip for now"))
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
    shell("input", "text", "z")
    changed = find(focused=True).get("text")
    assert changed.replace("z", "") == BODY and changed.count("z") == 1
    assert not changed.endswith("z"), "Caret jumped to the word end"
    close()
    reopen()
    find(changed)
    print("Cold reopen, word tap, focused input and persisted edit passed")
