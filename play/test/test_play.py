"""python3 -m unittest discover -s play/test"""
import json
import sys
import tempfile
import threading
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE.parent), str(HERE)]
import publish  # noqa: E402
from fake_google import World, serve  # noqa: E402
from listing import Listing, notes_for  # noqa: E402

FACTS = {"package": "com.deivox.app", "versionCode": 25, "versionName": "0.1.0-alpha.25"}


class Sending(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory(); self.addCleanup(self.dir.cleanup)
        self.bundle = Path(self.dir.name) / "a.aab"; self.bundle.write_bytes(b"PK" + b"\0" * 5000)

    def world(self, **k):
        w = World(**k); s = serve(w)
        threading.Thread(target=s.serve_forever, daemon=True).start()
        self.addCleanup(s.server_close); self.addCleanup(s.shutdown)
        return w, publish.Play("com.deivox.app", "t", f"http://127.0.0.1:{s.server_port}")

    def send(self, play, track="closed", facts=FACTS, **k): return publish.send(play, facts, self.bundle, track, notes="Hello", say=lambda *_: None, **k)

    def test_an_app_that_is_out_goes_to_testers(self):
        w, play = self.world()
        self.assertEqual("live", self.send(play))
        r = w.tracks["alpha"][0]
        self.assertEqual(("completed", ["25"], "Hello"), (r["status"], r["versionCodes"], r["releaseNotes"][0]["text"]))
        self.assertEqual(([], []), (w.tracks["production"], w.tracks["beta"]))

    def test_the_first_one_is_left_as_a_draft(self):
        w, play = self.world(never_out=True)
        self.assertEqual("draft", self.send(play, "internal"))
        self.assertEqual("draft", w.tracks["internal"][0]["status"])
        self.assertEqual(1, sum(l.endswith("/bundles") and l.startswith("POST") for l in w.log), "uploaded once")

    def test_the_same_version_moves_on_without_a_second_upload(self):
        w, play = self.world()
        self.send(play, "internal"); self.send(play, "closed")
        self.assertEqual(1, sum(l.endswith("/bundles") and l.startswith("POST") for l in w.log))
        self.assertEqual("25", w.tracks["alpha"][0]["versionCodes"][0])

    def test_an_older_version_is_not_sent(self):
        w, play = self.world(); w.codes = {30}
        with self.assertRaises(SystemExit): self.send(play)
        self.assertEqual({}, w.edits, "the sheet is thrown away"); self.assertEqual([], w.tracks["alpha"])

    def test_nothing_changes_when_google_is_still_looking(self):
        w, play = self.world(reviewing=True)
        with self.assertRaises(publish.Refused) as e: self.send(play)
        self.assertIn("Wait until", publish.plain(e.exception)); self.assertEqual((set(), {}), (w.codes, w.edits))

    def test_when_the_review_has_to_be_asked_for_by_hand(self):
        w, play = self.world(by_hand=True)
        self.assertEqual("review", self.send(play)); self.assertEqual("completed", w.tracks["alpha"][0]["status"])

    def test_an_app_google_does_not_know(self):
        _, play = self.world(known=False)
        with self.assertRaises(publish.Refused) as e: self.send(play)
        self.assertIn("by hand", publish.plain(e.exception))

    def test_the_store_page_goes_along(self):
        w, play = self.world(); l = Listing()
        self.send(play, listing=l)
        self.assertEqual(l.words["title"], w.listing["title"])
        self.assertEqual((1, 1, len(l.screens)), tuple(len(w.images[k]) for k in ("icon", "featureGraphic", "phoneScreenshots")))

    def test_there_is_no_way_to_production(self):
        self.assertNotIn("production", [t for v in publish.TRACKS.values() for t in v])
        facts = Path(self.dir.name) / "f.json"; facts.write_text(json.dumps(FACTS))
        with self.assertRaises(SystemExit): publish.main(["--bundle", str(self.bundle), "--facts", str(facts), "--track", "production"])

    def test_without_a_way_in_nothing_is_called(self):
        facts = Path(self.dir.name) / "f.json"; facts.write_text(json.dumps(FACTS))
        with self.assertRaises(SystemExit) as e: publish.main(["--bundle", str(self.bundle), "--facts", str(facts), "--track", "closed"])
        self.assertIn("Nothing was sent", str(e.exception))


class StorePage(unittest.TestCase):
    def test_it_fits_googles_rules(self): self.assertEqual([], Listing().wrong())
    def test_notes_fit(self): self.assertLessEqual(len(notes_for(25)[0]), 500)
    def test_no_other_apps_name_on_it(self):
        words = " ".join(Listing().words.values()).lower()
        for name in ("bandlab", "rap fame", "rapfame", "fl studio", "suno", "auto-tune", "autotune"): self.assertNotIn(name, words)


if __name__ == "__main__": unittest.main()
