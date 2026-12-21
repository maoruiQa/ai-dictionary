"""E2E check of offline TTS (sherpa-onnx) on an emulator.

Serve the model archives first, by basename, as a download mirror:

    python serve.py --dir <folder with the .tar.bz2 / lexicon files> --port 8766 --flat
    python tts_e2e.py -s emulator-5554 --apk ..\\..\\app\\build\\outputs\\apk\\debug\\app-debug.apk --shots shots

Steps: mirror http://10.0.2.2:8766/{url} -> Pronunciation screen -> download the recommended voices
(+ KittenTTS, which needs the shared English lexicon) -> wait for extraction -> preview each language
and check logcat for "synth ..." lines from the app.
"""
import argparse
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(__file__))
from adbui import adb, find, nodes  # noqa: E402
from smoke import allow_dialogs, scroll_find, shot, step, tap, wait_for, results  # noqa: E402

PKG = "dev.aidict.app.debug"
MIRROR = "http://10.0.2.2:8766/{url}"


def logcat_tts(s):
    out = adb(s, "logcat", "-d", "-s", "aidict-tts:*", "aidict-dl:*", "AndroidRuntime:E", check=False)
    return [l for l in out.splitlines() if "aidict-tts" in l or "aidict-dl" in l or "FATAL" in l or "Exception" in l]


def installed_voices(s):
    # one string: adb joins shell arguments with spaces, which would break the quoting of sh -c
    out = adb(s, "shell", f"run-as {PKG} sh -c 'ls files/tts/*/.ok 2>/dev/null'", check=False)
    return sorted(set(re.findall(r"files/tts/([^/]+)/\.ok", out)))


def open_speech(s):
    adb(s, "shell", "am", "start", "-W", "-n", f"{PKG}/dev.aidict.app.MainActivity")
    time.sleep(3)
    tap(s, "Me", exact=True)
    return tap(s, "Pronunciation") and wait_for(s, "Read-aloud engine", 10)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-s", "--serial", required=True)
    ap.add_argument("--apk")
    ap.add_argument("--shots")
    ap.add_argument("--timeout", type=int, default=900)
    ap.add_argument("--extra", default="KittenTTS", help="also download the voice whose card contains this text")
    a = ap.parse_args()
    s = a.serial
    sys.stdout.reconfigure(encoding="utf-8")

    adb(s, "wait-for-device")
    for _ in range(90):
        if adb(s, "shell", "getprop", "sys.boot_completed", check=False).strip() == "1":
            break
        time.sleep(2)
    print(f"device {s}: API {adb(s, 'shell', 'getprop', 'ro.build.version.sdk').strip()}, "
          f"PAGE_SIZE {adb(s, 'shell', 'getconf', 'PAGE_SIZE', check=False).strip()}", flush=True)
    if a.apk:
        step("install", "Success" in adb(s, "install", "-r", a.apk, check=False))
    adb(s, "logcat", "-c", check=False)
    adb(s, "shell", "am", "start", "-W", "-n", f"{PKG}/dev.aidict.app.MainActivity")
    time.sleep(4)
    if wait_for(s, "Welcome", 6):
        for label in ("Next", "Next", "Start"):
            tap(s, label, exact=True)
            allow_dialogs(s)

    # download mirror (second text field of "Download sources")
    tap(s, "Me", exact=True)
    tap(s, "Dictionaries", exact=True)
    if tap(s, "Download sources"):
        fields = [n for n in nodes(s) if n["cls"] == "EditText"]
        if len(fields) >= 2:
            f = fields[1]
            adb(s, "shell", "input", "tap", str(f["x"]), str(f["y"]))
            adb(s, "shell", "input", "keyevent", "KEYCODE_MOVE_END", *(["KEYCODE_DEL"] * 80))
            adb(s, "shell", "input", "text", MIRROR.replace("{", "\\{").replace("}", "\\}"))
        tap(s, "Save", exact=True, wait=2)
        allow_dialogs(s)
    adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)

    step("open pronunciation screen", open_speech(s))
    shot(s, a.shots, "tts-1-screen.png")
    texts = [n["text"] for n in nodes(s) if n["text"]]
    rec = [t for t in texts if t.startswith("Recommended:")]
    print("recommended:", rec, flush=True)
    already = installed_voices(s)
    # on a re-run the recommended voices are already installed and the rows show them instead
    step("recommendations shown", bool(rec) or bool(already), "" if rec else f"already installed: {already}")

    # download every recommended voice visible in the language rows
    for _ in range(4):
        dl = [n for n in nodes(s) if n["text"] == "Download"]
        if not dl:
            if not scroll_find(s, "Download", times=3):
                break
            continue
        adb(s, "shell", "input", "tap", str(dl[0]["x"]), str(dl[0]["y"]))
        time.sleep(2)
    if a.extra:
        if tap(s, "All offline voice models") and scroll_find(s, a.extra):
            ns = nodes(s)
            anchor = [n for n in ns if a.extra in n["text"]][-1]
            btn = min((n for n in ns if n["text"] == "Download" and n["y"] > anchor["y"]), key=lambda n: n["y"] - anchor["y"], default=None)
            if btn:
                adb(s, "shell", "input", "tap", str(btn["x"]), str(btn["y"]))
                time.sleep(2)

    end = time.time() + a.timeout
    last = None
    while time.time() < end:
        v = installed_voices(s)
        if v != last:
            print(f"  installed: {v}", flush=True)
            last = v
        if v and not any("Download" in (n["text"] or "") for n in nodes(s)) and len(v) >= 2:
            break
        time.sleep(10)
    step("voices installed", bool(last), ", ".join(last or []))

    # preview each language row
    adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
    step("reopen pronunciation screen", open_speech(s))
    shot(s, a.shots, "tts-2-installed.png")
    previews = [n for n in nodes(s) if n["desc"] == "Preview"]
    for n in previews:
        adb(s, "shell", "input", "tap", str(n["x"]), str(n["y"]))
        time.sleep(12)
    if a.extra and tap(s, "All offline voice models") and scroll_find(s, a.extra):
        ns = nodes(s)
        anchor = [n for n in ns if a.extra in n["text"]][-1]
        btn = min((n for n in ns if n["text"] == "Preview" and n["y"] > anchor["y"]), key=lambda n: n["y"] - anchor["y"], default=None)
        if btn:
            adb(s, "shell", "input", "tap", str(btn["x"]), str(btn["y"]))
            time.sleep(12)
    shot(s, a.shots, "tts-3-after-preview.png")

    log = logcat_tts(s)
    for l in log[-40:]:
        print("  " + l, flush=True)
    synth = [l for l in log if " synth " in l]
    step("offline synthesis ran", bool(synth), f"{len(synth)} utterances")
    step("no crash", not any("FATAL" in l for l in log))
    print(f"\n{sum(ok for _, ok in results)}/{len(results)} steps passed", flush=True)


if __name__ == "__main__":
    main()
