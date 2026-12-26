#!/usr/bin/env python3
"""The store page as it lies in play/listing, and whether Google would take it.

  python3 play/listing.py
"""
import struct
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
LIMITS = {"title": 30, "short": 80, "full": 4000}
NOTES_LIMIT = 500
# Google's own rules for store pages: no shouting, no ranks, no calls to install.
NOT_SHORT = ["download now", "install now", "try now", "play now", "best", "#1", "top", "new", "free", "sale", "million"]


def size_of(png):
    """Width, height and whether it can be see-through, from a PNG's first bytes."""
    b = png.read_bytes()[:26]
    if b[:8] != b"\x89PNG\r\n\x1a\n": raise ValueError(f"{png.name} isn't a PNG")
    w, h = struct.unpack(">II", b[16:24])
    return w, h, b[25] in (4, 6)


class Listing:
    def __init__(self, root=HERE / "listing", language="en-US"):
        self.language = language
        d = Path(root) / language
        self.words = {k: (d / f"{k}.txt").read_text().strip() for k in LIMITS}
        self.icon = d / "images/icon.png"
        self.feature = d / "images/featureGraphic.png"
        self.screens = sorted((d / "images/phoneScreenshots").glob("*.png"))

    def pictures(self):
        yield "icon", [self.icon]
        yield "featureGraphic", [self.feature]
        yield "phoneScreenshots", self.screens

    def wrong(self):
        out = []
        for k, most in LIMITS.items():
            n = len(self.words[k])
            if not n: out.append(f"{k} is empty")
            if n > most: out.append(f"{k} has {n} characters, {most} fit")
        low = f" {self.words['short'].lower()} "
        out += [f"the short text says “{w}”" for w in NOT_SHORT if f" {w} " in low.replace(".", " ").replace(",", " ")]
        if any(ord(c) > 0x2190 for c in self.words["title"] + self.words["short"]): out.append("no emoji or symbols in the title or the short text")
        if size_of(self.icon)[:2] != (512, 512): out.append("the icon has to be 512 x 512")
        if self.icon.stat().st_size > 1024 * 1024: out.append("the icon is over 1 MB")
        if size_of(self.feature) != (1024, 500, False): out.append("the wide picture has to be 1024 x 500 and not see-through")
        if not 4 <= len(self.screens) <= 8: out.append(f"{len(self.screens)} screenshots; 4 to 8 is right")
        for s in self.screens:
            w, h, clear = size_of(s)
            if clear or min(w, h) < 1080 or w * 16 != h * 9: out.append(f"{s.name} is {w} x {h}; 1080 x 1920 without see-through parts is right")
            if s.stat().st_size > 8 * 1024 * 1024: out.append(f"{s.name} is over 8 MB")
        return out


def notes_for(code, root=HERE / "notes"):
    """What testers read about version [code]: its own file, or the one for any version."""
    own, any_ = Path(root) / f"{code}.txt", Path(root) / "default.txt"
    f = own if own.exists() else any_
    text = f.read_text().strip()
    if len(text) > NOTES_LIMIT: raise ValueError(f"{f.name} has {len(text)} characters, {NOTES_LIMIT} fit")
    return text, f.name


if __name__ == "__main__":
    bad = Listing().wrong()
    for f in sorted((HERE / "notes").glob("*.txt")):
        if len(f.read_text().strip()) > NOTES_LIMIT: bad.append(f"notes/{f.name} is too long")
    for b in bad: print("WRONG", b)
    print("The store page isn't ready" if bad else "The store page is fine")
    sys.exit(1 if bad else 0)
