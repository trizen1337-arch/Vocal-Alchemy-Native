"""The lessons as the app shows them: a small picture a step, with its circle, and the words beside it.
   python3 app.py <pictures> <app/src/main/assets/lessons> [on]
The words are drawn by the app itself, so they grow with the phone's letters and can be read out."""
import json, pathlib, sys
SRC, OUT = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
sys.argv = [sys.argv[0], str(SRC), "/tmp/lesson-cards", *sys.argv[3:]]
import cards
from PIL import Image
GROUPS = [("Start here", range(1, 11)), ("Effects", range(11, 15)), ("The beat maker", range(15, 19)), ("Finish it", range(19, 99))]
WIDE = 720
OUT.mkdir(parents=True, exist_ok=True)
for old in OUT.glob("*.webp"): old.unlink()
by = {int(l["id"]): l for l in cards.data["lessons"]}
groups, size = [], 0
for title, ids in GROUPS:
    lessons = []
    for i in ids:
        if i not in by: continue
        L = by[i]; steps = []
        for s in L["steps"]:
            card = cards.step_card(L, 0, s, len(L["steps"]), bare=True).convert("RGB")
            name = f"{s['id']}.webp"; card.resize((WIDE, round(card.height * WIDE / card.width)), Image.LANCZOS).save(OUT / name, "WEBP", quality=72, method=6)
            size += (OUT / name).stat().st_size
            steps.append({"say": s["say"], **({"more": s["more"]} if s.get("more") else {}), "picture": name})
        lessons.append({"id": L["id"], "title": L["title"], "about": L["about"], "steps": steps})
    if lessons: groups.append({"title": title, "lessons": lessons})
(OUT / "lessons.json").write_text(json.dumps({"on": "on" in sys.argv[3:], "groups": groups}, ensure_ascii=False, indent=1) + "\n")
print(sum(len(l["steps"]) for g in groups for l in g["lessons"]), "pictures,", round(size / 1e6, 2), "MB")
