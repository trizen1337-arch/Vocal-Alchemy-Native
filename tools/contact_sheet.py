"""Prints chosen screenshots into a build log as one small base64 JPEG each."""
import base64
import io
import pathlib
import sys

from PIL import Image

SHEETS = {
    "tracks": ["song-vocal-session-portrait", "song-portrait", "song-selected-portrait", "song-recording-portrait"],
    "adding": ["song-vocal-session-portrait", "song-add-portrait", "song-track-menu-portrait", "song-stems-portrait"],
    "tools": ["song-clip-menu-portrait", "song-clip-level-portrait", "song-clip-pitch-portrait", "song-clip-takes-portrait"],
    "more": ["song-crowded-portrait", "song-zoomed-in-portrait", "song-pattern-selected-portrait", "song-clip-fade-portrait"],
    "waves": ["song-quiet-take-portrait", "song-portrait", "song-zoomed-in-portrait", "takes-portrait"],
    "racks": ["rack-portrait", "compressor-portrait", "tune-portrait", "tune-keys-portrait", "sung-open-portrait"],
    "his": ["rack-picker-portrait", "south-wicked-portrait", "opto-portrait", "slow-pan-portrait", "echo-in-notes-portrait"],
    "small": ["small-rack-portrait", "small-compressor-portrait", "small-tune-portrait", "small-track-portrait"],
    "sheet": ["inspector-portrait", "inspector-master-portrait", "inspector-fx-empty-portrait", "sheet-tall-portrait", "graphic-eq-portrait"],
    "fx": ["inspector-fx-picker-portrait", "effects-kind-portrait", "effects-search-portrait", "picture-eq-portrait", "one-knob-portrait", "harmony-portrait", "amp-portrait", "gater-portrait"],
    "master": ["mastering-portrait", "mastering-eq-portrait", "mix-mastered-portrait", "mastering-landscape"],
    "styles": ["tune-portrait", "tune-style-portrait", "tune-style-knobs-portrait"],
    "mixparts": ["mix-for-me-stems-portrait", "mix-for-me-words-portrait", "mix-for-me-parts-portrait"],
    "mixforme": ["mix-for-me-portrait", "mix-for-me-more-portrait", "mix-for-me-role-portrait", "mix-portrait", "mix-for-me-landscape"],
    "brand": ["projects-empty-portrait", "projects-portrait", "options-portrait", "fault-card"],
    "keys": ["keys-play-portrait", "keys-notes-portrait", "sounds-portrait", "song-instrument-portrait"],
    "keysmore": ["keys-recording-portrait", "keys-held-portrait", "keys-missing-sound-portrait", "keys-nothing-yet-portrait"],
    "keyswide": ["keys-play-landscape", "keys-notes-landscape"],
    "panels": ["setup-portrait", "lyrics-portrait", "mix-portrait", "beats-portrait"],
    "barvis": ["barvis-menu", "barvis-song", "barvis-answer", "barvis-which", "barvis-next", "barvis-miss", "barvis-listening", "barvis-say"],
    "quiet": ["quiet-ask", "quiet-remind", "quiet-cut-off", "quiet-settings", "quiet-found", "quiet-timing"],
    "chop": ["chop-phrases", "chop-silence", "chop-hits", "chop-beat", "chop-applied", "chop-even-out", "chop-takes"],
    "pads": ["chop-pads-new", "chop-pads-done", "chop-pads-replace", "chop-pads-pieces"],
    "measure": ["measure-before-1", "measure-after-1", "measure-before-2", "measure-after-2"],
    "hush": [f"hush-{n}" for n in range(1, 8)],
    "socialbarvis": ["social-plus-barvis", "social-barvis", "social-barvis-next"],
    "sociallistened": ["social-listened-card", "social-listened", "social-listened-how", "social-listened-said", "social-listened-full", "social-listened-offer"],
    "socialkinds": ["social-kinds-own", "social-kinds", "social-styles", "social-style"],
    "say": ["say-empty-portrait", "say-numbers-portrait", "say-made-portrait", "say-mood-portrait", "inspector-fx-empty-portrait", "rack-picker-portrait"],
    "makebeat": ["make-a-beat-portrait", "make-a-beat-variation-portrait", "make-a-beat-drill-portrait", "projects-portrait", "projects-empty-portrait", "social-plus"],
    "makebeatwide": ["make-a-beat-landscape", "projects-landscape"],
    "drums": ["drums-steps-portrait", "drums-pads-portrait", "drums-playing-in-portrait", "drums-keep-it-portrait", "sounds-kinds-portrait", "drums-sound-portrait", "kits-portrait", "pad-sounds-portrait"],
    "drumssmall": ["drums-pads-small", "drums-sound-small"],
    "drumswide": ["drums-landscape", "drums-sound-landscape", "beats-landscape"],
    "beats": ["beats-portrait", "beats-pads-portrait", "beats-kit-portrait", "beats-eight-pads-portrait", "beats-empty-kit-portrait"],
    "mix": ["mix-portrait", "mix-mastered-portrait", "mix-crowded-portrait", "mix-landscape"],
    "social": ["social-home", "social-home-battle", "social-home-photo", "social-news", "social-plus"],
    "socialsong": ["social-my-song", "social-comments", "social-feat-song", "social-stats", "social-hot"],
    "socialstats": ["social-mystats", "social-mystats-2", "social-mystats-3", "social-mystats-4", "social-stats", "first-mystats"],
    "socialtogether": ["social-collabs", "social-together", "social-together-words", "social-together-asked", "social-together-open", "social-together-new"],
    "socialcypher": ["social-cypher", "social-cypher-asked", "social-cypher-new"],
    "socialbattle": ["social-battle", "social-battle-voted", "social-battle-called", "social-get-verse", "social-battle-start"],
    "socialbattles": ["social-battles", "social-battle-over", "social-beats", "social-beat", "social-beatday"],
    "socialblind": ["social-battle-blind", "social-battle-send", "make-a-beat-share-portrait"],
    "socialtop": ["social-charts", "social-charts-battles", "social-charts-crews", "social-contests", "social-contest"],
    "socialjudge": ["social-judge", "social-judge-song", "social-judge-done", "social-judge-nothing", "social-feedback", "social-career"],
    "socialfind": ["social-discover", "social-discover-more", "social-search", "social-playlist", "social-share"],
    "socialpeople": ["social-me", "social-me-mixes", "social-someone", "social-edit", "social-crews"],
    "socialcrew": ["social-crew", "social-crew-members", "social-crew-chat", "social-public", "social-dm"],
    "socialtalk": ["social-chats", "social-activity", "social-invites", "social-collab", "social-offline"],
    "socialtags": ["social-asked", "social-collaborators-pick", "social-collaborators", "social-post", "social-home"],
    "socialmake": ["social-post-pick", "social-post", "social-post-change", "social-post-changed", "social-uploads", "social-settings", "social-security", "social-team"],
    "socialhelp": ["social-settings-help", "social-problem", "social-problem-sent", "social-problem-crash", "social-problem-out", "social-newer"],
    "socialcredits": ["social-credits", "social-license", "social-problems", "social-release", "social-join-links"],
    "sociallessons": ["social-lessons-first-screen", "social-lessons-under-the-songs", "social-lessons-list", "social-lessons-step", "social-lessons-last-step", "social-lessons-list-done"],
    "socialyoung": ["social-young-feed", "social-young-plus", "social-young-safe", "social-young-me", "social-young-account"],
    "socialyoungchat": ["social-young-before", "social-young-chat", "social-young-report", "social-young-reported", "social-lessons-young", "social-young-stuck"],
    "sociallessonsweb": [f"social-web-lessons-{n}-{e}" for e in ("chromium", "webkit") for n in ("list", "step", "last", "list-done")],
    "sociallessonsdesk": ["social-web-lessons-desk-chromium"],
    "socialshop": ["social-shop", "social-shop-closed", "social-buy", "social-gift", "social-hot-theirs", "social-fits"],
    "socialreviews": ["social-get-feedback", "social-team-review", "social-review-queue", "social-review-write"],
    "socialrescue": ["rescue-offer", "rescue-old-app", "rescue-old-done", "rescue-done"],
    "move": ["move-1-offer", "move-2-folder", "move-3-here", "move-4-south-wicked", "move-4-everything-in-it", "move-lost"],
    "socialmember": ["social-membership", "social-membership-earn", "social-member", "social-hot", "social-hot-member"],
    "socialmembers": ["social-member-page", "social-give-membership", "social-career", "social-contest", "social-settings"],
    "socialradio": ["social-radio", "social-radio-on", "social-radio-2", "social-radio-3", "social-discover"],
    "socialradiowide": ["radio-desk", "radio-desk-on"],
    "socialradiosizes": ["radio-small", "radio-small-on", "radio-tablet", "radio-tablet-on"],
    "socialhear": ["social-radio-picks", "social-judges", "social-judges-on", "social-station", "social-station-word", "social-playing"],
    "sociallistener": ["social-join", "social-listener-settings", "social-listener-listen", "social-listener-discover", "social-listener-plus"],
    "socialhear2": ["social-explore", "social-word", "social-liked", "social-history", "social-listening"],
    "socialhear3": ["social-music", "social-beats-like", "social-tags", "social-tags-all", "social-tags-more"],
    "socialteam": ["social-team", "social-team-more", "social-team-mod", "social-money", "social-helpers"],
    "socialtitles": ["social-titles-feed", "social-titles-page", "social-titles-year", "social-titles", "social-titles-new"],
    "socialtitles2": ["social-titles-2", "social-titles-week", "social-titles-give"],
    "socialtools": ["social-tools-song", "social-tools-why", "social-tools-mod", "social-tools-mod-more", "social-team-playlists"],
    "socialroles": ["social-helpers", "social-helpers-curators", "social-helper", "social-helper-stacked"],
    "socialtools2": ["social-tools-person", "social-tools-role", "social-reports", "social-team-log", "social-told"],
    "socialquiet": ["social-quiet-none", "social-quiet-new", "social-quiet-page", "social-quiet-song", "social-quiet-people", "social-report-safety"],
    "socialquietweb": ["family-page-chromium", "family-new-song-chromium", "family-link-chromium", "family-link-song-chromium", "family-link-report-chromium"],
    "socialquietdesk": ["family-desk-off-chromium", "family-desk-case-chromium", "family-reason-chromium", "family-link-song-webkit"],
    "socialin": ["social-frame-studio", "social-join-ways", "social-join", "social-join-handle", "social-recovery", "social-recovery-mail", "social-mail-full", "social-stuck"],
    "socialfirst": ["first-home", "first-discover", "first-me", "first-judge", "first-judge-nothing", "first-news"],
    "socialfirstmore": ["first-charts", "first-battles", "first-beats", "first-beatday", "first-contests", "first-activity"],
    "socialfirstlast": ["first-chats", "first-room", "first-crews", "first-career", "first-post", "first-team", "first-code"],
    "phone": ["phone-1", "phone-2", "phone-3", "phone-4"],
    "phonebattle": ["phone-5", "phone-6", "phone-7", "phone-8", "phone-9"],
    "phoneaway": ["phone-10"],
    "crash": ["crash-1", "crash-2", "crash-3", "crash-4"],
    "join": ["rescue-offer", "rescue-working", "rescue-done", "export-choice"],
    "project": ["project-share-row", "project-new-song-menu", "project-file-asking", "project-file-making"],
    "projectmore": ["project-file-made", "project-file-offered", "project-file-opened", "project-file-failed"],
    "wide": ["song-landscape", "rack-landscape", "song-selected-landscape", "effects-browser-landscape"],
}
root = pathlib.Path(sys.argv[1])
only = sys.argv[2] if len(sys.argv) > 2 else ""
for name, shots in SHEETS.items():
    if not name.startswith(only):
        continue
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
