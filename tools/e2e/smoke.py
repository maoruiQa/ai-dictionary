"""End-to-end smoke test on one emulator (run from tools/e2e with the pack HTTP server on the host).

    python smoke.py -s emulator-5562 --apk ..\\..\\app\\build\\outputs\\apk\\debug\\app-debug.apk --shots ..\\..\\build\\shots

Steps: onboarding → catalog URL → download de-en.wiktionary → look up ging/Haus (lemma + inflection table)
→ download the recommended local model → "Test the engine" → wordbook + one review → crash log.
Prints PASS/FAIL per step; exits non-zero if any step failed.
"""
import argparse
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from adbui import adb, find, nodes  # noqa: E402

PKG = os.environ.get("AIDICT_PKG", "dev.aidict.app.debug")
CATALOG = "http://10.0.2.2:8765/packs.json"
results = []


def step(name, ok, detail=""):
    results.append((name, ok))
    print(f"[{'PASS' if ok else 'FAIL'}] {name}{(': ' + detail) if detail else ''}", flush=True)
    return ok


def tap(s, text, exact=False, wait=1.5):
    n = find(s, text, exact)
    if not n:
        return False
    adb(s, "shell", "input", "tap", str(n["x"]), str(n["y"]))
    time.sleep(wait)
    return True


def wait_for(s, text, timeout=30, exact=False):
    end = time.time() + timeout
    while time.time() < end:
        if find(s, text, exact):
            return True
        time.sleep(1)
    return False


def scroll_find(s, text, times=15):
    for _ in range(times):
        if find(s, text):
            return True
        adb(s, "shell", "input", "swipe", "540", "1900", "540", "900", "400")
        time.sleep(0.8)
    return False


def allow_dialogs(s):
    for label in ("Allow", "While using the app", "ALLOW"):
        if tap(s, label, exact=True):
            return True
    return False


def search(s, word):
    field = next((n for n in nodes(s) if n["cls"] == "EditText"), None)
    if not field:
        return False
    adb(s, "shell", "input", "tap", str(field["x"]), str(field["y"]))
    adb(s, "shell", "input", "keyevent", "KEYCODE_MOVE_END", *(["KEYCODE_DEL"] * 40))
    adb(s, "shell", "input", "text", word)
    adb(s, "shell", "input", "keyevent", "KEYCODE_ENTER")
    time.sleep(4)
    return True


