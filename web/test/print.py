"""Prints the studio's pictures into a build log, four to a sheet, as small base64 JPEGs."""
import base64
import io
import pathlib
import sys

from PIL import Image

shots = sorted(pathlib.Path(sys.argv[1]).glob("web-*.png"), key=lambda p: p.stat().st_mtime)
tall = [p for p in shots if (i := Image.open(p)).height >= i.width]
wide = [p for p in shots if p not in tall]
for kind, some, each, w in (("tall", tall, 4, 400), ("wide", wide, 2, 900)):
    for n in range(0, len(some), each):
        images = [Image.open(p).convert("RGB") for p in some[n:n + each]]
        images = [i.resize((w, i.height * w // i.width)) for i in images]
        sheet = Image.new("RGB", (w * len(images), max(i.height for i in images)))
        for k, i in enumerate(images):
            sheet.paste(i, (k * w, 0))
        out = io.BytesIO()
        sheet.save(out, "JPEG", quality=72)
        text = base64.b64encode(out.getvalue()).decode()
        print("SHEETHOLDS", kind + str(n // each), " ".join(p.stem for p in some[n:n + each]))
        for k in range(0, len(text), 4000):
            print(f"SHEET web-{kind}{n // each} {text[k:k + 4000]}")
