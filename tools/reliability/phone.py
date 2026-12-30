#!/usr/bin/env python3
"""Recording on a real Android with the app out of sight, from outside: the app
is the plain debug build and is tapped like a person taps it, so the same script
checks any branch. For an emulator whose microphone hears this machine's sound.

    tools/reliability/phone.py <app id> <group> [minutes]
    groups: screen (long takes with the screen off), life (leaving and coming back)

The room hums at 300 Hz. A take has to be as long as it lasted, with the hum in
all of it. The emulator's own sound card stutters now and then, so jumps in the
hum are counted and compared, not judged: only numbered samples in the simulated
suite prove that nothing is missing. RESULT lines are as in reliability.cpp."""
import array, math, re, struct, subprocess, sys, time, wave
import xml.etree.ElementTree as ET

hears = True
app, group = sys.argv[1], sys.argv[2]
minutes = float(sys.argv[3]) if len(sys.argv) > 3 else 10
failed = 0
def run(*a, **k): return subprocess.run(a, capture_output=True, timeout=300, **k).stdout
def adb(*a): return run("adb", *a).decode(errors="replace")
def shell(c): return adb("shell", c)
def result(kind, name, what, numbers=""):
    global failed
    failed += kind == "FAIL"
    print(f"RESULT {kind} phone {group}: {name} | {what} | {numbers}", flush=True)
def check(ok, *a): result("PASS" if ok else "FAIL", *a); return ok

# ---- the screen
def nodes():
    shell("uiautomator dump /sdcard/ui.xml")
    text = adb("exec-out", "cat", "/sdcard/ui.xml")
    try: return list(ET.fromstring(text[text.index("<?xml"):]).iter("node"))
    except (ValueError, ET.ParseError): return []