def shot(s, d, name):
    if not d:
        return
    os.makedirs(d, exist_ok=True)
    with open(os.path.join(d, name), "wb") as f:
        f.write(adb(s, "exec-out", "screencap", "-p", binary=True))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-s", "--serial", required=True)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--shots")
    ap.add_argument("--skip-ai", action="store_true")
    a = ap.parse_args()
    s = a.serial
    sys.stdout.reconfigure(encoding="utf-8")

    adb(s, "wait-for-device")
    for _ in range(90):
        if adb(s, "shell", "getprop", "sys.boot_completed", check=False).strip() == "1":
            break
        time.sleep(2)
    sdk = adb(s, "shell", "getprop", "ro.build.version.sdk").strip()
    page = adb(s, "shell", "getconf", "PAGE_SIZE", check=False).strip()
    print(f"device {s}: API {sdk}, PAGE_SIZE {page}", flush=True)
    adb(s, "shell", "settings", "put", "system", "screen_off_timeout", "1800000", check=False)
    adb(s, "shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False)
    adb(s, "shell", "wm", "dismiss-keyguard", check=False)

    out = adb(s, "install", "-r", a.apk, check=False)
    step("install", "Success" in out, out.strip().splitlines()[-1] if out.strip() else "")
    adb(s, "logcat", "-c", check=False)
    adb(s, "logcat", "-b", "crash", "-c", check=False)
    adb(s, "shell", "am", "start", "-n", f"{PKG}/dev.aidict.app.MainActivity")
    time.sleep(5)

    # onboarding (skipped if already done)
    if wait_for(s, "Welcome", 8):
        tap(s, "Next", exact=True)
        allow_dialogs(s)
        tap(s, "Next", exact=True)
        allow_dialogs(s)
        tap(s, "Start", exact=True)
        allow_dialogs(s)
    step("onboarding", wait_for(s, "Word in any language", 15) or bool(find(s, "Look up", True)))

    # catalog + pack download
    if tap(s, "Download dictionaries") or (tap(s, "Me", True) and tap(s, "Dictionaries", True)):
        tap(s, "Download sources")
        field = next((n for n in nodes(s) if n["cls"] == "EditText"), None)
        if field:
            adb(s, "shell", "input", "tap", str(field["x"]), str(field["y"]))
            adb(s, "shell", "input", "keyevent", "KEYCODE_MOVE_END", *(["KEYCODE_DEL"] * 60))
            adb(s, "shell", "input", "text", CATALOG)
        tap(s, "Save", exact=True, wait=2)
        allow_dialogs(s)
        ok = wait_for(s, "Core languages", 20)
        step("catalog (incl. local-network permission on 37+)", ok)
        if ok:
            # de-en.wiktionary: "English Wiktionary", second line "Deutsch → English · 371789 …"
            if scroll_find(s, "371789"):
                ns = nodes(s)
                anchor = next(n for n in ns if "371789" in n["text"])
                dl = min((n for n in ns if n["desc"] == "Download"), key=lambda n: abs(n["y"] - anchor["y"]), default=None)
                if dl and abs(dl["y"] - anchor["y"]) < 200:
                    adb(s, "shell", "input", "tap", str(dl["x"]), str(dl["y"]))
            # wait until it shows up as installed (the "Installed" section lists it with a Delete button)
            end = time.time() + 180
            done = False
            while time.time() < end and not done:
                time.sleep(5)
                adb(s, "shell", "input", "swipe", "540", "700", "540", "1900", "200")
                done = any(n["desc"] == "Delete" for n in nodes(s))
            step("download de-en.wiktionary", done)
        adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1)

    # lookups
    tap(s, "Look up", True)
    search(s, "ging")
    step("ging → gehen (lemma)", wait_for(s, "gehen", 10))
    adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    search(s, "Haus")
    ok = scroll_find(s, "Full conjugation", 12)
    step("Haus: inflection summary", ok and wait_for(s, "des Hauses", 3))
    if ok:
        tap(s, "Full conjugation")
        step("Haus: declension table", wait_for(s, "den Häusern", 5))
        shot(s, a.shots, f"api{sdk}-haus-table.png")
        adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1)
    # wordbook
    adb(s, "shell", "input", "swipe", "540", "700", "540", "1900", "200")
    step("add to wordbook", tap(s, "Add to wordbook", True))
    adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    tap(s, "Learn", True)
    if tap(s, "Review", True) and tap(s, "Show answer", True):
        step("review (FSRS)", tap(s, "Good", True) and bool(find(s, "Done 1")))
        adb(s, "shell", "input", "keyevent", "KEYCODE_BACK")
    else:
        step("review (FSRS)", False)

    # local AI
    if not a.skip_ai:
        tap(s, "Me", True)
        tap(s, "AI models", True, wait=2)
        if tap(s, "Download", True):
            end = time.time() + 1200  # ~563 MB; emulator download speed varies a lot
            while time.time() < end and not find(s, "Delete", True):
                time.sleep(5)
        step("model download", bool(find(s, "Delete", True)))
        # downloading does not select the engine: tap the recommended model's row
        rec = next((n for n in nodes(s) if n["text"] == "Recommended for this phone"), None)
        row = rec and min((n for n in nodes(s) if n["y"] > rec["y"] and n["text"]), key=lambda n: n["y"], default=None)
        if row:
            adb(s, "shell", "input", "tap", str(row["x"]), str(row["y"]))
            time.sleep(2)
        if scroll_find(s, "Test the engine", 6):
            adb(s, "logcat", "-c", check=False)
            tap(s, "Test the engine", True)
            end = time.time() + 120
            reply = None
            while time.time() < end and not reply:
                time.sleep(5)
                adb(s, "shell", "input", "swipe", "540", "1900", "540", "900", "300")
                reply = next((n["text"] for n in nodes(s) if re.search(r"\((END|MAX_TOKENS)[^)]*tokens\)", n["text"])), None)
            log = adb(s, "logcat", "-d", "-s", "aidict-llama:*", check=False)
            loaded = re.search(r"loaded .*\.gguf.*", log)
            step("local model loads (llama.cpp JNI)", bool(loaded), loaded.group(0) if loaded else log[-300:])
            step("local inference", bool(reply), (reply or "")[:120].replace("\n", " "))
            shot(s, a.shots, f"api{sdk}-ai-test.png")

    crash = adb(s, "logcat", "-d", "-b", "crash", check=False)
    fatal = [l for l in crash.splitlines() if PKG in l or "FATAL" in l]
    step("no crashes", not fatal, " | ".join(fatal[:3]))
    failed = [n for n, ok in results if not ok]
    print(f"\nAPI {sdk}: {len(results) - len(failed)}/{len(results)} passed" + (f"; failed: {failed}" if failed else ""))
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
