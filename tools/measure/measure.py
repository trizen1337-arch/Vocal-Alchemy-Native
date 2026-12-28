#!/usr/bin/env python3
"""Times two builds of the app on the same emulator, one after the other and
then again the other way round: how fast it opens, how much work a frame, a
second of playing and a second of doing nothing are, and what memory it takes.

  tools/measure/measure.py <name>=<apk> <name>=<apk> [--out file.json]

The songs have to be there already (tools/measure/MeasureSong.kt). An emulator
is no phone: its numbers say which build is faster, not how fast a phone is."""
import json, os, re, statistics as st, subprocess, sys, time
import xml.etree.ElementTree as ET

APP = "com.deivox.preview"
HZ = 100


def adb(*a, t=180):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=t).stdout


def sh(cmd, t=180):
    return adb("shell", cmd, t=t)


def nodes():
    sh("uiautomator dump /sdcard/ui.xml")
    text = adb("exec-out", "cat", "/sdcard/ui.xml")
    try:
        return list(ET.fromstring(text[text.index("<?xml"):]).iter("node"))
    except (ValueError, ET.ParseError):
        return []


def said(n):
    return (n.get("text") or "") + "|" + (n.get("content-desc") or "")


def box(n):
    return list(map(int, re.findall(r"\d+", n.get("bounds"))))


def find(what, seconds=40, exact=True):
    end = time.time() + seconds
    seen = []
    while time.time() < end:
        seen = nodes()
        for n in seen:
            if (what in said(n).split("|")) if exact else what in said(n):
                return box(n)
        time.sleep(0.7)
    raise SystemExit(f"Never came: {what}. On the screen: {[said(n) for n in seen if said(n) != '|']}")


def tap(at):
    sh(f"input tap {(at[0] + at[2]) // 2} {(at[1] + at[3]) // 2}")


def pid():
    return sh(f"pidof {APP}").split()[0]


def ticks(p):
    """CPU time of every thread so far, by its name."""
    out = {}
    for line in sh(f"cat /proc/{p}/task/*/stat 2>/dev/null").splitlines():
        m = re.match(r"\d+ \((.*)\) \S (.*)", line)
        if m:
            f = m.group(2).split()
            out[m.group(1)] = out.get(m.group(1), 0) + int(f[10]) + int(f[11])
    return out


def cpu(seconds):
    """Percent of one core over the next seconds: all of it, the screen's thread, and the sound's."""
    p = pid()
    a, t0 = ticks(p), time.time()
    time.sleep(seconds)
    b, dt = ticks(p), time.time() - t0
    d = {k: (v - a.get(k, 0)) * 100 / HZ / dt for k, v in b.items()}
    top = sorted(d.items(), key=lambda x: -x[1])[:7]
    print("    threads", ", ".join(f"{k} {v:.1f}" for k, v in top if v > 0.05), flush=True)
    main = d.get(APP[:15], 0) + d.get(APP[-15:], 0)
    sound = sum(v for k, v in d.items() if re.search(r"(?i)aaudio|audiotrack|oboe|fast", k))
    return {"all": sum(d.values()), "ui": main, "draw": d.get("RenderThread", 0), "sound": sound}


def frames(during, rounds=3):
    ui, total, late = [], [], 0
    for _ in range(rounds):
        sh(f"dumpsys gfxinfo {APP} reset")
        during()
        text = sh(f"dumpsys gfxinfo {APP} framestats")
        head = None
        for line in text.splitlines():
            c = line.strip().split(",")
            if "IntendedVsync" in c:
                head = {n: i for i, n in enumerate(c)}
            elif head and len(c) >= len(head) - 1 and c[0].isdigit():
                v = lambda n: int(c[head[n]])
                if v("Flags" if "Flags" in head else "FLAGS") != 0:
                    continue
                a, b = v("HandleInputStart"), v("SyncQueued")
                if b > a > 0:
                    ui.append((b - a) / 1e6)
                    total.append((v("FrameCompleted") - a) / 1e6)
    if not ui:
        return {"frames": 0}
    q = lambda x, p: sorted(x)[min(len(x) - 1, int(len(x) * p))]
    return {"frames": len(ui), "ui50": q(ui, .5), "ui95": q(ui, .95), "ui99": q(ui, .99), "all50": q(total, .5), "all95": q(total, .95)}


def memory():
    t = sh(f"dumpsys meminfo {APP}")
    g = lambda k: (lambda m: int(m.group(1)) / 1024 if m else 0)(re.search(k + r":?\s+(\d+)", t))
    return {"pss": g("TOTAL PSS"), "java": g("Java Heap"), "native": g("Native Heap"), "code": g("Code"), "graphics": g("Graphics")}


