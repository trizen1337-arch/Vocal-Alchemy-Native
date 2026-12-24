"""Prints chosen screenshots into a build log as one small base64 JPEG each."""
import base64
import io
import pathlib
import sys

from PIL import Image

SHEETS = {
    "tracks": ["song-vocal-session-portrait", "song-portrait", "song-selected-portrait", "song-recording-portrait"],
    "tools": ["song-clip-menu-portrait", "song-clip-level-portrait", "song-clip-pitch-portrait", "song-clip-takes-portrait"],
    "more": ["song-crowded-portrait", "song-zoomed-in-portrait", "song-pattern-selected-portrait", "song-clip-fade-portrait"],
    "waves": ["song-quiet-take-portrait", "song-portrait", "song-zoomed-in-portrait", "takes-portrait"],
    "racks": ["rack-portrait", "compressor-portrait", "tune-portrait", "tune-keys-portrait", "sung-open-portrait"],
    "his": ["rack-picker-portrait", "south-wicked-portrait", "opto-portrait", "slow-pan-portrait", "echo-in-notes-portrait"],
    "small": ["small-rack-portrait", "small-compressor-portrait", "small-tune-portrait", "small-track-portrait"],
    "sheet": ["inspector-portrait", "inspector-master-portrait", "inspector-fx-empty-portrait", "sheet-tall-portrait", "graphic-eq-portrait"],
    "fx": ["inspector-fx-picker-portrait", "effects-kind-portrait", "effects-search-portrait", "picture-eq-portrait", "one-knob-portrait", "harmony-portrait", "amp-portrait", "gater-portrait"],
    "master": ["mastering-portrait", "mastering-eq-portrait", "mix-mastered-portrait", "mastering-landscape"],
    "brand": ["projects-empty-portrait", "projects-portrait", "options-portrait"],
    "keys": ["keys-play-portrait", "keys-notes-portrait", "sounds-portrait", "song-instrument-portrait"],
    "keysmore": ["keys-recording-portrait", "keys-held-portrait", "keys-missing-sound-portrait", "keys-nothing-yet-portrait"],
    "keyswide": ["keys-play-landscape", "keys-notes-landscape"],
    "panels": ["setup-portrait", "lyrics-portrait", "mix-portrait", "beats-portrait"],
    "drums": ["drums-steps-portrait", "drums-pads-portrait", "drums-recording-portrait", "drums-sound-portrait", "kits-portrait", "pad-sounds-portrait"],
    "drumssmall": ["drums-pads-small", "drums-sound-small"],
    "drumswide": ["drums-landscape", "drums-sound-landscape", "beats-landscape"],
    "beats": ["beats-portrait", "beats-pads-portrait", "beats-kit-portrait", "beats-eight-pads-portrait", "beats-empty-kit-portrait"],
    "mix": ["mix-portrait", "mix-mastered-portrait", "mix-crowded-portrait", "mix-landscape"],
    "social": ["social-home", "social-my-song", "social-song", "social-me", "social-someone"],
    "socialtalk": ["social-judge", "social-judge-song", "social-chats", "social-room", "social-post"],
    "socialmore": ["social-crew", "social-crews", "social-contest", "social-collab", "social-settings", "social-store"],
    "join": ["social-frame-studio", "social-join", "rescue-offer", "rescue-working", "rescue-done", "export-choice"],
    "wide": ["song-landscape", "rack-landscape", "song-selected-landscape", "effects-browser-landscape"],
}
root = pathlib.Path(sys.argv[1])
for name, shots in SHEETS.items():
    images = [Image.open(root / f"{s}.png").convert("RGB") for s in shots if (root / f"{s}.png").exists()]
    if not images:
        continue
    tall = images[0].height > images[0].width
    w = 400 if tall else 900
    images = [i.resize((w, i.height * w // i.width)) for i in images]
    size = (w * len(images), images[0].height) if tall else (w, sum(i.height for i in images))
    sheet = Image.new("RGB", size)
    for n, i in enumerate(images):
        sheet.paste(i, (n * w, 0) if tall else (0, n * i.height))
    out = io.BytesIO()
    sheet.save(out, "JPEG", quality=70)
    text = base64.b64encode(out.getvalue()).decode()
    for k in range(0, len(text), 4000):
        print(f"SHEET {name} {text[k:k + 4000]}")

# Every effect's card on one page, in columns.
cards = [Image.open(p).convert("RGB") for p in sorted(root.glob("card-*.png"))]
if cards:
    w = 330
    cards = [i.resize((w, i.height * w // i.width)) for i in cards]
    for part in range(0, len(cards), 24):
        columns = [[] for _ in range(6)]
        for i in cards[part:part + 24]:
            min(columns, key=lambda c: sum(x.height + 10 for x in c)).append(i)
        sheet = Image.new("RGB", (6 * (w + 10), max(sum(x.height + 10 for x in c) for c in columns)))
        for n, c in enumerate(columns):
            y = 0
            for i in c:
                sheet.paste(i, (n * (w + 10), y))
                y += i.height + 10
        out = io.BytesIO()
        sheet.save(out, "JPEG", quality=70)
        text = base64.b64encode(out.getvalue()).decode()
        for k in range(0, len(text), 4000):
            print(f"SHEET cards{part // 24} {text[k:k + 4000]}")
