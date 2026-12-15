"""
Combined charts + fresh singles. Upstreams are mocked, so this runs offline:

    python tests/test_hits.py
"""
import os
import sys
import tempfile
import time
import unittest
from datetime import date, timedelta
from unittest import mock

os.environ["NAADA_TOKEN"] = "test-token"
os.environ.setdefault("NAADA_DB", os.path.join(tempfile.mkdtemp(), "library.db"))
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app as naada  # noqa: E402
import hits          # noqa: E402

H = {"X-Naada-Token": "test-token"}


def song(i, title, artist, lang="telugu", album=""):
    return {"id": i, "title": title, "artist": artist, "language": lang, "album": album, "image": "", "url": "x"}


# What JioSaavn search returns for each query (first word decides).
CATALOGUE = [
    song("s1", "Chikiri Chikiri", "A.R. Rahman, Mohit Chauhan", album="Peddi"),
    song("s2", "Gehra Hua", "Arijit Singh, Armaan Khan", lang="hindi", album="Dhurandhar"),
    song("s3", "Chikiri Chikiri (Remix)", "DJ Someone"),       # wrong version — must lose
    song("s4", "Hellallallo", "A.R. Rahman, Rakshita Suresh", album="Peddi"),
]


def fake_saavn(params, timeout=12):
    q = params.get("q", "").lower()
    if params.get("__call") == "search.getResults":
        res = [dict(s, type="song") for s in CATALOGUE if s["title"].lower().split()[0] in q]
        return {"results": res}
    return {}


class Matching(unittest.TestCase):
    def test_clean_and_film(self):
        t = 'Chikiri Chikiri (From "Peddi") [TELUGU]'
        self.assertEqual(hits.film_of(t), "Peddi")
        self.assertEqual(hits.clean_title(t), "Chikiri Chikiri")
        self.assertEqual(hits.clean_title("Arz Kiya Hai | Coke Studio Bharat"), "Arz Kiya Hai")
        self.assertEqual(hits.clean_title("Pavazha Malli - From \"Think Indie\""), "Pavazha Malli")

    def test_score_prefers_right_song(self):
        e = {"title": 'Chikiri Chikiri (From "Peddi") [TELUGU]', "artist": "A.R. Rahman & Mohit Chauhan & Balaji"}
        right = hits.match_score(e, CATALOGUE[0])
        wrong = hits.match_score(e, CATALOGUE[1])
        self.assertGreaterEqual(right, hits.MATCH_MIN)
        self.assertLess(wrong, hits.MATCH_MIN)
        self.assertGreater(right, hits.match_score(e, CATALOGUE[2]))

    def test_transliteration_wobble(self):
        self.assertEqual(hits.norm_text("Saami Saami"), hits.norm_text("Sami Sami"))


