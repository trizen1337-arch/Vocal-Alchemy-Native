"""Everything out of the cards: cover, one PDF with all, a PDF for each lesson, and the page."""
import html, json, pathlib, shutil, sys
from PIL import Image, ImageDraw
import cards as K
SRC, CARDS, OUT = map(pathlib.Path, sys.argv[1:4]); L = K.data["lessons"]
if OUT.exists(): shutil.rmtree(OUT)
(OUT / "One lesson at a time").mkdir(parents=True); (OUT / "Pictures").mkdir(); PAGE = OUT.parent / "page"; shutil.rmtree(PAGE, ignore_errors=True); (PAGE / "c").mkdir(parents=True)
T, D, A = K.TEXT, K.DIM, K.ACC
# Where each set of lessons begins.
SETS = {"1": "Start here", "11": "Effects", "15": "The beat maker", "19": "Finish it"}
def cover():
    c = Image.new("RGBA", (1080, 1920), K.BG); d = ImageDraw.Draw(c)
    y = 80; d.text((58, y), "How to use Deivox", font=K.font(800, 96), fill=T); y += 132
    d.text((60, y), "Never made a song before? Start at 1.", font=K.font(400, 40), fill=D); y += 54
    d.text((60, y), "Each lesson is a few taps. Look for the circle.", font=K.font(400, 40), fill=D); y += 62
    h = (1920 - 50 - y - 72 * len(SETS)) / len(L)
    for x in L:
        if x["id"] in SETS: d.text((60, y + 44), SETS[x["id"]], font=K.font(700, 38), fill=A, anchor="lm"); y += 72
        d.rounded_rectangle([60, y + 3, 1020, y + h - 3], 22, fill=K.PANEL); m = y + h / 2
        d.ellipse([82, m - 26, 134, m + 26], fill=K.RING); d.text((108, m), x["id"], font=K.font(800, 30), fill=K.INK, anchor="mm")
        d.text((162, m), x["title"], font=K.font(600, 36), fill=T, anchor="lm"); d.text((992, m), f"{len(x['steps'])} steps", font=K.font(400, 28), fill=D, anchor="rm"); y += h
    return c.convert("RGB")
cov = cover(); cov.save(CARDS / "0-0.png")
allp = [cov]
def pdf(path, pics, title): pics[0].save(path, "PDF", save_all=True, append_images=pics[1:], resolution=200, quality=88, title=title, author="Deivox")
for x in L:
    pics = [Image.open(CARDS / f"{s['id']}.png").convert("RGB") for s in x["steps"]]; allp += pics
    pdf(OUT / "One lesson at a time" / f"{x['id']} {x['title'].strip('?')}.pdf", pics, f"Deivox: {x['title']}")
    for n, p in enumerate(pics, 1): p.save(OUT / "Pictures" / f"{x['id']}.{n} {x['title'].strip('?')}.jpg", quality=88); p.save(PAGE / "c" / f"{x['id']}-{n}.webp", quality=82, method=6)
