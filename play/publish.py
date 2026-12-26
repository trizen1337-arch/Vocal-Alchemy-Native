#!/usr/bin/env python3
"""Sends a signed bundle to one of Google Play's testing tracks.

  PLAY_TOKEN=... python3 play/publish.py --bundle deivox.aab --facts facts.json --track closed

Everything goes into one "edit" at Google, which is a sheet of changes nobody
sees until the very last call. If anything goes wrong before that, the sheet is
thrown away and nothing has changed. Production isn't a choice here at all.

The first time, Google lets a program only leave a draft: the last press is in
Play Console. This finds that out by itself and says so.
"""
import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from listing import HERE, Listing, notes_for  # noqa: E402

GOOGLE = "https://androidpublisher.googleapis.com"
TRACKS = {"internal": ("internal", "qa"), "closed": ("alpha",), "open": ("beta",)}


class Refused(Exception):
    def __init__(self, status, text):
        super().__init__(f"{status}: {text}")
        self.status, self.text = status, text


class Play:
    def __init__(self, package, token, base=GOOGLE):
        self.at, self.up = f"{base}/androidpublisher/v3/applications/{package}/edits", f"{base}/upload/androidpublisher/v3/applications/{package}/edits"
        self.token = token

    def call(self, method, path, body=None, file=None, kind="application/json", upload=False):
        data, headers = None, {"authorization": f"Bearer {self.token}"}
        if file is not None:
            data = open(file, "rb"); headers |= {"content-type": kind, "content-length": str(Path(file).stat().st_size)}
        elif body is not None:
            data = json.dumps(body).encode(); headers["content-type"] = "application/json"
        elif method in ("POST", "PUT"):
            data = b""
        r = urllib.request.Request((self.up if upload else self.at) + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(r, timeout=600) as x:
                t = x.read()
                return json.loads(t) if t else {}
        except urllib.error.HTTPError as e:
            t = e.read().decode("utf8", "replace")
            try: t = json.loads(t)["error"]["message"]
            except (ValueError, KeyError, TypeError): t = t[:400]
            raise Refused(e.code, t) from None
        finally:
            if file is not None: data.close()


def plain(e):
    """What to do about what Google said, in words."""
    t = e.text.lower()
    if e.status == 404 or "package not found" in t:
        return "Google doesn't know this app yet, or wants its first bundle by hand. Is the app made in Play Console, under exactly this package name? If it is: take the bundle from this run (“deivox-play-bundle”) and upload it once in Play Console. After that this works."
    if e.status in (401, 403):
        return "Google knows the app but doesn't let this workflow in. In Play Console, Users and permissions: is the service account invited, with “Release apps to testing tracks” and “Manage store presence” for Deivox? A new invite can take a day."
    if "already been used" in t or "version code" in t: return "That number was used before. The app needs a higher versionCode in app/build.gradle.kts."
    if "in review" in t or "in_review" in t: return "Google is still looking at the last one. Wait until that is through, then start this again."
    if "signed" in t or "certificate" in t: return "The bundle isn't signed with the upload key Google knows. The first bundle ever uploaded decides which one that is."
    return "Nothing was changed at Google."


def send(play, facts, bundle, track, listing=None, notes="", language="en-US", say=print):
    """Returns 'live' (testers get it), 'draft' (a press in Play Console is left) or 'review' (sending it for review is left)."""
    code, name = facts["versionCode"], f"{facts['versionName']} ({facts['versionCode']})"
    edit = play.call("POST", "")["id"]
    try:
        there = {t["track"]: t for t in play.call("GET", f"/{edit}/tracks").get("tracks", [])}
        real = next((t for t in TRACKS[track] if t in there), TRACKS[track][0])
        used = {b["versionCode"] for b in play.call("GET", f"/{edit}/bundles").get("bundles", [])}
        used |= {int(c) for t in there.values() for r in t.get("releases", []) for c in r.get("versionCodes", [])}
        if code in used:
            say(f"Version {code} is at Google already, so it isn't uploaded again. It goes to the {track} test as it is there.")
        elif used and code < max(used):
            raise SystemExit(f"Google has version {max(used)}, and this is {code}. A new one needs a higher versionCode in app/build.gradle.kts.")
        else:
            got = play.call("POST", f"/{edit}/bundles?uploadType=media", file=bundle, kind="application/octet-stream", upload=True)
            if got["versionCode"] != code: raise SystemExit(f"Google read version {got['versionCode']}, not {code}")
            say(f"Uploaded version {code}")
        if listing:
            w = listing.words
            play.call("PUT", f"/{edit}/listings/{language}", {"language": language, "title": w["title"], "shortDescription": w["short"], "fullDescription": w["full"]})
            for kind, files in listing.pictures():
                play.call("DELETE", f"/{edit}/listings/{language}/{kind}")
                for f in files: play.call("POST", f"/{edit}/listings/{language}/{kind}?uploadType=media", file=f, kind="image/png", upload=True)
            say("The store page's words and pictures are in")

        def put(status):
            release = {"name": name, "versionCodes": [str(code)], "status": status}
            if notes: release["releaseNotes"] = [{"language": language, "text": notes}]
            play.call("PUT", f"/{edit}/tracks/{real}", {"track": real, "releases": [release]})

        def commit(extra=""): play.call("POST", f"/{edit}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW{extra}")

        def finish(status):
            put(status)
            try:
                commit()
                return "live" if status == "completed" else "draft"
            except Refused as e:
                if "changesnotsentforreview" in e.text.lower() and "to true" in e.text.lower():
                    commit("&changesNotSentForReview=true")
                    return "review" if status == "completed" else "draft"
                raise

        try: return finish("completed")
        except Refused as e:
            if "draft app" not in e.text.lower(): raise
            return finish("draft")
    except BaseException:
        try: play.call("DELETE", f"/{edit}")
        except Exception: pass
        raise


ENDS = {
    "live": "Sent. Google looks at it first; then testers on the {track} track get it by themselves.",
    "draft": "It's at Google as a draft, and nobody gets it yet. One press is left: Play Console, Deivox, Test and release, Testing, {where}, open the draft and roll it out.",
    "review": "It's at Google, and one press is left: Play Console, Deivox, Publishing overview, “Send for review”.",
}
WHERE = {"internal": "Internal testing", "closed": "Closed testing", "open": "Open testing"}


def main(argv=None):
    a = argparse.ArgumentParser()
    a.add_argument("--bundle", required=True); a.add_argument("--facts", required=True)
    a.add_argument("--track", required=True, choices=list(TRACKS))
    a.add_argument("--store-page", action="store_true", help="also put up play/listing")
    a.add_argument("--pretend", help="talk to a stand-in at this address, for the trial run")
    o = a.parse_args(argv)
    names = dict(l.split("=", 1) for l in (HERE / "play.properties").read_text().splitlines() if "=" in l and not l.startswith("#"))
    facts = json.loads(Path(o.facts).read_text())
    if facts["package"] != names["package"].strip(): sys.exit("The bundle isn't Deivox's Play build")
    if o.pretend and not o.pretend.startswith("http://127.0.0.1:"): sys.exit("A stand-in runs on this machine or not at all")
    token = "pretend" if o.pretend else os.environ.get("PLAY_TOKEN", "")
    if not token: sys.exit("There is no way in to Google Play. Nothing was sent.")
    notes, _ = notes_for(facts["versionCode"])
    listing = None
    if o.store_page:
        listing = Listing(language=names["language"].strip())
        if listing.wrong(): sys.exit("The store page isn't ready: " + "; ".join(listing.wrong()))
    try:
        end = send(Play(facts["package"], token, o.pretend or GOOGLE), facts, o.bundle, o.track, listing, notes, names["language"].strip())
    except Refused as e:
        print(f"Google said {e}\n{plain(e)}")
        return 1
    text = ENDS[end].format(track=o.track, where=WHERE[o.track])
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f: f.write(f"## Deivox {facts['versionName']} ({facts['versionCode']})\n\n{text}\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
