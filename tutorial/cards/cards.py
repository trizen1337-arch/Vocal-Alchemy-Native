"""Draws the lesson cards from the walk's pictures: one step a card, 1080 x 1920."""
import json, pathlib, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter, ImageChops
SRC, OUT = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]); OUT.mkdir(parents=True, exist_ok=True)
H = pathlib.Path(__file__).parent
W_, CARD_H = 1080, 1920
BG, PANEL, RAISED, LINE, TEXT, DIM, INK, ACC, RING = "#090C15", "#101626", "#19213A", "#222B45", "#E9EDF8", "#A9B2CE", "#0B1020", "#A496FF", "#D8FF3E"
def font(w, s):
    f = ImageFont.truetype(str(H / "onest.ttf"), s); f.set_variation_by_axes([w]); return f
data = json.loads((SRC / "marks.json").read_text()); PW, PH = data["size"]
only = json.loads((H / "crop.json").read_text()) if (H / "crop.json").exists() else {}
def wrap(d, text, f, width):
    lines, cur = [], ""
    for w in text.replace('+ ', '+\u00a0').split(' '):
        t = f"{cur} {w}".strip()
        if d.textlength(t, font=f) <= width: cur = t
        else: lines.append(cur); cur = w
    lines.append(cur)
    # no single short word alone at the end
    if len(lines) > 1 and len(lines[-1]) < 5 and len(lines[-2].split(' ')) > 2:
        a = lines[-2].split(' '); lines[-1] = f"{a.pop()} {lines[-1]}"; lines[-2] = " ".join(a)
    return lines
def rounded(size, r):
    m = Image.new("L", (size[0] * 2, size[1] * 2)); ImageDraw.Draw(m).rounded_rectangle([0, 0, size[0] * 2 - 1, size[1] * 2 - 1], r * 2, fill=255); return m.resize(size, Image.LANCZOS)
def ring(card, box, second=False, tag=None):
    """A thick bright ring with a dark edge, so it stands out on any colour."""
    k = 3; x0, y0, x1, y1 = box; pad = 40; bx = (int(x0) - pad, int(y0) - pad, int(x1) + pad, int(y1) + pad); w, h = bx[2] - bx[0], bx[3] - bx[1]
    im = Image.new("RGBA", (w * k, h * k)); d = ImageDraw.Draw(im); r = min(x1 - x0, y1 - y0) / 2; r = 44 if min(x1 - x0, y1 - y0) > 420 else min(r, 60) if (x1 - x0) > 1.45 * (y1 - y0) else r
    q = [pad * k, pad * k, (w - pad) * k, (h - pad) * k]
    for grow, wide, col in ((5, 24, (9, 12, 21, 235)), (0, 14, RING if not second else "#FFFFFF")):
        d.rounded_rectangle([q[0] - grow * k, q[1] - grow * k, q[2] + grow * k, q[3] + grow * k], (r + grow) * k, outline=col, width=wide * k)
    card.alpha_composite(im.resize((w, h), Image.LANCZOS), (max(0, bx[0]), max(0, bx[1])), (max(0, -bx[0]), max(0, -bx[1])))
def badge(card, x, y, n, col=RING, fg=INK):
    k = 3; s = 62; im = Image.new("RGBA", (s * k, s * k)); d = ImageDraw.Draw(im); d.ellipse([0, 0, s * k - 1, s * k - 1], fill=BG); d.ellipse([5 * k, 5 * k, (s - 5) * k, (s - 5) * k], fill=col)
    f = font(800, 34 * k); d.text((s * k / 2, s * k / 2), str(n), font=f, fill=fg, anchor="mm"); card.alpha_composite(im.resize((s, s), Image.LANCZOS), (int(max(4, min(W_ - s - 4, x - s / 2))), int(y - s / 2)))
