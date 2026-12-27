#!/usr/bin/env python3
"""What happens to a phone from outside, for tests that run on it: a text, a
call that rings, is answered or hung up. Only the machine beside the emulator
can do that, so the test asks for it here, over `adb reverse`.
    GET /sms /note /ring /answer /hangup /dnd?to=on|off|priority /allow?to=yes|no /zen /tone?to=on|off"""
import math, struct, subprocess, sys, threading, time, wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

APP = sys.argv[1]
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=60).stdout.strip()
def shell(c): return adb("shell", c)
tone = None
def hum(on):
    """A quiet tone in the room, so that the microphone hears something and a silenced one stands out."""
    global tone
    if tone: tone.kill(); tone = None
    if on:
        with wave.open("/tmp/hum.wav", "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(48000)
            w.writeframes(b"".join(struct.pack("<h", int(600 * math.sin(2 * math.pi * 300 * i / 48000))) for i in range(48000 * 120)))
        adb("emu", "avd", "hostmicon")
        tone = subprocess.Popen(["paplay", "/tmp/hum.wav"])
        time.sleep(1); print("hum", tone.poll(), subprocess.run("pactl list short sink-inputs; pactl list short source-outputs", shell=True, capture_output=True, text=True).stdout, flush=True)
def zen():
    d = shell("dumpsys notification --zen 2>/dev/null || dumpsys notification")
    keep = [l.strip()[:600] for l in d.splitlines() if any(k in l for k in ("mZenMode", "mInterruptionFilter", "mConsolidatedPolicy", "Deivox", APP))]
    return "\n".join(["setting " + shell("settings get global zen_mode")] + keep[:20])
DO = {
    "sms": lambda q: adb("emu", "sms", "send", "5551234", "hello from outside"),
    "note": lambda q: shell("cmd notification post -t Hello tag%d 'a note with a sound'" % int(time.time())),
    "ring": lambda q: adb("emu", "gsm", "call", q.get("from", "5551234")),
    "answer": lambda q: shell("input keyevent KEYCODE_CALL"),
    "hangup": lambda q: adb("emu", "gsm", "cancel", q.get("from", "5551234")),
    "dnd": lambda q: shell("cmd notification set_dnd " + q["to"]),
    "allow": lambda q: shell("cmd notification %s_dnd %s" % ("allow" if q["to"] == "yes" else "disallow", APP)),
    "zen": lambda q: zen(),
    "tone": lambda q: hum(q["to"] == "on") or "",
    "audio": lambda q: "\n".join(l.strip()[:300] for l in shell("dumpsys audio").splitlines() if any(k in l for k in ("mode", "Focus", "focus", "silenced")))[:3000],
}
class H(BaseHTTPRequestHandler):
    def do_GET(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        try: body, code = DO[u.path[1:]](q) or "", 200
        except Exception as e: body, code = repr(e), 500
        b = body.encode(); self.send_response(code); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def log_message(self, *a): pass
ThreadingHTTPServer(("127.0.0.1", 8799), H).serve_forever()
