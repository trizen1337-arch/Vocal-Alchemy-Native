"""Verify that the APK holds the launcher icon as pictures, in five densities:
the whole icon, the foreground and the themed one.

  verify_launcher_icon.py <apk> <what `aapt2 dump resources` said of it>

The release build shortens the names of its files, so the icon is followed
through the app's own table instead of being looked for by name."""
import re
import sys
import zipfile

icons, inside = [], False
for line in open(sys.argv[2], encoding="utf-8", errors="replace"):
    if " resource 0x" in f" {line}":
        inside = bool(re.search(r"(mipmap|drawable)/\w*(ic_deivox|deivox_foreground|deivox_monochrome)", line))
    elif inside and (m := re.search(r"\bres/\S+\.png\b", line)):
        icons.append(m[0])
assert len(icons) >= 15, icons
with zipfile.ZipFile(sys.argv[1]) as apk:
    for name in icons:
        data = apk.read(name)
        assert data.startswith(b"\x89PNG\r\n\x1a\n"), name
        width, height = (int.from_bytes(data[a:a + 4], "big") for a in (16, 20))
        assert width == height and width >= 48, (name, width, height)
        print("Verified launcher bitmap:", name, width, height)