def step_card(L, i, s, count, bare=False):
    """[bare] is the picture and its circle only, as the app shows it (app.py)."""
    H_ = 1430 if bare else CARD_H
    c = Image.new("RGBA", (W_, H_), BG); d = ImageDraw.Draw(c)
    y = 30
    if not bare:
        # which lesson, which step
        f = font(600, 32); t = L.get('head') or f"{L['id']}. {L['title']}"; d.text((60, 74), t, font=f, fill=ACC, anchor="lm"); 
        n = f"{i + 1} of {count}"; d.text((W_ - 60, 74), n, font=f, fill=DIM, anchor="rm")
        for k in range(count):
            w = (W_ - 120 - 12 * (count - 1)) / count; x = 60 + k * (w + 12); d.rounded_rectangle([x, 112, x + w, 120], 4, fill=ACC if k <= i else LINE)
        y = 160; f = font(800, 66)
        for l in wrap(d, s["say"], f, W_ - 120): d.text((58, y), l, font=f, fill=TEXT); y += 78
        if s.get("more"):
            y += 20; f = font(400, 38)
            for l in wrap(d, s["more"], f, W_ - 120): d.text((60, y), l, font=f, fill=DIM); y += 50
        y += 34
    if s.get('look') == 'map': return map_card(c, s, y)
    pic = Image.open(SRC / f"{s['id']}.webp").convert("RGB"); boxes = s["boxes"]
    room = H_ - y - 50; full = s.get("look") == "map"
    sw = 960; z = sw / PW
    if PH * z > room:
        show = room / z                       # as much of the screen as fits, from the end the circle is at
        top, end = min(b[1] for b in boxes), max(b[1] + b[3] for b in boxes)
        need = end - top + 60
        if need > show or full: z = room / PH if full or need > PH * .92 else max(room / (need + 10), room / PH); sw = int(PW * z); show = min(PH, room / z)
        mid = (top + end) / 2
        cut = 0 if end + 40 <= show else PH - show if top - 40 >= PH - show else max(0, min(PH - show, mid - show / 2))
    else: show, cut = PH, 0
    k = pic.width / PW; part = pic.crop((0, int(cut * k), pic.width, int(min(PH, cut + show) * k))); hh = int((min(PH, cut + show) - cut) * z); part = part.resize((sw, hh), Image.LANCZOS).convert("RGBA")
    m = rounded((sw, hh), 44)
    fade = Image.new("L", (sw, hh), 255); fd = ImageDraw.Draw(fade)
    for q in range(90):
        v = int(255 * q / 90)
        if cut > 1: fd.line([0, q, sw, q], fill=v)
        if cut + show < PH - 1: fd.line([0, hh - 1 - q, sw, hh - 1 - q], fill=v)
    m = ImageChops.multiply(m, fade); x = (W_ - sw) // 2
    edge = Image.new("RGBA", (sw, hh)); ImageDraw.Draw(edge).rounded_rectangle([1, 1, sw - 2, hh - 2], 44, outline="#33406A", width=3); part.alpha_composite(edge)
    c.paste(part, (x, y), m)
    marks = []
    for n, b in enumerate(boxes):
        g = 7; bx = [x + (b[0] - g) * z, y + (b[1] - cut - g) * z, x + (b[0] + b[2] + g) * z, y + (b[1] + b[3] - cut + g) * z]
        lim = 16; bx = [max(lim, bx[0]), max(y - 24, bx[1]), min(W_ - lim, bx[2]), min(H_ - 22, bx[3])]
        second = s.get("look") == "second" and n > 0
        ring(c, bx, second)
        if len(boxes) > 1 and s.get('look') != 'second': marks.append((bx[0] + 14, bx[1] + 8, n + 1))
    for q in marks: badge(c, *q)
    return c
def map_card(c, s, y):
    H_ = c.height
    """The five buttons, each big with what it is for, over the real bar they are in."""
    pic = Image.open(SRC / f"{s['id']}.webp").convert("RGB"); k = pic.width / PW; d = ImageDraw.Draw(c)
    names = [("Feed", "Hear new songs from everybody."), ("Studio", "Record and build your songs."), ("The big +", "Start something new."), ("Discover", "Search songs, people and beats."), ("Me", "Your own page and your songs.")]
    z = 960 / PW; bar = pic.crop((0, int(772 * k), pic.width, pic.height)).resize((960, int(96 * z)), Image.LANCZOS).convert("RGBA"); by = H_ - 60 - bar.height
    row = (by - 40 - y) / 5
    for n, ((a, b), bx) in enumerate(zip(names, s["boxes"])):
        cy = y + row * (n + .5); cx, r = bx[0] + bx[2] / 2, 31 if n == 2 else 24; mid = bx[1] + bx[3] / 2 - (0 if n == 2 else 7)
        d.rounded_rectangle([60, cy - row / 2 + 10, W_ - 60, cy + row / 2 - 10], 36, fill=PANEL)
        sz = 132; ic = pic.crop(tuple(int(v * k) for v in (cx - r, mid - r + (0 if n == 2 else -3), cx + r, mid + r + (0 if n == 2 else -3)))).resize((sz, sz), Image.LANCZOS)
        m = rounded((sz, sz), sz // 2); c.paste(ic, (92, int(cy - sz / 2)), m); ring(c, [92 - 6, cy - sz / 2 - 6, 92 + sz + 6, cy + sz / 2 + 6]); d = ImageDraw.Draw(c)
        d.text((290, cy - 28), a, font=font(800, 52), fill=TEXT, anchor="lm"); d.text((290, cy + 34), b, font=font(400, 38), fill=DIM, anchor="lm")
    # only the bar and the + on it, not what peeks out behind
    keep = Image.new("L", bar.size, 0); q = ImageDraw.Draw(keep); q.rectangle([0, int(36 * z), 960, bar.height], fill=255); q.ellipse([(206 - 30.5) * z, (823 - 772 - 30.5) * z, (206 + 30.5) * z, (823 - 772 + 30.5) * z], fill=255)
    base = Image.new("RGBA", bar.size, BG); base.paste(bar, (0, 0), keep); c.paste(base, (60, by), rounded(bar.size, 36)); return c
if __name__ == "__main__":
    pick = set(sys.argv[3:])
    for L in data["lessons"]:
        for i, s in enumerate(L["steps"]):
            if pick and s["id"] not in pick: continue
            step_card(L, i, s, len(L["steps"])).convert("RGB").save(OUT / f"{s['id']}.png")
    print("ok", sum(len(L["steps"]) for L in data["lessons"]))