class Combined(unittest.TestCase):
    def setUp(self):
        hits._db_path = os.path.join(tempfile.mkdtemp(), "hits.db")
        self.c = naada.app.test_client()

    def test_build_chart_combines_and_flags_misses(self):
        yt = [
            {"rank": 1, "title": 'Gehra Hua (From "Dhurandhar")', "artist": "Arijit Singh & Armaan Khan", "prev": 2, "weeks": 9},
            {"rank": 2, "title": 'Chikiri Chikiri (From "Peddi") [TELUGU]', "artist": "A.R. Rahman & Mohit Chauhan", "prev": 20, "weeks": 2},
            {"rank": 3, "title": 'Brand New Song (From "Unreleased") [TELUGU]', "artist": "Somebody", "prev": None, "weeks": 1},
        ]
        apple = [{"rank": 5, "title": "Chikiri Chikiri", "artist": "A.R. Rahman", "genres": ["Telugu"]}]
        saavn_top = [song("s4", "Hellallallo", "A.R. Rahman, Rakshita Suresh", album="Peddi"),
                     song("s1", "Chikiri Chikiri", "A.R. Rahman, Mohit Chauhan", album="Peddi")]
        with mock.patch.object(hits, "fetch_youtube", return_value=yt), \
             mock.patch.object(hits, "fetch_apple", return_value=apple), \
             mock.patch.object(hits, "_chart_songs", return_value=saavn_top), \
             mock.patch.object(hits, "_saavn", side_effect=fake_saavn), \
             mock.patch.object(hits, "_norm", side_effect=lambda s: dict(s)):
            out = hits.build_chart("telugu")
        ids = [x["song"]["id"] for x in out["items"]]
        self.assertEqual(ids[0], "s1")                  # on all three charts → top
        self.assertNotIn("s2", ids)                      # Hindi song stays out of Telugu
        self.assertNotIn("s3", ids)                      # the remix never sneaks in
        top = out["items"][0]
        self.assertEqual(set(top["ranks"]), {"YouTube", "Apple Music", "JioSaavn"})
        self.assertNotIn("url", top["song"])
        self.assertEqual([m["title"] for m in out["not_on_saavn"]], ['Brand New Song (From "Unreleased") [TELUGU]'])
        self.assertTrue(any(x["song"]["id"] == "s1" for x in out["rising"]))   # +18 on YouTube

    def test_endpoint_builds_in_background(self):
        with mock.patch.object(hits, "_rebuild_async") as rb:
            r = self.c.get("/api/v1/hits/chart?lang=telugu", headers=H)
        self.assertTrue(r.get_json()["building"])
        rb.assert_called_once_with("telugu")
        self.assertEqual(self.c.get("/api/v1/hits/chart?lang=klingon", headers=H).status_code, 400)

    def test_fresh_singles(self):
        today = date.today()
        recent = (today - timedelta(days=3)).isoformat()
        old = (today - timedelta(days=200)).isoformat()

        def saavn(params, timeout=12):
            call = params.get("__call")
            if call == "content.getAlbums":
                return {"data": [{"id": "a1", "title": "Chikiri Chikiri"}, {"id": "a2", "title": "Peddi"},
                                 {"id": "a3", "title": "Old Hits"}, {"id": "a4", "title": "Junk"}]}
            if call == "content.getAlbumDetails":
                aid = params["albumid"]
                if aid == "a1":
                    return {"title": "Chikiri Chikiri", "list": [
                        {"id": "s1", "title": 'Chikiri Chikiri (From "Peddi")', "language": "telugu",
                         "more_info": {"release_date": recent}}]}
                if aid == "a2":
                    return {"title": "Peddi", "list": [
                        {"id": f"p{i}", "title": f"Song {i}", "language": "telugu",
                         "more_info": {"release_date": recent}} for i in range(6)]}
                if aid == "a4":
                    return {"title": "Junk", "list": [
                        {"id": "j1", "title": "This is a sample trailer - testing", "language": "telugu",
                         "more_info": {"release_date": recent}},
                        {"id": "j2", "title": 'Real Song (From "Kaaka")', "language": "telugu", "artist": "",
                         "more_info": {"release_date": recent}},
                        {"id": "j3", "title": "Short clip", "language": "telugu", "duration": 20,
                         "more_info": {"release_date": recent}},
                        {"id": "j4", "title": "Wrong language", "language": "english",
                         "more_info": {"release_date": recent}}]}
                return {"title": "Old Hits", "list": [
                    {"id": "o1", "title": "Old", "language": "telugu", "more_info": {"release_date": old}}]}
            return {}

        def norm(s):
            return {"id": s["id"], "title": s["title"], "language": s.get("language", ""), "artist": s.get("artist", "Thaman S"),
                    "image": "", "url": "u", "duration": s.get("duration", 200), "explicit": s.get("explicit", False)}

        with mock.patch.object(hits, "_saavn", side_effect=saavn), mock.patch.object(hits, "_norm", side_effect=norm):
            out = hits.build_fresh("telugu")
        self.assertEqual([s["id"] for s in out["singles"]], ["s1"])
        self.assertTrue(out["singles"][0]["pre_release"])
        self.assertEqual(out["singles"][0]["film"], "Peddi")
        self.assertEqual([a["id"] for a in out["albums"]], ["a2"])     # the old album is dropped
        # Test uploads, no-artist entries, clips and other languages never appear.
        self.assertFalse(any(s["id"].startswith("j") for s in out["singles"]))
        self.assertTrue(hits.is_junk({"title": "This is a sample trailer - testing", "artist": "x"}))
        self.assertFalse(hits.is_junk({"title": "Chikiri Chikiri", "artist": "A.R. Rahman", "duration": 240}))


class Followed(unittest.TestCase):
    def setUp(self):
        hits._db_path = os.path.join(tempfile.mkdtemp(), "hits.db")
        self.c = naada.app.test_client()

    def test_followed_releases(self):
        conn = hits._db()
        hits._kv_put(conn, "fresh4:telugu", {"singles": [
            {"id": "s1", "title": "Song A", "artist": "Thaman S", "artists": [{"id": "455", "name": "Thaman S"}], "released": "2026-12-10"},
            {"id": "s2", "title": "Song B", "artist": "Devi Sri Prasad", "artists": [], "released": "2026-12-12"},
            {"id": "s3", "title": "Song C", "artist": "Someone Else", "artists": [{"id": "9", "name": "Someone Else"}], "released": "2026-12-11"},
        ], "albums": [{"id": "a1", "title": "Big Film", "artist": "x", "artist_ids": ["455"], "released": "2026-12-01"}]})
        conn.close()
        with mock.patch.object(hits, "_rebuild_fresh_async"):
            r = self.c.get("/api/v1/hits/followed?ids=455&names=Devi Sri Prasad&langs=telugu", headers=H).get_json()
        self.assertEqual([s["id"] for s in r["songs"]], ["s2", "s1"])      # newest first; name match works too
        self.assertEqual([a["id"] for a in r["albums"]], ["a1"])
        self.assertEqual(self.c.get("/api/v1/hits/followed", headers=H).get_json()["songs"], [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
