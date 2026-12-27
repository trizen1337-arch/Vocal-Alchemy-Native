#!/usr/bin/env python3
"""Reads an app bundle and says whether Google Play would take it.

  python3 play/bundle.py app-release.aab [--json out.json]

Looks at what Play turns bundles away for, and at what would surprise a tester:
the name and number of the app, the Android versions, 64-bit code, 16 KB memory
pages, permissions nobody asked for, a debug build, and the size.
"""
import json
import struct
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ANDROID = "http://schemas.android.com/apk/res/android"
TARGET = 36  # new apps and updates since August 31, 2026
PAGE = 0x4000
DEX_LIMIT = 10 * 1024 * 1024  # from February 15, 2027 an app over this has to be shrunk

# Every permission Deivox has, and why. A new one stops the build until someone
# writes down here why, since it changes the forms in Play Console too.
PERMISSIONS = {
    "RECORD_AUDIO": "recording in the studio, and speaking to Barvis",
    "INTERNET": "feed, posting, judging, chat",
    "ACCESS_NETWORK_STATE": "waits with uploads while there is no connection",
    "FOREGROUND_SERVICE": "the three below",
    "FOREGROUND_SERVICE_MICROPHONE": "a take goes on with the app out of sight",
    "FOREGROUND_SERVICE_MEDIA_PLAYBACK": "a song from the feed plays on with the screen off",
    "FOREGROUND_SERVICE_DATA_SYNC": "an upload someone started goes on with the app out of sight",
    "WAKE_LOCK": "the phone stays awake during a take",
    "POST_NOTIFICATIONS": "news from battles, judges and chats",
    "RECEIVE_BOOT_COMPLETED": "looks for news again after a restart",
    "ACCESS_NOTIFICATION_POLICY": "quiet while recording, if someone turns it on",
    "com.android.vending.BILLING": "credits, gifts and membership through Google Play",
}


def fields(b):
    """The fields of one protobuf message as (number, value)."""
    i = 0
    def varint():
        nonlocal i
        n = shift = 0
        while True:
            c = b[i]; i += 1
            n |= (c & 127) << shift; shift += 7
            if c < 128: return n
    while i < len(b):
        tag = varint(); kind = tag & 7
        if kind == 0: yield tag >> 3, varint()
        elif kind == 1: yield tag >> 3, b[i:i + 8]; i += 8
        elif kind == 2:
            n = varint(); yield tag >> 3, b[i:i + n]; i += n
        elif kind == 5: yield tag >> 3, b[i:i + 4]; i += 4
        else: raise ValueError(f"field kind {kind}")


def first(b, n, other=None):
    return next((v for k, v in fields(b) if k == n), other)


def element(node):
    """An XmlNode of the bundle's manifest as (name, attributes, children)."""
    e = first(node, 1)
    if e is None: return None
    name, attrs, kids = "", {}, []
    for k, v in fields(e):
        if k == 3: name = v.decode()
        elif k == 4:
            space = (first(v, 1) or b"").decode()
            key = (first(v, 2) or b"").decode()
            attrs[("android:" if space == ANDROID else "") + key] = (first(v, 3) or b"").decode()
        elif k == 5:
            c = element(v)
            if c: kids.append(c)
    return name, attrs, kids


def walk(e):
    yield e
    for c in e[2]: yield from walk(c)


def page_sizes(so):
    """What each loaded part of a 64-bit native library is lined up to."""
    if so[:4] != b"\x7fELF" or so[4] != 2: return []
    off, size, count = struct.unpack_from("<Q", so, 32)[0], *struct.unpack_from("<HH", so, 54)
    return [struct.unpack_from("<Q", so, off + n * size + 48)[0] for n in range(count) if struct.unpack_from("<I", so, off + n * size)[0] == 1]


