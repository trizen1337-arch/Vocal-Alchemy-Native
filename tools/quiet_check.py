#!/usr/bin/env python3
"""Goes through "Quiet while recording" on the connected emulator the way
somebody with the phone in hand does: the question before the first take,
Android's own page, a take. Then brings the app down under a take, in its
Kotlin and in its C++, and looks whether the phone rings again afterwards."""
import re, subprocess, sys, time
import xml.etree.ElementTree as ET

app = sys.argv[1]
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=120).stdout
def shell(*a): return adb("shell", *a)
shots = 0
def picture():
    global shots
    shots += 1
    open(f"/tmp/hush-{shots}.png", "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
def nodes():
    shell("uiautomator", "dump", "/sdcard/ui.xml")
    text = adb("exec-out", "cat", "/sdcard/ui.xml")
    try: return list(ET.fromstring(text[text.index("<?xml"):]).iter("node"))
    except (ValueError, ET.ParseError): return []
def label(n): return n.get("text") or n.get("content-desc") or ""
def fail(why):
    picture(); print("QUIET FAILED:", why, "| on the screen:", [label(n) for n in nodes() if label(n)]); sys.exit(1)
def find(what, seconds=30, whole=False):
    end = time.time() + seconds
    while time.time() < end:
        for n in nodes():
            for t in (n.get("text") or "", n.get("content-desc") or ""):
                if t == what or (not whole and what in t): return n
        time.sleep(0.5)
    fail(f"never came: {what}")
def tap_node(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(1)
def tap(what, **k): tap_node(find(what, **k))
def filter_now(): return shell("settings get global zen_mode").strip()
def wait_zen(want, why, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        if (filter_now() != "0") == want: return round(seconds - (end - time.time()), 1)
        time.sleep(0.25)
    print(shell("dumpsys notification --zen")[:3000]); fail(why)
def start(): shell("am", "start", "-W", "-n", f"{app}/org.paw.app.MainActivity"); time.sleep(4)

for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO"): shell("pm", "grant", app, f"android.permission.{p}")
shell("cmd", "notification", "disallow_dnd", app)
shell("am", "force-stop", app); start()
def into_song():
    """Into a song with a voice track, however the app opened."""
    for _ in range(8):
        now = nodes(); said = [label(n) for n in now]
        if any(s == "Record" for s in said) and any("Mix" in s for s in said): return
        for want in ("Wait", "Not now", "Vocal session", "Leave it", "+  New song", "Studio"):
            hit = next((n for n in now if label(n) == want), None)
            if hit is not None: tap_node(hit); time.sleep(1.5); break
        else: time.sleep(1)
    fail("no song to record in")
into_song()
tap("Record", whole=True)
# Asked once. Whoever was here before and said no gets the reminder, which leads to the same place.
end = time.time() + 30
while not (said := [s for n in nodes() for s in [label(n)] if "Keep texts and calls out" in s or s == "Let Deivox do it"]) and time.time() < end: time.sleep(0.5)
picture()
tap("Let Deivox do it" if "Let Deivox do it" in said else "Yes, set it up"); time.sleep(2); picture()
page = [label(n) for n in nodes()]; print("Android's page:", [p for p in page if p][:12])
switch = next((n for n in nodes() if n.get("checkable") == "true"), None)
if switch is not None: tap_node(switch); time.sleep(1); picture(); tap("Allow", whole=True)
else: print("no switch on that page; allowed from outside"); shell("cmd", "notification", "allow_dnd", app)
shell("input", "keyevent", "KEYCODE_BACK"); time.sleep(1.2)
picture()  # it says so for a moment: too short for a look at the nodes
find("Record", whole=True)

def take():
    tap("Record", whole=True); wait_zen(True, "the phone isn't quiet during a take"); picture()
for how in ("Kotlin", "C++"):
    take()
    pid = shell("pidof", app).strip().split()[0]
    if how == "Kotlin": shell("am", "crash", pid)
    else:
        shell("run-as", app, "kill", "-SEGV", pid); time.sleep(1)
        if pid in shell("pidof", app).split(): adb("root"); time.sleep(4); shell("kill", "-SEGV", pid)  # not a debug build
    print(f"{how}: down under a take; it rings again after {wait_zen(False, f'the phone stays quiet after a crash in {how}')} s, with the app still closed")
    shell("am", "force-stop", app); start(); into_song()
# Killed together with what stands guard: the next time it opens clears up.
take(); shell("am", "force-stop", app); time.sleep(3)
print("force-stopped under a take: zen", filter_now())
start(); wait_zen(False, "opening the app doesn't clear what was left"); print("QUIET: all well")
