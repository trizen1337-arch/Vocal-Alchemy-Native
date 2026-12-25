#!/usr/bin/env python3
"""Brings the app down on the connected emulator, once in its C++ and once in
its Kotlin, and checks that it asks about it the next time it opens and knows
where it happened. Run by tools/emulator_test.sh."""
import re, subprocess, sys, time
import xml.etree.ElementTree as ET

app = sys.argv[1]


def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=120).stdout


def shell(*a):
    return adb("shell", *a)


shots = 0


def picture():
    """What it looked like, for the log (tools/contact_sheet.py)."""
    global shots
    shots += 1
    png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
    with open(f"/tmp/crash-{shots}.png", "wb") as f:
        f.write(png)


def nodes():
    shell("uiautomator", "dump", "/sdcard/ui.xml")
    text = adb("exec-out", "cat", "/sdcard/ui.xml")
    try:
        return list(ET.fromstring(text[text.index("<?xml"):]).iter("node"))
    except (ValueError, ET.ParseError):
        return []


def words():
    return [n.get("text") or n.get("content-desc") or "" for n in nodes()]


def find(text, seconds=30):
    end = time.time() + seconds
    while time.time() < end:
        for n in nodes():
            if text in (n.get("text") or "") or text in (n.get("content-desc") or ""):
                return n
        time.sleep(1)
    print(f"Never came: {text}. On the screen: {[w for w in words() if w]}")
    sys.exit(1)


def tap(text):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(text).get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1.5)


def start():
    shell("am", "start", "-W", "-n", f"{app}/org.paw.app.MainActivity")
    time.sleep(4)


def gone(pid):
    for _ in range(40):
        if shell("pidof", app).strip() != pid:
            return
        time.sleep(0.5)
    print("It didn't come down")
    sys.exit(1)


def told(title, wanted):
    start()
    find(f"{title} last time")
    picture()
    tap("Look at the report")
    find("Report a problem")
    tap("See what goes along")
    picture()
    # The details can be longer than the screen; a node has all of its text.
    text = "\n".join(words())
    print(f"---- {title}\n{text}\n----")
    for w in wanted:
        if not re.search(w, text):
            print(f"Nothing about {w}")
            sys.exit(1)


for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO"):
    shell("pm", "grant", app, f"android.permission.{p}")
shell("am", "force-stop", app)
start()
find("Studio")
if any("last time" in w for w in words()):
    print("It asks although nothing happened")
    sys.exit(1)

pid = shell("pidof", app).strip()
shell("run-as", app, "kill", "-SEGV", pid)
time.sleep(1)
if shell("pidof", app).strip() == pid:  # not a debug build
    adb("root")
    time.sleep(4)
    shell("kill", "-SEGV", pid)
gone(pid)
time.sleep(5)
told("The sound engine stopped", [r"SIGSEGV", r"\.so [0-9a-f]+", r"Android \d+", r"Deivox \d"])

# Not sending it is an answer too, but not a last one: it asks until it is told not to.
shell("am", "force-stop", app)
start()
tap("Not now")
shell("am", "force-stop", app)
start()
find("Studio")
if any("last time" in w for w in words()):
    print("It asks again after Not now")
    sys.exit(1)

pid = shell("pidof", app).strip()
shell("am", "crash", app)
gone(pid)
time.sleep(3)
told("Deivox stopped by itself", [r"In main", r"crash", r"at |android\."])
shell("am", "force-stop", app)
print("It says so after a crash: yes")