pdf(OUT / "Deivox for beginners.pdf", allp, "How to use Deivox")
e = html.escape
sec = "".join(f'''<section id="lesson-{x['id']}" class="{'alt' if n % 2 else ''}"><div class="head"><b class="n">{x['id']}</b><div><h2>{e(x['title'])}</h2><p>{e(x['about'])}</p></div><nav aria-label="Move through lesson {x['id']}"><button type="button" data-go="-1" aria-label="Previous step">‹</button><button type="button" data-go="1" aria-label="Next step">›</button></nav></div>
<ol tabindex="0" aria-label="Steps of lesson {x['id']}">{''.join(f"""<li><img src="c/{x['id']}-{i}.webp" width="1080" height="1920" {'loading="lazy" ' if n or i > 2 else ''}alt="Step {i}. {e(s['say'])} {e(s.get('more') or '')}"></li>""" for i, s in enumerate(x['steps'], 1))}</ol></section>''' for n, x in enumerate(L))
toc = "".join((f'<li class="set">{SETS[x["id"]]}</li>' if x["id"] in SETS else "") + f'<li><a href="#lesson-{x["id"]}"><b>{x["id"]}</b><span>{e(x["title"])}</span></a></li>' for x in L)
import base64
font = base64.b64encode((K.H / "onest.woff2").read_bytes()).decode()
(PAGE / "index.html").write_text(f'''<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>How to use Deivox</title>
<meta name="claude:search" content="A beginner's picture guide to Deivox, a music studio and community for every genre. Twenty short swipeable lessons with real screenshots and bright circles on what to tap: get in, make a first song, make a voice sound good, post it, find songs, judge songs, build beats, drums and melodies, use and choose effects, cut up a recording, master a song, and a guide for people coming from BandLab. Dark, with lime circles.">
<style>
@font-face{{font-family:Onest;src:url(data:font/woff2;base64,{font}) format("woff2");font-weight:100 900}}
:root{{color-scheme:dark;--bg:#090C15;--panel:#101626;--up:#263052;--ink:#E9EDF8;--dim:#A9B2CE;--ring:#D8FF3E;--violet:#A496FF}}
*{{box-sizing:border-box;min-width:0}}html{{scroll-behavior:smooth}}
body{{margin:0;background:var(--bg);color:var(--ink);font:17px/1.5 Onest,system-ui,sans-serif;overflow-x:clip}}
header,.head{{max-width:1240px;margin:auto;padding-inline:20px}}
header{{display:grid;gap:28px 56px;padding-block:44px 48px}}
h1{{font-size:clamp(40px,9vw,64px);line-height:1.05;margin:0 0 14px;font-weight:800;letter-spacing:-.01em}}
header p{{margin:0;color:var(--dim);max-width:34ch;font-size:18px}}
.toc{{list-style:none;margin:0;padding:0;display:grid;gap:8px;align-content:start}}
.toc a{{display:flex;align-items:center;gap:14px;min-height:54px;padding:8px 14px;border-radius:16px;background:var(--panel);color:inherit;text-decoration:none;font-weight:600}}
.toc .set{{grid-column:1/-1;color:var(--violet);font-weight:700;padding:10px 4px 0}}
.toc a:hover{{background:var(--up)}}
.toc b,.n{{flex:none;display:grid;place-items:center;width:36px;height:36px;border-radius:50%;background:var(--ring);color:#0B1020;font-weight:800}}
section{{padding-block:36px 40px}}.alt{{background:var(--panel)}}
.head{{display:flex;align-items:center;gap:16px;margin-bottom:20px}}.head>div{{flex:1}}
.n{{width:52px;height:52px;font-size:24px}}
h2{{margin:0;font-size:clamp(24px,5.5vw,34px);line-height:1.1;font-weight:800}}.head p{{margin:6px 0 0;color:var(--dim)}}
nav{{display:none;gap:8px}}
button{{width:48px;height:48px;border:0;border-radius:50%;background:var(--up);color:var(--ink);font:600 26px/1 Onest,sans-serif;cursor:pointer}}
button:hover{{background:var(--violet);color:#0B1020}}
ol{{list-style:none;margin:0;display:flex;gap:14px;overflow-x:auto;scroll-snap-type:x mandatory;padding:4px max(20px,calc((100vw - 1240px)/2 + 20px)) 14px;scroll-padding-inline:max(20px,calc((100vw - 1240px)/2 + 20px));scrollbar-color:var(--up) transparent}}
ol li{{flex:none;width:min(84vw,340px);scroll-snap-align:start}}
img{{display:block;width:100%;height:auto;border-radius:26px;outline:1px solid #33406A;outline-offset:-1px;background:var(--bg)}}
:focus-visible{{outline:3px solid var(--ring);outline-offset:3px}}
@media(min-width:800px){{header{{grid-template-columns:1fr 1.15fr;align-items:center;padding-block:64px}}.toc{{grid-template-columns:1fr 1fr}}nav{{display:flex}}}}
@media(prefers-reduced-motion:reduce){{html{{scroll-behavior:auto}}}}
</style></head><body>
<header><div><h1>How to use Deivox</h1><p>Never made a song before? Start at lesson 1. Each lesson is a few taps. Swipe through the pictures and look for the circle.</p></div><ul class="toc">{toc}</ul></header>
<main>{sec}</main>
<script>{{
const calm = matchMedia('(prefers-reduced-motion:reduce)').matches ? 'auto' : 'smooth';
const go = (row, n) => row.scrollBy({{ left: n * (row.firstElementChild.offsetWidth + 14), behavior: calm }});
for (const s of document.querySelectorAll('section')) {{
  const row = s.querySelector('ol');
  for (const b of s.querySelectorAll('button')) b.addEventListener('click', () => go(row, +b.dataset.go));
  row.addEventListener('keydown', (e) => {{ if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {{ e.preventDefault(); go(row, e.key === 'ArrowRight' ? 1 : -1); }} }});
}}
}}</script>
</body></html>''')
print("packed", len(allp), "cards")