def look(path, package):
    z = zipfile.ZipFile(path)
    names = z.namelist()
    wrong, notes = [], []
    root = element(z.read("base/manifest/AndroidManifest.xml"))
    sdk = next(a for n, a, _ in root[2] if n == "uses-sdk")
    app = next(a for n, a, _ in root[2] if n == "application")
    facts = {
        "package": root[1].get("package"),
        "versionCode": int(root[1].get("android:versionCode", 0)),
        "versionName": root[1].get("android:versionName"),
        "minSdk": int(sdk.get("android:minSdkVersion", 0)),
        "targetSdk": int(sdk.get("android:targetSdkVersion", 0)),
    }
    if facts["package"] != package: wrong.append(f"the name is {facts['package']}, not {package}")
    if facts["versionCode"] < 1: wrong.append("there is no version number")
    if facts["targetSdk"] < TARGET: wrong.append(f"it is made for Android level {facts['targetSdk']}; Play asks for {TARGET}")
    for key in ("android:debuggable", "android:testOnly"):
        if app.get(key) == "true": wrong.append(f"{key} is on")

    asked = [a.get("android:name", "") for n, a, _ in root[2] if n.startswith("uses-permission")]
    own = facts["package"] + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    facts["permissions"] = sorted(p.removeprefix("android.permission.") for p in asked if p != own)
    for p in facts["permissions"]:
        if p not in PERMISSIONS: wrong.append(f"a permission nobody wrote down in play/bundle.py: {p}")
    facts["services"] = {a["android:name"]: a["android:foregroundServiceType"] for n, a, _ in walk(root) if n == "service" and "android:foregroundServiceType" in a}

    libs = [n for n in names if n.startswith("base/lib/") and n.endswith(".so")]
    facts["abis"] = sorted({n.split("/")[2] for n in libs})
    if libs and "arm64-v8a" not in facts["abis"]: wrong.append("no 64-bit code for phones")
    if "armeabi-v7a" in facts["abis"] and "arm64-v8a" not in facts["abis"]: wrong.append("32-bit code without 64-bit")
    if "x86_64" in facts["abis"]: notes.append("holds code for emulators as well")
    small = [n for n in libs if "64" in n.split("/")[2] and any(p < PAGE for p in page_sizes(z.read(n)))]
    for n in small: wrong.append(f"{n.rsplit('/', 1)[1]} doesn't fit phones with 16 KB memory pages")
    facts["pages16k"] = not small

    # Where the bundle says how phones get their libraries: optimizations(2) > uncompress_native_libraries(2) > alignment(2).
    config = z.read("BundleConfig.pb")
    un = first(first(config, 2, b""), 2, b"")
    facts["libsUncompressed"], facts["libsAlignment"] = bool(first(un, 1, 0)), {0: "4K unless said", 1: "4K", 2: "16K", 3: "64K"}.get(first(un, 2, 0), "?")
    if facts["libsUncompressed"] and first(un, 2, 0) == 1: wrong.append("the libraries are lined up to 4 KB")

    # The copy handed out by link sells over the website's page. That one may never go to Google.
    code = [z.read(n) for n in names if n.startswith("base/dex/")]
    if any(b"/v1/shop/checkout" in c for c in code): wrong.append("this is the copy with the website's shop in it; the one for Google Play is built with -PvaPlay=true")
    facts["googleBilling"] = any(b"com/android/billingclient" in c for c in code)

    dex = sum(z.getinfo(n).file_size for n in names if n.startswith("base/dex/"))
    facts["dexBytes"] = dex
    shrunk = "BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map" in names
    facts["shrunk"] = shrunk
    if dex > DEX_LIMIT and not shrunk:
        notes.append(f"{dex / 1048576:.0f} MB of code, not shrunk. From February 15, 2027 Google wants an app over 10 MB shrunk")
    facts["engineSymbols"] = any(n.startswith("BUNDLE-METADATA/com.android.tools.build.debugsymbols/") for n in names)
    packed = sum(i.compress_size for i in z.infolist() if not i.filename.startswith(("BUNDLE-METADATA", "META-INF")))
    facts["downloadAboutBytes"] = packed
    if packed > 200 * 1024 * 1024: wrong.append(f"{packed / 1048576:.0f} MB to download; Play stops at 200")
    return facts, wrong, notes


def main():
    names = dict(l.split("=", 1) for l in (HERE / "play.properties").read_text().splitlines() if "=" in l and not l.startswith("#"))
    facts, wrong, notes = look(sys.argv[1], names["package"].strip())
    print(json.dumps(facts, indent=1))
    if "--json" in sys.argv: Path(sys.argv[sys.argv.index("--json") + 1]).write_text(json.dumps(facts))
    for n in notes: print("NOTE", n)
    for w in wrong: print("WRONG", w)
    print("Google Play would turn this away" if wrong else "Fine for Google Play")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
