"""Drive the app on an emulator through adb + uiautomator (E2E helper).

    python adbui.py -s emulator-5554 dump                 # list visible text/desc nodes with centers
    python adbui.py -s emulator-5554 tap "Next"           # tap first node whose text/desc contains "Next"
    python adbui.py -s emulator-5554 tapxy 540 1200
    python adbui.py -s emulator-5554 type "Haus"          # type into the focused field
    python adbui.py -s emulator-5554 key BACK|ENTER
    python adbui.py -s emulator-5554 shot out.png         # screenshot
    python adbui.py -s emulator-5554 wait "Haus" 20       # wait until a node with this text appears
"""
import argparse
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.path.join(
    os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk"),
    "platform-tools", "adb.exe" if os.name == "nt" else "adb",
)


def adb(serial, *args, binary=False, check=True):
    r = subprocess.run([ADB, "-s", serial, *args], capture_output=True, timeout=120)
    if check and r.returncode != 0:
        sys.exit(f"adb {' '.join(args)} failed: {r.stderr.decode(errors='replace')}")
    return r.stdout if binary else r.stdout.decode("utf-8", errors="replace")


def nodes(serial):
    for _ in range(3):
        adb(serial, "shell", "uiautomator", "dump", "--compressed", "/sdcard/ui.xml", check=False)
        raw = adb(serial, "exec-out", "cat", "/sdcard/ui.xml", binary=True)
        if raw.strip().startswith(b"<?xml"):
            break
        time.sleep(1)
    else:
        return []
    out = []
    for n in ET.fromstring(raw).iter("node"):
        text, desc = n.get("text", ""), n.get("content-desc", "")
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
        if not m or not (text or desc or n.get("clickable") == "true" and n.get("class", "").endswith("EditText")):
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append({"text": text, "desc": desc, "x": (x1 + x2) // 2, "y": (y1 + y2) // 2,
                    "click": n.get("clickable") == "true", "cls": n.get("class", "").rsplit(".", 1)[-1]})
    return out


def find(serial, needle, exact=False):
    for n in nodes(serial):
        for v in (n["text"], n["desc"]):
            if v and (v == needle if exact else needle in v):
                return n
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-s", "--serial", default="emulator-5554")
    ap.add_argument("cmd")
    ap.add_argument("args", nargs="*")
    a = ap.parse_args()
    s = a.serial
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if a.cmd == "dump":
        for n in nodes(s):
            print(f'{n["x"]:>5},{n["y"]:<5} {n["cls"]:<14} {"*" if n["click"] else " "} {n["text"]!r} {n["desc"]!r}')
    elif a.cmd == "tap":
        exact = len(a.args) > 1 and a.args[1] == "exact"
        n = find(s, a.args[0], exact)
        if not n:
            sys.exit(f"not found: {a.args[0]}")
        adb(s, "shell", "input", "tap", str(n["x"]), str(n["y"]))
        print(f'tapped {n["text"] or n["desc"]!r} at {n["x"]},{n["y"]}')
    elif a.cmd == "tapxy":
        adb(s, "shell", "input", "tap", a.args[0], a.args[1])
    elif a.cmd == "type":
        text = a.args[0]
        if text.isascii():
            adb(s, "shell", "input", "text", text.replace(" ", "%s").replace("'", "\\'").replace("&", "\\&"))
        else:  # adb "input text" can't type non-ASCII: open the word through the app's PROCESS_TEXT entry instead
            sys.exit("non-ASCII: use  adb shell am start -a android.intent.action.PROCESS_TEXT -t text/plain --es android.intent.extra.PROCESS_TEXT <word>")
    elif a.cmd == "search":  # search <word>: clear the first text field, type the word and press enter
        field = next((n for n in nodes(s) if n["cls"] == "EditText"), None)
        if not field:
            sys.exit("no text field on screen")
        adb(s, "shell", "input", "tap", str(field["x"]), str(field["y"]))
        adb(s, "shell", "input", "keyevent", "KEYCODE_MOVE_END", *(["KEYCODE_DEL"] * 40))
        adb(s, "shell", "input", "text", a.args[0].replace(" ", "%s"))
        adb(s, "shell", "input", "keyevent", "KEYCODE_ENTER")
    elif a.cmd == "key":
        adb(s, "shell", "input", "keyevent", "KEYCODE_" + a.args[0].upper())
    elif a.cmd == "shot":
        png = adb(s, "exec-out", "screencap", "-p", binary=True)
        with open(a.args[0], "wb") as f:
            f.write(png)
        print(a.args[0], len(png))
    elif a.cmd == "scroll":  # scroll [up|down] [times]
        up = a.args and a.args[0] == "up"
        for _ in range(int(a.args[1]) if len(a.args) > 1 else 1):
            y1, y2 = (700, 1900) if up else (1900, 700)
            adb(s, "shell", "input", "swipe", "540", str(y1), "540", str(y2), "400")
            time.sleep(0.6)
    elif a.cmd == "find":  # find <text> [max_scrolls]: scroll down until a node containing text is visible
        for i in range(int(a.args[1]) if len(a.args) > 1 else 15):
            n = find(s, a.args[0])
            if n:
                print(f'found {n["text"] or n["desc"]!r} at {n["x"]},{n["y"]}')
                return
            adb(s, "shell", "input", "swipe", "540", "1900", "540", "900", "400")
            time.sleep(0.8)
        sys.exit(f"not found after scrolling: {a.args[0]}")
    elif a.cmd == "tapnear":  # tapnear <text> <desc-or-text>: tap the target nearest (by y) to the node containing text
        ns = nodes(s)
        anchor = next((n for n in ns if a.args[0] in n["text"] or a.args[0] in n["desc"]), None)
        if not anchor:
            sys.exit(f"anchor not found: {a.args[0]}")
        targets = [n for n in ns if a.args[1] in (n["text"], n["desc"])]
        if not targets:
            sys.exit(f"target not found: {a.args[1]}")
        t = min(targets, key=lambda n: abs(n["y"] - anchor["y"]))
        if abs(t["y"] - anchor["y"]) > 160:
            sys.exit(f"nearest {a.args[1]} is too far from {a.args[0]}")
        adb(s, "shell", "input", "tap", str(t["x"]), str(t["y"]))
        print(f'tapped {a.args[1]!r} at {t["x"]},{t["y"]} near {anchor["text"]!r}')
    elif a.cmd == "wait":
        deadline = time.time() + float(a.args[1] if len(a.args) > 1 else 20)
        while time.time() < deadline:
            if find(s, a.args[0]):
                print("found", a.args[0])
                return
            time.sleep(1)
        sys.exit(f"timeout waiting for {a.args[0]}")
    else:
        sys.exit(f"unknown command {a.cmd}")


if __name__ == "__main__":
    main()
