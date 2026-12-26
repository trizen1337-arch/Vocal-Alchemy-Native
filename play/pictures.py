#!/usr/bin/env python3
"""Makes the store page's pictures from the app's own screens and marks.

  python3 play/pictures.py <folder with the screens as png or webp>

The screens come from the app's screen tests over the demo town, with invented
names (play/test/town_names.py). Needs Pillow.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "play/listing/en-US/images"
FONT = ROOT / "app/src/main/res/font/onest.ttf"
INK, DIM, NIGHT = (244, 242, 250), (169, 176, 205), (9, 12, 24)

# The screen, what stands over it, and the light behind it.
SHOTS = [
    ("song-portrait", "Your studio,\nin your pocket", (160, 141, 255)),
    ("tune-portrait", "Tune your voice,\na little or all the way", (255, 112, 96)),
    ("make-a-beat-portrait", "Pick a style,\nget a whole beat", (239, 104, 175)),
    ("mix-for-me-portrait", "Mix for me,\nthen make it yours", (86, 211, 228)),
    ("drums-steps-portrait", "Drums, step by step\nor on pads", (239, 104, 175)),
    ("social-judge-song", "Judged without\nyour name on it", (240, 200, 120)),
    ("social-battle", "Same beat, two verses.\nPeople vote", (239, 90, 95)),
    ("social-home", "Hear what\nothers make", (160, 141, 255)),
]


def font(size, weight):
    f = ImageFont.truetype(str(FONT), size)
    try: f.set_variation_by_axes([weight])
    except OSError: pass
    return f


def night(size, lights):
    """The app's dark, with soft lights in it: (x, y, radius, color, strength)."""
    im = Image.new("RGB", size, NIGHT)
    for x, y, r, color, much in lights:
        mask = Image.new("L", (size[0] // 4, size[1] // 4), 0)
        ImageDraw.Draw(mask).ellipse([(x - r) // 4, (y - r) // 4, (x + r) // 4, (y + r) // 4], fill=int(255 * much))
        im.paste(Image.new("RGB", size, color), (0, 0), mask.filter(ImageFilter.GaussianBlur(r // 9)).resize(size, Image.BICUBIC))
    return im


def phone(shot, text, color, out):
    im = night((1080, 1920), [(540, 1050, 620, color, 0.30)])
    s = shot.convert("RGB")
    s = s.crop((0, 64, s.width, s.height))  # the empty strip where the phone's clock would be
    top = 372 if "\n" in text else 330
    h = 1920 - top - 56
    w = s.width * h // s.height
    s = s.resize((w, h), Image.LANCZOS)
    mask = Image.new("L", (w * 2, h * 2), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w * 2 - 1, h * 2 - 1], 88, fill=255)
    mask = mask.resize((w, h), Image.LANCZOS)
    x = (1080 - w) // 2
    edge = Image.new("L", (1080, 1920), 0)
    ImageDraw.Draw(edge).rounded_rectangle([x - 4, top - 4, x + w + 3, top + h + 3], 47, fill=90)
    im.paste(Image.new("RGB", im.size, (150, 156, 200)), (0, 0), edge)
    im.paste(s, (x, top), mask)
    d, f = ImageDraw.Draw(im), font(84, 700)
    while max(d.textlength(l, font=f) for l in text.split("\n")) > 980: f = font(f.size - 2, 700)
    lines = text.split("\n"); step = int(f.size * 1.16)
    y = (top - step * len(lines)) // 2 + 6
    for l in lines:
        d.text((540, y), l, font=f, fill=INK, anchor="ma"); y += step
    im.save(out, optimize=True)


def wide(out):
    im = night((1024, 500), [(210, 250, 330, (86, 211, 228), 0.17), (840, 470, 380, (160, 141, 255), 0.26), (900, 20, 240, (240, 200, 120), 0.08)])
    logo = Image.open(ROOT / "app/src/main/res/drawable-nodpi/deivox_lockup.png").convert("RGBA")
    logo = logo.resize((660, 660 * logo.height // logo.width), Image.LANCZOS)
    im.paste(logo, ((1024 - logo.width) // 2, 98), logo)
    ImageDraw.Draw(im).text((512, 362), "Record it. Mix it. Get heard.", font=font(42, 600), fill=INK, anchor="ma")
    im.save(out, optimize=True)


if __name__ == "__main__":
    src = Path(sys.argv[1])
    (OUT / "phoneScreenshots").mkdir(parents=True, exist_ok=True)
    Image.open(ROOT / "web/public/icons/icon-512.png").convert("RGBA").save(OUT / "icon.png", optimize=True)
    wide(OUT / "featureGraphic.png")
    for old in (OUT / "phoneScreenshots").glob("*.png"): old.unlink()
    for n, (name, text, color) in enumerate(SHOTS, 1):
        f = next((p for p in (src / f"{name}.webp", src / f"{name}.png") if p.exists()), None)
        if not f: sys.exit(f"No screen called {name} in {src}")
        phone(Image.open(f), text, color, OUT / "phoneScreenshots" / f"{n}.png")
    print("Made", n, "screenshots, the wide picture and the icon")
