"""Smoke test the installed fork on a dedicated English Google APIs emulator.

Requires Eclipse as the default launcher. Does not invoke any Muse action or
modify preferences. Usage: python3 muse-preview/tests/emulator.py emulator-5582
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "de.mm20.launcher2.muse"


def shell(*args):
    return subprocess.check_output(
        ["adb", "-s", sys.argv[1], "shell", *map(str, args)], timeout=20
    ).decode().strip()


def press(*args):
    shell("input", *args)
    time.sleep(0.4)


def view():
    for _ in range(4):
        xml = shell("f=$(mktemp /data/local/tmp/eclipse.XXXXXX) && uiautomator dump $f >/dev/null && cat $f; rm -f $f")
        if "</hierarchy>" in xml:
            return ET.fromstring(xml[:xml.index("</hierarchy>") + len("</hierarchy>")])
    raise RuntimeError("Could not read Android UI")


def position(tree, label):
    for node in tree.iter("node"):
        if node.get("text") == label or node.get("content-desc") == label:
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
            return (left + right) // 2, (top + bottom) // 2
    raise AssertionError(f"Missing control {label}")


def go_home():
    press("keyevent", "HOME")
    tree = view()
    assert tree.find("node").get("package") == PACKAGE
    position(tree, "All apps")
    assert not any(n.get("text") in {"Set as Home", "Muse · Demo", "Your meeting brief is ready."}
                   for n in tree.iter("node"))
    return tree


def main():
    if len(sys.argv) != 2 or not re.fullmatch(r"emulator-\d+", sys.argv[1]):
        sys.exit("Pass one emulator serial")
    if shell("getprop", "ro.kernel.qemu") != "1":
        sys.exit("Only a test emulator is supported")
    if shell("cmd", "role", "get-role-holders", "android.app.role.HOME") != PACKAGE:
        sys.exit("Select Eclipse as the Home app before running the smoke test")
    tree = go_home()
    print("PASS Home role and no demo content")
    press("tap", *position(tree, "All apps"))
    position(view(), "Search apps")
    press("keyevent", "BACK")
    tree = view()
    x, y = position(tree, "COLLECTIONS")
    press("swipe", x, y, x, y - y * 2 // 7, 290)
    position(view(), "Ask Muse")
    print("PASS All apps, Back and Collections swipe")
    press("tap", *position(go_home(), "Search or ask"))
    time.sleep(0.6)
    press("text", "sett")
    tree = view()
    position(tree, "Settings")
    press("tap", *position(tree, "Ask Muse"))
    tree = view()
    position(tree, "sett")
    press("tap", *position(tree, "Apps"))
    press("tap", *position(view(), "Settings"))
    assert view().find("node").get("package") == "com.android.settings"
    go_home()
    print("PASS search, explicit mode switch, app launch and return Home")


if __name__ == "__main__":
    main()
