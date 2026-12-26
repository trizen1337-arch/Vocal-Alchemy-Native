"""Prints pictures into the log, whole, as base64 WebP, and the marks beside them."""
import base64, io, pathlib, sys
from PIL import Image
d = pathlib.Path(sys.argv[1])
for p in sorted(d.glob("*.png"), key=lambda p: p.stat().st_mtime):
    b = io.BytesIO(); Image.open(p).convert("RGB").save(b, "WEBP", quality=88, method=6)
    t = base64.b64encode(b.getvalue()).decode()
    for k in range(0, len(t), 4000): print(f"PIC {p.stem} {t[k:k+4000]}")
if (d / "marks.json").exists(): print("MARKS", (d / "marks.json").read_text())