def label(n): return n.get("text") or n.get("content-desc") or ""
def said(): return [label(n) for n in nodes() if label(n)]
def middle(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    return (x1 + x2) // 2, (y1 + y2) // 2
def tap(at): shell(f"input tap {at[0]} {at[1]}"); time.sleep(1)
def into_song():
    """Into a song with a voice track, however the app opened. Where Record is."""
    now = []
    for _ in range(20):
        now = nodes()
        if any("Mix" in label(n) for n in now):
            for n in now:
                if n.get("content-desc") == "Record": return middle(n)
        for want in ("Wait", "Close app", "Not now, just record", "Not now", "Vocal session", "Leave it", "+  New song", "Studio"):
            hit = next((n for n in now if label(n) == want), None)
            if hit is not None: tap(middle(hit)); break
        time.sleep(1)
    print("on the screen:", [label(n) for n in now if label(n)])
    return None
def open_app(): shell(f"am start -W -n {app}/org.paw.app.MainActivity"); time.sleep(3)

# ---- takes
def takes():
    """Every take on the phone and how many bytes it has. Asked where the app writes them: the
    folder underneath, /data/media, learns of new bytes many seconds later."""
    out = shell("find /storage/emulated/0/Documents /storage/emulated/0/Android/data -name 'take_*_t*.wav' -exec stat -c '%n|%s|%Y' {} + 2>/dev/null")
    found = {}
    for l in out.split("\n"):
        p = l.strip().split("|")
        if len(p) == 3: found[p[0].split("/")[-1]] = (p[0], int(p[1]))
    return found
def service(): return "RecordingService" in shell(f"dumpsys activity services {app}")
def start(record):
    before = set(takes()); tap(record)
    end = time.time() + 25
    while time.time() < end:
        now = {k: v for k, v in takes().items() if k not in before and v[1] > 100}
        if now: return sorted(now)[-1], time.time()
        if time.time() > end - 20:  # the question about texts and calls, before the first take
            hit = next((n for n in nodes() if label(n) == "Not now, just record"), None)
            if hit is not None: tap(middle(hit))
    return None, 0
def stop(record):
    tap(record); time.sleep(2.5)
def read(path):
    run("adb", "pull", path, "/tmp/take.wav")
    b = open("/tmp/take.wav", "rb").read()
    at, fmt, data = 12, None, b""
    while at + 8 <= len(b):
        size = struct.unpack_from("<I", b, at + 4)[0]
        if b[at:at + 4] == b"fmt ": fmt = struct.unpack_from("<HHIIHH", b, at + 8)
        if b[at:at + 4] == b"data": data = b[at + 8:at + 8 + size]; break
        at += 8 + size + (size & 1)
    kind, channels, rate, _, step, bits = fmt
    n = len(data) // step
    if bits == 16: x = array.array("h", data[:n * step])[::channels]; full = 32768.0
    elif bits == 32 and (kind == 3 or kind == 65534): x = array.array("f", data[:n * step])[::channels]; full = 1.0
    elif bits == 24: x = array.array("i", b"".join(b"\0" + data[i:i + 3] for i in range(0, n * step, step))); full = 2147483648.0
    else: x = array.array("i", data[:n * step])[::channels]; full = 2147483648.0
    return x, full, rate, bits, channels
def hear(path):
    """Length, the quietest and the median tenth of a second, exact silence, and jumps in the hum."""
    x, full, rate, bits, channels = read(path)
    tenth = rate // 10
    loud, still, silent, where = [], 0, 0, []
    for i in range(0, len(x) - tenth, tenth):
        piece = x[i:i + tenth]; top = max(max(piece), -min(piece)) / full
        loud.append(top); still = still + 1 if top == 0 else 0; silent = max(silent, still)
        if top == 0: where.append(len(loud) / 10)
    db = lambda v: 20 * math.log10(v) if v > 0 else -200
    # The phase of the hum in each hundredth of a second (three turns): it goes on evenly unless sound is missing.
    block = rate // 100; w = 2 * math.pi * 300 / rate
    cos, sin = [math.cos(w * i) for i in range(block)], [math.sin(w * i) for i in range(block)]
    jumps, last = 0, None
    for i in range(0, len(x) - block, block):
        p = x[i:i + block]
        re_, im = sum(map(float.__mul__, map(float, p), cos)), sum(map(float.__mul__, map(float, p), sin))
        now = math.atan2(im, re_)
        if last is not None and abs((now - last + math.pi) % (2 * math.pi) - math.pi) > 0.3: jumps += 1
        last = now
    order = sorted(loud[3:-3] or loud or [0])
    return dict(seconds=len(x) / rate, quietest=db(order[0]), usual=db(order[len(order) // 2]), silent=silent / 10, where=where[:12], jumps=jumps, form=f"{rate} Hz {bits} bit {channels} ch")
def say(h, lasted): return "%.1f s in the file of %.1f s, hum %.0f dB, quietest tenth %.0f dB, longest exact silence %.1f s%s, %s%s" % (h["seconds"], lasted, h["usual"], h["quietest"], h["silent"], " at " + str(h["where"]) if h["where"] else "", "%d jumps, " % h["jumps"] if hears else "", h["form"])

# ---- the app from outside
def pid(): return shell(f"pidof {app}").strip().split(" ")[0]
def held():
    """Megabytes the app holds, its threads and open files."""
    m = re.search(r"TOTAL PSS:\s+(\d+)", shell(f"dumpsys meminfo {app}")); p = pid()
    native = re.search(r"Native Heap:?\s+(\d+)", shell(f"dumpsys meminfo {app}"))
    return (int(m.group(1)) / 1024 if m else 0, int(native.group(1)) / 1024 if native else 0, int(shell(f"ls /proc/{p}/task | wc -l") or 0), int(shell(f"ls /proc/{p}/fd | wc -l") or 0))
def crashes(): return [l for l in adb("logcat", "-d", "-b", "crash").split("\n") if app in l]

def during(name, what, seconds=None, cut=False, look=None):
    """A take during which [what] happens."""
    open_app()
    still = next((n for n in nodes() if n.get("content-desc") in ("Stop recording", "Counting in")), None)
    if still is not None: print("still recording from before: stopped"); stop(middle(still))
    record = into_song()
    if not record: return check(False, name, "a song to record in")
    was = pid()
    take, began = start(record)
    if not take: return check(False, name, "the take starts", str(said())[:400])
    protected = False
    for _ in range(10):
        protected = protected or service(); time.sleep(0.3)
    what()
    grew = more = takes().get(take, ("", 0))[1]
    for _ in range(8):  # it is written every two seconds or so
        time.sleep(1); more = takes().get(take, ("", 0))[1]
        if more > grew: break
    if look: look()
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard"); time.sleep(1)
    open_app(); shell("cmd statusbar collapse"); time.sleep(1)
    if more > grew: stop(record)
    lasted = time.time() - began - 2.5  # stop() waits that long after the tap
    if any(n.get("content-desc") == "Stop recording" for n in nodes()): print("Stop didn't stop it"); stop(record)
    alive = pid() == was and not crashes()
    path = takes().get(take, (None, 0))[0]
    if not path: return check(False, name, "the take is there")
    h = hear(path)
    if cut: return h, more > grew, protected, alive, lasted, record, take
    # Tapping, asking and pulling take a while on an emulator: the length is right within three seconds.
    check(more > grew and protected and alive, name, "the take runs on, in the same app, with its service", f"growing {more > grew}, service {protected}, alive {alive}")
    check(lasted - 3 < h["seconds"] < lasted + 3, name, "it is as long as it lasted", say(h, lasted))
    check(h["silent"] < 0.3 and (h["usual"] > -60 or not hears), name, "Android never took the microphone away", "longest silence %.1f s" % h["silent"])
    return h

adb("root"); time.sleep(4); adb("wait-for-device")
for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO"): shell(f"pm grant {app} android.permission.{p}")
for s in ("global hide_error_dialogs 1", "system accelerometer_rotation 0", "system screen_off_timeout 1800000"): shell("settings put " + s)
shell("locksettings set-disabled true"); adb("logcat", "-b", "crash", "-c"); adb("logcat", "-c")
with wave.open("/tmp/hum.wav", "wb") as w:
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(48000)
    w.writeframes(b"".join(struct.pack("<h", int(4000 * math.sin(2 * math.pi * 300 * i / 48000))) for i in range(48000)) * 3600)
adb("emu", "avd", "hostmicon")
hum = subprocess.Popen(["paplay", "/tmp/hum.wav"])
shell(f"am force-stop {app}"); open_app()
def reference():
    """Does the emulator hear the hum at all? What it hears is only judged if so."""
    global hears
    print("mic:", adb("emu", "avd", "hostmicon").strip(), "| player", hum.poll(), "|", run("bash", "-c", "pactl info | grep Default; pactl list short sink-inputs; pactl list short source-outputs; pactl list source-outputs | grep -E 'Source|Mute|Volume|application.name'").decode().replace("\n", " ; "))
    hears = False  # not known yet, so not judged
    h = during("in sight, for comparison", lambda: time.sleep(20))
    print("mic during it:", run("bash", "-c", "pactl list short source-outputs").decode().strip())
    hears = bool(h) and h["usual"] > -60
    if not hears: result("INFO", "the hum", "this emulator doesn't hear the room", "from here on only length and exact silence are judged")
print("Android", shell("getprop ro.build.version.release").strip(), "API", shell("getprop ro.build.version.sdk").strip())

off = lambda: shell("input keyevent KEYCODE_SLEEP")
def asleep(): return "Awake" not in shell("dumpsys power | grep mWakefulness=")

if group == "screen":
    reference()
    looks = []
    def dark():
        off(); time.sleep(3); print("the screen is off:", asleep())
        until = time.time() + minutes * 60
        while time.time() < until: looks.append(held()); time.sleep(15)
    during(f"{minutes:g} minutes with the screen off", dark)
    if len(looks) > 8:
        q = len(looks) // 4; mean = lambda part, i: sum(l[i] for l in part) / len(part)
        a, b = looks[q:2 * q], looks[-q:]
        check(mean(b, 1) - mean(a, 1) < 3 and looks[-1][2] <= looks[q][2] + 4 and looks[-1][3] <= looks[q][3] + 8, f"{minutes:g} minutes with the screen off", "memory, threads and files stay as they are",
              "all %.0f to %.0f MB, native heap %.1f to %.1f MB, threads %d to %d, files %d to %d" % (mean(a, 0), mean(b, 0), mean(a, 1), mean(b, 1), looks[q][2], looks[-1][2], looks[q][3], looks[-1][3]))
    def doze():
        off(); time.sleep(2); shell("dumpsys battery unplug; dumpsys deviceidle force-idle deep"); print("doze:", shell("dumpsys deviceidle get deep").strip()); time.sleep(75)
        shell("dumpsys deviceidle unforce; dumpsys battery reset")
    during("the phone dozes, unplugged", doze)
    def blink():
        for _ in range(12): off(); time.sleep(1.5); shell("input keyevent KEYCODE_WAKEUP"); time.sleep(1)
    during("the screen off and on twelve times", blink)
else:
    reference()
    def home(): shell("input keyevent KEYCODE_HOME"); time.sleep(20)
    during("the Home button, twenty seconds", home)
    def other():
        for a in ("android.settings.SETTINGS", "android.settings.SOUND_SETTINGS", "android.settings.WIFI_SETTINGS"): shell(f"am start -a {a}"); time.sleep(6); open_app()
    during("to other apps and back, three times", other)
    def turn():
        for r in (1, 0, 3, 0): shell(f"settings put system user_rotation {r}"); time.sleep(4)
    during("the phone turned four times", turn)
    def dress():
        for c in ("cmd uimode night yes", "settings put system font_scale 1.3", "cmd uimode night no", "settings put system font_scale 1.0"): shell(c); time.sleep(4)
    during("dark mode and larger letters, and back", dress)
    def squeeze():
        shell("input keyevent KEYCODE_HOME"); time.sleep(2)
        for l in ("MODERATE", "RUNNING_CRITICAL", "COMPLETE"): print(shell(f"am send-trim-memory {app} {l}").strip()); time.sleep(4)
    during("Android asks for memory back", squeeze)
    # Android's sound system goes down and comes back: every stream is lost, as when a microphone is pulled out.
    for name, hidden in (("Android's sound restarts, app in sight", False), ("Android's sound restarts, screen off", True)):
        before = set(takes())
        def fall():
            if hidden: off(); time.sleep(3)
            time.sleep(8); shell("kill -9 $(pidof audioserver)"); time.sleep(12)
        r = during(name, fall, cut=True)
        if not isinstance(r, tuple): continue
        h, on, protected, alive, lasted, record, take = r
        check(alive and 5 < h["seconds"] and h["silent"] < 0.5, name, "what was sung until then is saved", "about %.0f s before it, " % (8 + 3 * hidden) + say(h, lasted) + f", app alive {alive}")
        time.sleep(2); after = sorted(set(takes()) - before - {take})
        print("what the app says:", said()[:40])
        if after:  # it went on by itself, as a new take
            size = takes()[after[-1]][1]; time.sleep(2)
            if takes()[after[-1]][1] > size: stop(record)
        result("INFO", name, "goes on as a new take by itself" if after else "the same take runs on" if on else "stops there", "%d more takes, the file is %.1f s shorter than it lasted" % (len(after), lasted - h["seconds"]))
        adb("emu", "avd", "hostmicon")
        during(name + ", the next take", lambda: time.sleep(8))
    # The strictest phones throw the screen away as soon as it is left. The code says that a recreated screen ends the take: what is left of it?
    shell("settings put global always_finish_activities 1")
    r = during("Android throws the screen away", home, cut=True)
    if isinstance(r, tuple):
        h, on, protected, alive, lasted, record, take = r
        check(alive and h["seconds"] > 3 and h["silent"] < 0.3, "Android throws the screen away", "what was sung is saved", ("the take ran on, " if on else "the take ended there, ") + say(h, lasted))
        if not on: print("what the app says:", said()[:40])
    shell("settings put global always_finish_activities 0"); shell(f"am force-stop {app}")
hum.kill()
for l in crashes()[:20]: print("CRASH", l)
for l in adb("logcat", "-d", "-s", "Takes:W", "RecordingService:E").split("\n"):
    if "Takes" in l or "RecordingService" in l: print("APP", l.strip()[:250])
print("phone", group, "finished,", failed, "failed")
sys.exit(1 if failed else 0)