def once(name, apk):
    r = {}
    print(f"== {name}", flush=True)
    print(adb("install", "-r", "-t", apk, t=400).strip()[-200:])
    for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO"):
        sh(f"pm grant {APP} android.permission.{p}")
    # What Google Play does when it installs: the parts in the app's profile are compiled ahead.
    sh(f"am start -W -n {APP}/org.paw.app.MainActivity")
    time.sleep(6)
    print("   profile", sh(f"am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE {APP}/androidx.profileinstaller.ProfileInstallReceiver").strip()[-60:])
    sh(f"am force-stop {APP}")
    print("   compile", sh(f"cmd package compile -m speed-profile -f {APP}", t=400).strip())
    starts = []
    for i in range(11):
        sh(f"am force-stop {APP}")
        sh("echo 3 > /proc/sys/vm/drop_caches")
        time.sleep(1.5)
        m = re.search(r"TotalTime: (\d+)", sh(f"am start -W -n {APP}/org.paw.app.MainActivity"))
        if m and i:
            starts.append(int(m.group(1)))
        time.sleep(1.5)
    print("   starts", starts)
    r["start"] = st.median(starts)
    time.sleep(4)
    r["mem_home"] = memory()
    r["cpu_home"] = cpu(6)
    tap(find("Studio"))
    big = None
    for _ in range(12):
        hit = [n for n in nodes() if (n.get("text") or "") == "Big song"]
        if hit:
            big = box(hit[0])
            break
        sh("input swipe 540 1500 540 700 250")
        time.sleep(1)
    if big is None:
        raise SystemExit("No big song in the list")
    tap(big)
    play = find("Play", 60)
    time.sleep(45)  # waveforms, the first save, and the effects have gone quiet
    r["cpu_still"] = cpu(8)
    r["mem_song"] = memory()
    tap(play)
    time.sleep(2)
    r["cpu_play"] = cpu(10)
    r["play"] = frames(lambda: time.sleep(2.2), 4)

    def scroll():
        for dy in (-1, -1, 1, 1):
            sh(f"input swipe 620 {1300 - 0 * dy} 620 {1300 + 600 * dy} 260")
    r["scroll"] = frames(scroll, 4)
    r["shot"] = f"/tmp/measure-{name}-1.png"
    with open(r["shot"], "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    tap(find("Mixer"))
    time.sleep(2)
    r["cpu_mixer"] = cpu(8)
    r["mixer"] = frames(lambda: [sh(f"input swipe {a} 1000 {b} 1000 260") for a, b in ((900, 200), (900, 200), (200, 900), (200, 900))], 4)
    with open(f"/tmp/measure-{name}-2.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    tap(find("Pause"))
    time.sleep(2)
    sh("input keyevent HOME")
    time.sleep(3)
    r["cpu_away"] = cpu(15)
    r["mem_away"] = memory()
    sh(f"am force-stop {APP}")
    return r


def main():
    out = "/tmp/measure.json"
    args = sys.argv[1:]
    if "--out" in args:
        i = args.index("--out")
        out = args[i + 1]
        del args[i:i + 2]
    builds = [a.split("=", 1) for a in args]
    adb("root")
    time.sleep(4)
    sh("settings put global hide_error_dialogs 1")
    # Offline: nothing here is for the server, and a slow line isn't the app's doing.
    sh("svc wifi disable; svc data disable")
    runs = {n: [] for n, _ in builds}
    for order in (builds, builds[::-1]):
        for n, apk in order:
            runs[n].append(once(n, apk))
    json.dump(runs, open(out, "w"), indent=1)

    def flat(r, pre=""):
        for k, v in r.items():
            if isinstance(v, dict):
                yield from flat(v, pre + k + ".")
            elif isinstance(v, (int, float)):
                yield pre + k, v
    names = [n for n, _ in builds]
    table = {n: {} for n in names}
    for n in names:
        for r in runs[n]:
            for k, v in flat(r):
                table[n].setdefault(k, []).append(v)
    print("MEASURED " + " | ".join(["what", *names]))
    for k in table[names[0]]:
        print("MEASURED " + " | ".join([f"{k:18}"] + [" ".join(f"{x:8.1f}" for x in table[n].get(k, [])) for n in names]))
    for n, apk in builds:
        print(f"MEASURED size {n}: {os.path.getsize(apk) / 1e6:.1f} MB")


main()
