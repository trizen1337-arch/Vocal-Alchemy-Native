"""Prints chosen screens into the log, small enough for it: `PIC name base64`."""
import base64, io, pathlib, sys
from PIL import Image
SHOTS = ["song-vocal-session-portrait", "song-portrait", "song-recording-portrait", "takes-portrait", "make-a-beat-portrait", "drums-steps-portrait", "drums-pads-portrait", "keys-play-portrait",
         "rack-portrait", "tune-portrait", "mix-for-me-portrait", "mastering-portrait", "say-made-portrait", "rack-picker-portrait", "barvis-answer", "social-home", "social-home-battle", "social-judge", "social-judge-song",
         "social-judge-done", "social-feedback", "social-battle", "social-crew", "social-charts", "social-beatday", "social-me", "social-discover", "social-someone", "social-plus", "lyrics-portrait", "mix-portrait"]
root = pathlib.Path(sys.argv[1])
for n in SHOTS:
    f = root / f"{n}.png"
    if not f.exists(): print("MISSING", n); continue
    i = Image.open(f).convert("RGB"); b = io.BytesIO(); i.save(b, "WEBP", quality=92, method=6)
    t = base64.b64encode(b.getvalue()).decode()
    print("SIZE", n, i.size)
    for k in range(0, len(t), 4000): print(f"PIC {n} {t[k:k + 4000]}")
