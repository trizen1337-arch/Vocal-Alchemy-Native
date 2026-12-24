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
    "racks": ["rack-portrait", "compressor-portrait", "tune-portrait", "beat-found-portrait", "sung-open-portrait"],
    "his": ["rack-picker-portrait", "south-wicked-portrait", "slow-pan-portrait", "echo-in-notes-portrait"],
    "fx": ["inspector-fx-picker-portrait", "effects-kind-portrait", "effects-search-portrait", "picture-eq-portrait", "harmony-portrait", "amp-gater-portrait"],
    "master": ["mastering-portrait", "mastering-eq-portrait", "mix-mastered-portrait", "mastering-landscape"],
    "brand": ["projects-empty-portrait", "projects-portrait", "options-portrait"],
    "keys": ["keys-play-portrait", "keys-notes-portrait", "sounds-portrait", "song-instrument-portrait"],
    "keysmore": ["keys-recording-portrait", "keys-held-portrait", "keys-missing-sound-portrait", "keys-nothing-yet-portrait"],
    "keyswide": ["keys-play-landscape", "keys-notes-landscape"],
    "panels": ["setup-portrait", "lyrics-portrait", "mix-portrait", "beats-portrait"],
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
