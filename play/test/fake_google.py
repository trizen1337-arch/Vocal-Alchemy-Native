"""A stand-in for Google Play on this machine, with the rules that matter: an
edit nobody commits changes nothing, numbers can't be used twice, and an app
that was never out takes only drafts.

  python3 play/test/fake_google.py 8099 [--never-out]
"""
import json
import re
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse


class World:
    def __init__(self, package="com.deivox.app", never_out=False, known=True, by_hand=False, reviewing=False):
        self.package, self.never_out, self.known, self.by_hand, self.reviewing = package, never_out, known, by_hand, reviewing
        self.tracks = {t: [] for t in ("internal", "alpha", "beta", "production")}
        self.codes, self.listing, self.images = set(), None, {}
        self.edits, self.next_code, self.log, self.n = {}, 25, [], 0


def handler(w):
    class H(BaseHTTPRequestHandler):
        def log_message(self, *a): pass

        def answer(self, status, body=None):
            b = b"" if body is None else json.dumps(body).encode()
            self.send_response(status); self.send_header("content-length", str(len(b))); self.end_headers(); self.wfile.write(b)

        def no(self, status, text): self.answer(status, {"error": {"code": status, "message": text}})

        def go(self):
            u = urlparse(self.path); q = parse_qs(u.query)
            body = self.rfile.read(int(self.headers.get("content-length") or 0))
            w.log.append(f"{self.command} {u.path}")
            if not self.headers.get("authorization", "").startswith("Bearer "): return self.no(401, "no token")
            m = re.fullmatch(r"(/upload)?/androidpublisher/v3/applications/([^/]+)/edits(?:/([^/:]+))?(:commit)?(/.*)?", u.path)
            if not m or not w.known or m[2] != w.package: return self.no(404, f"Package not found: {m[2] if m else '?'}.")
            _, _, id_, commit, rest = m.groups()
            if not id_:
                w.n += 1; id_ = str(w.n)
                w.edits[id_] = {"tracks": {k: list(v) for k, v in w.tracks.items()}, "codes": set(w.codes), "listing": w.listing, "images": {k: list(v) for k, v in w.images.items()}}
                return self.answer(200, {"id": id_})
            e = w.edits.get(id_)
            if e is None: return self.no(400, "This Edit has been deleted.")
            if commit:
                if w.reviewing: return self.no(400, "Changes are already in review.")
                if w.by_hand and q.get("changesNotSentForReview") != ["true"]: return self.no(400, "Changes cannot be sent for review automatically. Please set the query parameter changesNotSentForReview to true.")
                if w.never_out and any(r["status"] != "draft" for t in e["tracks"].values() for r in t): return self.no(400, "Only releases with status draft may be created on draft app.")
                w.tracks, w.codes, w.listing, w.images = e["tracks"], e["codes"], e["listing"], e["images"]
                del w.edits[id_]
                return self.answer(200, {"id": id_})
            if rest is None and self.command == "DELETE": del w.edits[id_]; return self.answer(204)
            if rest == "/tracks": return self.answer(200, {"tracks": [{"track": k, "releases": v} for k, v in e["tracks"].items()]})
            if rest == "/bundles" and self.command == "GET": return self.answer(200, {"bundles": [{"versionCode": c} for c in sorted(e["codes"])]})
            if rest == "/bundles":
                if body[:2] != b"PK": return self.no(400, "Not a bundle")
                if w.next_code in e["codes"]: return self.no(403, f"Version code {w.next_code} has already been used.")
                e["codes"].add(w.next_code); return self.answer(200, {"versionCode": w.next_code})
            if rest and rest.startswith("/tracks/") and self.command == "PUT":
                t = json.loads(body)
                if any(int(c) not in e["codes"] for r in t["releases"] for c in r["versionCodes"]): return self.no(400, "No such version")
                e["tracks"][rest[8:]] = t["releases"]; return self.answer(200, t)
            x = re.fullmatch(r"/listings/([\w-]+)(?:/(\w+))?", rest or "")
            if x and not x[2]: e["listing"] = json.loads(body); return self.answer(200, e["listing"])
            if x and self.command == "DELETE": e["images"][x[2]] = []; return self.answer(200, {})
            if x: e["images"].setdefault(x[2], []).append(len(body)); return self.answer(200, {})
            return self.no(404, f"Nothing at {self.path}")

        do_GET = do_POST = do_PUT = do_DELETE = go
    return H


def serve(w, port=0): return HTTPServer(("127.0.0.1", port), handler(w))


if __name__ == "__main__":
    serve(World(never_out="--never-out" in sys.argv), int(sys.argv[1])).serve_forever()
