"""Prints chosen screenshots into a build log as one small base64 JPEG each."""
import base64
import io
import pathlib
import sys

from PIL import Image

SHEETS = {
    "tracks": ["song-vocal-session-portrait", "song-clip-level-portrait", "song-clip-stacked-portrait", "song-recording-portrait"],
    "panels": ["io-portrait", "takes-portrait", "mastering-portrait", "song-empty-portrait"],
    "wide": ["song-clip-level-landscape", "song-recording-landscape", "song-vocal-session-landscape"],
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
